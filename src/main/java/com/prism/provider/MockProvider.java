
package com.prism.provider;

import com.prism.api.DTO.ChatCompletionRequest;
import com.prism.api.DTO.ChatCompletionResponse;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

// Registers this mock provider as a Spring-managed component.
@Component
public class MockProvider implements AIProvider {

    // Identifies this implementation as the mock provider.
    @Override
    public String getProviderName() {
        return "mock";
    }

    // The mock provider can simulate any non-empty model ID.
    // ModelRegistry and request validation will handle model availability.
    @Override
    public boolean supportsModel(String modelId) {
        return modelId != null && !modelId.isBlank();
    }

    // Simulates an AI chat completion without making an external API call.
    @Override
    public ChatCompletionResponse createChatCompletion(
            ChatCompletionRequest request,
            String modelId
    ) {

        // Generate a unique ID for this mock completion.
        String completionId = "chatcmpl-" + UUID.randomUUID();

        // Get the current Unix timestamp in seconds.
        long createdAt = Instant.now().getEpochSecond();

        // Prepare a simulated assistant response.
        ChatCompletionRequest.ChatMessage assistantMessage =
                new ChatCompletionRequest.ChatMessage(
                        "assistant",
                        "Prism API is working. AI integration is not connected yet."
                );

        // Create the first response choice.
        ChatCompletionResponse.Choice choice =
                new ChatCompletionResponse.Choice(
                        0,
                        assistantMessage,
                        "stop"
                );

        // Placeholder usage values; real token metering comes later.
        ChatCompletionResponse.Usage usage =
                new ChatCompletionResponse.Usage(0, 0, 0);

        // Return the response in the OpenAI-compatible format.
        return new ChatCompletionResponse(
                completionId,
                "chat.completion",
                createdAt,
                modelId,
                List.of(choice),
                usage
        );
    }
}
