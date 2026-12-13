package com.prism.api.controller;

import com.prism.api.exception.GatewayException;
import com.prism.cache.EmbeddingService;
import com.prism.config.GatewayConfig;
import com.prism.metering.BudgetLedger;
import com.prism.metering.RequestLogService;
import com.prism.metering.UsageQueryService;
import com.prism.provider.ProviderAdapter;
import com.prism.provider.ProviderHealthTracker;
import com.prism.provider.ProviderRegistry;
import com.prism.routing.AutoRouter;
import com.prism.routing.RoutingEvalService;
import com.prism.security.ApiKeyPrincipal;
import com.prism.security.VirtualKeyAuthenticationService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Admin plane (protected by the admin token, see AdminTokenFilter). Route names follow
 * docs/API_CONTRACT.md. Provider credentials are never returned.
 */
@RestController
@RequestMapping("/admin")
public class AdminController {

    private final UsageQueryService usage;
    private final RequestLogService logs;
    private final VirtualKeyAuthenticationService keys;
    private final ProviderHealthTracker health;
    private final ProviderRegistry providers;
    private final RoutingEvalService routingEval;
    private final AutoRouter autoRouter;
    private final EmbeddingService embeddings;
    private final BudgetLedger budget;
    private final GatewayConfig config;

    public AdminController(UsageQueryService usage, RequestLogService logs, VirtualKeyAuthenticationService keys,
                           ProviderHealthTracker health, ProviderRegistry providers, RoutingEvalService routingEval,
                           AutoRouter autoRouter, EmbeddingService embeddings, BudgetLedger budget,
                           GatewayConfig config) {
        this.usage = usage;
        this.logs = logs;
        this.keys = keys;
        this.health = health;
        this.providers = providers;
        this.routingEval = routingEval;
        this.autoRouter = autoRouter;
        this.embeddings = embeddings;
        this.budget = budget;
        this.config = config;
    }

    /** GET /admin/usage?key=prism-sk-...&from=2026-07-01&to=2026-07-31 (dates inclusive, UTC; default: this month). */
    @GetMapping("/usage")
    public Map<String, Object> usage(@RequestParam(required = false) String key,
                                     @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                     @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        LocalDate f = from != null ? from : today.withDayOfMonth(1);
        LocalDate t = to != null ? to : today;
        if (t.isBefore(f)) {
            throw GatewayException.invalidRequest("'to' must not be before 'from'");
        }
        Map<String, Object> result = new LinkedHashMap<>();
        if (key == null || key.isBlank()) {
            result.put("from", f.toString());
            result.put("to", t.toString());
            result.put("keys", usage.usageByKey(f, t));
            return result;
        }
        ApiKeyPrincipal principal = keys.findByRawKey(key)
                .orElseThrow(() -> new GatewayException(org.springframework.http.HttpStatus.NOT_FOUND,
                        "not_found_error", "key_not_found", null, "Unknown virtual key"));
        result.put("key", key);
        result.put("team", principal.team());
        result.put("from", f.toString());
        result.put("to", t.toString());
        result.putAll(usage.usageForKey(principal.keyId(), f, t));
        result.put("monthly_budget_usd", principal.monthlyBudgetUsd().stripTrailingZeros().toPlainString());
        result.put("month_to_date_spend_usd",
                budget.currentSpend(principal.keyId()).stripTrailingZeros().toPlainString());
        return result;
    }

    /** GET /admin/logs?key=prism-sk-...&limit=50 — newest first. */
    @GetMapping("/logs")
    public Map<String, Object> logs(@RequestParam(required = false) String key,
                                    @RequestParam(defaultValue = "50") int limit) {
        UUID keyId = null;
        if (key != null && !key.isBlank()) {
            keyId = keys.findByRawKey(key).map(ApiKeyPrincipal::keyId)
                    .orElseThrow(() -> new GatewayException(org.springframework.http.HttpStatus.NOT_FOUND,
                            "not_found_error", "key_not_found", null, "Unknown virtual key"));
        }
        List<Map<String, Object>> entries = logs.recent(keyId, limit);
        return Map.of("count", entries.size(), "entries", entries);
    }

    @GetMapping("/cache/stats")
    public Map<String, Object> cacheStats() {
        Map<String, Object> stats = new LinkedHashMap<>(usage.cacheStats());
        stats.put("embedding", embeddings.activeMode());
        stats.put("ttl_hours", config.cache().ttlHours());
        return stats;
    }

    @GetMapping("/providers/health")
    public Map<String, Object> providerHealth() {
        List<String> names = providers.all().stream().map(ProviderAdapter::name).toList();
        List<Map<String, Object>> rows = health.snapshot(names);
        for (Map<String, Object> row : rows) {
            ProviderAdapter p = providers.byName((String) row.get("provider")).orElseThrow();
            row.put("configured", p.isAvailable());
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("providers", rows);
        out.put("aliases", config.aliases().values().stream()
                .map(a -> Map.of("alias", a.alias(), "primary", a.primary(), "fallbacks", a.fallbacks()))
                .toList());
        out.put("auto_router", autoRouter.activeStrategy());
        return out;
    }

    /** POST /admin/routing/eval?classifier=router|llm|heuristic|length&file=routing_eval.jsonl */
    @PostMapping("/routing/eval")
    public Map<String, Object> routingEval(@RequestParam(defaultValue = "router") String classifier,
                                           @RequestParam(required = false) String file) throws IOException {
        return routingEval.run(file, classifier);
    }

    /** Classify one prompt without calling upstream (handy for demos). */
    @PostMapping("/routing/classify")
    public Map<String, Object> classify(@org.springframework.web.bind.annotation.RequestBody Map<String, String> body) {
        String prompt = body.getOrDefault("prompt", "");
        if (prompt.isBlank()) {
            throw GatewayException.invalidRequest("'prompt' is required");
        }
        AutoRouter.Decision d = autoRouter.route(prompt);
        return Map.of("tier", d.tier(), "difficulty", d.classification().difficulty(),
                "method", d.classification().method(), "reason", d.reason(),
                "cost_usd", d.classification().costUsd().stripTrailingZeros().toPlainString());
    }
}
