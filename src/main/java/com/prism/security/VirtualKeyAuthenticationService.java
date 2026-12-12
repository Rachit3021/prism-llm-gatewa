
package com.prism.security;

// Marks this class as a Spring service.
// Spring will automatically create and manage its object.
import org.springframework.stereotype.Service;

// Ensures database-related operations run inside a read-only transaction.
// This also allows us to access the lazy-loaded tenant relationship.
import org.springframework.transaction.annotation.Transactional;

// Imports the virtual key entity.
import com.prism.persistence.entity.VirtualKey;

// Imports the repository used to find virtual keys in PostgreSQL.
import com.prism.persistence.repository.VirtualKeyRepository;

// Used to check whether a key has expired.
import java.time.OffsetDateTime;

// Represents a result that may or may not contain a valid virtual key.
import java.util.Optional;

@Service
public class VirtualKeyAuthenticationService {

    // Handles conversion of raw API keys into SHA-256 hashes.
    private final VirtualKeyHasher virtualKeyHasher;

    // Handles database queries for virtual keys.
    private final VirtualKeyRepository virtualKeyRepository;

    // Constructor injection: Spring provides both required dependencies.
    public VirtualKeyAuthenticationService(
            VirtualKeyHasher virtualKeyHasher,
            VirtualKeyRepository virtualKeyRepository) {

        // Stores the hasher dependency for later use.
        this.virtualKeyHasher = virtualKeyHasher;

        // Stores the repository dependency for later use.
        this.virtualKeyRepository = virtualKeyRepository;
    }

    // Marks authentication as read-only because this method only reads data.
    @Transactional(readOnly = true)
    public Optional<VirtualKey> authenticate(String rawKey) {

        // Rejects a missing or empty API key.
        if (rawKey == null || rawKey.isBlank()) {
            return Optional.empty();
        }

        // Converts the client's raw API key into its SHA-256 hash.
        // We never need to store or log the original key.
        String keyHash = virtualKeyHasher.hash(rawKey);

        // Searches PostgreSQL for a matching key that is active.
        Optional<VirtualKey> keyResult =
                virtualKeyRepository.findByKeyHashAndActiveTrue(keyHash);

        // If no active matching key exists, authentication fails.
        if (keyResult.isEmpty()) {
            return Optional.empty();
        }

        // Retrieves the matching virtual key entity.
        VirtualKey virtualKey = keyResult.get();

        // Reads the key's expiry date.
        OffsetDateTime expiresAt = virtualKey.getExpiresAt();

        // Rejects the key if it has an expiry date that has passed.
        if (expiresAt != null && !expiresAt.isAfter(OffsetDateTime.now())) {
            return Optional.empty();
        }

        // Retrieves the tenant that owns this virtual key.
        // The tenant is loaded through the JPA relationship.
        String tenantStatus = virtualKey.getTenant().getStatus();

        // Rejects keys belonging to inactive or suspended tenants.
        if (!"ACTIVE".equals(tenantStatus)) {
            return Optional.empty();
        }

        // All checks passed, so return the authenticated virtual key.
        return Optional.of(virtualKey);
    }
}
