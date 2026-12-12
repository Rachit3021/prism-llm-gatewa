package com.prism.metering;

import com.prism.persistence.entity.Tenant;
import com.prism.persistence.entity.VirtualKey;
import com.prism.persistence.repository.TenantRepository;
import com.prism.persistence.repository.VirtualKeyRepository;
import com.prism.persistence.repository.UsageRecordRepository;
import com.prism.persistence.repository.ModelUsageSummaryProjection;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.time.OffsetDateTime;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class UsageRecordIntegrationTest {

    @Autowired
    private TenantRepository tenantRepository;

    @Autowired
    private VirtualKeyRepository virtualKeyRepository;

    @Autowired
    private UsageRecordRepository usageRecordRepository;

    @Autowired
    private UsageRecordService usageRecordService;

    // Test 1: Verify that usage is saved and retrieved from PostgreSQL.
    @Test
    void shouldSaveAndRetrieveUsageRecordFromDatabase() {

        // Create and save a tenant.
        Tenant tenant = new Tenant(
                "Integration Test Tenant",
                new BigDecimal("100.00")
        );

        tenant = tenantRepository.save(tenant);

        // Create and save a virtual key for the tenant.
        VirtualKey virtualKey = new VirtualKey(
                tenant,
                "Integration Test Key",
                "test_key_hash",
                new BigDecimal("50.00"),
                100,
                null
        );

        virtualKey = virtualKeyRepository.save(virtualKey);

        // Record one GPT-5 Mini usage request.
        usageRecordService.recordUsage(
                virtualKey,
                "openai/gpt-5-mini",
                1000,
                500
        );

        // Retrieve the saved usage record using the virtual key ID.
        var records = usageRecordRepository.findByVirtualKeyId(
                virtualKey.getId()
        );

        // Verify that the record was saved correctly.
        assertEquals(1, records.size());

        var savedRecord = records.get(0);

        assertEquals("openai/gpt-5-mini", savedRecord.getModelId());
        assertEquals(1000, savedRecord.getInputTokens());
        assertEquals(500, savedRecord.getOutputTokens());

        // Expected cost: (1000 × 0.25 + 500 × 2.00) / 1,000,000
        assertEquals(
                0,
                new BigDecimal("0.00125").compareTo(savedRecord.getCostUsd())
        );

        assertNotNull(savedRecord.getCreatedAt());
    }

    // Test 2: Verify that usage summaries are grouped by model.
    @Test
    void shouldCalculateUsageSummaryGroupedByModel() {

        // Create and save a tenant.
        Tenant tenant = new Tenant(
                "Summary Test Tenant",
                new BigDecimal("100.00")
        );

        tenant = tenantRepository.save(tenant);

        // Create and save a virtual key.
        VirtualKey virtualKey = new VirtualKey(
                tenant,
                "Summary Test Key",
                "summary_test_key_hash",
                new BigDecimal("50.00"),
                100,
                null
        );

        virtualKey = virtualKeyRepository.save(virtualKey);

        // Record the first GPT-5 Mini request.
        usageRecordService.recordUsage(
                virtualKey,
                "openai/gpt-5-mini",
                1000,
                500
        );

        // Record the second GPT-5 Mini request.
        usageRecordService.recordUsage(
                virtualKey,
                "openai/gpt-5-mini",
                2000,
                1000
        );

        // Record one Gemini Flash request.
        usageRecordService.recordUsage(
                virtualKey,
                "google/gemini-2.5-flash",
                3000,
                1500
        );

        // Retrieve usage summaries grouped by model.
        List<ModelUsageSummaryProjection> summaries =
                usageRecordRepository.findModelUsageSummaryByVirtualKeyId(
                        virtualKey.getId()
                );

        // We used two different models, so two summary rows are expected.
        assertEquals(2, summaries.size());

        // Find the GPT-5 Mini summary.
        ModelUsageSummaryProjection gptSummary = summaries.stream()
                .filter(summary ->
                        summary.getModelId().equals("openai/gpt-5-mini"))
                .findFirst()
                .orElseThrow();

        // Verify GPT-5 Mini aggregated token counts and request count.
        assertEquals(3000L, gptSummary.getTotalInputTokens());
        assertEquals(1500L, gptSummary.getTotalOutputTokens());
        assertEquals(2L, gptSummary.getRequestCount());

        // Expected GPT-5 Mini cost:
        // Input: 3000 × $0.25 / 1,000,000 = $0.00075
        // Output: 1500 × $2.00 / 1,000,000 = $0.00300
        // Total = $0.00375
        assertEquals(
                0,
                new BigDecimal("0.00375").compareTo(
                        gptSummary.getTotalCostUsd()
                )
        );

        // Find the Gemini Flash summary.
        ModelUsageSummaryProjection geminiSummary = summaries.stream()
                .filter(summary ->
                        summary.getModelId().equals(
                                "google/gemini-2.5-flash"))
                .findFirst()
                .orElseThrow();

        // Verify Gemini Flash aggregated token counts and request count.
        assertEquals(3000L, geminiSummary.getTotalInputTokens());
        assertEquals(1500L, geminiSummary.getTotalOutputTokens());
        assertEquals(1L, geminiSummary.getRequestCount());

        // Expected Gemini Flash cost:
        // Input: 3000 × $0.30 / 1,000,000 = $0.00090
        // Output: 1500 × $2.50 / 1,000,000 = $0.00375
        // Total = $0.00465
        assertEquals(
                0,
                new BigDecimal("0.00465").compareTo(
                        geminiSummary.getTotalCostUsd()
                )
        );
    }

    @Test
    void shouldCalculateMonthlySpendingForVirtualKeyAndTenant() {

        // Create one tenant with a monthly budget.
        Tenant tenant = tenantRepository.save(
                new Tenant("Monthly Budget Test Tenant", new BigDecimal("100.00"))
        );

        // Create the first virtual key belonging to this tenant.
        VirtualKey firstKey = virtualKeyRepository.save(
                new VirtualKey(
                        tenant,
                        "Monthly Budget Key 1",
                        "monthly_budget_hash_1",
                        new BigDecimal("50.00"),
                        100,
                        null
                )
        );

        // Create a second virtual key belonging to the same tenant.
        VirtualKey secondKey = virtualKeyRepository.save(
                new VirtualKey(
                        tenant,
                        "Monthly Budget Key 2",
                        "monthly_budget_hash_2",
                        new BigDecimal("50.00"),
                        100,
                        null
                )
        );

        // Record two requests for the first virtual key.
        usageRecordService.recordUsage(
                firstKey, "openai/gpt-5-mini", 1000, 500
        );

        usageRecordService.recordUsage(
                firstKey, "openai/gpt-5-mini", 2000, 1000
        );

        // Record one request for the second virtual key.
        usageRecordService.recordUsage(
                secondKey, "google/gemini-2.5-flash", 3000, 1500
        );

        // Calculate the beginning of the current month.
        OffsetDateTime monthStart = OffsetDateTime.now()
                .withDayOfMonth(1)
                .toLocalDate()
                .atStartOfDay()
                .atOffset(OffsetDateTime.now().getOffset());

        // Calculate spending for the first virtual key only.
        BigDecimal firstKeyMonthlyCost =
                usageRecordRepository.getMonthlyCostByVirtualKeyId(
                        firstKey.getId(),
                        monthStart
                );

        // Calculate spending across both keys belonging to the tenant.
        BigDecimal tenantMonthlyCost =
                usageRecordRepository.getMonthlyCostByTenantId(
                        tenant.getId(),
                        monthStart
                );

        // The first key spent $0.00375.
        assertEquals(
                0,
                new BigDecimal("0.00375").compareTo(firstKeyMonthlyCost)
        );

        // Both keys together spent $0.00840.
        assertEquals(
                0,
                new BigDecimal("0.00840").compareTo(tenantMonthlyCost)
        );
    }

}
