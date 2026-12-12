
package com.prism.metering;

import com.prism.persistence.entity.VirtualKey;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

// Spring-managed service responsible for enforcing RPM limits.
@Service
public class RateLimitEnforcementService {

    // Maintains a separate request counter for every virtual key.
    private final Map<UUID, RequestCounter> requestCounters =
            new ConcurrentHashMap<>();

    // Checks whether a virtual key can make another request.
    public void checkRateLimit(VirtualKey virtualKey) {

        // Validate the virtual key.
        if (virtualKey == null) {
            throw new IllegalArgumentException(
                    "Virtual key cannot be null"
            );
        }

        // Retrieve the virtual key's unique ID.
        UUID virtualKeyId = virtualKey.getId();

        // Validate the virtual key ID.
        if (virtualKeyId == null) {
            throw new IllegalArgumentException(
                    "Virtual key ID cannot be null"
            );
        }

        // Retrieve the configured requests-per-minute limit.
        int rpmLimit = virtualKey.getRpmLimit();

        // Validate the configured RPM limit.
        if (rpmLimit <= 0) {
            throw new IllegalArgumentException(
                    "RPM limit must be greater than zero"
            );
        }

        // Capture the current time.
        Instant now = Instant.now();

        // Atomically check and update the counter for this key.
        requestCounters.compute(virtualKeyId, (id, existingCounter) -> {

            // Create a counter for a key making its first request.
            if (existingCounter == null) {
                return new RequestCounter(now, 1);
            }

            // Check whether the current 60-second window has expired.
            boolean windowExpired = !now.isBefore(
                    existingCounter.windowStart().plusSeconds(60)
            );

            // Start a fresh window after 60 seconds.
            if (windowExpired) {
                return new RequestCounter(now, 1);
            }

            // Reject the request if the limit has already been reached.
            if (existingCounter.requestCount() >= rpmLimit) {
                throw new RateLimitExceededException(
                        "Requests per minute limit has been exceeded"
                );
            }

            // Increment the counter for an allowed request.
            return new RequestCounter(
                    existingCounter.windowStart(),
                    existingCounter.requestCount() + 1
            );
        });
    }

    // Stores the beginning of the window and its request count.
    private record RequestCounter(
            Instant windowStart,
            int requestCount
    ) {
    }
}
