
package com.prism.provider;

import com.prism.api.DTO.ChatCompletionRequest;
import com.prism.api.DTO.ChatCompletionResponse;
import com.prism.orchestration.ModelRegistry;
import com.prism.orchestration.ModelRoutingService;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ProviderExecutionServiceTest {

    private final ModelRoutingService modelRoutingService =
            mock(ModelRoutingService.class);

    private final ModelRegistry modelRegistry =
            mock(ModelRegistry.class);

    private final AIProvider mockProvider =
            mock(AIProvider.class);

    private final ProviderExecutionService executionService =
            new ProviderExecutionService(
                    List.of(mockProvider),
                    modelRoutingService,
                    modelRegistry
            );

    private void configureMockProvider(String requestedModel, String resolvedModel) {

        when(modelRoutingService.resolveModel(requestedModel))
                .thenReturn(resolvedModel);

        when(modelRegistry.getProviderForModel(resolvedModel))
                .thenReturn(Optional.of("mock"));

        when(mockProvider.getProviderName())
                .thenReturn("mock");

        when(mockProvider.supportsModel(resolvedModel))
                .thenReturn(true);
    }

    // TEST 1: Verify that the model alias is resolved.
    @Test
    void shouldResolveModelBeforeProviderExecution() {

        ChatCompletionRequest request = new ChatCompletionRequest(
                "fast", List.of(), false, 0.7, 100
        );

        ChatCompletionResponse expectedResponse =
                mock(ChatCompletionResponse.class);

        configureMockProvider("fast", "openai/gpt-5-mini");

        when(mockProvider.createChatCompletion(
                request, "openai/gpt-5-mini"
        )).thenReturn(expectedResponse);

        ChatCompletionResponse actualResponse =
                executionService.execute(request);

        assertSame(expectedResponse, actualResponse);
        verify(modelRoutingService).resolveModel("fast");
    }

    // TEST 2: Verify that the provider receives the resolved model ID.
    @Test
    void shouldPassResolvedModelToProvider() {

        ChatCompletionRequest request = new ChatCompletionRequest(
                "smart", List.of(), false, 0.7, 100
        );

        configureMockProvider("smart", "openai/gpt-5");

        executionService.execute(request);

        verify(mockProvider).createChatCompletion(
                request, "openai/gpt-5"
        );
    }

    // TEST 3: Unsupported providers should not receive requests.
    @Test
    void shouldRejectWhenNoProviderSupportsModel() {

        ChatCompletionRequest request = new ChatCompletionRequest(
                "fast", List.of(), false, 0.7, 100
        );

        when(modelRoutingService.resolveModel("fast"))
                .thenReturn("openai/gpt-5-mini");

        when(modelRegistry.getProviderForModel("openai/gpt-5-mini"))
                .thenReturn(Optional.of("mock"));

        when(mockProvider.getProviderName())
                .thenReturn("mock");

        when(mockProvider.supportsModel("openai/gpt-5-mini"))
                .thenReturn(false);

        assertThrows(
                IllegalStateException.class,
                () -> executionService.execute(request)
        );

        verify(mockProvider, never())
                .createChatCompletion(any(), anyString());
    }

    // TEST 4: Verify that the selected provider generates the response.
    @Test
    void shouldReturnProviderResponse() {

        ChatCompletionRequest request = new ChatCompletionRequest(
                "fast", List.of(), false, 0.7, 100
        );

        ChatCompletionResponse expectedResponse =
                mock(ChatCompletionResponse.class);

        configureMockProvider("fast", "openai/gpt-5-mini");

        when(mockProvider.createChatCompletion(
                eq(request), anyString()
        )).thenReturn(expectedResponse);

        assertSame(expectedResponse, executionService.execute(request));
    }

    // TEST 5: Retry a provider when its failure is temporary.
    @Test
    void shouldRetryWhenProviderFailureIsRetryable() {

        ChatCompletionRequest request = new ChatCompletionRequest(
                "fast", List.of(), false, 0.7, 100
        );

        ChatCompletionResponse expectedResponse =
                mock(ChatCompletionResponse.class);

        configureMockProvider("fast", "openai/gpt-5-mini");

        when(mockProvider.createChatCompletion(
                request, "openai/gpt-5-mini"
        ))
                .thenThrow(new ProviderException("Temporary timeout", true))
                .thenReturn(expectedResponse);

        ChatCompletionResponse actualResponse =
                executionService.execute(request);

        assertSame(expectedResponse, actualResponse);

        verify(mockProvider, times(2)).createChatCompletion(
                request, "openai/gpt-5-mini"
        );
    }

    // TEST 6: Do not retry a permanent provider failure.
    @Test
    void shouldNotRetryWhenProviderFailureIsNotRetryable() {

        ChatCompletionRequest request = new ChatCompletionRequest(
                "fast", List.of(), false, 0.7, 100
        );

        configureMockProvider("fast", "openai/gpt-5-mini");

        when(mockProvider.createChatCompletion(
                request, "openai/gpt-5-mini"
        )).thenThrow(new ProviderException("Invalid API key", false));

        assertThrows(
                IllegalStateException.class,
                () -> executionService.execute(request)
        );

        verify(mockProvider, times(1)).createChatCompletion(
                request, "openai/gpt-5-mini"
        );
    }

    // TEST 7: Fall back to another implementation after primary failures.
    @Test
    void shouldFallbackToSecondProviderAfterPrimaryFails() {

        ChatCompletionRequest request = new ChatCompletionRequest(
                "fast", List.of(), false, 0.7, 100
        );

        AIProvider primaryProvider = mock(AIProvider.class);
        AIProvider fallbackProvider = mock(AIProvider.class);

        ChatCompletionResponse expectedResponse =
                mock(ChatCompletionResponse.class);

        when(modelRoutingService.resolveModel("fast"))
                .thenReturn("openai/gpt-5-mini");

        when(modelRegistry.getProviderForModel("openai/gpt-5-mini"))
                .thenReturn(Optional.of("mock"));

        when(primaryProvider.getProviderName()).thenReturn("mock");
        when(fallbackProvider.getProviderName()).thenReturn("mock");

        when(primaryProvider.supportsModel(anyString())).thenReturn(true);
        when(fallbackProvider.supportsModel(anyString())).thenReturn(true);

        when(primaryProvider.createChatCompletion(any(), anyString()))
                .thenThrow(new ProviderException("Primary timeout", true));

        when(fallbackProvider.createChatCompletion(
                request, "openai/gpt-5-mini"
        )).thenReturn(expectedResponse);

        ProviderExecutionService serviceWithFallback =
                new ProviderExecutionService(
                        List.of(primaryProvider, fallbackProvider),
                        modelRoutingService,
                        modelRegistry
                );

        ChatCompletionResponse actualResponse =
                serviceWithFallback.execute(request);

        assertSame(expectedResponse, actualResponse);

        verify(primaryProvider, times(2))
                .createChatCompletion(any(), anyString());

        verify(fallbackProvider, times(1))
                .createChatCompletion(any(), anyString());
    }

    // TEST 8: A permanent primary failure should immediately use fallback.
    @Test
    void shouldFallbackImmediatelyAfterNonRetryableFailure() {

        ChatCompletionRequest request = new ChatCompletionRequest(
                "fast", List.of(), false, 0.7, 100
        );

        AIProvider primaryProvider = mock(AIProvider.class);
        AIProvider fallbackProvider = mock(AIProvider.class);

        ChatCompletionResponse expectedResponse =
                mock(ChatCompletionResponse.class);

        when(modelRoutingService.resolveModel("fast"))
                .thenReturn("openai/gpt-5-mini");

        when(modelRegistry.getProviderForModel("openai/gpt-5-mini"))
                .thenReturn(Optional.of("mock"));

        when(primaryProvider.getProviderName()).thenReturn("mock");
        when(fallbackProvider.getProviderName()).thenReturn("mock");

        when(primaryProvider.supportsModel(anyString())).thenReturn(true);
        when(fallbackProvider.supportsModel(anyString())).thenReturn(true);

        when(primaryProvider.createChatCompletion(any(), anyString()))
                .thenThrow(new ProviderException("Invalid API key", false));

        when(fallbackProvider.createChatCompletion(
                request, "openai/gpt-5-mini"
        )).thenReturn(expectedResponse);

        ProviderExecutionService serviceWithFallback =
                new ProviderExecutionService(
                        List.of(primaryProvider, fallbackProvider),
                        modelRoutingService,
                        modelRegistry
                );

        ChatCompletionResponse actualResponse =
                serviceWithFallback.execute(request);

        assertSame(expectedResponse, actualResponse);

        verify(primaryProvider, times(1))
                .createChatCompletion(any(), anyString());

        verify(fallbackProvider, times(1))
                .createChatCompletion(any(), anyString());
    }

    // TEST 9: Throw an exception when all providers fail.
    @Test
    void shouldThrowExceptionWhenAllProvidersFail() {

        ChatCompletionRequest request = new ChatCompletionRequest(
                "fast", List.of(), false, 0.7, 100
        );

        AIProvider primaryProvider = mock(AIProvider.class);
        AIProvider fallbackProvider = mock(AIProvider.class);

        when(modelRoutingService.resolveModel("fast"))
                .thenReturn("openai/gpt-5-mini");

        when(modelRegistry.getProviderForModel("openai/gpt-5-mini"))
                .thenReturn(Optional.of("mock"));

        when(primaryProvider.getProviderName()).thenReturn("mock");
        when(fallbackProvider.getProviderName()).thenReturn("mock");

        when(primaryProvider.supportsModel(anyString())).thenReturn(true);
        when(fallbackProvider.supportsModel(anyString())).thenReturn(true);

        when(primaryProvider.createChatCompletion(any(), anyString()))
                .thenThrow(new ProviderException("Primary failed", true));

        when(fallbackProvider.createChatCompletion(any(), anyString()))
                .thenThrow(new ProviderException("Fallback failed", true));

        ProviderExecutionService serviceWithFallback =
                new ProviderExecutionService(
                        List.of(primaryProvider, fallbackProvider),
                        modelRoutingService,
                        modelRegistry
                );

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> serviceWithFallback.execute(request)
        );

        assertTrue(exception.getMessage().contains("All providers failed"));

        verify(primaryProvider, times(2))
                .createChatCompletion(any(), anyString());

        verify(fallbackProvider, times(2))
                .createChatCompletion(any(), anyString());
    }

    // TEST 10: Explicit model execution should bypass alias resolution.
    @Test
    void shouldExecuteWithExplicitModelId() {

        ChatCompletionRequest request = new ChatCompletionRequest(
                "auto", List.of(), false, 0.7, 100
        );

        ChatCompletionResponse expectedResponse =
                mock(ChatCompletionResponse.class);

        String explicitModelId = "openai/gpt-4.1-nano";

        when(modelRegistry.isSupportedModel(explicitModelId))
                .thenReturn(true);

        when(modelRegistry.getProviderForModel(explicitModelId))
                .thenReturn(Optional.of("mock"));

        when(mockProvider.getProviderName()).thenReturn("mock");

        when(mockProvider.supportsModel(explicitModelId))
                .thenReturn(true);

        when(mockProvider.createChatCompletion(
                request, explicitModelId
        )).thenReturn(expectedResponse);

        ChatCompletionResponse actualResponse =
                executionService.executeWithModel(request, explicitModelId);

        assertSame(expectedResponse, actualResponse);

        verify(mockProvider).createChatCompletion(
                request, explicitModelId
        );

        verify(modelRoutingService, never()).resolveModel(anyString());
    }

    // TEST 11: Explicit execution must reject unsupported models.
    @Test
    void shouldRejectUnsupportedExplicitModel() {

        ChatCompletionRequest request = new ChatCompletionRequest(
                "auto", List.of(), false, 0.7, 100
        );

        String unsupportedModelId = "unknown/model";

        when(modelRegistry.isSupportedModel(unsupportedModelId))
                .thenReturn(false);

        assertThrows(
                IllegalArgumentException.class,
                () -> executionService.executeWithModel(
                        request, unsupportedModelId
                )
        );

        verify(mockProvider, never())
                .createChatCompletion(any(), anyString());
    }

    // TEST 12: Explicit execution must reject aliases.
    @Test
    void shouldRejectAliasWhenExplicitModelIdIsRequired() {

        ChatCompletionRequest request = new ChatCompletionRequest(
                "auto", List.of(), false, 0.7, 100
        );

        when(modelRegistry.isSupportedModel("fast"))
                .thenReturn(true);

        when(modelRegistry.getProviderForModel("fast"))
                .thenReturn(Optional.empty());

        assertThrows(
                IllegalArgumentException.class,
                () -> executionService.executeWithModel(request, "fast")
        );

        verify(mockProvider, never())
                .createChatCompletion(any(), anyString());

        verify(modelRoutingService, never()).resolveModel(anyString());
    }
}
