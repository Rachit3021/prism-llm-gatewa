
package com.prism.api.DTO;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;

// Represents the incoming chat completion request from a client
@JsonIgnoreProperties(ignoreUnknown = true)
public record ChatCompletionRequest(

        // Model requested by the client: auto, fast, smart, or a model ID
        String model,

        // Conversation messages supplied by the client
        List<ChatMessage> messages,

        // Determines whether the client wants a streaming response
        Boolean stream,

        // Controls randomness in the generated response
        Double temperature,

        // Maximum number of tokens the model may generate
        Integer max_tokens

) {

    // Represents one message in the conversation
    public record ChatMessage(

            // Message sender: system, user, or assistant
            String role,

            // Actual message content
            String content

    ) {
    }
}
