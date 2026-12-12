
package com.prism.orchestration;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.util.List;

// Represents the complete model_pricing.json configuration
public record ModelPricingConfiguration(

        // Stores the list of configured models
        List<ModelPricing> models

) {

    // Represents the pricing information for one provider model
    public record ModelPricing(

            // Maps the JSON "id" field to the Java model ID
            String id,

            // Maps the JSON "provider" field
            String provider,

            // Maps the snake_case JSON field to Java camelCase
            @JsonProperty("input_price_per_million")
            BigDecimal inputPricePerMillion,

            // Maps the output token price from JSON
            @JsonProperty("output_price_per_million")
            BigDecimal outputPricePerMillion

    ) {
    }
}
