package com.prism.security;

import com.prism.persistence.entity.VirtualKey;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Immutable snapshot of an authenticated virtual key and its policy.
 * Built inside the authentication transaction so no lazy JPA state leaks into the request path.
 */
public record ApiKeyPrincipal(
        UUID keyId,
        String keyHint,
        String team,
        UUID tenantId,
        BigDecimal monthlyBudgetUsd,
        BigDecimal tenantMonthlyBudgetUsd,
        int rpmLimit,
        Integer tpmLimit,
        List<String> modelAllowlist,
        boolean cacheEnabled,
        double cacheSimilarityThreshold
) {

    public static final double DEFAULT_SIMILARITY_THRESHOLD = 0.92;

    public static ApiKeyPrincipal from(VirtualKey key) {
        var tenant = key.getTenant();
        return new ApiKeyPrincipal(
                key.getId(),
                key.getKeyHint(),
                tenant.getName(),
                tenant.getId(),
                key.getMonthlyBudgetUsd(),
                tenant.getMonthlyBudgetUsd(),
                key.getRpmLimit(),
                key.getTpmLimit(),
                key.getModelAllowlist(),
                key.isCacheEnabled(),
                key.getCacheSimilarityThreshold() == null
                        ? DEFAULT_SIMILARITY_THRESHOLD
                        : key.getCacheSimilarityThreshold().doubleValue());
    }

    public boolean allows(String model) {
        return modelAllowlist.contains(model);
    }

    /** Display-safe form of a raw key: keeps a recognisable prefix and the last 4 characters. */
    public static String hint(String rawKey) {
        if (rawKey == null || rawKey.isBlank()) {
            return null;
        }
        String k = rawKey.trim();
        if (k.length() <= 12) {
            return k.charAt(0) + "…";
        }
        return k.substring(0, Math.min(12, k.length() - 4)) + "…" + k.substring(k.length() - 4);
    }
}
