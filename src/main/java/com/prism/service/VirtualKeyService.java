
package com.prism.service;

import com.prism.persistence.entity.Tenant;
import com.prism.persistence.entity.VirtualKey;
import com.prism.persistence.repository.VirtualKeyRepository;
import com.prism.security.VirtualKeyHasher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.util.Base64;

@Service
public class VirtualKeyService {

    private final VirtualKeyRepository virtualKeyRepository;
    private final VirtualKeyHasher virtualKeyHasher;

    // SecureRandom generates cryptographically strong random values
    private final SecureRandom secureRandom = new SecureRandom();

    // Constructor injection allows Spring to provide required dependencies
    public VirtualKeyService(
            VirtualKeyRepository virtualKeyRepository,
            VirtualKeyHasher virtualKeyHasher) {

        this.virtualKeyRepository = virtualKeyRepository;
        this.virtualKeyHasher = virtualKeyHasher;
    }

    // Creates a secure random API key
    private String generateRawKey() {

        // Allocate 32 bytes, providing 256 bits of randomness
        byte[] randomBytes = new byte[32];

        // Fill the array with secure random bytes
        secureRandom.nextBytes(randomBytes);

        // Encode bytes using URL-safe Base64 without padding
        String encodedKey = Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(randomBytes);

        // Add a recognizable prefix to Prism API keys
        return "prism_" + encodedKey;
    }

    // Creates a virtual key and stores its hash in the database
    @Transactional
    public CreatedVirtualKey createVirtualKey(
            Tenant tenant,
            String name,
            BigDecimal monthlyBudgetUsd,
            Integer rpmLimit,
            OffsetDateTime expiresAt) {

        // Ensure a tenant is provided
        if (tenant == null) {
            throw new IllegalArgumentException("Tenant is required");
        }

        // Only active tenants can create virtual keys
        if (!"ACTIVE".equals(tenant.getStatus())) {
            throw new IllegalArgumentException("Tenant is not active");
        }

        // Validate the virtual key name
        if (name == null || name.isBlank() || name.trim().length() > 100) {
            throw new IllegalArgumentException("Invalid virtual key name");
        }

        // Validate the monthly budget
        if (monthlyBudgetUsd == null || monthlyBudgetUsd.signum() < 0) {
            throw new IllegalArgumentException("Invalid monthly budget");
        }

        // RPM means requests per minute; it must be positive
        if (rpmLimit == null || rpmLimit <= 0) {
            throw new IllegalArgumentException("RPM limit must be positive");
        }

        // An expiry date, if supplied, must be in the future
        if (expiresAt != null && !expiresAt.isAfter(OffsetDateTime.now())) {
            throw new IllegalArgumentException("Expiry must be in the future");
        }

        // Generate the original API key
        String rawKey = generateRawKey();

        // Hash the key so the original secret is never stored in PostgreSQL
        String keyHash = virtualKeyHasher.hash(rawKey);

        // Create the entity using the hashed key
        VirtualKey virtualKey = new VirtualKey(
                tenant,
                name.trim(),
                keyHash,
                monthlyBudgetUsd,
                rpmLimit,
                expiresAt
        );

        // Persist the virtual key and retrieve the saved entity
        VirtualKey savedKey = virtualKeyRepository.save(virtualKey);

        // Return the saved entity and original key for one-time display
        return new CreatedVirtualKey(savedKey, rawKey);
    }

    // Holds the result of key creation
    public record CreatedVirtualKey(VirtualKey virtualKey, String rawKey) {

        // Prevent accidental exposure of the secret through toString()
        @Override
        public String toString() {
            return "CreatedVirtualKey[virtualKey=" + virtualKey
                    + ", rawKey=[REDACTED]]";
        }
    }
}
