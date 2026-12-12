
package com.prism.persistence.repository;

import com.prism.persistence.entity.UsageRecord;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public interface UsageRecordRepository extends JpaRepository<UsageRecord, UUID> {

    // Find all usage records belonging to a particular virtual key.
    List<UsageRecord> findByVirtualKeyId(UUID virtualKeyId);

    // Calculate usage grouped by model for a particular virtual key.
    @Query("""
            SELECT
                ur.modelId AS modelId,
                SUM(ur.inputTokens) AS totalInputTokens,
                SUM(ur.outputTokens) AS totalOutputTokens,
                SUM(ur.costUsd) AS totalCostUsd,
                COUNT(ur) AS requestCount
            FROM UsageRecord ur
            WHERE ur.virtualKey.id = :virtualKeyId
            GROUP BY ur.modelId
            ORDER BY ur.modelId
            """)
    List<ModelUsageSummaryProjection> findModelUsageSummaryByVirtualKeyId(
            @Param("virtualKeyId") UUID virtualKeyId
    );

    // Calculate the total amount spent by one virtual key this month.
    @Query("""
            SELECT COALESCE(SUM(ur.costUsd), 0)
            FROM UsageRecord ur
            WHERE ur.virtualKey.id = :virtualKeyId
            AND ur.createdAt >= :monthStart
            """)
    BigDecimal getMonthlyCostByVirtualKeyId(
            @Param("virtualKeyId") UUID virtualKeyId,
            @Param("monthStart") OffsetDateTime monthStart
    );

    // Calculate total spending across every virtual key belonging to a tenant.
    @Query("""
            SELECT COALESCE(SUM(ur.costUsd), 0)
            FROM UsageRecord ur
            WHERE ur.virtualKey.tenant.id = :tenantId
            AND ur.createdAt >= :monthStart
            """)
    BigDecimal getMonthlyCostByTenantId(
            @Param("tenantId") UUID tenantId,
            @Param("monthStart") OffsetDateTime monthStart
    );

    // Calculate all monthly usage metrics across a tenant's virtual keys.
    @Query("""
            SELECT
                COUNT(ur) AS requestCount,
                COALESCE(SUM(ur.inputTokens), 0) AS totalInputTokens,
                COALESCE(SUM(ur.outputTokens), 0) AS totalOutputTokens,
                COALESCE(SUM(ur.costUsd), 0) AS totalCostUsd
            FROM UsageRecord ur
            WHERE ur.virtualKey.tenant.id = :tenantId
            AND ur.createdAt >= :monthStart
            """)
    TenantMonthlyUsageProjection getMonthlyUsageSummaryByTenantId(
            @Param("tenantId") UUID tenantId,
            @Param("monthStart") OffsetDateTime monthStart
    );

    // Calculate monthly usage grouped by model across all keys of a tenant.
    @Query("""
            SELECT
                ur.modelId AS modelId,
                SUM(ur.inputTokens) AS totalInputTokens,
                SUM(ur.outputTokens) AS totalOutputTokens,
                SUM(ur.costUsd) AS totalCostUsd,
                COUNT(ur) AS requestCount
            FROM UsageRecord ur
            WHERE ur.virtualKey.tenant.id = :tenantId
            AND ur.createdAt >= :monthStart
            GROUP BY ur.modelId
            ORDER BY ur.modelId
            """)
    List<ModelUsageSummaryProjection> findMonthlyModelUsageSummaryByTenantId(
            @Param("tenantId") UUID tenantId,
            @Param("monthStart") OffsetDateTime monthStart
    );
}
