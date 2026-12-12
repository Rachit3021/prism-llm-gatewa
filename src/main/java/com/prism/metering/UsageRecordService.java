
package com.prism.metering;

import com.prism.persistence.entity.UsageRecord;
import com.prism.persistence.entity.VirtualKey;
import com.prism.persistence.repository.ModelUsageSummaryProjection;
import com.prism.persistence.repository.TenantMonthlyUsageProjection;
import com.prism.persistence.repository.UsageRecordRepository;

import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

@Service
public class UsageRecordService {

    private final UsageRecordRepository usageRecordRepository;
    private final ModelPricingService modelPricingService;

    // Constructor injection.
    public UsageRecordService(
            UsageRecordRepository usageRecordRepository,
            ModelPricingService modelPricingService
    ) {
        this.usageRecordRepository = usageRecordRepository;
        this.modelPricingService = modelPricingService;
    }

    // Calculates request cost and saves usage details.
    public UsageRecord recordUsage(
            VirtualKey virtualKey,
            String modelId,
            long inputTokens,
            long outputTokens
    ) {

        // Calculate cost using the configured model pricing.
        BigDecimal costUsd = modelPricingService.calculateCost(
                modelId,
                inputTokens,
                outputTokens
        );

        // Create a usage record.
        UsageRecord usageRecord = new UsageRecord(
                virtualKey,
                modelId,
                inputTokens,
                outputTokens,
                costUsd
        );

        // Save the usage record in PostgreSQL.
        return usageRecordRepository.save(usageRecord);
    }

    // Returns current month's total usage for a tenant.
    public TenantMonthlyUsageProjection getCurrentMonthUsageSummary(
            UUID tenantId
    ) {

        // Calculate the beginning of the current UTC month.
        OffsetDateTime monthStart = getCurrentMonthStart();

        // Retrieve usage across all virtual keys belonging to the tenant.
        return usageRecordRepository.getMonthlyUsageSummaryByTenantId(
                tenantId,
                monthStart
        );
    }

    // Returns current month's usage grouped by model for a tenant.
    public List<ModelUsageSummaryProjection> getCurrentMonthModelUsageSummary(
            UUID tenantId
    ) {

        // Calculate the beginning of the current UTC month.
        OffsetDateTime monthStart = getCurrentMonthStart();

        // Retrieve model-wise usage across all tenant virtual keys.
        return usageRecordRepository.findMonthlyModelUsageSummaryByTenantId(
                tenantId,
                monthStart
        );
    }

    // Calculates midnight UTC on the first day of the current month.
    private OffsetDateTime getCurrentMonthStart() {

        return YearMonth.now(ZoneOffset.UTC)
                .atDay(1)
                .atStartOfDay()
                .atOffset(ZoneOffset.UTC);
    }
}
