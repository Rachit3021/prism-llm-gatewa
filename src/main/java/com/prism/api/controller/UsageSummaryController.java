
package com.prism.api.controller;

import com.prism.api.DTO.UsageSummaryResponse;
import com.prism.metering.UsageSummaryService;
import com.prism.persistence.entity.VirtualKey;
import com.prism.persistence.repository.ModelUsageSummaryProjection;

import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;

@RestController
@RequestMapping("/v1/usage")
public class UsageSummaryController {

    private final UsageSummaryService usageSummaryService;

    // Constructor injection: Spring provides the usage summary service.
    public UsageSummaryController(UsageSummaryService usageSummaryService) {
        this.usageSummaryService = usageSummaryService;
    }

    // Returns usage statistics for the authenticated virtual key.
    @GetMapping("/summary")
    public UsageSummaryResponse getUsageSummary(Authentication authentication) {

        // Retrieve the VirtualKey stored by our authentication filter.
        VirtualKey virtualKey = (VirtualKey) authentication.getPrincipal();

        // Fetch model-wise usage summaries for this virtual key.
        List<ModelUsageSummaryProjection> summaries =
                usageSummaryService.getUsageSummary(virtualKey.getId());

        // Calculate total input tokens across all models.
        long totalInputTokens = summaries.stream()
                .mapToLong(ModelUsageSummaryProjection::getTotalInputTokens)
                .sum();

        // Calculate total output tokens across all models.
        long totalOutputTokens = summaries.stream()
                .mapToLong(ModelUsageSummaryProjection::getTotalOutputTokens)
                .sum();

        // Calculate the total number of requests.
        long totalRequests = summaries.stream()
                .mapToLong(ModelUsageSummaryProjection::getRequestCount)
                .sum();

        // Calculate the total cost across all models.
        BigDecimal totalCostUsd = summaries.stream()
                .map(ModelUsageSummaryProjection::getTotalCostUsd)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        // Convert repository projections into API response objects.
        List<UsageSummaryResponse.ModelUsage> modelUsages =
                summaries.stream()
                        .map(summary -> new UsageSummaryResponse.ModelUsage(
                                summary.getModelId(),
                                summary.getTotalInputTokens(),
                                summary.getTotalOutputTokens(),
                                summary.getTotalCostUsd(),
                                summary.getRequestCount()
                        ))
                        .toList();

        // Return the complete usage summary.
        return new UsageSummaryResponse(
                totalRequests,
                totalInputTokens,
                totalOutputTokens,
                totalCostUsd,
                modelUsages
        );
    }
}
