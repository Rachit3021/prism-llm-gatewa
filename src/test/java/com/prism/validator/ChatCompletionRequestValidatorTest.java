
package com.prism.validator;

import com.prism.api.DTO.ChatCompletionRequest;
import com.prism.api.exception.RequestValidationException;
import com.prism.api.validation.ChatCompletionRequestValidator;
import com.prism.orchestration.ModelPricingConfiguration;
import com.prism.orchestration.ModelRegistry;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

// Unit tests for ChatCompletionRequestValidator
class ChatCompletionRequestValidatorTest {

    // Validator instance being tested
    private ChatCompletionRequestValidator validator;

    // Create a fresh validator before every test
    @BeforeEach
    void setUp() {

        // Build a test pricing configuration
        ModelPricingConfiguration configuration =
                new ModelPricingConfiguration(List.of(

                        // First provider model
                        new ModelPricingConfiguration.ModelPricing(
                                "openai/gpt-5-mini",
                                "openrouter",
                                new BigDecimal("0.25"),
                                new BigDecimal("2.00")
                        ),

                        // Second provider model
                        new ModelPricingConfiguration.ModelPricing(
                                "openai/gpt-5",
                                "openrouter",
                                new BigDecimal("1.25"),
                                new BigDecimal("10.00")
                        ),

                        // Third provider model
                        new ModelPricingConfiguration.ModelPricing(
                                "openai/gpt-4.1-nano",
                                "openrouter",
                                new BigDecimal("0.10"),
                                new BigDecimal("0.40")
                        ),

                        // Fourth provider model
                        new ModelPricingConfiguration.ModelPricing(
                                "google/gemini-2.5-flash",
                                "openrouter",
                                new BigDecimal("0.30"),
                                new BigDecimal("2.50")
                        )
                ));

        // Create the registry using the test configuration
        ModelRegistry registry = new ModelRegistry(configuration);

        // Inject the registry into the validator
        validator = new ChatCompletionRequestValidator(registry);
    }

    // TEST 1: A valid request should be accepted
    @Test
    void shouldAcceptValidRequest() {

        ChatCompletionRequest request = new ChatCompletionRequest(
                "fast",
                List.of(new ChatCompletionRequest.ChatMessage(
                        "user", "Hello Prism"
                )),
                false,
                0.7,
                100
        );

        // Verify that validation succeeds
        assertDoesNotThrow(() -> validator.validate(request));
    }

    // TEST 2: A null request should be rejected
    @Test
    void shouldRejectNullRequest() {

        RequestValidationException exception = assertThrows(
                RequestValidationException.class,
                () -> validator.validate(null)
        );

        assertEquals("missing_request", exception.getErrorCode());
    }

    // TEST 3: A missing model should be rejected
    @Test
    void shouldRejectMissingModel() {

        ChatCompletionRequest request = new ChatCompletionRequest(
                null,
                List.of(new ChatCompletionRequest.ChatMessage(
                        "user", "Hello Prism"
                )),
                false,
                0.7,
                100
        );

        RequestValidationException exception = assertThrows(
                RequestValidationException.class,
                () -> validator.validate(request)
        );

        assertEquals("invalid_model", exception.getErrorCode());
    }

    // TEST 4: An empty messages list should be rejected
    @Test
    void shouldRejectEmptyMessages() {

        ChatCompletionRequest request = new ChatCompletionRequest(
                "fast",
                List.of(),
                false,
                0.7,
                100
        );

        RequestValidationException exception = assertThrows(
                RequestValidationException.class,
                () -> validator.validate(request)
        );

        assertEquals("invalid_message", exception.getErrorCode());
    }

    // TEST 5: A missing message role should be rejected
    @Test
    void shouldRejectMissingMessageRole() {

        ChatCompletionRequest request = new ChatCompletionRequest(
                "fast",
                List.of(new ChatCompletionRequest.ChatMessage(
                        null, "Hello Prism"
                )),
                false,
                0.7,
                100
        );

        RequestValidationException exception = assertThrows(
                RequestValidationException.class,
                () -> validator.validate(request)
        );

        assertEquals("invalid_message_role", exception.getErrorCode());
    }

    // TEST 6: Empty message content should be rejected
    @Test
    void shouldRejectEmptyMessageContent() {

        ChatCompletionRequest request = new ChatCompletionRequest(
                "fast",
                List.of(new ChatCompletionRequest.ChatMessage(
                        "user", " "
                )),
                false,
                0.7,
                100
        );

        RequestValidationException exception = assertThrows(
                RequestValidationException.class,
                () -> validator.validate(request)
        );

        assertEquals("invalid_message_content", exception.getErrorCode());
    }

    // TEST 7: An unsupported message role should be rejected
    @Test
    void shouldRejectUnsupportedMessageRole() {

        ChatCompletionRequest request = new ChatCompletionRequest(
                "fast",
                List.of(new ChatCompletionRequest.ChatMessage(
                        "developer123", "Hello Prism"
                )),
                false,
                0.7,
                100
        );

        RequestValidationException exception = assertThrows(
                RequestValidationException.class,
                () -> validator.validate(request)
        );

        assertEquals("invalid_message_role", exception.getErrorCode());
    }

    // TEST 8: Temperature above 2 should be rejected
    @Test
    void shouldRejectInvalidTemperature() {

        ChatCompletionRequest request = new ChatCompletionRequest(
                "fast",
                List.of(new ChatCompletionRequest.ChatMessage(
                        "user", "Hello Prism"
                )),
                false,
                2.5,
                100
        );

        RequestValidationException exception = assertThrows(
                RequestValidationException.class,
                () -> validator.validate(request)
        );

        assertEquals("invalid_temperature", exception.getErrorCode());
    }

    // TEST 9: Zero max_tokens should be rejected
    @Test
    void shouldRejectInvalidMaxTokens() {

        ChatCompletionRequest request = new ChatCompletionRequest(
                "fast",
                List.of(new ChatCompletionRequest.ChatMessage(
                        "user", "Hello Prism"
                )),
                false,
                0.7,
                0
        );

        RequestValidationException exception = assertThrows(
                RequestValidationException.class,
                () -> validator.validate(request)
        );

        assertEquals("invalid_max_tokens", exception.getErrorCode());
    }
}
