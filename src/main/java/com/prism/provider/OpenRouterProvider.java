
package com.prism.provider;

import com.prism.api.DTO.ChatCompletionRequest;
import com.prism.api.DTO.ChatCompletionResponse;
import com.prism.orchestration.ModelPricingConfiguration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

// Connects Prism to AI models through the OpenRouter API.
@Component
public class OpenRouterProvider implements AIProvider {

    // HTTP client used to communicate with OpenRouter.
    private final WebClient webClient;

    // API key supplied through environment-based configuration.
    private final String apiKey;

    // Model IDs configured for the OpenRouter provider.
    private final Set<String> supportedModels;

    // Constructor injection: Spring provides the required dependencies.
    public OpenRouterProvider(
            WebClient.Builder webClientBuilder,
            ModelPricingConfiguration pricingConfiguration,
            @Value("${openrouter.base-url}") String baseUrl,
            @Value("${openrouter.api-key:}") String apiKey
    ) {

        // Build the HTTP client using the configured OpenRouter base URL.
        this.webClient = webClientBuilder
                .baseUrl(baseUrl)
                .build();

        // Store the API key without hardcoding it in this class.
        this.apiKey = apiKey;

        // Collect model IDs configured specifically for OpenRouter.
        this.supportedModels = pricingConfiguration.models()
                .stream()
                .filter(model -> "openrouter".equalsIgnoreCase(model.provider()))
                .map(ModelPricingConfiguration.ModelPricing::id)
                .collect(Collectors.toUnmodifiableSet());
    }

    // Returns the provider name used in model_pricing.json.
    @Override
    public String getProviderName() {
        return "openrouter";
    }

    // Checks whether this provider supports the requested model.
    @Override
    public boolean supportsModel(String modelId) {
        return modelId != null && supportedModels.contains(modelId);
    }

    // Sends a chat completion request to OpenRouter.
    @Override
    public ChatCompletionResponse createChatCompletion(
            ChatCompletionRequest request,
            String modelId
    ) {

        // Check whether the OpenRouter API key is configured.
        if (apiKey == null || apiKey.isBlank()) {
            throw new ProviderException(
                    "OpenRouter API key is not configured.",
                    false
            );
        }

        // Streaming will be implemented separately using SSE.
        if (Boolean.TRUE.equals(request.stream())) {
            throw new ProviderException(
                    "Streaming is not implemented yet.",
                    false
            );
        }

        // Build the request using the resolved provider model ID.
        OpenRouterRequest providerRequest = new OpenRouterRequest(
                modelId,
                request.messages(),
                false,
                request.temperature(),
                request.max_tokens()
        );

        try {

            // Send the request to OpenRouter and parse its JSON response.
            ChatCompletionResponse response = webClient.post()
                    .uri("/chat/completions")
                    .header("Authorization", "Bearer " + apiKey)
                    .header("Content-Type", "application/json")
                    .bodyValue(providerRequest)
                    .retrieve()

                    // Handle HTTP error responses from OpenRouter.
                    .onStatus(
                            status -> status.isError(),
                            clientResponse -> clientResponse
                                    .bodyToMono(String.class)
                                    .defaultIfEmpty("")
                                    .map(errorBody -> {

                                        // Read the HTTP status code.
                                        int statusCode =
                                                clientResponse.statusCode().value();

                                        // Identify errors that may succeed on retry.
                                        boolean retryable =
                                                statusCode == 408
                                                        || statusCode == 429
                                                        || statusCode >= 500;

                                        return new ProviderException(
                                                "OpenRouter HTTP " + statusCode
                                                        + ": " + errorBody,
                                                retryable
                                        );
                                    })
                    )
                    .bodyToMono(ChatCompletionResponse.class)
                    .block();

            // Check whether OpenRouter returned an empty response.
            if (response == null) {
                throw new ProviderException(
                        "OpenRouter returned an empty response.",
                        true
                );
            }

            return response;

        } catch (WebClientRequestException exception) {

            // Treat network and connection failures as retryable.
            throw new ProviderException(
                    "Could not connect to OpenRouter: "
                            + exception.getMessage(),
                    true
            );
        }
    }

    // Represents the JSON request format expected by OpenRouter.
    private record OpenRouterRequest(

            // Actual provider model ID, not Prism's alias.
            String model,

            // Conversation messages supplied by the client.
            List<ChatCompletionRequest.ChatMessage> messages,

            // Streaming is disabled in this implementation.
            Boolean stream,

            // Optional response randomness setting.
            Double temperature,

            // Optional maximum generated token count.
            Integer max_tokens

    ) {
    }
}
