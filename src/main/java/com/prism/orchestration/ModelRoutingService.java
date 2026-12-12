
package com.prism.orchestration;

import org.springframework.stereotype.Service;

// Resolves Prism model aliases into actual provider model IDs.
@Service
public class ModelRoutingService {

    // Existing registry checks whether a model is supported.
    private final ModelRegistry modelRegistry;

    // Constructor injection provides the model registry.
    public ModelRoutingService(ModelRegistry modelRegistry) {
        this.modelRegistry = modelRegistry;
    }

    // Converts a requested alias or model ID into an actual model ID.
    public String resolveModel(String requestedModel) {

        // Reject missing or blank model names.
        if (requestedModel == null || requestedModel.isBlank()) {
            throw new IllegalArgumentException(
                    "Model name cannot be null or blank"
            );
        }

        // Resolve Prism's internal aliases.
        String resolvedModel = switch (requestedModel) {

            // Fast alias selects a smaller, cost-conscious model.
            case "fast" -> "openai/gpt-5-mini";

            // Smart alias selects a more capable model.
            case "smart" -> "openai/gpt-5";

            // Temporary default until intelligent routing is implemented.
            case "auto" -> "openai/gpt-5-mini";

            // Explicit model IDs are passed through unchanged.
            default -> requestedModel;
        };

        // Verify that the selected model exists in the configuration.
        if (!modelRegistry.isSupportedModel(resolvedModel)) {
            throw new IllegalArgumentException(
                    "Unsupported model: " + requestedModel
            );
        }

        // Return the actual provider model ID.
        return resolvedModel;
    }
}
