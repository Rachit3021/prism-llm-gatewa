
package com.prism.metering;

import com.prism.persistence.entity.Tenant;
import com.prism.persistence.entity.VirtualKey;
import com.prism.persistence.repository.ModelUsageSummaryProjection;
import com.prism.persistence.repository.TenantMonthlyUsageProjection;
import com.prism.persistence.repository.TenantRepository;
import com.prism.persistence.repository.UsageRecordRepository;
import com.prism.persistence.repository.VirtualKeyRepository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class TenantMonthlyUsageIntegrationTest {

    @Autowired
    private TenantRepository tenantRepository;

    @Autowired
    private VirtualKeyRepository virtualKeyRepository;

    @Autowired
    private UsageRecordRepository usageRecordRepository;

    @Autowired
    private UsageRecordService usageRecordService;

    @Test
    void shouldAggregateMonthlyUsageAcrossTenantKeysAndExcludeOtherTenants() {

        // Arrange: create the tenant whose analytics we want to verify.
        Tenant tenant = tenantRepository.save(
                new Tenant("Analytics Test Tenant", new BigDecimal("100.00"))
        );

        // Create two virtual keys belonging to the same tenant.
        VirtualKey firstKey = virtualKeyRepository.save(
                new VirtualKey(
                        tenant, "Analytics Key 1", "analytics_hash_1",
                        new BigDecimal("50.00"), 100, null
                )
        );

        VirtualKey secondKey = virtualKeyRepository.save(
                new VirtualKey(
                        tenant, "Analytics Key 2", "analytics_hash_2",
                        new BigDecimal("50.00"), 100, null
                )
        );

        // Create a separate tenant to verify tenant isolation.
        Tenant otherTenant = tenantRepository.save(
                new Tenant("Other Analytics Tenant", new BigDecimal("100.00"))
        );

        VirtualKey otherKey = virtualKeyRepository.save(
                new VirtualKey(
                        otherTenant, "Other Tenant Key", "other_analytics_hash",
                        new BigDecimal("50.00"), 100, null
                )
        );

        // Record two requests through the first key.
        usageRecordService.recordUsage(
                firstKey, "openai/gpt-5-mini", 1000, 500
        );

        usageRecordService.recordUsage(
                firstKey, "openai/gpt-5-mini", 2000, 1000
        );

        // Record one request through the second key.
        usageRecordService.recordUsage(
                secondKey, "google/gemini-2.5-flash", 3000, 1500
        );

        // Record unrelated usage for the other tenant.
        usageRecordService.recordUsage(
                otherKey, "openai/gpt-5-mini", 9000, 4000
        );

        // Calculate the beginning of the current calendar month.
        OffsetDateTime now = OffsetDateTime.now();
        OffsetDateTime monthStart = now
                .withDayOfMonth(1)
                .toLocalDate()
                .atStartOfDay()
                .atOffset(now.getOffset());

        // Act: retrieve the tenant-wide monthly summary.
        TenantMonthlyUsageProjection summary =
                usageRecordRepository.getMonthlyUsageSummaryByTenantId(
                        tenant.getId(), monthStart
                );

        // Assert: only the first tenant's three requests are included.
        assertEquals(3L, summary.getRequestCount());
        assertEquals(6000L, summary.getTotalInputTokens());
        assertEquals(3000L, summary.getTotalOutputTokens());

        // Expected total: GPT-5 Mini $0.00375 + Gemini Flash $0.00465.
        assertEquals(
                0,
                new BigDecimal("0.00840").compareTo(summary.getTotalCostUsd())
        );

        // Act: retrieve the tenant's monthly usage grouped by model.
        List<ModelUsageSummaryProjection> modelSummaries =
                usageRecordRepository.findMonthlyModelUsageSummaryByTenantId(
                        tenant.getId(), monthStart
                );

        // Assert: two models were used by this tenant.
        assertEquals(2, modelSummaries.size());

        ModelUsageSummaryProjection gptSummary = modelSummaries.stream()
                .filter(item -> item.getModelId().equals("openai/gpt-5-mini"))
                .findFirst()
                .orElseThrow();

        assertEquals(2L, gptSummary.getRequestCount());
        assertEquals(3000L, gptSummary.getTotalInputTokens());
        assertEquals(1500L, gptSummary.getTotalOutputTokens());

        ModelUsageSummaryProjection geminiSummary = modelSummaries.stream()
                .filter(item -> item.getModelId().equals("google/gemini-2.5-flash"))
                .findFirst()
                .orElseThrow();

        assertEquals(1L, geminiSummary.getRequestCount());
        assertEquals(3000L, geminiSummary.getTotalInputTokens());
        assertEquals(1500L, geminiSummary.getTotalOutputTokens());
    }
}
