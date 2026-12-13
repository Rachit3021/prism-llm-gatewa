package com.prism.metering;

import com.prism.gateway.RequestTrace;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Persists one request_logs row per data-plane request (including rejections) and
 * serves recent-log queries for the admin API and console. Prompt/response bodies are
 * deliberately NOT logged (privacy); only routing/metering metadata is stored.
 */
@Service
public class RequestLogService {

    private static final Logger log = LoggerFactory.getLogger(RequestLogService.class);

    private final JdbcTemplate jdbc;

    public RequestLogService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void record(RequestTrace t) {
        try {
            jdbc.update("""
                            INSERT INTO request_logs (id, virtual_key_id, key_hint, requested_model,
                                resolved_provider, resolved_model, status, http_status, stream,
                                prompt_tokens, completion_tokens, cost_usd, classifier_cost_usd,
                                cache, cache_similarity, fallback, route_reason, retries,
                                latency_ms, upstream_latency_ms, error_message, created_at)
                            VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                            """,
                    t.requestId(), t.virtualKeyId, t.keyHint, truncate(t.requestedModel, 150),
                    t.resolvedProvider, t.resolvedModel, t.status.value(), t.httpStatus, t.stream,
                    t.promptTokens, t.completionTokens, t.totalCost(), t.classifierCostUsd,
                    t.cache, t.cacheSimilarity, t.fallback, t.routeReason, t.retries,
                    t.elapsedMs(), t.upstreamLatencyMs, truncate(t.errorMessage, 1000),
                    Timestamp.from(Instant.now()));
        } catch (Exception e) {
            // Logging must never break the data plane; surface loudly in server logs instead.
            log.error("Failed to write request log {}", t.requestId(), e);
        }
    }

    public List<Map<String, Object>> recent(UUID virtualKeyId, int limit) {
        int capped = Math.max(1, Math.min(limit, 500));
        String sql = """
                SELECT l.id, l.key_hint, k.name AS team, l.requested_model, l.resolved_provider,
                       l.resolved_model, l.status, l.http_status, l.stream, l.prompt_tokens,
                       l.completion_tokens, l.cost_usd, l.classifier_cost_usd, l.cache,
                       l.cache_similarity, l.fallback, l.route_reason, l.retries, l.latency_ms,
                       l.upstream_latency_ms, l.error_message, l.created_at
                FROM request_logs l LEFT JOIN virtual_keys k ON k.id = l.virtual_key_id
                """ + (virtualKeyId != null ? " WHERE l.virtual_key_id = ? " : "")
                + " ORDER BY l.created_at DESC LIMIT ?";
        List<Object> args = new ArrayList<>();
        if (virtualKeyId != null) {
            args.add(virtualKeyId);
        }
        args.add(capped);
        return jdbc.query(sql, (rs, i) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("request_id", rs.getString("id"));
            row.put("virtual_key", rs.getString("key_hint"));
            row.put("team", rs.getString("team"));
            row.put("requested_model", rs.getString("requested_model"));
            row.put("resolved_provider", rs.getString("resolved_provider"));
            row.put("resolved_model", rs.getString("resolved_model"));
            row.put("status", rs.getString("status"));
            row.put("http_status", rs.getInt("http_status"));
            row.put("stream", rs.getBoolean("stream"));
            row.put("prompt_tokens", rs.getLong("prompt_tokens"));
            row.put("completion_tokens", rs.getLong("completion_tokens"));
            row.put("cost_usd", rs.getBigDecimal("cost_usd").stripTrailingZeros().toPlainString());
            row.put("classifier_cost_usd",
                    rs.getBigDecimal("classifier_cost_usd").stripTrailingZeros().toPlainString());
            row.put("cache", rs.getString("cache"));
            double sim = rs.getDouble("cache_similarity");
            row.put("cache_similarity", rs.wasNull() ? null : sim);
            row.put("fallback", rs.getBoolean("fallback"));
            row.put("route_reason", rs.getString("route_reason"));
            row.put("retries", rs.getInt("retries"));
            row.put("latency_ms", rs.getLong("latency_ms"));
            long up = rs.getLong("upstream_latency_ms");
            row.put("upstream_latency_ms", rs.wasNull() ? null : up);
            row.put("error", rs.getString("error_message"));
            row.put("created_at", rs.getTimestamp("created_at").toInstant().toString());
            return row;
        }, args.toArray());
    }

    private static String truncate(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}
