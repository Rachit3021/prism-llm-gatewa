
package com.prism.service;

import com.prism.persistence.entity.Tenant;
import com.prism.persistence.repository.TenantRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class) // Enables Mockito in JUnit 5 tests
class TenantServiceTest {

    @Mock
    private TenantRepository tenantRepository; // Creates a fake repository

    @InjectMocks
    private TenantService tenantService; // Injects the fake repository into the service

    @Test
    void shouldCreateTenantSuccessfully() {

        // Arrange: Prepare valid tenant information
        String tenantName = "Acme Technologies";
        BigDecimal budget = new BigDecimal("100.00");

        // Create the tenant object that the repository should return
        Tenant savedTenant = new Tenant(tenantName, budget);

        // Tell Mockito what the repository should return when save() is called
        when(tenantRepository.save(any(Tenant.class))).thenReturn(savedTenant);

        // Act: Call the service method
        Tenant result = tenantService.createTenant(tenantName, budget);

        // Assert: Verify that the returned tenant is the expected object
        assertNotNull(result);
        assertEquals(tenantName, result.getName());
        assertEquals(budget, result.getMonthlyBudgetUsd());

        // Verify that the repository save method was called exactly once
        verify(tenantRepository, times(1)).save(any(Tenant.class));
    }

    @Test
    void shouldRejectEmptyTenantName() {

        // Act and Assert: An empty name must throw an exception
        assertThrows(
                IllegalArgumentException.class,
                () -> tenantService.createTenant(" ", new BigDecimal("100.00"))
        );

        // Verify that invalid input never reaches the database
        verifyNoInteractions(tenantRepository);
    }

    @Test
    void shouldRejectNullTenantName() {

        // Act and Assert: A null name must throw an exception
        assertThrows(
                IllegalArgumentException.class,
                () -> tenantService.createTenant(null, new BigDecimal("100.00"))
        );

        // Verify that the repository was not called
        verifyNoInteractions(tenantRepository);
    }

    @Test
    void shouldRejectNullBudget() {

        // Act and Assert: A missing budget must throw an exception
        assertThrows(
                IllegalArgumentException.class,
                () -> tenantService.createTenant("Acme Technologies", null)
        );

        // Verify that the repository was not called
        verifyNoInteractions(tenantRepository);
    }

    @Test
    void shouldRejectNegativeBudget() {

        // Act and Assert: A negative budget must throw an exception
        assertThrows(
                IllegalArgumentException.class,
                () -> tenantService.createTenant(
                        "Acme Technologies",
                        new BigDecimal("-10.00")
                )
        );

        // Verify that the repository was not called
        verifyNoInteractions(tenantRepository);
    }
}
