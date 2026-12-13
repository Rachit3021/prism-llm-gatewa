package com.prism.config;

import java.util.List;
import java.util.Map;

/**
 * Typed view of data/gateway_config.json: provider registry, aliases with ordered
 * fallback chains, retry policy, degradation thresholds, router and cache settings.
 */
public record GatewayConfig(
        List<ProviderSpec> providers,
        Map<String, AliasSpec> aliases,
        Map<String, String> autoRouteByDifficulty,
        RetrySpec retry,
        DegradationSpec degradation,
        RoutingSpec routing,
        CacheSpec cache
) {

    public record ProviderSpec(String name, String baseUrl, String apiKey, List<String> models, long timeoutMs) {

        public boolean hasApiKey() {
            return apiKey != null && !apiKey.isBlank();
        }

        // Never print the api key.
        @Override
        public String toString() {
            return "ProviderSpec[name=" + name + ", baseUrl=" + baseUrl + ", models=" + models + "]";
        }
    }

    /** A routable alias: primary model followed by ordered fallbacks. */
    public record AliasSpec(String alias, String primary, List<String> fallbacks) {
        public List<String> chain() {
            var chain = new java.util.ArrayList<String>();
            chain.add(primary);
            chain.addAll(fallbacks);
            return List.copyOf(chain);
        }
    }

    public record RetrySpec(int maxAttempts, long initialBackoffMs, double backoffMultiplier) {
    }

    public record DegradationSpec(double errorRateThreshold, long windowSeconds, int minSamples,
                                  long probeIntervalSeconds) {
    }

    public record RoutingSpec(String classifier, String llmModel, long llmTimeoutMs, int maxClassifierChars) {
    }

    public record CacheSpec(String embedding, String embeddingProvider, String embeddingModel, int embeddingDimensions,
                            long ttlHours, long embeddingTimeoutMs) {
    }
}
