
package com.prism.orchestration;

import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Component
public class ModelRegistry {

    // Prism's internal model aliases remain fixed.
    private static final Set<String> SUPPORTED_ALIASES = Set.of(
            "fast",
            "smart",
            "auto"
    );

    // Stores provider model IDs loaded from model_pricing.json.
    private final Set<String> supportedProviderModels;

    // Maps each model ID to its configured provider name.
    private final Map<String, String> providerByModel;

    // Constructor injection: Spring supplies the loaded pricing configuration.
    public ModelRegistry(ModelPricingConfiguration configuration) {

        // Extract all supported model IDs.
        this.supportedProviderModels = configuration.models()
                .stream()
                .map(ModelPricingConfiguration.ModelPricing::id)
                .collect(Collectors.toUnmodifiableSet());

        // Build a model-to-provider mapping from the same configuration.
        this.providerByModel = configuration.models()
                .stream()
                .collect(Collectors.toUnmodifiableMap(
                        ModelPricingConfiguration.ModelPricing::id,
                        ModelPricingConfiguration.ModelPricing::provider
                ));
    }

    // Check whether the requested model is an alias or provider model.
    public boolean isSupportedModel(String modelName) {

        // Reject null or blank model names.
        if (modelName == null || modelName.isBlank()) {
            return false;
        }

        // Accept either a Prism alias or a configured provider model.
        return SUPPORTED_ALIASES.contains(modelName)
                || supportedProviderModels.contains(modelName);
    }

    // Find which provider is configured for a specific model.
    public Optional<String> getProviderForModel(String modelId) {

        // Return an empty Optional if the model has no provider mapping.
        return Optional.ofNullable(providerByModel.get(modelId));
    }
}
