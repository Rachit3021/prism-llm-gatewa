
package com.prism.integration;

import com.prism.persistence.entity.Tenant;
import com.prism.persistence.entity.VirtualKey;
import com.prism.persistence.repository.TenantRepository;
import com.prism.persistence.repository.VirtualKeyRepository;
import com.prism.security.VirtualKeyAuthenticationService;
import com.prism.service.VirtualKeyService;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class VirtualKeyAuthenticationIntegrationTest {

    // Inject the actual tenant repository.
    @Autowired
    private TenantRepository tenantRepository;

    // Inject the actual virtual key repository.
    @Autowired
    private VirtualKeyRepository virtualKeyRepository;

    // Inject the service that creates virtual API keys.
    @Autowired
    private VirtualKeyService virtualKeyService;

    // Inject the real authentication service.
    @Autowired
    private VirtualKeyAuthenticationService authenticationService;

    @Test
    void shouldAuthenticateNewlyCreatedVirtualKey() {

        // Arrange: record how many virtual keys already exist.
        // This makes the test independent of existing database records.
        long initialVirtualKeyCount = virtualKeyRepository.count();

        // Arrange: create an active tenant.
        Tenant tenant = new Tenant(
                "Authentication Integration Tenant",
                new BigDecimal("500.00")
        );

        // Save the tenant in PostgreSQL.
        Tenant savedTenant = tenantRepository.saveAndFlush(tenant);

        // Act: create a virtual key using the actual service.
        VirtualKeyService.CreatedVirtualKey result =
                virtualKeyService.createVirtualKey(
                        savedTenant,
                        "Authentication Test Key",
                        new BigDecimal("100.00"),
                        60,
                        null
                );

        // Retrieve the original API key shown only during creation.
        String rawKey = result.rawKey();

        // Assert: confirm that the original key has the Prism prefix.
        assertTrue(rawKey.startsWith("prism_"));

        // Act: authenticate using the original API key.
        Optional<VirtualKey> authenticatedKey =
                authenticationService.authenticate(rawKey);

        // Assert: authentication should succeed.
        assertTrue(authenticatedKey.isPresent());

        // Assert: verify the authenticated key belongs to our tenant.
        assertEquals(
                savedTenant.getId(),
                authenticatedKey.get().getTenant().getId()
        );

        // Assert: verify the key name.
        assertEquals(
                "Authentication Test Key",
                authenticatedKey.get().getName()
        );

        // Act: try authenticating with an incorrect key.
        Optional<VirtualKey> invalidKey =
                authenticationService.authenticate("prism_wrong_key");

        // Assert: an incorrect key must be rejected.
        assertTrue(invalidKey.isEmpty());

        // Verify: exactly one additional virtual key was created.
        assertEquals(
                initialVirtualKeyCount + 1,
                virtualKeyRepository.count()
        );
    }
}
