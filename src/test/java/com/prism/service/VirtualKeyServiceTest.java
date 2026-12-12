
package com.prism.service;

import com.prism.persistence.entity.Tenant;
import com.prism.persistence.entity.VirtualKey;
import com.prism.persistence.repository.VirtualKeyRepository;
import com.prism.security.VirtualKeyHasher;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class VirtualKeyServiceTest {

    @Mock
    private VirtualKeyRepository virtualKeyRepository;

    @Mock
    private VirtualKeyHasher virtualKeyHasher;

    @InjectMocks
    private VirtualKeyService virtualKeyService;

    @Test
    void shouldCreateAndSaveVirtualKey() {

        // Arrange: prepare an active tenant
        Tenant tenant = new Tenant("Test Tenant", new BigDecimal("100.00"));

        // Arrange: define the generated key hash
        when(virtualKeyHasher.hash(any(String.class)))
                .thenReturn("test-hashed-key");

        // Arrange: simulate successful database persistence
        when(virtualKeyRepository.save(any(VirtualKey.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        // Act: create a virtual key
        VirtualKeyService.CreatedVirtualKey result =
                virtualKeyService.createVirtualKey(
                        tenant,
                        "Test API Key",
                        new BigDecimal("20.00"),
                        60,
                        null
                );

        // Assert: verify the original key has the Prism prefix
        assertTrue(result.rawKey().startsWith("prism_"));

        // Assert: verify the entity contains the hashed key
        assertEquals("test-hashed-key", result.virtualKey().getKeyHash());

        // Assert: verify the entity belongs to the supplied tenant
        assertEquals(tenant, result.virtualKey().getTenant());

        // Assert: verify the repository saved the entity once
        verify(virtualKeyRepository, times(1)).save(any(VirtualKey.class));

        // Assert: verify the hasher was called once
        verify(virtualKeyHasher, times(1)).hash(any(String.class));
    }

    @Test
    void shouldRejectNullTenant() {

        // Act and assert: a missing tenant must be rejected
        assertThrows(IllegalArgumentException.class, () ->
                virtualKeyService.createVirtualKey(
                        null,
                        "Test Key",
                        new BigDecimal("20.00"),
                        60,
                        null
                )
        );

        // Verify: no database operation should happen
        verifyNoInteractions(virtualKeyRepository, virtualKeyHasher);
    }

    @Test
    void shouldRejectNegativeBudget() {

        // Arrange: create an active tenant
        Tenant tenant = new Tenant("Test Tenant", new BigDecimal("100.00"));

        // Act and assert: negative budget must be rejected
        assertThrows(IllegalArgumentException.class, () ->
                virtualKeyService.createVirtualKey(
                        tenant,
                        "Test Key",
                        new BigDecimal("-10.00"),
                        60,
                        null
                )
        );

        // Verify: invalid input must not reach persistence
        verifyNoInteractions(virtualKeyRepository, virtualKeyHasher);
    }

    @Test
    void shouldRejectZeroRpmLimit() {

        // Arrange: create an active tenant
        Tenant tenant = new Tenant("Test Tenant", new BigDecimal("100.00"));

        // Act and assert: zero RPM must be rejected
        assertThrows(IllegalArgumentException.class, () ->
                virtualKeyService.createVirtualKey(
                        tenant,
                        "Test Key",
                        new BigDecimal("20.00"),
                        0,
                        null
                )
        );

        // Verify: invalid input must not reach persistence
        verifyNoInteractions(virtualKeyRepository, virtualKeyHasher);
    }

    @Test
    void shouldRejectExpiredKey() {

        // Arrange: create an active tenant
        Tenant tenant = new Tenant("Test Tenant", new BigDecimal("100.00"));

        // Arrange: set an expiry time in the past
        OffsetDateTime expiredTime = OffsetDateTime.now().minusDays(1);

        // Act and assert: expired date must be rejected
        assertThrows(IllegalArgumentException.class, () ->
                virtualKeyService.createVirtualKey(
                        tenant,
                        "Test Key",
                        new BigDecimal("20.00"),
                        60,
                        expiredTime
                )
        );

        // Verify: invalid input must not reach persistence
        verifyNoInteractions(virtualKeyRepository, virtualKeyHasher);
    }

    @Test
    void shouldRejectInactiveTenant() {

        // Arrange: create a tenant and use reflection to simulate inactive status
        Tenant tenant = new Tenant("Inactive Tenant", new BigDecimal("100.00"));

        // The entity currently has no public status setter, so set its field for this test
        try {
            var statusField = Tenant.class.getDeclaredField("status");
            statusField.setAccessible(true);
            statusField.set(tenant, "SUSPENDED");
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError("Could not prepare inactive tenant", exception);
        }

        // Act and assert: inactive tenants must not create keys
        assertThrows(IllegalArgumentException.class, () ->
                virtualKeyService.createVirtualKey(
                        tenant,
                        "Test Key",
                        new BigDecimal("20.00"),
                        60,
                        null
                )
        );

        // Verify: no hashing or database save should happen
        verifyNoInteractions(virtualKeyRepository, virtualKeyHasher);
    }
}
