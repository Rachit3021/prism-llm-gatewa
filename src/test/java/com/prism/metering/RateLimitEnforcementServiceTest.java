
package com.prism.metering;

import com.prism.persistence.entity.VirtualKey;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

// Tests the rate-limiting business logic independently.
class RateLimitEnforcementServiceTest {

    // Service being tested.
    private RateLimitEnforcementService rateLimitEnforcementService;

    // Creates a fresh service before every test.
    @BeforeEach
    void setUp() {
        rateLimitEnforcementService =
                new RateLimitEnforcementService();
    }

    // TEST 1: Requests within the configured limit should be allowed.
    @Test
    void shouldAllowRequestsWithinRateLimit() {

        VirtualKey virtualKey = mock(VirtualKey.class);

        when(virtualKey.getId()).thenReturn(UUID.randomUUID());
        when(virtualKey.getRpmLimit()).thenReturn(3);

        // All three requests should be allowed.
        assertDoesNotThrow(() ->
                rateLimitEnforcementService.checkRateLimit(virtualKey));

        assertDoesNotThrow(() ->
                rateLimitEnforcementService.checkRateLimit(virtualKey));

        assertDoesNotThrow(() ->
                rateLimitEnforcementService.checkRateLimit(virtualKey));
    }

    // TEST 2: Requests exceeding the configured limit should be rejected.
    @Test
    void shouldRejectRequestsExceedingRateLimit() {

        VirtualKey virtualKey = mock(VirtualKey.class);

        when(virtualKey.getId()).thenReturn(UUID.randomUUID());
        when(virtualKey.getRpmLimit()).thenReturn(2);

        // The first two requests should be allowed.
        rateLimitEnforcementService.checkRateLimit(virtualKey);
        rateLimitEnforcementService.checkRateLimit(virtualKey);

        // The third request should be rejected.
        assertThrows(
                RateLimitExceededException.class,
                () -> rateLimitEnforcementService.checkRateLimit(virtualKey)
        );
    }

    // TEST 3: Different virtual keys should have independent limits.
    @Test
    void shouldMaintainSeparateLimitsForDifferentVirtualKeys() {

        VirtualKey firstKey = mock(VirtualKey.class);
        VirtualKey secondKey = mock(VirtualKey.class);

        when(firstKey.getId()).thenReturn(UUID.randomUUID());
        when(firstKey.getRpmLimit()).thenReturn(1);

        when(secondKey.getId()).thenReturn(UUID.randomUUID());
        when(secondKey.getRpmLimit()).thenReturn(1);

        // First key uses its one allowed request.
        rateLimitEnforcementService.checkRateLimit(firstKey);

        // Second key should still be allowed one request.
        assertDoesNotThrow(() ->
                rateLimitEnforcementService.checkRateLimit(secondKey));

        // First key should now be rejected.
        assertThrows(
                RateLimitExceededException.class,
                () -> rateLimitEnforcementService.checkRateLimit(firstKey)
        );
    }

    // TEST 4: A null virtual key should be rejected.
    @Test
    void shouldRejectNullVirtualKey() {

        assertThrows(
                IllegalArgumentException.class,
                () -> rateLimitEnforcementService.checkRateLimit(null)
        );
    }

    // TEST 5: A zero RPM limit should be rejected.
    @Test
    void shouldRejectZeroRateLimit() {

        VirtualKey virtualKey = mock(VirtualKey.class);

        when(virtualKey.getId()).thenReturn(UUID.randomUUID());
        when(virtualKey.getRpmLimit()).thenReturn(0);

        assertThrows(
                IllegalArgumentException.class,
                () -> rateLimitEnforcementService.checkRateLimit(virtualKey)
        );
    }

    // TEST 6: A negative RPM limit should be rejected.
    @Test
    void shouldRejectNegativeRateLimit() {

        VirtualKey virtualKey = mock(VirtualKey.class);

        when(virtualKey.getId()).thenReturn(UUID.randomUUID());
        when(virtualKey.getRpmLimit()).thenReturn(-1);

        assertThrows(
                IllegalArgumentException.class,
                () -> rateLimitEnforcementService.checkRateLimit(virtualKey)
        );
    }

    // TEST 7: A virtual key without an ID should be rejected.
    @Test
    void shouldRejectVirtualKeyWithoutId() {

        VirtualKey virtualKey = mock(VirtualKey.class);

        when(virtualKey.getId()).thenReturn(null);
        when(virtualKey.getRpmLimit()).thenReturn(5);

        assertThrows(
                IllegalArgumentException.class,
                () -> rateLimitEnforcementService.checkRateLimit(virtualKey)
        );
    }
}
