package com.prism.provider;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.prism.config.GatewayConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Builds one adapter per configured provider and maps models to the provider that serves them. */
@Component
public class ProviderRegistry {

    private static final Logger log = LoggerFactory.getLogger(ProviderRegistry.class);

    private final Map<String, ProviderAdapter> byName = new LinkedHashMap<>();

    @org.springframework.beans.factory.annotation.Autowired
    public ProviderRegistry(GatewayConfig config, WebClient.Builder builder, ObjectMapper mapper) {
        for (GatewayConfig.ProviderSpec spec : config.providers()) {
            ProviderAdapter adapter = new OpenAiCompatibleProvider(spec, builder, mapper);
            byName.put(spec.name(), adapter);
            log.info("Registered provider '{}' at {} serving {} (available={})",
                    spec.name(), spec.baseUrl(), spec.models(), adapter.isAvailable());
        }
    }

    /** Test hook: build a registry from explicit adapters. */
    public ProviderRegistry(List<ProviderAdapter> adapters) {
        adapters.forEach(a -> byName.put(a.name(), a));
    }

    public Optional<ProviderAdapter> forModel(String model) {
        return byName.values().stream().filter(p -> p.serves(model)).findFirst();
    }

    public Optional<ProviderAdapter> byName(String name) {
        return Optional.ofNullable(byName.get(name));
    }

    public List<ProviderAdapter> all() {
        return List.copyOf(byName.values());
    }

    public boolean isServed(String model) {
        return forModel(model).isPresent();
    }
}
