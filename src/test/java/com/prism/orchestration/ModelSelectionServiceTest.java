
package com.prism.orchestration;

import com.prism.api.DTO.ChatCompletionRequest;
import com.prism.api.DTO.ChatCompletionResponse;
import com.prism.metering.UsageRecordService;
import com.prism.persistence.entity.VirtualKey;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ModelSelectionServiceTest {

    @Mock
    private ModelDifficultyClassifier difficultyClassifier;

    @Mock
    private ModelRoutingService modelRoutingService;

    @Mock
    private ModelRegistry modelRegistry;

    @Mock
    private UsageRecordService usageRecordService;

    @Mock
    private VirtualKey virtualKey;

    private ModelSelectionService modelSelectionService;

    private ChatCompletionRequest request;

    @BeforeEach
    void setUp() {

        // Create the service with mocked dependencies.
        modelSelectionService = new ModelSelectionService(
                difficultyClassifier,
                modelRoutingService,
                modelRegistry,
                usageRecordService
        );

        // Prepare a sample automatic-routing request.
        request = new ChatCompletionRequest(
                "auto",
                List.of(new ChatCompletionRequest.ChatMessage(
                        "user", "Explain a simple concept."
                )),
                false,
                0.7,
                500
        );
    }

    @Test
    void shouldSelectFastModelForFastClassification() {

        mockClassification("fast", "Simple question.");

        when(modelRoutingService.resolveModel("fast"))
                .thenReturn("openai/gpt-5-mini");

        when(modelRegistry.isSupportedModel("openai/gpt-5-mini"))
                .thenReturn(true);

        when(modelRegistry.getProviderForModel("openai/gpt-5-mini"))
                .thenReturn(Optional.of("openai"));

        ModelSelectionService.SelectionResult result =
                modelSelectionService.selectModel(request, virtualKey);

        assertEquals("fast", result.tier());
        assertEquals("openai/gpt-5-mini", result.modelId());
        assertEquals("Simple question.", result.reason());
    }

    @Test
    void shouldSelectSmartModelForSmartClassification() {

        mockClassification("smart", "Requires multi-step reasoning.");

        when(modelRoutingService.resolveModel("smart"))
                .thenReturn("openai/gpt-5");

        when(modelRegistry.isSupportedModel("openai/gpt-5"))
                .thenReturn(true);

        when(modelRegistry.getProviderForModel("openai/gpt-5"))
                .thenReturn(Optional.of("openai"));

        ModelSelectionService.SelectionResult result =
                modelSelectionService.selectModel(request, virtualKey);

        assertEquals("smart", result.tier());
        assertEquals("openai/gpt-5", result.modelId());
        assertEquals(
                "Requires multi-step reasoning.",
                result.reason()
        );
    }

    @Test
    void shouldRecordClassifierTokenUsage() {

        mockClassification("fast", "Simple question.");

        when(modelRoutingService.resolveModel("fast"))
                .thenReturn("openai/gpt-5-mini");

        when(modelRegistry.isSupportedModel("openai/gpt-5-mini"))
                .thenReturn(true);

        when(modelRegistry.getProviderForModel("openai/gpt-5-mini"))
                .thenReturn(Optional.of("openai"));

        modelSelectionService.selectModel(request, virtualKey);

        // Verify classifier usage is recorded against the correct virtual key.
        verify(usageRecordService, times(1)).recordUsage(
                virtualKey,
                "openai/gpt-4.1-nano",
                100,
                25
        );
    }

    @Test
    void shouldNotRecordUsageWhenClassifierUsageIsMissing() {

        ChatCompletionResponse response = createResponse(null);

        when(difficultyClassifier.classify(request))
                .thenReturn(new ModelDifficultyClassifier.Classification(
                        "fast",
                        "Simple question.",
                        response
                ));

        when(modelRoutingService.resolveModel("fast"))
                .thenReturn("openai/gpt-5-mini");

        when(modelRegistry.isSupportedModel("openai/gpt-5-mini"))
                .thenReturn(true);

        when(modelRegistry.getProviderForModel("openai/gpt-5-mini"))
                .thenReturn(Optional.of("openai"));

        modelSelectionService.selectModel(request, virtualKey);

        // No billing record should be created without token information.
        verify(usageRecordService, never()).recordUsage(
                any(),
                anyString(),
                anyLong(),
                anyLong()
        );
    }

    @Test
    void shouldRejectUnsupportedModel() {

        mockClassification("fast", "Simple question.");

        when(modelRoutingService.resolveModel("fast"))
                .thenReturn("unsupported-model");

        when(modelRegistry.isSupportedModel("unsupported-model"))
                .thenReturn(false);

        assertThrows(
                IllegalStateException.class,
                () -> modelSelectionService.selectModel(request, virtualKey)
        );

        // Classifier usage must still be recorded even if the selected
        // final-answer model is unavailable.
        verify(usageRecordService, times(1)).recordUsage(
                virtualKey,
                "openai/gpt-4.1-nano",
                100,
                25
        );

        // Provider lookup is unnecessary for an unsupported model.
        verify(modelRegistry, never())
                .getProviderForModel("unsupported-model");
    }

    @Test
    void shouldRejectModelWithoutProvider() {

        mockClassification("fast", "Simple question.");

        when(modelRoutingService.resolveModel("fast"))
                .thenReturn("openai/gpt-5-mini");

        when(modelRegistry.isSupportedModel("openai/gpt-5-mini"))
                .thenReturn(true);

        when(modelRegistry.getProviderForModel("openai/gpt-5-mini"))
                .thenReturn(Optional.empty());

        assertThrows(
                IllegalStateException.class,
                () -> modelSelectionService.selectModel(request, virtualKey)
        );

        // Classifier cost must still be recorded.
        verify(usageRecordService, times(1)).recordUsage(
                virtualKey,
                "openai/gpt-4.1-nano",
                100,
                25
        );
    }

    // Creates a mocked classifier result with token usage.
    private void mockClassification(String tier, String reason) {

        ChatCompletionResponse response = createResponse(
                new ChatCompletionResponse.Usage(100, 25, 125)
        );

        when(difficultyClassifier.classify(request))
                .thenReturn(new ModelDifficultyClassifier.Classification(
                        tier,
                        reason,
                        response
                ));
    }

    // Creates a sample provider response.
    private ChatCompletionResponse createResponse(
            ChatCompletionResponse.Usage usage
    ) {

        return new ChatCompletionResponse(
                "classifier-test-id",
                "chat.completion",
                1234567890L,
                "openai/gpt-4.1-nano",
                List.of(),
                usage
        );
    }
}
