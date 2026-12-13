package com.prism.metering;

import com.prism.api.exception.GatewayException;
import com.prism.security.ApiKeyPrincipal;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RateLimiterTest {

    private static ApiKeyPrincipal key(int rpm, Integer tpm) {
        return new ApiKeyPrincipal(UUID.randomUUID(), "k…1234", "team", UUID.randomUUID(), BigDecimal.TEN,
                BigDecimal.TEN, rpm, tpm, List.of("fast"), false, 0.9);
    }

    @Test
    void admitsExactlyTheLimitUnderHeavyConcurrency() throws Exception {
        RateLimiter limiter = new RateLimiter();
        ApiKeyPrincipal key = key(10, null);
        AtomicInteger admitted = new AtomicInteger();
        AtomicInteger rejected = new AtomicInteger();
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(64)) {
            for (int i = 0; i < 500; i++) {
                pool.submit(() -> {
                    start.await();
                    try {
                        limiter.acquire(key);
                        admitted.incrementAndGet();
                    } catch (GatewayException e) {
                        rejected.incrementAndGet();
                    }
                    return null;
                });
            }
            start.countDown();
        }
        assertEquals(10, admitted.get(), "no over-admission");
        assertEquals(490, rejected.get());
    }

    @Test
    void rejectionIsRateLimitExceeded() {
        RateLimiter limiter = new RateLimiter();
        ApiKeyPrincipal key = key(1, null);
        limiter.acquire(key);
        GatewayException e = assertThrows(GatewayException.class, () -> limiter.acquire(key));
        assertEquals(429, e.getStatus().value());
        assertEquals("rate_limit_exceeded", e.getType());
    }

    @Test
    void windowSlidesAfterSixtySeconds() {
        AtomicLong now = new AtomicLong(0);
        RateLimiter limiter = new RateLimiter(now::get);
        ApiKeyPrincipal key = key(2, null);
        limiter.acquire(key);
        now.addAndGet(30_000_000_000L);
        limiter.acquire(key);
        assertThrows(GatewayException.class, () -> limiter.acquire(key));
        // 60s after the first request, exactly one slot frees up.
        now.set(60_000_000_000L);
        assertDoesNotThrow(() -> limiter.acquire(key));
        assertThrows(GatewayException.class, () -> limiter.acquire(key));
    }

    @Test
    void keysAreIndependent() {
        RateLimiter limiter = new RateLimiter();
        ApiKeyPrincipal a = key(1, null);
        ApiKeyPrincipal b = key(1, null);
        limiter.acquire(a);
        assertDoesNotThrow(() -> limiter.acquire(b));
    }

    @Test
    void tokensPerMinuteBlocksOnceConsumed() {
        AtomicLong now = new AtomicLong(0);
        RateLimiter limiter = new RateLimiter(now::get);
        ApiKeyPrincipal key = key(100, 1000);
        limiter.acquire(key);
        limiter.recordTokens(key.keyId(), 1000);
        assertThrows(GatewayException.class, () -> limiter.acquire(key));
        now.set(61_000_000_000L);
        assertDoesNotThrow(() -> limiter.acquire(key));
    }
}
