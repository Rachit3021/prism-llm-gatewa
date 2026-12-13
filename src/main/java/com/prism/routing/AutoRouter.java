package com.prism.routing;

import com.prism.config.GatewayConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Router for model "auto": classify difficulty, then map it to a tier alias via
 * model_aliases.auto.route_by_difficulty (simple → fast, complex → smart).
 *
 * <p>Strategy comes from routing.classifier: "llm" uses the LLM judge and falls back to the
 * offline heuristic on any failure (no key, timeout, bad output); "heuristic" never leaves the box.
 */
@Service
public class AutoRouter {

    private static final Logger log = LoggerFactory.getLogger(AutoRouter.class);

    private final LlmDifficultyClassifier llm;
    private final HeuristicDifficultyClassifier heuristic;
    private final ModelCatalog catalog;
    private final String strategy;

    public AutoRouter(LlmDifficultyClassifier llm, HeuristicDifficultyClassifier heuristic, ModelCatalog catalog,
                      GatewayConfig config) {
        this.llm = llm;
        this.heuristic = heuristic;
        this.catalog = catalog;
        this.strategy = config.routing().classifier();
    }

    public Decision route(String prompt) {
        Classification c = classify(prompt);
        String tier = catalog.tierFor(c.difficulty());
        String reason = "tier=" + tier + " via " + c.method() + ": " + c.reason();
        return new Decision(tier, c, reason);
    }

    public Classification classify(String prompt) {
        if ("llm".equalsIgnoreCase(strategy) && llm.isAvailable()) {
            try {
                return llm.classify(prompt);
            } catch (Exception e) {
                log.warn("LLM judge unavailable, falling back to heuristic: {}", e.getMessage());
                Classification h = heuristic.classify(prompt);
                return new Classification(h.difficulty(), h.reason() + " [llm fallback: " + e.getMessage() + "]",
                        h.method(), h.costUsd());
            }
        }
        return heuristic.classify(prompt);
    }

    public String activeStrategy() {
        return "llm".equalsIgnoreCase(strategy) && llm.isAvailable() ? "llm (heuristic fallback)" : "heuristic";
    }

    public record Decision(String tier, Classification classification, String reason) {
    }
}
