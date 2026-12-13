
package com.prism.integration;

import com.prism.persistence.entity.Tenant;
import com.prism.persistence.entity.VirtualKey;
import com.prism.persistence.repository.TenantRepository;
import com.prism.persistence.repository.VirtualKeyRepository;
import com.prism.security.VirtualKeyHasher;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class VirtualKeyIntegrationTest {

    // Inject the real Tenant repository managed by Spring
    @Autowired
    private TenantRepository tenantRepository;

    // Inject the real VirtualKey repository managed by Spring
    @Autowired
    private VirtualKeyRepository virtualKeyRepository;

    // Inject the real key hashing component
    @Autowired
    private VirtualKeyHasher virtualKeyHasher;

    @Test
    void shouldSaveAndRetrieveVirtualKeyFromDatabase() {

        // Arrange: create a tenant that will own this virtual key
        Tenant tenant = new Tenant(
                "Virtual Key Integration Tenant",
                new BigDecimal("500.00")
        );

        // Save the tenant first because the virtual key requires a valid tenant
        Tenant savedTenant = tenantRepository.saveAndFlush(tenant);

        // Arrange: generate a sample raw API key for this test
        String rawKey = "prism_test_integration_key";

        // Hash the raw key before storing it
        String keyHash = virtualKeyHasher.hash(rawKey);

        // Arrange: create a virtual key linked to the saved tenant
        VirtualKey virtualKey = new VirtualKey(
                savedTenant,
                "Integration Test Key",
                keyHash,
                new BigDecimal("100.00"),
                60,
                null
        );

        // Act: save the virtual key in PostgreSQL
        VirtualKey savedKey = virtualKeyRepository.saveAndFlush(virtualKey);

        // Act: retrieve the saved key using its database-generated ID
        Optional<VirtualKey> retrievedKey =
                virtualKeyRepository.findById(savedKey.getId());

        // Assert: verify that the virtual key exists
        assertTrue(retrievedKey.isPresent());

        // Assert: verify that the key name is correct
        assertEquals(
                "Integration Test Key",
                retrievedKey.get().getName()
        );

        // Assert: verify that only the hash was stored
        assertEquals(
                keyHash,
                retrievedKey.get().getKeyHash()
        );

        // Assert: verify that the original raw key was not stored
        assertNotEquals(
                rawKey,
                retrievedKey.get().getKeyHash()
        );

        // Assert: verify the monthly budget
        assertEquals(
                0,
                new BigDecimal("100.00")
                        .compareTo(retrievedKey.get().getMonthlyBudgetUsd())
        );

        // Assert: verify the RPM limit
        assertEquals(60, retrievedKey.get().getRpmLimit());

        // Assert: verify that the virtual key is active
        assertTrue(retrievedKey.get().isActive());

        // Assert: verify the tenant relationship
        assertEquals(
                savedTenant.getId(),
                retrievedKey.get().getTenant().getId()
        );

        // Assert: verify that the database generated an ID
        assertNotNull(retrievedKey.get().getId());
    }
}
