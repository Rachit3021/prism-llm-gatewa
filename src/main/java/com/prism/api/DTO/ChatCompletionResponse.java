
package com.prism.api.DTO;

import java.util.List;

// Represents the response returned by Prism to an API client
public record ChatCompletionResponse(

        // Unique identifier for this completion
        String id,

        // Object type expected by OpenAI-compatible clients
        String object,

        // Unix timestamp indicating when the response was created
        long created,

        // Model that generated the response
        String model,

        // List containing the generated response choices
        List<Choice> choices,

        // Token usage information for this request
        Usage usage

) {

    // Represents one generated response choice
    public record Choice(

            // Position of this choice in the response list
            int index,

            // The generated assistant message
            ChatCompletionRequest.ChatMessage message,

            // Why the model stopped generating
            String finish_reason

    ) {
    }

    // Represents token usage information
    public record Usage(

            // Number of tokens in the input prompt
            int prompt_tokens,

            // Number of tokens generated in the response
            int completion_tokens,

            // Total input and output tokens
            int total_tokens

    ) {
    }
}
