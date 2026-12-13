package com.prism.cache;

import com.prism.config.GatewayConfig;
import com.prism.provider.ProviderAdapter;
import com.prism.provider.ProviderRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Produces prompt embeddings for the semantic cache.
 *
 * <p>"remote" mode calls the configured embedding model (default openai/text-embedding-3-small via
 * OpenRouter) and falls back to {@link LexicalEmbedder} if the call fails. Each vector is tagged
 * with an embedding kind (method + model + dimensions); the cache only ever compares vectors of
 * the same kind, so a lexical fallback vector is never matched against a real embedding.
 */
@Service
public class EmbeddingService {

    private static final Logger log = LoggerFactory.getLogger(EmbeddingService.class);
    private static final int MEMO_SIZE = 2000;

    private final GatewayConfig.CacheSpec spec;
    private final ProviderRegistry providers;
    private final ExecutorService remoteCalls = Executors.newVirtualThreadPerTaskExecutor();
    private final Map<String, Embedding> memo = Collections.synchronizedMap(
            new LinkedHashMap<>(256, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Embedding> eldest) {
                    return size() > MEMO_SIZE;
                }
            });

    public EmbeddingService(GatewayConfig config, ProviderRegistry providers) {
        this.spec = config.cache();
        this.providers = providers;
    }

    public Embedding embed(String text) {
        Embedding cached = memo.get(text);
        if (cached != null) {
            return cached;
        }
        Optional<ProviderAdapter> remote = remote();
        Optional<Embedding> remoteResult = remote.flatMap(p -> tryRemote(p, text));
        Embedding result = remoteResult.orElseGet(() -> lexical(text));
        // Don't pin a fallback vector in the memo when remote is configured: retry remote next time.
        if (remote.isEmpty() || remoteResult.isPresent()) {
            memo.put(text, result);
        }
        return result;
    }

    public String activeMode() {
        return remote().isPresent() ? "remote:" + spec.embeddingModel() + " (lexical fallback)" : "lexical";
    }

    private Optional<ProviderAdapter> remote() {
        if (!"remote".equalsIgnoreCase(spec.embedding())) {
            return Optional.empty();
        }
        return providers.byName(spec.embeddingProvider()).filter(ProviderAdapter::isAvailable);
    }

    private Optional<Embedding> tryRemote(ProviderAdapter provider, String text) {
        try {
            // Bounded wait: the cache is an optimisation and must never stall a request.
            float[] v = CompletableFuture
                    .supplyAsync(() -> provider.embed(spec.embeddingModel(), List.of(text),
                            spec.embeddingDimensions()).get(0), remoteCalls)
                    .get(spec.embeddingTimeoutMs(), TimeUnit.MILLISECONDS);
            String kind = provider.name() + ":" + spec.embeddingModel() + ":" + spec.embeddingDimensions();
            return Optional.of(new Embedding(kind, v));
        } catch (TimeoutException e) {
            log.warn("Remote embedding exceeded {} ms, using lexical fallback", spec.embeddingTimeoutMs());
            return Optional.empty();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        } catch (Exception e) {
            log.warn("Remote embedding failed, using lexical fallback: {}", e.getMessage());
            return Optional.empty();
        }
    }

    private Embedding lexical(String text) {
        return new Embedding(LexicalEmbedder.KIND_PREFIX + ":" + spec.embeddingDimensions(),
                LexicalEmbedder.embed(text, spec.embeddingDimensions()));
    }

    public record Embedding(String kind, float[] vector) {
    }
}
