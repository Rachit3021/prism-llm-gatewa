
package com.prism.security;

// JUnit 5 test annotation.
import org.junit.jupiter.api.Test;

// Our database entities.
import com.prism.persistence.entity.Tenant;
import com.prism.persistence.entity.VirtualKey;

// Repository used by the authentication service.
import com.prism.persistence.repository.VirtualKeyRepository;

// Java date and time utilities.
import java.time.OffsetDateTime;

// Represents an optional result.
import java.util.Optional;

// Mockito tools for creating fake dependencies.
import static org.mockito.Mockito.*;

// JUnit assertions.
import static org.junit.jupiter.api.Assertions.*;

class VirtualKeyAuthenticationServiceTest {

    // TEST 1: An empty API key must be rejected.
    @Test
    void shouldRejectBlankApiKey() {

        // Create a real hasher.
        VirtualKeyHasher hasher = new VirtualKeyHasher();

        // Create a fake repository so no real database is needed.
        VirtualKeyRepository repository = mock(VirtualKeyRepository.class);

        // Create the authentication service.
        VirtualKeyAuthenticationService service =
                new VirtualKeyAuthenticationService(hasher, repository);

        // Try authenticating with an empty key.
        Optional<ApiKeyPrincipal> result = service.authenticate("");

        // Authentication should fail.
        assertTrue(result.isEmpty());

        // No database lookup should happen for an empty key.
        verifyNoInteractions(repository);
    }

    // TEST 2: A key not found in the database must be rejected.
    @Test
    void shouldRejectUnknownApiKey() {

        VirtualKeyHasher hasher = new VirtualKeyHasher();
        VirtualKeyRepository repository = mock(VirtualKeyRepository.class);

        VirtualKeyAuthenticationService service =
                new VirtualKeyAuthenticationService(hasher, repository);

        String rawKey = "prism_live_unknown";

        // Simulate that the database cannot find an active matching key.
        when(repository.findByKeyHashAndActiveTrue(hasher.hash(rawKey)))
                .thenReturn(Optional.empty());

        // Attempt authentication.
        Optional<ApiKeyPrincipal> result = service.authenticate(rawKey);

        // Authentication should fail.
        assertTrue(result.isEmpty());
    }

    // TEST 3: An expired key must be rejected.
    @Test
    void shouldRejectExpiredApiKey() {

        VirtualKeyHasher hasher = new VirtualKeyHasher();
        VirtualKeyRepository repository = mock(VirtualKeyRepository.class);

        VirtualKeyAuthenticationService service =
                new VirtualKeyAuthenticationService(hasher, repository);

        String rawKey = "prism_live_expired";

        // Create a fake virtual key entity.
        VirtualKey virtualKey = mock(VirtualKey.class);

        // Set its expiry time to one hour in the past.
        when(virtualKey.getExpiresAt())
                .thenReturn(OffsetDateTime.now().minusHours(1));

        // Simulate a successful database lookup.
        when(repository.findByKeyHashAndActiveTrue(hasher.hash(rawKey)))
                .thenReturn(Optional.of(virtualKey));

        // Attempt authentication.
        Optional<ApiKeyPrincipal> result = service.authenticate(rawKey);

        // The expired key must be rejected.
        assertTrue(result.isEmpty());
    }

    // TEST 4: A key belonging to an inactive tenant must be rejected.
    @Test
    void shouldRejectKeyWhenTenantIsInactive() {

        VirtualKeyHasher hasher = new VirtualKeyHasher();
        VirtualKeyRepository repository = mock(VirtualKeyRepository.class);

        VirtualKeyAuthenticationService service =
                new VirtualKeyAuthenticationService(hasher, repository);

        String rawKey = "prism_live_inactive_tenant";

        // Create fake key and tenant entities.
        VirtualKey virtualKey = mock(VirtualKey.class);
        Tenant tenant = mock(Tenant.class);

        // This key has no expiry date.
        when(virtualKey.getExpiresAt()).thenReturn(null);

        // Connect the virtual key to its tenant.
        when(virtualKey.getTenant()).thenReturn(tenant);

        // Mark the tenant as inactive.
        when(tenant.getStatus()).thenReturn("INACTIVE");

        // Simulate a successful database lookup.
        when(repository.findByKeyHashAndActiveTrue(hasher.hash(rawKey)))
                .thenReturn(Optional.of(virtualKey));

        // Attempt authentication.
        Optional<ApiKeyPrincipal> result = service.authenticate(rawKey);

        // Authentication must fail because the tenant is inactive.
        assertTrue(result.isEmpty());
    }

    // TEST 5: A valid key belonging to an active tenant must be accepted.
    @Test
    void shouldAcceptValidApiKey() {

        VirtualKeyHasher hasher = new VirtualKeyHasher();
        VirtualKeyRepository repository = mock(VirtualKeyRepository.class);

        VirtualKeyAuthenticationService service =
                new VirtualKeyAuthenticationService(hasher, repository);

        String rawKey = "prism_live_valid";

        VirtualKey virtualKey = mock(VirtualKey.class);
        Tenant tenant = mock(Tenant.class);

        // The key has no expiry date.
        when(virtualKey.getExpiresAt()).thenReturn(null);

        // Associate the key with its tenant.
        when(virtualKey.getTenant()).thenReturn(tenant);

        // The tenant is active.
        when(tenant.getStatus()).thenReturn("ACTIVE");
        when(tenant.getName()).thenReturn("search");

        // Policy fields copied into the authenticated principal.
        java.util.UUID keyId = java.util.UUID.randomUUID();
        when(virtualKey.getId()).thenReturn(keyId);
        when(virtualKey.getRpmLimit()).thenReturn(60);
        when(virtualKey.getMonthlyBudgetUsd()).thenReturn(java.math.BigDecimal.TEN);
        when(virtualKey.getModelAllowlist()).thenReturn(java.util.List.of("fast"));

        // Simulate finding this key in the database.
        when(repository.findByKeyHashAndActiveTrue(hasher.hash(rawKey)))
                .thenReturn(Optional.of(virtualKey));

        // Attempt authentication.
        Optional<ApiKeyPrincipal> result = service.authenticate(rawKey);

        // Authentication should succeed.
        assertTrue(result.isPresent());

        // The principal is a snapshot of the key found by the repository.
        assertEquals(keyId, result.get().keyId());
        assertEquals("search", result.get().team());
        assertTrue(result.get().allows("fast"));
        assertFalse(result.get().allows("smart"));
    }
}
