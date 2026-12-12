
package com.prism.metering;

import com.prism.orchestration.ModelPricingConfiguration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

// Unit tests for ModelPricingService.
class ModelPricingServiceTest {

    // Service instance being tested.
    private ModelPricingService pricingService;

    // Create a fresh pricing service before every test.
    @BeforeEach
    void setUp() {

        // Create test pricing configuration containing two models.
        ModelPricingConfiguration configuration =
                new ModelPricingConfiguration(List.of(

                        // GPT-5 Mini pricing.
                        new ModelPricingConfiguration.ModelPricing(
                                "openai/gpt-5-mini",
                                "openrouter",
                                new BigDecimal("0.25"),
                                new BigDecimal("2.00")
                        ),

                        // GPT-5 pricing.
                        new ModelPricingConfiguration.ModelPricing(
                                "openai/gpt-5",
                                "openrouter",
                                new BigDecimal("1.25"),
                                new BigDecimal("10.00")
                        )
                ));

        // Initialize the service with our test configuration.
        pricingService = new ModelPricingService(configuration);
    }

    // TEST 1: Verify combined input and output cost.
    @Test
    void shouldCalculateCorrectCost() {

        BigDecimal cost = pricingService.calculateCost(
                "openai/gpt-5-mini",
                1000,
                500
        );

        // Input: 1000 * 0.25 / 1,000,000 = 0.00025
        // Output: 500 * 2.00 / 1,000,000 = 0.00100
        // Total = 0.00125 USD.
        assertEquals(
                0,
                new BigDecimal("0.001250000000").compareTo(cost)
        );
    }

    // TEST 2: Verify pricing for a different model.
    @Test
    void shouldCalculateCorrectCostForGpt5() {

        BigDecimal cost = pricingService.calculateCost(
                "openai/gpt-5",
                1000,
                500
        );

        // Input: 1000 * 1.25 / 1,000,000 = 0.00125
        // Output: 500 * 10.00 / 1,000,000 = 0.00500
        // Total = 0.00625 USD.
        assertEquals(
                0,
                new BigDecimal("0.006250000000").compareTo(cost)
        );
    }

    // TEST 3: Zero input and output tokens should produce zero cost.
    @Test
    void shouldReturnZeroCostForZeroTokens() {

        BigDecimal cost = pricingService.calculateCost(
                "openai/gpt-5-mini",
                0,
                0
        );

        assertEquals(
                0,
                BigDecimal.ZERO.compareTo(cost)
        );
    }

    // TEST 4: Zero input tokens should only charge output tokens.
    @Test
    void shouldCalculateCostWhenInputTokensAreZero() {

        BigDecimal cost = pricingService.calculateCost(
                "openai/gpt-5-mini",
                0,
                500
        );

        // 500 * 2.00 / 1,000,000 = 0.001 USD.
        assertEquals(
                0,
                new BigDecimal("0.001000000000").compareTo(cost)
        );
    }

    // TEST 5: Zero output tokens should only charge input tokens.
    @Test
    void shouldCalculateCostWhenOutputTokensAreZero() {

        BigDecimal cost = pricingService.calculateCost(
                "openai/gpt-5-mini",
                1000,
                0
        );

        // 1000 * 0.25 / 1,000,000 = 0.00025 USD.
        assertEquals(
                0,
                new BigDecimal("0.000250000000").compareTo(cost)
        );
    }

    // TEST 6: Unknown model should be rejected.
    @Test
    void shouldRejectUnknownModel() {

        assertThrows(
                IllegalArgumentException.class,
                () -> pricingService.calculateCost(
                        "unknown-model",
                        1000,
                        500
                )
        );
    }

    // TEST 7: Negative input tokens should be rejected.
    @Test
    void shouldRejectNegativeInputTokens() {

        assertThrows(
                IllegalArgumentException.class,
                () -> pricingService.calculateCost(
                        "openai/gpt-5-mini",
                        -100,
                        500
                )
        );
    }

    // TEST 8: Negative output tokens should be rejected.
    @Test
    void shouldRejectNegativeOutputTokens() {

        assertThrows(
                IllegalArgumentException.class,
                () -> pricingService.calculateCost(
                        "openai/gpt-5-mini",
                        1000,
                        -500
                )
        );
    }


    // TEST 9: Reject null pricing configuration.
    @Test
    void shouldRejectNullConfiguration() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new ModelPricingService(null)
        );
    }

    // TEST 10: Reject an empty model pricing list.
    @Test
    void shouldRejectEmptyModelPricingList() {

        ModelPricingConfiguration configuration =
                new ModelPricingConfiguration(List.of());

        assertThrows(
                IllegalArgumentException.class,
                () -> new ModelPricingService(configuration)
        );
    }

    // TEST 11: Reject a null model ID.
    @Test
    void shouldRejectNullModelId() {

        ModelPricingConfiguration configuration =
                new ModelPricingConfiguration(List.of(
                        new ModelPricingConfiguration.ModelPricing(
                                null,
                                "openrouter",
                                new BigDecimal("0.25"),
                                new BigDecimal("2.00")
                        )
                ));

        assertThrows(
                IllegalArgumentException.class,
                () -> new ModelPricingService(configuration)
        );
    }

    // TEST 12: Reject a blank model ID.
    @Test
    void shouldRejectBlankModelId() {

        ModelPricingConfiguration configuration =
                new ModelPricingConfiguration(List.of(
                        new ModelPricingConfiguration.ModelPricing(
                                " ",
                                "openrouter",
                                new BigDecimal("0.25"),
                                new BigDecimal("2.00")
                        )
                ));

        assertThrows(
                IllegalArgumentException.class,
                () -> new ModelPricingService(configuration)
        );
    }

    // TEST 13: Reject missing input price.
    @Test
    void shouldRejectNullInputPrice() {

        ModelPricingConfiguration configuration =
                new ModelPricingConfiguration(List.of(
                        new ModelPricingConfiguration.ModelPricing(
                                "openai/gpt-5-mini",
                                "openrouter",
                                null,
                                new BigDecimal("2.00")
                        )
                ));

        assertThrows(
                IllegalArgumentException.class,
                () -> new ModelPricingService(configuration)
        );
    }

    // TEST 14: Reject missing output price.
    @Test
    void shouldRejectNullOutputPrice() {

        ModelPricingConfiguration configuration =
                new ModelPricingConfiguration(List.of(
                        new ModelPricingConfiguration.ModelPricing(
                                "openai/gpt-5-mini",
                                "openrouter",
                                new BigDecimal("0.25"),
                                null
                        )
                ));

        assertThrows(
                IllegalArgumentException.class,
                () -> new ModelPricingService(configuration)
        );
    }

    // TEST 15: Reject negative input pricing.
    @Test
    void shouldRejectNegativeInputPrice() {

        ModelPricingConfiguration configuration =
                new ModelPricingConfiguration(List.of(
                        new ModelPricingConfiguration.ModelPricing(
                                "openai/gpt-5-mini",
                                "openrouter",
                                new BigDecimal("-0.25"),
                                new BigDecimal("2.00")
                        )
                ));

        assertThrows(
                IllegalArgumentException.class,
                () -> new ModelPricingService(configuration)
        );
    }

    // TEST 16: Reject negative output pricing.
    @Test
    void shouldRejectNegativeOutputPrice() {

        ModelPricingConfiguration configuration =
                new ModelPricingConfiguration(List.of(
                        new ModelPricingConfiguration.ModelPricing(
                                "openai/gpt-5-mini",
                                "openrouter",
                                new BigDecimal("0.25"),
                                new BigDecimal("-2.00")
                        )
                ));

        assertThrows(
                IllegalArgumentException.class,
                () -> new ModelPricingService(configuration)
        );
    }

    // TEST 17: Reject duplicate model IDs.
    @Test
    void shouldRejectDuplicateModelIds() {

        ModelPricingConfiguration configuration =
                new ModelPricingConfiguration(List.of(

                        new ModelPricingConfiguration.ModelPricing(
                                "openai/gpt-5-mini",
                                "openrouter",
                                new BigDecimal("0.25"),
                                new BigDecimal("2.00")
                        ),

                        new ModelPricingConfiguration.ModelPricing(
                                "openai/gpt-5-mini",
                                "openrouter",
                                new BigDecimal("0.50"),
                                new BigDecimal("3.00")
                        )
                ));

        assertThrows(
                IllegalStateException.class,
                () -> new ModelPricingService(configuration)
        );
    }

    // TEST 18: Reject null model entries.
    @Test
    void shouldRejectNullModelEntry() {

        ModelPricingConfiguration configuration =
                new ModelPricingConfiguration(
                        java.util.Arrays.asList((ModelPricingConfiguration.ModelPricing) null)
                );

        assertThrows(
                IllegalArgumentException.class,
                () -> new ModelPricingService(configuration)
        );
    }

    // TEST 19: Reject null model ID during cost calculation.
    @Test
    void shouldRejectNullModelIdDuringCalculation() {

        assertThrows(
                IllegalArgumentException.class,
                () -> pricingService.calculateCost(
                        null,
                        1000,
                        500
                )
        );
    }

}
