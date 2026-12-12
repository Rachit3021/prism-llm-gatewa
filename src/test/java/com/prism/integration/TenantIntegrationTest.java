
package com.prism.integration;

import com.prism.persistence.entity.Tenant;
import com.prism.persistence.repository.TenantRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class TenantIntegrationTest {

    // Inject the real repository managed by Spring
    @Autowired
    private TenantRepository tenantRepository;

    @Test
    void shouldSaveAndRetrieveTenantFromDatabase() {

        // Arrange: create a tenant with a name and monthly budget
        Tenant tenant = new Tenant(
                "Integration Test Tenant",
                new BigDecimal("500.00")
        );

        // Act: save the tenant in the actual PostgreSQL database
        Tenant savedTenant = tenantRepository.saveAndFlush(tenant);

        // Act: retrieve the tenant using its generated database ID
        Optional<Tenant> retrievedTenant =
                tenantRepository.findById(savedTenant.getId());

        // Assert: confirm that the tenant was successfully retrieved
        assertTrue(retrievedTenant.isPresent());

        // Assert: verify that the saved name is correct
        assertEquals(
                "Integration Test Tenant",
                retrievedTenant.get().getName()
        );

        // Assert: verify that the monthly budget is correct
        assertEquals(
                0,
                new BigDecimal("500.00")
                        .compareTo(retrievedTenant.get().getMonthlyBudgetUsd())
        );

        // Assert: verify that the tenant has the default ACTIVE status
        assertEquals("ACTIVE", retrievedTenant.get().getStatus());

        // Assert: verify that the database generated an ID
        assertNotNull(retrievedTenant.get().getId());
    }
}
