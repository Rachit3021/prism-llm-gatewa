package com.prism.provider;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.prism.config.GatewayConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;

/**
 * Executes a request against an ordered model chain (alias primary, then fallbacks).
 *
 * <p>Per provider: up to {@code retry.max_attempts} attempts with exponential backoff
 * ({@code initial_backoff_ms * backoff_multiplier^n}) for transient errors; timeouts and 429s
 * fail over immediately; permanent errors skip to the next model. Degraded providers (see
 * {@link ProviderHealthTracker}) are tried last. For streams, failover is only possible before
 * the first byte is sent to the client — once streaming has started, outputs are never spliced.
 */
@Service
public class FailoverExecutor {

    private static final Logger log = LoggerFactory.getLogger(FailoverExecutor.class);

    private final ProviderRegistry registry;
    private final ProviderHealthTracker health;
    private final GatewayConfig.RetrySpec retry;
    private final Sleeper sleeper;

    @org.springframework.beans.factory.annotation.Autowired
    public FailoverExecutor(ProviderRegistry registry, ProviderHealthTracker health, GatewayConfig config) {
        this(registry, health, config.retry(), Thread::sleep);
    }

    FailoverExecutor(ProviderRegistry registry, ProviderHealthTracker health, GatewayConfig.RetrySpec retry,
                     Sleeper sleeper) {
        this.registry = registry;
        this.health = health;
        this.retry = retry;
        this.sleeper = sleeper;
    }

    public Outcome<JsonNode> complete(ObjectNode body, List<String> chain) {
        return execute(chain, (adapter, model) -> adapter.complete(body, model));
    }

    public Outcome<Flux<String>> openStream(ObjectNode body, List<String> chain) {
        return execute(chain, (adapter, model) -> adapter.openStream(body, model));
    }

    private <T> Outcome<T> execute(List<String> chain, BiFunction<ProviderAdapter, String, T> call) {
        List<Candidate> ordered = order(chain);
        if (ordered.isEmpty()) {
            throw new AllProvidersFailedException("No available provider serves any of " + chain, 0, List.of());
        }

        int retries = 0;
        List<String> failures = new ArrayList<>();
        for (Candidate c : ordered) {
            for (int attempt = 1; attempt <= retry.maxAttempts(); attempt++) {
                if (attempt > 1) {
                    retries++;
                    long backoff = (long) (retry.initialBackoffMs() * Math.pow(retry.backoffMultiplier(), attempt - 2));
                    try {
                        sleeper.sleep(backoff);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        throw new AllProvidersFailedException("Interrupted during retry backoff", retries, failures);
                    }
                }
                long start = System.nanoTime();
                try {
                    T result = call.apply(c.adapter, c.model);
                    long latency = (System.nanoTime() - start) / 1_000_000;
                    health.recordSuccess(c.adapter.name(), latency);
                    return new Outcome<>(result, c.adapter.name(), c.model, c.chainIndex > 0, retries, latency);
                } catch (ProviderException e) {
                    long latency = (System.nanoTime() - start) / 1_000_000;
                    health.recordFailure(c.adapter.name(), latency);
                    failures.add(e.getMessage());
                    log.warn("Upstream attempt failed: provider={} model={} attempt={} kind={} msg={}",
                            c.adapter.name(), c.model, attempt, e.kind(), e.getMessage());
                    if (!e.retryableOnSameProvider()) {
                        break; // timeout / 429 / permanent: move to the next model in the chain
                    }
                }
            }
        }
        throw new AllProvidersFailedException("All providers failed for chain " + chain, retries, failures);
    }

    /** Chain order with degraded providers deferred to the end. */
    private List<Candidate> order(List<String> chain) {
        List<Candidate> preferred = new ArrayList<>();
        List<Candidate> deferred = new ArrayList<>();
        for (int i = 0; i < chain.size(); i++) {
            String model = chain.get(i);
            ProviderAdapter adapter = registry.forModel(model).orElse(null);
            if (adapter == null || !adapter.isAvailable()) {
                continue;
            }
            Candidate c = new Candidate(adapter, model, i);
            if (health.shouldTry(adapter.name())) {
                preferred.add(c);
            } else {
                deferred.add(c);
            }
        }
        preferred.addAll(deferred);
        return preferred;
    }

    private record Candidate(ProviderAdapter adapter, String model, int chainIndex) {
    }

    /** Result of a successful upstream call plus the metadata the gateway reports. */
    public record Outcome<T>(T value, String provider, String model, boolean fallback, int retries,
                             long upstreamLatencyMs) {
    }

    @FunctionalInterface
    interface Sleeper {
        void sleep(long millis) throws InterruptedException;
    }

    public static class AllProvidersFailedException extends RuntimeException {
        private final int retries;
        private final List<String> failures;

        public AllProvidersFailedException(String message, int retries, List<String> failures) {
            super(message);
            this.retries = retries;
            this.failures = List.copyOf(failures);
        }

        public int retries() {
            return retries;
        }

        public List<String> failures() {
            return failures;
        }
    }
}
