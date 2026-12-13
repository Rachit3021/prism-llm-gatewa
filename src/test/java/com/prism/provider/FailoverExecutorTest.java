package com.prism.provider;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.prism.config.GatewayConfig;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Retry, backoff and failover policy, using in-process fake providers (no network). */
class FailoverExecutorTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final GatewayConfig.RetrySpec RETRY = new GatewayConfig.RetrySpec(3, 200, 2.0);
    private static final GatewayConfig.DegradationSpec DEGRADATION =
            new GatewayConfig.DegradationSpec(0.5, 60, 4, 5);
    private static final List<String> CHAIN = List.of("alpha-small", "beta-small");

    /** Fake provider that replays a scripted sequence of outcomes. */
    static final class FakeProvider implements ProviderAdapter {
        final String name;
        final Set<String> models;
        final Deque<Supplier<JsonNode>> script = new ArrayDeque<>();
        int calls;

        FakeProvider(String name, String... models) {
            this.name = name;
            this.models = Set.of(models);
        }

        FakeProvider then(Supplier<JsonNode> outcome) {
            script.add(outcome);
            return this;
        }

        @Override public String name() { return name; }
        @Override public boolean serves(String model) { return models.contains(model); }
        @Override public boolean isAvailable() { return true; }

        @Override
        public JsonNode complete(ObjectNode body, String model) {
            calls++;
            Supplier<JsonNode> next = script.size() > 1 ? script.poll() : script.peek();
            return next.get();
        }

        @Override
        public Flux<String> openStream(ObjectNode body, String model) {
            complete(body, model);
            return Flux.just("{}", "[DONE]");
        }
    }

    static Supplier<JsonNode> ok(String who) {
        return () -> MAPPER.createObjectNode().put("served_by", who);
    }

    static Supplier<JsonNode> fail(ProviderException.Kind kind, Integer status) {
        return () -> {
            throw new ProviderException("p", kind, status, "injected " + kind);
        };
    }

    private final List<Long> sleeps = new ArrayList<>();

    private FailoverExecutor executor(FakeProvider... providers) {
        ProviderRegistry registry = new ProviderRegistry(List.of(providers));
        ProviderHealthTracker health = new ProviderHealthTracker(DEGRADATION, new AtomicLong()::get);
        return new FailoverExecutor(registry, health, RETRY, sleeps::add);
    }

    @Test
    void healthyPrimaryServesWithoutFallback() {
        FakeProvider alpha = new FakeProvider("alpha", "alpha-small").then(ok("alpha"));
        FakeProvider beta = new FakeProvider("beta", "beta-small").then(ok("beta"));
        var outcome = executor(alpha, beta).complete(MAPPER.createObjectNode(), CHAIN);
        assertEquals("alpha", outcome.provider());
        assertFalse(outcome.fallback());
        assertEquals(0, outcome.retries());
        assertEquals(0, beta.calls);
    }

    @Test
    void transientErrorsAreRetriedWithExponentialBackoff() {
        FakeProvider alpha = new FakeProvider("alpha", "alpha-small")
                .then(fail(ProviderException.Kind.TRANSIENT, 500))
                .then(fail(ProviderException.Kind.TRANSIENT, 500))
                .then(ok("alpha"));
        var outcome = executor(alpha, new FakeProvider("beta", "beta-small").then(ok("beta")))
                .complete(MAPPER.createObjectNode(), CHAIN);
        assertEquals("alpha", outcome.provider());
        assertEquals(2, outcome.retries());
        assertEquals(List.of(200L, 400L), sleeps);
    }

    @Test
    void downPrimaryFailsOverAfterRetriesAndIsFlagged() {
        FakeProvider alpha = new FakeProvider("alpha", "alpha-small").then(fail(ProviderException.Kind.TRANSIENT, 503));
        FakeProvider beta = new FakeProvider("beta", "beta-small").then(ok("beta"));
        var outcome = executor(alpha, beta).complete(MAPPER.createObjectNode(), CHAIN);
        assertEquals("beta", outcome.provider());
        assertEquals("beta-small", outcome.model());
        assertTrue(outcome.fallback());
        assertEquals(3, alpha.calls);
    }

    @Test
    void timeoutsAndRateLimitsFailOverImmediately() {
        for (ProviderException.Kind kind : List.of(ProviderException.Kind.TIMEOUT, ProviderException.Kind.RATE_LIMITED)) {
            FakeProvider alpha = new FakeProvider("alpha", "alpha-small").then(fail(kind, null));
            FakeProvider beta = new FakeProvider("beta", "beta-small").then(ok("beta"));
            var outcome = executor(alpha, beta).complete(MAPPER.createObjectNode(), CHAIN);
            assertEquals("beta", outcome.provider(), kind.name());
            assertEquals(1, alpha.calls, kind + " must not be retried on the same provider");
        }
    }

    @Test
    void allProvidersFailingRaisesWithRetryCount() {
        FakeProvider alpha = new FakeProvider("alpha", "alpha-small").then(fail(ProviderException.Kind.TRANSIENT, 503));
        FakeProvider beta = new FakeProvider("beta", "beta-small").then(fail(ProviderException.Kind.TRANSIENT, 503));
        var e = assertThrows(FailoverExecutor.AllProvidersFailedException.class,
                () -> executor(alpha, beta).complete(MAPPER.createObjectNode(), CHAIN));
        assertEquals(4, e.retries());
        assertEquals(6, e.failures().size());
    }

    @Test
    void degradedPrimaryIsSkippedUntilProbeInterval() {
        AtomicLong clock = new AtomicLong();
        FakeProvider alpha = new FakeProvider("alpha", "alpha-small").then(fail(ProviderException.Kind.TRANSIENT, 503));
        FakeProvider beta = new FakeProvider("beta", "beta-small").then(ok("beta"));
        ProviderHealthTracker health = new ProviderHealthTracker(DEGRADATION, clock::get);
        var exec = new FailoverExecutor(new ProviderRegistry(List.of(alpha, beta)), health, RETRY, sleeps::add);

        exec.complete(MAPPER.createObjectNode(), CHAIN);   // 3 alpha failures
        exec.complete(MAPPER.createObjectNode(), CHAIN);   // 3 more -> degraded
        int before = alpha.calls;
        exec.complete(MAPPER.createObjectNode(), CHAIN);   // alpha skipped (tried last, beta answers first)
        assertEquals(before, alpha.calls, "degraded primary is not tried first");

        // After the probe interval alpha recovers and gets traffic again.
        alpha.script.clear();
        alpha.then(ok("alpha"));
        clock.addAndGet(6_000_000_000L);
        var outcome = exec.complete(MAPPER.createObjectNode(), CHAIN);
        assertEquals("alpha", outcome.provider());
        assertFalse(outcome.fallback());
    }

    @Test
    void explicitModelHasNoFallbackChain() {
        FakeProvider alpha = new FakeProvider("alpha", "alpha-small").then(fail(ProviderException.Kind.PERMANENT, 404));
        FakeProvider beta = new FakeProvider("beta", "beta-small").then(ok("beta"));
        assertThrows(FailoverExecutor.AllProvidersFailedException.class,
                () -> executor(alpha, beta).complete(MAPPER.createObjectNode(), List.of("alpha-small")));
        assertEquals(0, beta.calls);
    }
}
