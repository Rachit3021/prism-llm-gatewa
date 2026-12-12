
package com.prism.metering;

import com.prism.persistence.entity.Tenant;
import com.prism.persistence.entity.VirtualKey;
import com.prism.persistence.repository.UsageRecordRepository;

import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneOffset;

@Service
public class BudgetEnforcementService {

    private final UsageRecordRepository usageRecordRepository;

    // Constructor injection.
    public BudgetEnforcementService(
            UsageRecordRepository usageRecordRepository
    ) {
        this.usageRecordRepository = usageRecordRepository;
    }

    // Checks whether the virtual key and tenant have exceeded their budgets.
    public void checkBudget(VirtualKey virtualKey) {

        // Validate the virtual key.
        if (virtualKey == null) {
            throw new IllegalArgumentException(
                    "Virtual key cannot be null"
            );
        }

        // Retrieve the tenant associated with the virtual key.
        Tenant tenant = virtualKey.getTenant();

        // A virtual key must belong to a tenant.
        if (tenant == null) {
            throw new IllegalArgumentException(
                    "Tenant cannot be null"
            );
        }

        // Calculate the beginning of the current UTC month.
        OffsetDateTime monthStart = YearMonth.now(ZoneOffset.UTC)
                .atDay(1)
                .atStartOfDay()
                .atOffset(ZoneOffset.UTC);

        // Retrieve current monthly spending for this virtual key.
        BigDecimal keyMonthlyCost =
                usageRecordRepository.getMonthlyCostByVirtualKeyId(
                        virtualKey.getId(),
                        monthStart
                );

        // Retrieve current monthly spending for the entire tenant.
        BigDecimal tenantMonthlyCost =
                usageRecordRepository.getMonthlyCostByTenantId(
                        tenant.getId(),
                        monthStart
                );

        // Retrieve configured monthly budgets.
        BigDecimal keyBudget = virtualKey.getMonthlyBudgetUsd();
        BigDecimal tenantBudget = tenant.getMonthlyBudgetUsd();

        // Reject requests when the virtual key reaches its budget.
        if (keyBudget != null
                && keyMonthlyCost.compareTo(keyBudget) >= 0) {

            throw new BudgetExceededException(
                    "Virtual key monthly budget has been exceeded"
            );
        }

        // Reject requests when the tenant reaches its budget.
        if (tenantBudget != null
                && tenantMonthlyCost.compareTo(tenantBudget) >= 0) {

            throw new BudgetExceededException(
                    "Tenant monthly budget has been exceeded"
            );
        }
    }
}
