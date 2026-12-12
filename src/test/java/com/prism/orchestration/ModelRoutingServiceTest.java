
package com.prism.orchestration;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

// Tests model alias resolution and model validation.
class ModelRoutingServiceTest {

    // Mock the registry to isolate routing logic.
    private final ModelRegistry modelRegistry = mock(ModelRegistry.class);

    // Create the service using the mocked registry.
    private final ModelRoutingService routingService =
            new ModelRoutingService(modelRegistry);

    // TEST 1: Fast alias should resolve to GPT-5 Mini.
    @Test
    void shouldResolveFastAlias() {

        when(modelRegistry.isSupportedModel("openai/gpt-5-mini"))
                .thenReturn(true);

        String result = routingService.resolveModel("fast");

        assertEquals("openai/gpt-5-mini", result);
    }

    // TEST 2: Smart alias should resolve to GPT-5.
    @Test
    void shouldResolveSmartAlias() {

        when(modelRegistry.isSupportedModel("openai/gpt-5"))
                .thenReturn(true);

        String result = routingService.resolveModel("smart");

        assertEquals("openai/gpt-5", result);
    }

    // TEST 3: Auto alias should use the temporary default model.
    @Test
    void shouldResolveAutoAlias() {

        when(modelRegistry.isSupportedModel("openai/gpt-5-mini"))
                .thenReturn(true);

        String result = routingService.resolveModel("auto");

        assertEquals("openai/gpt-5-mini", result);
    }

    // TEST 4: Explicit provider model IDs should remain unchanged.
    @Test
    void shouldPreserveExplicitModelId() {

        when(modelRegistry.isSupportedModel("google/gemini-2.5-flash"))
                .thenReturn(true);

        String result =
                routingService.resolveModel("google/gemini-2.5-flash");

        assertEquals("google/gemini-2.5-flash", result);
    }

    // TEST 5: Unsupported models should be rejected.
    @Test
    void shouldRejectUnsupportedModel() {

        when(modelRegistry.isSupportedModel("unknown-model"))
                .thenReturn(false);

        assertThrows(
                IllegalArgumentException.class,
                () -> routingService.resolveModel("unknown-model")
        );
    }

    // TEST 6: Null model names should be rejected.
    @Test
    void shouldRejectNullModel() {

        assertThrows(
                IllegalArgumentException.class,
                () -> routingService.resolveModel(null)
        );

        verifyNoInteractions(modelRegistry);
    }

    // TEST 7: Blank model names should be rejected.
    @Test
    void shouldRejectBlankModel() {

        assertThrows(
                IllegalArgumentException.class,
                () -> routingService.resolveModel("  ")
        );

        verifyNoInteractions(modelRegistry);
    }
}
