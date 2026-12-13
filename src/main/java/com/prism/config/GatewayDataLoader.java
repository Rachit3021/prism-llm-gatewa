package com.prism.config;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Loads the provided data files (model_pricing.json, gateway_config.json) from the
 * configured data directory and validates them against each other at startup.
 */
@Configuration
public class GatewayDataLoader {

    private static final Logger log = LoggerFactory.getLogger(GatewayDataLoader.class);

    @Bean
    public ObjectMapper objectMapper() {
        return new ObjectMapper();
    }

    @Bean
    public PriceTable priceTable(ObjectMapper mapper, @Value("${prism.data-dir:data}") String dataDir) throws IOException {
        JsonNode root = read(mapper, Path.of(dataDir, "model_pricing.json"));
        Map<String, PriceTable.ModelPrice> prices = new LinkedHashMap<>();
        root.fields().forEachRemaining(entry -> {
            if (entry.getKey().startsWith("_")) {
                return; // comments
            }
            JsonNode node = entry.getValue();
            BigDecimal in = new BigDecimal(node.path("input_per_1m").asText("0"));
            BigDecimal out = new BigDecimal(node.path("output_per_1m").asText("0"));
            if (in.signum() < 0 || out.signum() < 0) {
                throw new IllegalStateException("Negative price for model " + entry.getKey());
            }
            prices.put(entry.getKey(), new PriceTable.ModelPrice(in, out));
        });
        if (prices.isEmpty()) {
            throw new IllegalStateException("model_pricing.json contains no models");
        }
        log.info("Loaded prices for {} models", prices.size());
        return new PriceTable(prices);
    }

    @Bean
    public GatewayConfig gatewayConfig(ObjectMapper mapper, Environment env, PriceTable priceTable,
                                       @Value("${prism.data-dir:data}") String dataDir,
                                       @Value("${prism.gateway-config:gateway_config.json}") String fileName)
            throws IOException {
        JsonNode root = read(mapper, Path.of(dataDir, fileName));

        List<GatewayConfig.ProviderSpec> providers = new ArrayList<>();
        Set<String> servedModels = new HashSet<>();
        for (JsonNode p : root.path("providers")) {
            List<String> models = new ArrayList<>();
            p.path("models").forEach(m -> models.add(m.asText()));
            String name = p.path("name").asText();
            // Mock providers serve <name>-small/-large; default to that when models are omitted.
            if (models.isEmpty()) {
                models.add(name + "-small");
                models.add(name + "-large");
            }
            var spec = new GatewayConfig.ProviderSpec(
                    name,
                    env.resolvePlaceholders(p.path("base_url").asText()),
                    env.resolvePlaceholders(p.path("api_key").asText("")),
                    List.copyOf(models),
                    p.path("timeout_ms").asLong(5000));
            providers.add(spec);
            servedModels.addAll(models);
        }

        Map<String, GatewayConfig.AliasSpec> aliases = new LinkedHashMap<>();
        Map<String, String> autoRoute = new LinkedHashMap<>();
        root.path("model_aliases").fields().forEachRemaining(entry -> {
            JsonNode a = entry.getValue();
            if (a.has("route_by_difficulty")) {
                a.path("route_by_difficulty").fields()
                        .forEachRemaining(r -> autoRoute.put(r.getKey(), r.getValue().asText()));
                return;
            }
            List<String> fallbacks = new ArrayList<>();
            a.path("fallbacks").forEach(f -> fallbacks.add(f.asText()));
            aliases.put(entry.getKey(),
                    new GatewayConfig.AliasSpec(entry.getKey(), a.path("primary").asText(), List.copyOf(fallbacks)));
        });

        // Aliases must reference priced models that a registered provider serves.
        for (var alias : aliases.values()) {
            for (String model : alias.chain()) {
                if (!priceTable.has(model)) {
                    throw new IllegalStateException("Alias '" + alias.alias() + "' references unpriced model " + model);
                }
                if (!servedModels.contains(model)) {
                    throw new IllegalStateException("Alias '" + alias.alias() + "' references model " + model
                            + " that no provider serves");
                }
            }
        }
        for (String tier : autoRoute.values()) {
            if (!aliases.containsKey(tier)) {
                throw new IllegalStateException("auto routes to unknown alias " + tier);
            }
        }

        JsonNode r = root.path("retry");
        JsonNode d = root.path("degradation");
        JsonNode rt = root.path("routing");
        JsonNode c = root.path("semantic_cache");

        var config = new GatewayConfig(
                List.copyOf(providers),
                Map.copyOf(aliases),
                Map.copyOf(autoRoute),
                new GatewayConfig.RetrySpec(
                        Math.max(1, r.path("max_attempts").asInt(3)),
                        r.path("initial_backoff_ms").asLong(200),
                        r.path("backoff_multiplier").asDouble(2.0)),
                new GatewayConfig.DegradationSpec(
                        d.path("error_rate_threshold").asDouble(0.5),
                        d.path("window_seconds").asLong(60),
                        d.path("min_samples").asInt(4),
                        d.path("probe_interval_seconds").asLong(5)),
                new GatewayConfig.RoutingSpec(
                        rt.path("classifier").asText("heuristic"),
                        rt.path("llm_model").asText("openai/gpt-4.1-nano"),
                        rt.path("llm_timeout_ms").asLong(6000),
                        rt.path("max_classifier_chars").asInt(4000)),
                new GatewayConfig.CacheSpec(
                        c.path("embedding").asText("lexical"),
                        c.path("embedding_provider").asText("openrouter"),
                        c.path("embedding_model").asText("openai/text-embedding-3-small"),
                        c.path("embedding_dimensions").asInt(1536),
                        c.path("ttl_hours").asLong(24),
                        c.path("embedding_timeout_ms").asLong(3000)));

        log.info("Loaded gateway config: providers={}, aliases={}, auto={}",
                providers.stream().map(GatewayConfig.ProviderSpec::name).toList(), aliases.keySet(), autoRoute);
        return config;
    }

    private static JsonNode read(ObjectMapper mapper, Path path) throws IOException {
        if (!Files.exists(path)) {
            throw new IllegalStateException("Required data file not found: " + path.toAbsolutePath()
                    + " (set prism.data-dir / PRISM_DATA_DIR)");
        }
        return mapper.readTree(path.toFile());
    }
}
