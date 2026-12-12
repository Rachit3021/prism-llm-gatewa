
package com.prism.orchestration;

import com.fasterxml.jackson.databind.ObjectMapper;

import com.prism.api.DTO.ChatCompletionRequest;
import com.prism.api.DTO.ChatCompletionResponse;
import com.prism.provider.ProviderExecutionService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ModelDifficultyClassifierTest {

    private ProviderExecutionService providerExecutionService;

    private ModelDifficultyClassifier classifier;

    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {

        objectMapper = new ObjectMapper();

        providerExecutionService =
                mock(ProviderExecutionService.class);

        classifier = new ModelDifficultyClassifier(
                objectMapper,
                providerExecutionService
        );
    }

    // Creates a sample original client request.
    private ChatCompletionRequest createOriginalRequest() {

        return new ChatCompletionRequest(
                "auto",
                List.of(
                        new ChatCompletionRequest.ChatMessage(
                                "user",
                                "Explain how Java garbage collection works."
                        )
                ),
                false,
                0.7,
                500
        );
    }

    // Creates a mock classifier response.
    private ChatCompletionResponse createClassifierResponse(
            String content
    ) {

        ChatCompletionRequest.ChatMessage message =
                new ChatCompletionRequest.ChatMessage(
                        "assistant",
                        content
                );

        ChatCompletionResponse.Choice choice =
                new ChatCompletionResponse.Choice(
                        0,
                        message,
                        "stop"
                );

        ChatCompletionResponse.Usage usage =
                new ChatCompletionResponse.Usage(
                        100,
                        20,
                        120
                );

        return new ChatCompletionResponse(
                "test-id",
                "chat.completion",
                123456L,
                "openai/gpt-4.1-nano",
                List.of(choice),
                usage
        );
    }

    // TEST 1: A valid fast classification should be returned.
    @Test
    void shouldClassifySimpleRequestAsFast() {

        ChatCompletionRequest request = createOriginalRequest();

        ChatCompletionResponse response =
                createClassifierResponse(
                        """
                        {
                          "tier": "fast",
                          "reason": "This is a straightforward explanation."
                        }
                        """
                );

        when(providerExecutionService.executeWithModel(
                any(ChatCompletionRequest.class),
                eq("openai/gpt-4.1-nano")
        )).thenReturn(response);

        ModelDifficultyClassifier.Classification result =
                classifier.classify(request);

        assertEquals("fast", result.tier());

        assertEquals(
                "This is a straightforward explanation.",
                result.reason()
        );

        assertSame(response, result.response());
    }

    // TEST 2: A complex request should be classified as smart.
    @Test
    void shouldClassifyComplexRequestAsSmart() {

        ChatCompletionRequest request = createOriginalRequest();

        ChatCompletionResponse response =
                createClassifierResponse(
                        """
                        {
                          "tier": "smart",
                          "reason": "This problem requires multi-step reasoning."
                        }
                        """
                );

        when(providerExecutionService.executeWithModel(
                any(ChatCompletionRequest.class),
                eq("openai/gpt-4.1-nano")
        )).thenReturn(response);

        ModelDifficultyClassifier.Classification result =
                classifier.classify(request);

        assertEquals("smart", result.tier());

        assertEquals(
                "This problem requires multi-step reasoning.",
                result.reason()
        );
    }

    // TEST 3: An unsupported tier must be rejected.
    @Test
    void shouldRejectUnsupportedClassificationTier() {

        ChatCompletionRequest request = createOriginalRequest();

        ChatCompletionResponse response =
                createClassifierResponse(
                        """
                        {
                          "tier": "premium",
                          "reason": "Unsupported tier."
                        }
                        """
                );

        when(providerExecutionService.executeWithModel(
                any(ChatCompletionRequest.class),
                anyString()
        )).thenReturn(response);

        assertThrows(
                IllegalStateException.class,
                () -> classifier.classify(request)
        );
    }

    // TEST 4: Malformed JSON must be rejected.
    @Test
    void shouldRejectMalformedJson() {

        ChatCompletionRequest request = createOriginalRequest();

        ChatCompletionResponse response =
                createClassifierResponse(
                        "This is not valid JSON"
                );

        when(providerExecutionService.executeWithModel(
                any(ChatCompletionRequest.class),
                anyString()
        )).thenReturn(response);

        assertThrows(
                IllegalStateException.class,
                () -> classifier.classify(request)
        );
    }

    // TEST 5: Empty provider responses must be rejected.
    @Test
    void shouldRejectEmptyProviderResponse() {

        ChatCompletionRequest request = createOriginalRequest();

        ChatCompletionResponse response =
                new ChatCompletionResponse(
                        "test-id",
                        "chat.completion",
                        123456L,
                        "openai/gpt-4.1-nano",
                        List.of(),
                        null
                );

        when(providerExecutionService.executeWithModel(
                any(ChatCompletionRequest.class),
                anyString()
        )).thenReturn(response);

        assertThrows(
                IllegalStateException.class,
                () -> classifier.classify(request)
        );
    }

    // TEST 6: The classifier must execute GPT-4.1 Nano directly.
    @Test
    void shouldUseGpt41NanoWithoutAliasRouting() {

        ChatCompletionRequest request = createOriginalRequest();

        ChatCompletionResponse response =
                createClassifierResponse(
                        """
                        {
                          "tier": "fast",
                          "reason": "Simple request."
                        }
                        """
                );

        when(providerExecutionService.executeWithModel(
                any(ChatCompletionRequest.class),
                eq("openai/gpt-4.1-nano")
        )).thenReturn(response);

        classifier.classify(request);

        verify(providerExecutionService).executeWithModel(
                any(ChatCompletionRequest.class),
                eq("openai/gpt-4.1-nano")
        );

        verify(providerExecutionService, never())
                .execute(any(ChatCompletionRequest.class));
    }

    // TEST 7: Markdown-wrapped JSON should also be accepted.
    @Test
    void shouldParseMarkdownWrappedJson() {

        ChatCompletionRequest request = createOriginalRequest();

        ChatCompletionResponse response =
                createClassifierResponse(
                        """
                        ```json
                        {
                          "tier": "fast",
                          "reason": "Simple factual question."
                        }
                        ```
                        """
                );

        when(providerExecutionService.executeWithModel(
                any(ChatCompletionRequest.class),
                anyString()
        )).thenReturn(response);

        ModelDifficultyClassifier.Classification result =
                classifier.classify(request);

        assertEquals("fast", result.tier());
    }

    // TEST 8: Classifier usage must remain available for billing.
    @Test
    void shouldPreserveClassifierTokenUsage() {

        ChatCompletionRequest request = createOriginalRequest();

        ChatCompletionResponse response =
                createClassifierResponse(
                        """
                        {
                          "tier": "smart",
                          "reason": "Requires detailed reasoning."
                        }
                        """
                );

        when(providerExecutionService.executeWithModel(
                any(ChatCompletionRequest.class),
                anyString()
        )).thenReturn(response);

        ModelDifficultyClassifier.Classification result =
                classifier.classify(request);

        assertNotNull(result.response().usage());

        assertEquals(
                100,
                result.response().usage().prompt_tokens()
        );

        assertEquals(
                20,
                result.response().usage().completion_tokens()
        );
    }
}
