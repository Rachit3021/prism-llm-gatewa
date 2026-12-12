
package com.prism.api.DTO;

import java.math.BigDecimal;
import java.util.List;

public record UsageSummaryResponse(

        // Total number of requests made using this virtual key.
        long totalRequests,

        // Total input tokens consumed.
        long totalInputTokens,

        // Total output tokens generated.
        long totalOutputTokens,

        // Total cost across all models.
        BigDecimal totalCostUsd,

        // Individual usage breakdown for each model.
        List<ModelUsage> models

) {

    // Represents usage statistics for one model.
    public record ModelUsage(
            String modelId,
            long totalInputTokens,
            long totalOutputTokens,
            BigDecimal totalCostUsd,
            long requestCount
    ) {
    }
}
