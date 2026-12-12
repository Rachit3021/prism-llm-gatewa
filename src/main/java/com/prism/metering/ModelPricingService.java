
package com.prism.metering;

import com.prism.orchestration.ModelPricingConfiguration;

import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class ModelPricingService {

    // Stores pricing information for quick lookup by model ID.
    private final Map<String, ModelPricingConfiguration.ModelPricing>
            pricingByModel;

    // Constructor injection: Spring provides the pricing configuration.
    public ModelPricingService(ModelPricingConfiguration configuration) {

        // Validate that the configuration exists.
        if (configuration == null) {
            throw new IllegalArgumentException(
                    "Model pricing configuration cannot be null"
            );
        }

        // Validate that the model list exists and is not empty.
        if (configuration.models() == null
                || configuration.models().isEmpty()) {

            throw new IllegalArgumentException(
                    "Model pricing configuration must contain at least one model"
            );
        }

        // Validate every pricing entry.
        for (ModelPricingConfiguration.ModelPricing pricing
                : configuration.models()) {

            // Reject null model entries.
            if (pricing == null) {
                throw new IllegalArgumentException(
                        "Model pricing entry cannot be null"
                );
            }

            // Reject missing or blank model IDs.
            if (pricing.id() == null || pricing.id().isBlank()) {
                throw new IllegalArgumentException(
                        "Model ID cannot be null or blank"
                );
            }

            // Reject missing input pricing.
            if (pricing.inputPricePerMillion() == null) {
                throw new IllegalArgumentException(
                        "Input price cannot be null for model: "
                                + pricing.id()
                );
            }

            // Reject missing output pricing.
            if (pricing.outputPricePerMillion() == null) {
                throw new IllegalArgumentException(
                        "Output price cannot be null for model: "
                                + pricing.id()
                );
            }

            // Prices cannot be negative.
            if (pricing.inputPricePerMillion().compareTo(BigDecimal.ZERO) < 0
                    || pricing.outputPricePerMillion()
                    .compareTo(BigDecimal.ZERO) < 0) {

                throw new IllegalArgumentException(
                        "Model prices cannot be negative: "
                                + pricing.id()
                );
            }
        }

        // Convert the validated list into an immutable map.
        // Duplicate model IDs are rejected automatically.
        this.pricingByModel = configuration.models()
                .stream()
                .collect(Collectors.toUnmodifiableMap(
                        ModelPricingConfiguration.ModelPricing::id,
                        Function.identity()
                ));
    }

    // Calculates the cost of input and output tokens for a model.
    public BigDecimal calculateCost(
            String modelId,
            long inputTokens,
            long outputTokens
    ) {

        // Validate the requested model ID.
        if (modelId == null || modelId.isBlank()) {
            throw new IllegalArgumentException(
                    "Model ID cannot be null or blank"
            );
        }

        // Reject negative token counts.
        if (inputTokens < 0 || outputTokens < 0) {
            throw new IllegalArgumentException(
                    "Token counts cannot be negative"
            );
        }

        // Retrieve pricing information for the requested model.
        ModelPricingConfiguration.ModelPricing pricing =
                pricingByModel.get(modelId);

        // Reject models without configured pricing.
        if (pricing == null) {
            throw new IllegalArgumentException(
                    "Pricing not configured for model: " + modelId
            );
        }

        // One million tokens is the pricing unit.
        BigDecimal oneMillion = new BigDecimal("1000000");

        // Calculate input token cost.
        BigDecimal inputCost = BigDecimal.valueOf(inputTokens)
                .multiply(pricing.inputPricePerMillion())
                .divide(oneMillion, 12, RoundingMode.HALF_UP);

        // Calculate output token cost.
        BigDecimal outputCost = BigDecimal.valueOf(outputTokens)
                .multiply(pricing.outputPricePerMillion())
                .divide(oneMillion, 12, RoundingMode.HALF_UP);

        // Return the combined cost.
        return inputCost.add(outputCost);
    }
}
