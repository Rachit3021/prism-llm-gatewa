
package com.prism.integration;

import com.prism.persistence.entity.Tenant;
import com.prism.persistence.entity.VirtualKey;
import com.prism.persistence.repository.TenantRepository;
import com.prism.persistence.repository.VirtualKeyRepository;
import com.prism.security.VirtualKeyAuthenticationService;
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
class VirtualKeyAuthenticationIntegrationTest {

    // Inject the actual tenant repository.
    @Autowired
    private TenantRepository tenantRepository;

    // Inject the actual virtual key repository.
    @Autowired
    private VirtualKeyRepository virtualKeyRepository;

    // Inject the hasher used to store keys (only the hash is persisted).
    @Autowired
    private VirtualKeyHasher virtualKeyHasher;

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

        // Act: store a virtual key the way the seed loader does - only its hash is persisted.
        String rawKey = "prism_integration_" + java.util.UUID.randomUUID();
        virtualKeyRepository.saveAndFlush(new VirtualKey(
                savedTenant,
                "Authentication Test Key",
                virtualKeyHasher.hash(rawKey),
                new BigDecimal("100.00"),
                60,
                null
        ));

        // Assert: confirm that the original key has the Prism prefix.
        assertTrue(rawKey.startsWith("prism_"));

        // Act: authenticate using the original API key.
        Optional<com.prism.security.ApiKeyPrincipal> authenticatedKey =
                authenticationService.authenticate(rawKey);

        // Assert: authentication should succeed.
        assertTrue(authenticatedKey.isPresent());

        // Assert: verify the authenticated key belongs to our tenant.
        assertEquals(
                savedTenant.getId(),
                authenticatedKey.get().tenantId()
        );

        // Assert: verify the key's RPM limit was carried into the principal.
        assertEquals(60, authenticatedKey.get().rpmLimit());

        // Act: try authenticating with an incorrect key.
        Optional<com.prism.security.ApiKeyPrincipal> invalidKey =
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
