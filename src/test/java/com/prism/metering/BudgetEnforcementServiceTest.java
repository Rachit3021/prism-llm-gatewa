
package com.prism.metering;

import com.prism.persistence.entity.Tenant;
import com.prism.persistence.entity.VirtualKey;
import com.prism.persistence.repository.UsageRecordRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

// Unit tests for monthly budget enforcement.
class BudgetEnforcementServiceTest {

    private UsageRecordRepository usageRecordRepository;

    private BudgetEnforcementService budgetEnforcementService;

    private Tenant tenant;

    private VirtualKey virtualKey;

    // Assign real UUID values without requiring database persistence.
    private final UUID tenantId = UUID.randomUUID();

    private final UUID virtualKeyId = UUID.randomUUID();

    @BeforeEach
    void setUp() {

        // Create a mock repository.
        usageRecordRepository = mock(UsageRecordRepository.class);

        // Create the service with the mock repository.
        budgetEnforcementService =
                new BudgetEnforcementService(usageRecordRepository);

        // Mock the tenant entity.
        tenant = mock(Tenant.class);

        // Mock the virtual key entity.
        virtualKey = mock(VirtualKey.class);

        // Configure the tenant's ID and monthly budget.
        when(tenant.getId()).thenReturn(tenantId);

        when(tenant.getMonthlyBudgetUsd())
                .thenReturn(new BigDecimal("100.00"));

        // Configure the virtual key's ID, tenant and budget.
        when(virtualKey.getId()).thenReturn(virtualKeyId);

        when(virtualKey.getTenant()).thenReturn(tenant);

        when(virtualKey.getMonthlyBudgetUsd())
                .thenReturn(new BigDecimal("50.00"));
    }

    // --------------------------------------------------
    // Test 1: Allow request when both budgets are within limits.
    // --------------------------------------------------

    @Test
    void shouldAllowRequestWhenBothBudgetsAreWithinLimit() {

        when(usageRecordRepository.getMonthlyCostByVirtualKeyId(
                eq(virtualKeyId), any()
        )).thenReturn(new BigDecimal("20.00"));

        when(usageRecordRepository.getMonthlyCostByTenantId(
                eq(tenantId), any()
        )).thenReturn(new BigDecimal("70.00"));

        assertDoesNotThrow(
                () -> budgetEnforcementService.checkBudget(virtualKey)
        );

        verify(usageRecordRepository, times(1))
                .getMonthlyCostByVirtualKeyId(eq(virtualKeyId), any());

        verify(usageRecordRepository, times(1))
                .getMonthlyCostByTenantId(eq(tenantId), any());
    }

    // --------------------------------------------------
    // Test 2: Reject request when virtual-key budget is reached.
    // --------------------------------------------------

    @Test
    void shouldRejectRequestWhenVirtualKeyBudgetIsReached() {

        when(usageRecordRepository.getMonthlyCostByVirtualKeyId(
                eq(virtualKeyId), any()
        )).thenReturn(new BigDecimal("50.00"));

        when(usageRecordRepository.getMonthlyCostByTenantId(
                eq(tenantId), any()
        )).thenReturn(new BigDecimal("70.00"));

        assertThrows(
                BudgetExceededException.class,
                () -> budgetEnforcementService.checkBudget(virtualKey)
        );
    }

    // --------------------------------------------------
    // Test 3: Reject request when tenant budget is reached.
    // --------------------------------------------------

    @Test
    void shouldRejectRequestWhenTenantBudgetIsReached() {

        when(usageRecordRepository.getMonthlyCostByVirtualKeyId(
                eq(virtualKeyId), any()
        )).thenReturn(new BigDecimal("20.00"));

        when(usageRecordRepository.getMonthlyCostByTenantId(
                eq(tenantId), any()
        )).thenReturn(new BigDecimal("100.00"));

        assertThrows(
                BudgetExceededException.class,
                () -> budgetEnforcementService.checkBudget(virtualKey)
        );
    }

    // --------------------------------------------------
    // Test 4: Reject request when virtual key is null.
    // --------------------------------------------------

    @Test
    void shouldRejectNullVirtualKey() {

        assertThrows(
                IllegalArgumentException.class,
                () -> budgetEnforcementService.checkBudget(null)
        );

        // No database access should occur.
        verifyNoInteractions(usageRecordRepository);
    }

    // --------------------------------------------------
    // Test 5: Reject request when virtual key has no tenant.
    // --------------------------------------------------

    @Test
    void shouldRejectVirtualKeyWithoutTenant() {

        when(virtualKey.getTenant()).thenReturn(null);

        assertThrows(
                IllegalArgumentException.class,
                () -> budgetEnforcementService.checkBudget(virtualKey)
        );

        // No database access should occur.
        verifyNoInteractions(usageRecordRepository);
    }

    // --------------------------------------------------
    // Test 6: Allow request when monthly spending is zero.
    // --------------------------------------------------

    @Test
    void shouldAllowRequestWhenMonthlySpendingIsZero() {

        when(usageRecordRepository.getMonthlyCostByVirtualKeyId(
                eq(virtualKeyId), any()
        )).thenReturn(BigDecimal.ZERO);

        when(usageRecordRepository.getMonthlyCostByTenantId(
                eq(tenantId), any()
        )).thenReturn(BigDecimal.ZERO);

        assertDoesNotThrow(
                () -> budgetEnforcementService.checkBudget(virtualKey)
        );
    }

    // --------------------------------------------------
    // Test 7: Allow request when budgets are not configured.
    // --------------------------------------------------

    @Test
    void shouldAllowRequestWhenBudgetsAreNotConfigured() {

        when(virtualKey.getMonthlyBudgetUsd()).thenReturn(null);

        when(tenant.getMonthlyBudgetUsd()).thenReturn(null);

        when(usageRecordRepository.getMonthlyCostByVirtualKeyId(
                eq(virtualKeyId), any()
        )).thenReturn(new BigDecimal("500.00"));

        when(usageRecordRepository.getMonthlyCostByTenantId(
                eq(tenantId), any()
        )).thenReturn(new BigDecimal("1000.00"));

        assertDoesNotThrow(
                () -> budgetEnforcementService.checkBudget(virtualKey)
        );
    }
}
