package com.prism.routing;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Runs the auto router (classification only, no upstream completion) over a labeled JSONL file
 * and reports accuracy per case. Labels are read only here, never by the classifiers.
 */
@Service
public class RoutingEvalService {

    private final ObjectMapper mapper;
    private final AutoRouter router;
    private final ModelCatalog catalog;
    private final HeuristicDifficultyClassifier heuristic;
    private final LengthOnlyDifficultyClassifier lengthOnly;
    private final LlmDifficultyClassifier llm;
    private final String dataDir;

    public RoutingEvalService(ObjectMapper mapper, AutoRouter router, ModelCatalog catalog,
                              HeuristicDifficultyClassifier heuristic, LengthOnlyDifficultyClassifier lengthOnly,
                              LlmDifficultyClassifier llm, @Value("${prism.data-dir:data}") String dataDir) {
        this.mapper = mapper;
        this.router = router;
        this.catalog = catalog;
        this.heuristic = heuristic;
        this.lengthOnly = lengthOnly;
        this.llm = llm;
        this.dataDir = dataDir;
    }

    /**
     * @param file       eval file name inside the data dir (default routing_eval.jsonl)
     * @param classifier "router" (the live auto strategy), "llm", "heuristic" or "length"
     */
    public Map<String, Object> run(String file, String classifier) throws IOException {
        String name = file == null || file.isBlank() ? "routing_eval.jsonl" : file;
        if (!name.matches("[A-Za-z0-9_.-]+\\.jsonl")) {
            throw new IllegalArgumentException("Eval file must be a .jsonl file name inside the data directory");
        }
        List<JsonNode> cases = load(Path.of(dataDir, name));
        List<Map<String, Object>> results = new ArrayList<>();
        int correct = 0;
        BigDecimal cost = BigDecimal.ZERO;
        long totalMs = 0;
        for (JsonNode c : cases) {
            String prompt = c.path("prompt").asText();
            long start = System.nanoTime();
            Classification cl = classifierFor(classifier, prompt);
            long ms = (System.nanoTime() - start) / 1_000_000;
            totalMs += ms;
            String actual = catalog.tierFor(cl.difficulty());
            String expected = c.path("expected_tier").asText();
            boolean ok = expected.equals(actual);
            if (ok) {
                correct++;
            }
            cost = cost.add(cl.costUsd());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", c.path("id").asText());
            row.put("expected", expected);
            row.put("actual", actual);
            row.put("correct", ok);
            row.put("method", cl.method());
            row.put("reason", cl.reason());
            row.put("latency_ms", ms);
            row.put("note", c.path("note").asText(null));
            results.add(row);
        }
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("classifier", "router".equals(classifier) || classifier == null ? router.activeStrategy() : classifier);
        report.put("total", cases.size());
        report.put("correct", correct);
        report.put("accuracy", cases.isEmpty() ? 0.0 : Math.round(correct * 10000.0 / cases.size()) / 10000.0);
        report.put("avg_latency_ms", cases.isEmpty() ? 0 : totalMs / cases.size());
        report.put("classifier_cost_usd", cost.stripTrailingZeros().toPlainString());
        report.put("cases", results);
        return report;
    }

    private Classification classifierFor(String name, String prompt) {
        if (name == null || name.isBlank() || "router".equals(name)) {
            return router.classify(prompt);
        }
        return switch (name) {
            case "llm" -> llm.classify(prompt);
            case "heuristic" -> heuristic.classify(prompt);
            case "length" -> lengthOnly.classify(prompt);
            default -> throw new IllegalArgumentException("Unknown classifier: " + name);
        };
    }

    private List<JsonNode> load(Path path) throws IOException {
        if (!Files.exists(path)) {
            throw new IllegalArgumentException("Eval file not found: " + path.getFileName());
        }
        List<JsonNode> out = new ArrayList<>();
        for (String line : Files.readAllLines(path)) {
            if (!line.isBlank()) {
                out.add(mapper.readTree(line));
            }
        }
        return out;
    }
}
