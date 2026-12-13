package com.prism.security;

import com.prism.persistence.entity.VirtualKey;
import com.prism.persistence.repository.VirtualKeyRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.Optional;

@Service
public class VirtualKeyAuthenticationService {

    private final VirtualKeyHasher virtualKeyHasher;
    private final VirtualKeyRepository virtualKeyRepository;

    public VirtualKeyAuthenticationService(VirtualKeyHasher virtualKeyHasher,
                                           VirtualKeyRepository virtualKeyRepository) {
        this.virtualKeyHasher = virtualKeyHasher;
        this.virtualKeyRepository = virtualKeyRepository;
    }

    /**
     * Resolves a raw bearer key into an authenticated principal. The raw key is only ever
     * hashed (SHA-256); it is never stored or logged. Rejects inactive, expired, and
     * non-ACTIVE-tenant keys.
     */
    @Transactional(readOnly = true)
    public Optional<ApiKeyPrincipal> authenticate(String rawKey) {
        if (rawKey == null || rawKey.isBlank()) {
            return Optional.empty();
        }

        Optional<VirtualKey> keyResult =
                virtualKeyRepository.findByKeyHashAndActiveTrue(virtualKeyHasher.hash(rawKey.trim()));
        if (keyResult.isEmpty()) {
            return Optional.empty();
        }

        VirtualKey virtualKey = keyResult.get();
        OffsetDateTime expiresAt = virtualKey.getExpiresAt();
        if (expiresAt != null && !expiresAt.isAfter(OffsetDateTime.now())) {
            return Optional.empty();
        }
        if (!"ACTIVE".equals(virtualKey.getTenant().getStatus())) {
            return Optional.empty();
        }
        return Optional.of(ApiKeyPrincipal.from(virtualKey));
    }

    /** Looks up a key by its raw value for admin queries (e.g. /admin/usage?key=...). */
    @Transactional(readOnly = true)
    public Optional<ApiKeyPrincipal> findByRawKey(String rawKey) {
        if (rawKey == null || rawKey.isBlank()) {
            return Optional.empty();
        }
        return virtualKeyRepository.findByKeyHash(virtualKeyHasher.hash(rawKey.trim()))
                .map(ApiKeyPrincipal::from);
    }
}
