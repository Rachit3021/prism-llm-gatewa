package com.prism.metering;

import com.prism.api.exception.GatewayException;
import com.prism.security.ApiKeyPrincipal;
import org.springframework.stereotype.Service;

import java.util.ArrayDeque;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * Per-key sliding-window rate limiter (requests/minute, plus tokens/minute when configured).
 *
 * <p>Race safety: the check and the slot claim happen inside one {@code synchronized} block on
 * the key's window, so two concurrent requests can never both observe "one slot left" and both
 * be admitted (no read-then-write gap). Exactly {@code rpm} requests are admitted in any rolling
 * 60-second window.
 *
 * <p>Tokens/minute is enforced on admission against tokens already consumed in the window
 * (the current request's tokens are unknown until the provider responds), so a key can exceed
 * its TPM by at most one in-flight request per admitted slot.
 *
 * <p>State is in memory: correct for a single gateway instance; a multi-instance deployment
 * would move this to Redis (documented limitation).
 */
@Service
public class RateLimiter {

    static final long WINDOW_NANOS = 60_000_000_000L;

    private final Map<UUID, Window> windows = new ConcurrentHashMap<>();
    private final LongSupplier nanoClock;

    @org.springframework.beans.factory.annotation.Autowired
    public RateLimiter() {
        this(System::nanoTime);
    }

    RateLimiter(LongSupplier nanoClock) {
        this.nanoClock = nanoClock;
    }

    /** Admits the request (consuming one slot) or throws rate_limit_exceeded. */
    public void acquire(ApiKeyPrincipal key) {
        Window w = windows.computeIfAbsent(key.keyId(), id -> new Window());
        long now = nanoClock.getAsLong();
        synchronized (w) {
            w.evict(now);
            if (w.requests.size() >= key.rpmLimit()) {
                long retryAfterMs = Math.max(1, (w.requests.peekFirst() + WINDOW_NANOS - now) / 1_000_000);
                throw GatewayException.rateLimited("Rate limit of " + key.rpmLimit()
                        + " requests/minute exceeded for this key; retry in " + ((retryAfterMs + 999) / 1000) + "s");
            }
            if (key.tpmLimit() != null && w.tokenTotal >= key.tpmLimit()) {
                throw GatewayException.rateLimited("Token limit of " + key.tpmLimit()
                        + " tokens/minute exceeded for this key");
            }
            w.requests.addLast(now);
        }
    }

    /** Records tokens consumed by an admitted request (for tokens/minute enforcement). */
    public void recordTokens(UUID keyId, long tokens) {
        if (tokens <= 0) {
            return;
        }
        Window w = windows.computeIfAbsent(keyId, id -> new Window());
        long now = nanoClock.getAsLong();
        synchronized (w) {
            w.evict(now);
            w.tokens.addLast(new long[]{now, tokens});
            w.tokenTotal += tokens;
        }
    }

    private static final class Window {
        final ArrayDeque<Long> requests = new ArrayDeque<>();
        final ArrayDeque<long[]> tokens = new ArrayDeque<>();
        long tokenTotal;

        void evict(long now) {
            while (!requests.isEmpty() && now - requests.peekFirst() >= WINDOW_NANOS) {
                requests.pollFirst();
            }
            while (!tokens.isEmpty() && now - tokens.peekFirst()[0] >= WINDOW_NANOS) {
                tokenTotal -= tokens.pollFirst()[1];
            }
        }
    }
}
