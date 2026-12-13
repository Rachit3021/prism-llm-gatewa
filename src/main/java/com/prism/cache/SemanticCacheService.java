package com.prism.cache;

import com.prism.config.GatewayConfig;
import com.prism.gateway.ChatRequest;
import com.prism.security.ApiKeyPrincipal;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.TreeSet;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Per-key semantic response cache backed by pgvector.
 *
 * <p><b>Scope</b> (all must match exactly before similarity is considered):
 * <ul>
 *   <li>virtual key — entries are never shared across keys/tenants;</li>
 *   <li>requested model/alias (e.g. "fast", "auto") — answers from different tiers are not mixed;</li>
 *   <li>embedding kind — vectors from different embedding methods are never compared;</li>
 *   <li>context hash — SHA-256 of every message before the last user turn (system prompt and
 *       history), plus the prompt's <em>anchor tokens</em>: tokens containing digits such as IDs,
 *       amounts, versions or error codes. "Refund order 123" must not reuse "refund order 456".</li>
 * </ul>
 * Within that scope the last user message is embedded; the top candidates by cosine similarity are
 * re-scored as max(semantic, lexical content-word similarity) and the best is a hit when that score is
 * at least the key's {@code similarity_threshold}. Entries expire after
 * {@code semantic_cache.ttl_hours}; expired rows are purged hourly.
 */
@Service
public class SemanticCacheService {

    private static final Logger log = LoggerFactory.getLogger(SemanticCacheService.class);

    /** Prompts about live state must never be answered from cache. */
    private static final Pattern TIME_SENSITIVE = Pattern.compile(
            "\\b(current(ly)?|right now|today|tonight|tomorrow|yesterday|latest|this (week|month|year)|"
                    + "live|real[- ]time|status of|weather|stock price|news)\\b");
    private static final int CANDIDATES = 5;
    private static final int LEXICAL_DIMS = 1536;
    private static final Pattern ANCHOR = Pattern.compile("\\b[\\p{Alnum}_-]*\\d[\\p{Alnum}_-]*\\b");

    private final JdbcTemplate jdbc;
    private final EmbeddingService embeddings;
    private final Duration ttl;

    public SemanticCacheService(JdbcTemplate jdbc, EmbeddingService embeddings, GatewayConfig config) {
        this.jdbc = jdbc;
        this.embeddings = embeddings;
        this.ttl = Duration.ofHours(Math.max(1, config.cache().ttlHours()));
    }

    /** Why a request skips the cache entirely, or empty if it is cacheable. */
    public Optional<String> bypassReason(ApiKeyPrincipal key, ChatRequest request) {
        if (!key.cacheEnabled()) {
            return Optional.of("cache disabled for key");
        }
        if (TIME_SENSITIVE.matcher(request.lastUserMessage().toLowerCase(Locale.ROOT)).find()) {
            return Optional.of("time-sensitive prompt");
        }
        return Optional.empty();
    }

    /** Result of a cache lookup: the hit (if any) and the nearest candidate's similarity (for near-miss diagnostics). */
    public record Lookup(Optional<Hit> hit, Double nearestSimilarity) {
        static Lookup miss(Double nearest) {
            return new Lookup(Optional.empty(), nearest);
        }
    }

    public Lookup lookup(ApiKeyPrincipal key, String requestedModel, ChatRequest request) {
        try {
            EmbeddingService.Embedding e = embeddings.embed(request.lastUserMessage());
            String vector = toLiteral(e.vector());
            // Top semantic candidates within the exact scope...
            String prompt = request.lastUserMessage();
            float[] promptLexical = LexicalEmbedder.embed(prompt, LEXICAL_DIMS);
            List<Hit> rows = jdbc.query("""
                            SELECT id, response_json, provider_name, served_model, prompt_text,
                                   1 - (embedding <=> CAST(? AS vector)) AS similarity
                            FROM semantic_cache_entries
                            WHERE virtual_key_id = ? AND model_id = ? AND embedding_kind = ? AND context_hash = ?
                              AND (expires_at IS NULL OR expires_at > now())
                            ORDER BY embedding <=> CAST(? AS vector)
                            LIMIT ?
                            """,
                    (rs, i) -> {
                        // ...re-scored as max(semantic, lexical content-word similarity). The lexical score
                        // keeps reworded-but-same-content prompts robust to embedding noise near the
                        // threshold; it cannot create a hit from mere topic overlap (different content
                        // words lower it), so near-misses like "password" vs "two-factor" stay misses.
                        double semantic = rs.getDouble("similarity");
                        double lexical = LexicalEmbedder.cosine(promptLexical,
                                LexicalEmbedder.embed(rs.getString("prompt_text"), LEXICAL_DIMS));
                        return new Hit(UUID.fromString(rs.getString("id")), rs.getString("response_json"),
                                rs.getString("provider_name"), rs.getString("served_model"),
                                Math.max(semantic, lexical));
                    },
                    vector, key.keyId(), requestedModel, e.kind(), contextHash(request), vector, CANDIDATES);
            if (rows.isEmpty()) {
                return Lookup.miss(null);
            }
            Hit best = rows.stream().max(java.util.Comparator.comparingDouble(Hit::similarity)).orElseThrow();
            if (best.similarity() < key.cacheSimilarityThreshold()) {
                log.debug("Cache near-miss: similarity {} < threshold {}", best.similarity(),
                        key.cacheSimilarityThreshold());
                return Lookup.miss(best.similarity());
            }
            jdbc.update("UPDATE semantic_cache_entries SET hit_count = hit_count + 1, last_hit_at = now() WHERE id = ?",
                    best.id());
            return new Lookup(Optional.of(best), best.similarity());
        } catch (Exception ex) {
            // The cache is an optimisation: a failure is a miss, never a failed request.
            log.warn("Semantic cache lookup failed; treating as miss: {}", ex.getMessage());
            return Lookup.miss(null);
        }
    }

    public void store(ApiKeyPrincipal key, String requestedModel, ChatRequest request, String responseJson,
                      String provider, String servedModel) {
        try {
            EmbeddingService.Embedding e = embeddings.embed(request.lastUserMessage());
            jdbc.update("""
                            INSERT INTO semantic_cache_entries (virtual_key_id, model_id, prompt_text, response_json,
                                embedding, embedding_kind, context_hash, provider_name, served_model, expires_at)
                            VALUES (?, ?, ?, ?, CAST(? AS vector), ?, ?, ?, ?, ?)
                            """,
                    key.keyId(), requestedModel, request.lastUserMessage(), responseJson, toLiteral(e.vector()),
                    e.kind(), contextHash(request), provider, servedModel, Timestamp.from(Instant.now().plus(ttl)));
        } catch (Exception ex) {
            log.warn("Failed to store semantic cache entry: {}", ex.getMessage());
        }
    }

    @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT1M")
    public void purgeExpired() {
        int removed = jdbc.update("DELETE FROM semantic_cache_entries WHERE expires_at IS NOT NULL AND expires_at <= now()");
        if (removed > 0) {
            log.info("Purged {} expired semantic cache entries", removed);
        }
    }

    /** Hash of the conversation context and anchor tokens that must match exactly for a hit. */
    static String contextHash(ChatRequest request) {
        StringBuilder sb = new StringBuilder();
        for (ChatRequest.Message m : request.context()) {
            sb.append(m.role()).append('\u0000').append(m.content()).append('\u0001');
        }
        sb.append("anchors:").append(String.join(",", anchors(request.lastUserMessage())));
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(sb.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static TreeSet<String> anchors(String text) {
        TreeSet<String> out = new TreeSet<>();
        if (text == null) {
            return out;
        }
        Matcher m = ANCHOR.matcher(text.toLowerCase(Locale.ROOT));
        while (m.find()) {
            out.add(m.group());
        }
        return out;
    }

    static String toLiteral(float[] v) {
        StringBuilder sb = new StringBuilder(v.length * 10).append('[');
        for (int i = 0; i < v.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(v[i]);
        }
        return sb.append(']').toString();
    }

    public record Hit(UUID id, String responseJson, String provider, String servedModel, double similarity) {
    }
}
