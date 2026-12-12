
package com.prism.provider;

import com.prism.api.DTO.ChatCompletionRequest;
import com.prism.api.DTO.ChatCompletionResponse;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MockProviderTest {

    // Create the provider directly because it has no dependencies.
    private final MockProvider mockProvider = new MockProvider();

    // TEST 1: Verify the provider name.
    @Test
    void shouldReturnMockAsProviderName() {

        assertEquals("mock", mockProvider.getProviderName());
    }

    // TEST 2: Verify that a valid model ID is supported.
    @Test
    void shouldSupportValidModelId() {

        assertTrue(mockProvider.supportsModel("openai/gpt-5-mini"));
    }

    // TEST 3: Null model IDs should not be supported.
    @Test
    void shouldRejectNullModelId() {

        assertFalse(mockProvider.supportsModel(null));
    }

    // TEST 4: Blank model IDs should not be supported.
    @Test
    void shouldRejectBlankModelId() {

        assertFalse(mockProvider.supportsModel("  "));
    }

    // TEST 5: Verify that a valid request produces a completion.
    @Test
    void shouldCreateChatCompletion() {

        // Prepare a sample user message.
        ChatCompletionRequest.ChatMessage userMessage =
                new ChatCompletionRequest.ChatMessage(
                        "user",
                        "Hello Prism"
                );

        // Create a sample chat completion request.
        ChatCompletionRequest request =
                new ChatCompletionRequest(
                        "fast",
                        List.of(userMessage),
                        false,
                        0.7,
                        100
                );

        // Execute the mock provider.
        ChatCompletionResponse response =
                mockProvider.createChatCompletion(request, "openai/gpt-5-mini");

        // Verify the response structure.
        assertNotNull(response);
        assertNotNull(response.id());
        assertTrue(response.id().startsWith("chatcmpl-"));

        assertEquals("chat.completion", response.object());
        assertTrue(response.created() > 0);
        assertEquals("openai/gpt-5-mini", response.model());

        // Verify the generated assistant message.
        assertEquals(1, response.choices().size());
        assertEquals("assistant", response.choices().get(0).message().role());
        assertEquals(
                "Prism API is working. AI integration is not connected yet.",
                response.choices().get(0).message().content()
        );

        // Verify the finish reason.
        assertEquals("stop", response.choices().get(0).finish_reason());

        // Verify placeholder token usage.
        assertEquals(0, response.usage().total_tokens());
    }
}
