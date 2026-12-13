package com.prism.metering;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Read-side queries for the admin API and console. Usage is aggregated from request_logs,
 * the same rows whose cost is returned in x-prism-cost-usd, so the totals reconcile exactly
 * with the client-side sums printed by scripts/load_test.py.
 */
@Service
public class UsageQueryService {

    private static final String AGGREGATES = """
            COUNT(*) FILTER (WHERE l.status IN ('ok', 'cache_hit'))            AS requests,
            COALESCE(SUM(l.prompt_tokens) FILTER (WHERE l.status = 'ok'), 0)     AS prompt_tokens,
            COALESCE(SUM(l.completion_tokens) FILTER (WHERE l.status = 'ok'), 0) AS completion_tokens,
            COALESCE(SUM(l.cost_usd), 0)                                         AS cost_usd,
            COUNT(*) FILTER (WHERE l.cache = 'hit')                              AS cache_hits,
            COUNT(*) FILTER (WHERE l.cache = 'miss')                             AS cache_misses,
            COUNT(*) FILTER (WHERE l.status LIKE 'rejected_%')                   AS rejected,
            COUNT(*) FILTER (WHERE l.status IN ('upstream_error', 'stream_error', 'internal_error')) AS errors,
            COUNT(*) FILTER (WHERE l.fallback)                                   AS fallbacks
            """;

    private final JdbcTemplate jdbc;

    public UsageQueryService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Totals for one key over [from, to] (inclusive UTC dates). */
    public Map<String, Object> usageForKey(UUID keyId, LocalDate from, LocalDate to) {
        return jdbc.queryForObject("SELECT " + AGGREGATES
                        + " FROM request_logs l WHERE l.virtual_key_id = ? AND l.created_at >= ? AND l.created_at < ?",
                (rs, i) -> aggregateRow(rs), keyId, start(from), endExclusive(to));
    }

    /** Per-key totals over the window, for the console's "usage by key" table. */
    public List<Map<String, Object>> usageByKey(LocalDate from, LocalDate to) {
        return jdbc.query("""
                        SELECT k.id, k.name AS team, k.key_hint, k.monthly_budget_usd, k.rpm_limit,
                               k.model_allowlist, k.cache_enabled, k.cache_similarity_threshold,
                        """ + AGGREGATES + """
                        FROM virtual_keys k
                        LEFT JOIN request_logs l ON l.virtual_key_id = k.id
                             AND l.created_at >= ? AND l.created_at < ?
                        GROUP BY k.id, k.name, k.key_hint, k.monthly_budget_usd, k.rpm_limit,
                                 k.model_allowlist, k.cache_enabled, k.cache_similarity_threshold
                        ORDER BY k.name
                        """,
                (rs, i) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("key", rs.getString("key_hint"));
                    row.put("team", rs.getString("team"));
                    row.put("monthly_budget_usd", rs.getBigDecimal("monthly_budget_usd").stripTrailingZeros().toPlainString());
                    row.put("rpm_limit", rs.getInt("rpm_limit"));
                    row.put("model_allowlist", rs.getString("model_allowlist"));
                    row.put("cache_enabled", rs.getBoolean("cache_enabled"));
                    BigDecimal th = rs.getBigDecimal("cache_similarity_threshold");
                    row.put("cache_similarity_threshold", th == null ? null : th.stripTrailingZeros().toPlainString());
                    row.putAll(aggregateRow(rs));
                    return row;
                },
                start(from), endExclusive(to));
    }

    /** Cache hits/misses/hit rate, overall and per key, from the request log (survives restarts). */
    public Map<String, Object> cacheStats() {
        Map<String, Object> result = new LinkedHashMap<>();
        Map<String, Object> overall = jdbc.queryForObject("""
                SELECT COUNT(*) FILTER (WHERE cache = 'hit') AS hits,
                       COUNT(*) FILTER (WHERE cache = 'miss') AS misses,
                       COUNT(*) FILTER (WHERE cache = 'bypass') AS bypass
                FROM request_logs
                """, (rs, i) -> hitRow(rs.getLong("hits"), rs.getLong("misses"), rs.getLong("bypass")));
        result.put("overall", overall);
        result.put("per_key", jdbc.query("""
                SELECT k.name AS team, k.key_hint, k.cache_enabled, k.cache_similarity_threshold,
                       COUNT(l.id) FILTER (WHERE l.cache = 'hit') AS hits,
                       COUNT(l.id) FILTER (WHERE l.cache = 'miss') AS misses,
                       COUNT(l.id) FILTER (WHERE l.cache = 'bypass') AS bypass,
                       (SELECT COUNT(*) FROM semantic_cache_entries e WHERE e.virtual_key_id = k.id) AS entries
                FROM virtual_keys k LEFT JOIN request_logs l ON l.virtual_key_id = k.id
                GROUP BY k.id, k.name, k.key_hint, k.cache_enabled, k.cache_similarity_threshold
                ORDER BY k.name
                """, (rs, i) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("team", rs.getString("team"));
            row.put("key", rs.getString("key_hint"));
            row.put("cache_enabled", rs.getBoolean("cache_enabled"));
            BigDecimal th = rs.getBigDecimal("cache_similarity_threshold");
            row.put("similarity_threshold", th == null ? null : th.doubleValue());
            row.put("entries", rs.getLong("entries"));
            row.putAll(hitRow(rs.getLong("hits"), rs.getLong("misses"), rs.getLong("bypass")));
            return row;
        }));
        return result;
    }

    private static Map<String, Object> hitRow(long hits, long misses, long bypass) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("hits", hits);
        m.put("misses", misses);
        m.put("bypass", bypass);
        long lookups = hits + misses;
        m.put("hit_rate", lookups == 0 ? 0.0 : Math.round(hits * 10000.0 / lookups) / 10000.0);
        return m;
    }

    private static Map<String, Object> aggregateRow(java.sql.ResultSet rs) throws java.sql.SQLException {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("requests", rs.getLong("requests"));
        m.put("prompt_tokens", rs.getLong("prompt_tokens"));
        m.put("completion_tokens", rs.getLong("completion_tokens"));
        m.put("cost_usd", rs.getBigDecimal("cost_usd").stripTrailingZeros().toPlainString());
        m.put("cache_hits", rs.getLong("cache_hits"));
        m.put("cache_misses", rs.getLong("cache_misses"));
        m.put("rejected", rs.getLong("rejected"));
        m.put("errors", rs.getLong("errors"));
        m.put("fallbacks", rs.getLong("fallbacks"));
        return m;
    }

    private static Timestamp start(LocalDate from) {
        return Timestamp.from(from.atStartOfDay().toInstant(ZoneOffset.UTC));
    }

    private static Timestamp endExclusive(LocalDate to) {
        return Timestamp.from(to.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC));
    }
}
