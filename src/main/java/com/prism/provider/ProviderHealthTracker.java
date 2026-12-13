package com.prism.provider;

import com.prism.config.GatewayConfig;
import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * Passive health tracking from live traffic (a simple circuit breaker).
 *
 * <p>A provider is <b>degraded</b> when, within the last {@code window_seconds}, it has at least
 * {@code min_samples} attempts and an error rate &ge; {@code error_rate_threshold}. Degraded
 * providers are moved to the back of the failover order, except that one probe request is let
 * through every {@code probe_interval_seconds}; a successful probe clears the history, so traffic
 * returns to the primary as soon as it recovers.
 */
@Component
public class ProviderHealthTracker {

    private final GatewayConfig.DegradationSpec spec;
    private final LongSupplier clock;
    private final Map<String, Stats> stats = new ConcurrentHashMap<>();

    @org.springframework.beans.factory.annotation.Autowired
    public ProviderHealthTracker(GatewayConfig config) {
        this(config.degradation(), System::nanoTime);
    }

    ProviderHealthTracker(GatewayConfig.DegradationSpec spec, LongSupplier clock) {
        this.spec = spec;
        this.clock = clock;
    }

    public void recordSuccess(String provider, long latencyMs) {
        Stats s = stats(provider);
        synchronized (s) {
            boolean wasDegraded = s.degraded(clock.getAsLong(), spec);
            if (wasDegraded) {
                s.samples.clear(); // recovered: forget the failure history
            }
            s.add(new Sample(clock.getAsLong(), true, latencyMs));
        }
    }

    public void recordFailure(String provider, long latencyMs) {
        Stats s = stats(provider);
        synchronized (s) {
            s.add(new Sample(clock.getAsLong(), false, latencyMs));
        }
    }

    /** True when the provider should be tried in normal order (healthy, or due for a probe). */
    public boolean shouldTry(String provider) {
        Stats s = stats(provider);
        long now = clock.getAsLong();
        synchronized (s) {
            if (!s.degraded(now, spec)) {
                return true;
            }
            // Probe only once the provider has been left alone for a full probe interval.
            long probeNanos = spec.probeIntervalSeconds() * 1_000_000_000L;
            long lastAttempt = Math.max(s.lastProbe, s.samples.peekLast().atNanos());
            if (now - lastAttempt >= probeNanos) {
                s.lastProbe = now;
                return true;
            }
            return false;
        }
    }

    public List<Map<String, Object>> snapshot(List<String> providers) {
        List<Map<String, Object>> out = new ArrayList<>();
        long now = clock.getAsLong();
        for (String name : providers) {
            Stats s = stats(name);
            synchronized (s) {
                s.evict(now, spec);
                long errors = s.samples.stream().filter(x -> !x.ok).count();
                List<Long> lat = s.samples.stream().map(x -> x.latencyMs).sorted().toList();
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("provider", name);
                row.put("healthy", !s.degraded(now, spec));
                row.put("window_seconds", spec.windowSeconds());
                row.put("requests", s.samples.size());
                row.put("errors", errors);
                row.put("error_rate", s.samples.isEmpty() ? 0.0
                        : Math.round(errors * 1000.0 / s.samples.size()) / 1000.0);
                row.put("p50_latency_ms", lat.isEmpty() ? null : lat.get(lat.size() / 2));
                row.put("p95_latency_ms", lat.isEmpty() ? null
                        : lat.get(Math.min(lat.size() - 1, (int) Math.ceil(lat.size() * 0.95) - 1)));
                out.add(row);
            }
        }
        return out;
    }

    private Stats stats(String provider) {
        return stats.computeIfAbsent(provider, p -> new Stats());
    }

    private record Sample(long atNanos, boolean ok, long latencyMs) {
    }

    private static final class Stats {
        final ArrayDeque<Sample> samples = new ArrayDeque<>();
        long lastProbe = Long.MIN_VALUE / 2;

        void add(Sample sample) {
            samples.addLast(sample);
            while (samples.size() > 1000) {
                samples.pollFirst();
            }
        }

        void evict(long now, GatewayConfig.DegradationSpec spec) {
            long window = spec.windowSeconds() * 1_000_000_000L;
            while (!samples.isEmpty() && now - samples.peekFirst().atNanos() >= window) {
                samples.pollFirst();
            }
        }

        boolean degraded(long now, GatewayConfig.DegradationSpec spec) {
            evict(now, spec);
            if (samples.size() < spec.minSamples()) {
                return false;
            }
            long errors = samples.stream().filter(s -> !s.ok()).count();
            return (double) errors / samples.size() >= spec.errorRateThreshold();
        }
    }
}
