
package com.prism.orchestration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

// Unit tests for ModelRegistry
class ModelRegistryTest {

    // Registry instance being tested
    private ModelRegistry modelRegistry;

    // Create a fresh registry before every test
    @BeforeEach
    void setUp() {

        // Create pricing configuration similar to model_pricing.json
        ModelPricingConfiguration configuration =
                new ModelPricingConfiguration(List.of(

                        // First supported provider model
                        new ModelPricingConfiguration.ModelPricing(
                                "openai/gpt-5-mini",
                                "openrouter",
                                new BigDecimal("0.25"),
                                new BigDecimal("2.00")
                        ),

                        // Second supported provider model
                        new ModelPricingConfiguration.ModelPricing(
                                "openai/gpt-5",
                                "openrouter",
                                new BigDecimal("1.25"),
                                new BigDecimal("10.00")
                        ),

                        // Third supported provider model
                        new ModelPricingConfiguration.ModelPricing(
                                "openai/gpt-4.1-nano",
                                "openrouter",
                                new BigDecimal("0.10"),
                                new BigDecimal("0.40")
                        ),

                        // Fourth supported provider model
                        new ModelPricingConfiguration.ModelPricing(
                                "google/gemini-2.5-flash",
                                "openrouter",
                                new BigDecimal("0.30"),
                                new BigDecimal("2.50")
                        )
                ));

        // Pass configuration into the registry
        modelRegistry = new ModelRegistry(configuration);
    }

    // TEST 1: The fast alias should be supported
    @Test
    void shouldAcceptFastAlias() {
        assertTrue(modelRegistry.isSupportedModel("fast"));
    }

    // TEST 2: The smart alias should be supported
    @Test
    void shouldAcceptSmartAlias() {
        assertTrue(modelRegistry.isSupportedModel("smart"));
    }

    // TEST 3: The auto alias should be supported
    @Test
    void shouldAcceptAutoAlias() {
        assertTrue(modelRegistry.isSupportedModel("auto"));
    }

    // TEST 4: An unknown model name should be rejected
    @Test
    void shouldRejectUnknownAlias() {
        assertFalse(modelRegistry.isSupportedModel("unknown-model"));
    }

    // TEST 5: A null model name should be rejected
    @Test
    void shouldRejectNullAlias() {
        assertFalse(modelRegistry.isSupportedModel(null));
    }

    // TEST 6: A blank model name should be rejected
    @Test
    void shouldRejectBlankAlias() {
        assertFalse(modelRegistry.isSupportedModel(" "));
    }

    // TEST 7: OpenAI GPT-5 Mini should be supported
    @Test
    void shouldAcceptOpenAIGpt5Mini() {
        assertTrue(modelRegistry.isSupportedModel("openai/gpt-5-mini"));
    }

    // TEST 8: OpenAI GPT-5 should be supported
    @Test
    void shouldAcceptOpenAIGpt5() {
        assertTrue(modelRegistry.isSupportedModel("openai/gpt-5"));
    }

    // TEST 9: OpenAI GPT-4.1 Nano should be supported
    @Test
    void shouldAcceptOpenAIGpt41Nano() {
        assertTrue(modelRegistry.isSupportedModel("openai/gpt-4.1-nano"));
    }

    // TEST 10: Google Gemini Flash should be supported
    @Test
    void shouldAcceptGoogleGeminiFlash() {
        assertTrue(modelRegistry.isSupportedModel("google/gemini-2.5-flash"));
    }
}
