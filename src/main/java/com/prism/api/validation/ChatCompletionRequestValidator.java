
package com.prism.api.validation;

import com.prism.api.DTO.ChatCompletionRequest;
import com.prism.api.exception.RequestValidationException;
import com.prism.orchestration.ModelRegistry;

import org.springframework.stereotype.Component;

import java.util.Set;

// Registers this validator as a Spring-managed component
@Component
public class ChatCompletionRequestValidator {

    // Stores the ModelRegistry dependency
    private final ModelRegistry modelRegistry;

    // Defines the message roles supported by Prism
    private static final Set<String> ALLOWED_ROLES = Set.of(
            "system",
            "user",
            "assistant",
            "tool"
    );

    // Constructor injection: Spring supplies ModelRegistry
    public ChatCompletionRequestValidator(ModelRegistry modelRegistry) {
        this.modelRegistry = modelRegistry;
    }

    // Validates the incoming chat completion request
    public void validate(ChatCompletionRequest request) {

        // Reject a missing request body
        if (request == null) {
            throw new RequestValidationException(
                    "Request body is required",
                    "missing_request"
            );
        }

        // Reject a missing or blank model name
        if (request.model() == null || request.model().isBlank()) {
            throw new RequestValidationException(
                    "Model is required",
                    "invalid_model"
            );
        }

        // Reject model aliases not registered in Prism
        if (!modelRegistry.isSupportedModel(request.model())) {
            throw new RequestValidationException(
                    "Unsupported model: " + request.model(),
                    "invalid_model"
            );
        }

        // Reject requests without conversation messages
        if (request.messages() == null || request.messages().isEmpty()) {
            throw new RequestValidationException(
                    "At least one message is required",
                    "invalid_message"
            );
        }

        // Validate temperature when supplied
        if (request.temperature() != null &&
                (request.temperature() < 0 || request.temperature() > 2)) {

            throw new RequestValidationException(
                    "Temperature must be between 0 and 2",
                    "invalid_temperature"
            );
        }

        // Validate maximum token count when supplied
        if (request.max_tokens() != null && request.max_tokens() <= 0) {
            throw new RequestValidationException(
                    "max_tokens must be greater than 0",
                    "invalid_max_tokens"
            );
        }

        // Validate every message in the conversation
        for (ChatCompletionRequest.ChatMessage message : request.messages()) {

            // Reject a missing message object
            if (message == null) {
                throw new RequestValidationException(
                        "Message cannot be null",
                        "invalid_message"
                );
            }

            // Reject a missing or blank message role
            if (message.role() == null || message.role().isBlank()) {
                throw new RequestValidationException(
                        "Message role is required",
                        "invalid_message_role"
                );
            }

            // Reject unsupported message roles
            if (!ALLOWED_ROLES.contains(message.role())) {
                throw new RequestValidationException(
                        "Unsupported message role: " + message.role(),
                        "invalid_message_role"
                );
            }

            // Reject missing or blank message content
            if (message.content() == null || message.content().isBlank()) {
                throw new RequestValidationException(
                        "Message content is required",
                        "invalid_message_content"
                );
            }
        }
    }
}
