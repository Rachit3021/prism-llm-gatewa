
package com.prism.provider;

import com.prism.api.DTO.ChatCompletionRequest;
import com.prism.api.DTO.ChatCompletionResponse;

// Defines the common contract that every AI provider must implement.
public interface AIProvider {

    // Returns the provider's unique name, such as "openrouter".
    String getProviderName();

    // Checks whether this provider supports the requested model.
    boolean supportsModel(String modelId);

    // Sends a chat completion request and returns the provider's response.
    ChatCompletionResponse createChatCompletion(
            ChatCompletionRequest request,
            String modelId
    );
}
