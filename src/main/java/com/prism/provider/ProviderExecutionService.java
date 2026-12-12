
package com.prism.provider;

import com.prism.api.DTO.ChatCompletionRequest;
import com.prism.api.DTO.ChatCompletionResponse;
import com.prism.orchestration.ModelRegistry;
import com.prism.orchestration.ModelRoutingService;

import org.springframework.stereotype.Service;

import java.util.List;

// Coordinates model routing, provider selection, retries, and fallback.
@Service
public class ProviderExecutionService {

    // Maximum number of attempts for each provider.
    private static final int MAX_ATTEMPTS = 2;

    // Initial delay before retrying a failed provider.
    private static final long INITIAL_RETRY_DELAY_MS = 500;

    // Contains all registered AI provider implementations.
    private final List<AIProvider> providers;

    // Resolves aliases into actual provider model IDs.
    private final ModelRoutingService modelRoutingService;

    // Provides the configured provider name for each model.
    private final ModelRegistry modelRegistry;

    // Spring injects all providers and routing components.
    public ProviderExecutionService(
            List<AIProvider> providers,
            ModelRoutingService modelRoutingService,
            ModelRegistry modelRegistry
    ) {
        this.providers = providers;
        this.modelRoutingService = modelRoutingService;
        this.modelRegistry = modelRegistry;
    }

    // Executes a request using the model or alias supplied by the client.
    public ChatCompletionResponse execute(ChatCompletionRequest request) {

        String resolvedModel =
                modelRoutingService.resolveModel(request.model());

        return executeWithResolvedModel(request, resolvedModel);
    }

    // Executes a request using an explicitly selected provider model.
    // This method bypasses alias resolution and automatic routing.
    public ChatCompletionResponse executeWithModel(
            ChatCompletionRequest request,
            String modelId
    ) {

        // Reject models that are not registered in Prism.
        if (!modelRegistry.isSupportedModel(modelId)
                || modelRegistry.getProviderForModel(modelId).isEmpty()) {

            throw new IllegalArgumentException(
                    "Unsupported provider model: " + modelId
            );
        }

        return executeWithResolvedModel(request, modelId);
    }

    // Shared execution logic used by both execution methods.
    private ChatCompletionResponse executeWithResolvedModel(
            ChatCompletionRequest request,
            String resolvedModel
    ) {

        // Find the provider assigned to this model.
        String configuredProvider = modelRegistry
                .getProviderForModel(resolvedModel)
                .orElseThrow(() -> new IllegalStateException(
                        "No provider configured for model: " + resolvedModel
                ));

        // Select providers matching the configured provider and model.
        List<AIProvider> availableProviders = providers.stream()
                .filter(provider ->
                        configuredProvider.equalsIgnoreCase(
                                provider.getProviderName()
                        )
                )
                .filter(provider -> provider.supportsModel(resolvedModel))
                .toList();

        // Stop if no matching provider is available.
        if (availableProviders.isEmpty()) {
            throw new IllegalStateException(
                    "No AI provider available for model: " + resolvedModel
                            + " using provider: " + configuredProvider
            );
        }

        // Stores the most recent provider failure.
        RuntimeException lastException = null;

        // Try compatible provider implementations.
        for (AIProvider provider : availableProviders) {

            // Each provider gets at most two attempts.
            for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {

                // Wait before retrying, but not before the first attempt.
                if (attempt > 1) {
                    try {
                        long delay = INITIAL_RETRY_DELAY_MS
                                * (1L << (attempt - 2));

                        Thread.sleep(delay);

                    } catch (InterruptedException exception) {

                        Thread.currentThread().interrupt();

                        lastException = new IllegalStateException(
                                "Provider retry interrupted",
                                exception
                        );

                        break;
                    }
                }

                try {
                    // Execute the request using the selected model.
                    return provider.createChatCompletion(
                            request,
                            resolvedModel
                    );

                } catch (ProviderException exception) {

                    lastException = exception;

                    // Permanent failures should not be retried.
                    if (!exception.isRetryable()) {
                        break;
                    }

                } catch (RuntimeException exception) {

                    // Unexpected errors are not automatically retried.
                    lastException = exception;
                    break;
                }
            }
        }

        // All matching provider implementations failed.
        throw new IllegalStateException(
                "All providers failed for model: " + resolvedModel,
                lastException
        );
    }
}
