
package com.prism.persistence.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(name = "virtual_keys")
public class VirtualKey {

    // Unique identifier for each virtual API key.
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    // Each virtual key belongs to one tenant.
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    // Human-readable name, such as "Production Key".
    @Column(nullable = false, length = 100)
    private String name;

    // Stores the hash of the API key, never the original raw key.
    @Column(name = "key_hash", nullable = false, unique = true, length = 255)
    private String keyHash;

    // Monthly spending limit assigned to this individual key.
    @Column(name = "monthly_budget_usd", nullable = false, precision = 12, scale = 6)
    private BigDecimal monthlyBudgetUsd;

    // Maximum requests this key can make per minute.
    @Column(name = "rpm_limit", nullable = false)
    private Integer rpmLimit;

    // Determines whether this key is currently allowed to access Prism.
    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    // Records when this key was created.
    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    // Optional expiry date; null means no expiry date is configured.
    @Column(name = "expires_at")
    private OffsetDateTime expiresAt;

    // Required by JPA when Hibernate loads an existing database record.
    protected VirtualKey() {
    }

    // Used by application code to create a new virtual key.
    public VirtualKey(
            Tenant tenant,
            String name,
            String keyHash,
            BigDecimal monthlyBudgetUsd,
            Integer rpmLimit,
            OffsetDateTime expiresAt) {

        this.tenant = tenant;
        this.name = name;
        this.keyHash = keyHash;
        this.monthlyBudgetUsd = monthlyBudgetUsd;
        this.rpmLimit = rpmLimit;
        this.expiresAt = expiresAt;
        this.active = true;
    }

    // Automatically sets the creation timestamp before database insertion.
    @PrePersist
    protected void onCreate() {
        this.createdAt = OffsetDateTime.now();
    }

    // Returns the database identifier.
    public UUID getId() {
        return id;
    }

    // Returns the tenant that owns this key.
    public Tenant getTenant() {
        return tenant;
    }

    // Returns the key's display name.
    public String getName() {
        return name;
    }

    // Returns the stored hash, not the original API key.
    public String getKeyHash() {
        return keyHash;
    }

    // Returns this key's monthly spending limit.
    public BigDecimal getMonthlyBudgetUsd() {
        return monthlyBudgetUsd;
    }

    // Returns this key's requests-per-minute limit.
    public Integer getRpmLimit() {
        return rpmLimit;
    }

    // Returns whether the key is active.
    public boolean isActive() {
        return active;
    }

    // Returns when the key was created.
    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    // Returns the optional expiry date.
    public OffsetDateTime getExpiresAt() {
        return expiresAt;
    }

    // ----- Gateway policy (V5) -----

    // Masked, display-safe form of the raw key (e.g. "prism-sk-sea…2b3c").
    @Column(name = "key_hint", length = 40)
    private String keyHint;

    // Comma-separated aliases / models this key may request.
    @Column(name = "model_allowlist", nullable = false)
    private String modelAllowlist = "";

    @Column(name = "tpm_limit")
    private Integer tpmLimit;

    @Column(name = "cache_enabled", nullable = false)
    private boolean cacheEnabled;

    @Column(name = "cache_similarity_threshold", precision = 5, scale = 4)
    private BigDecimal cacheSimilarityThreshold;

    public String getKeyHint() {
        return keyHint;
    }

    public java.util.List<String> getModelAllowlist() {
        if (modelAllowlist == null || modelAllowlist.isBlank()) {
            return java.util.List.of();
        }
        return java.util.Arrays.stream(modelAllowlist.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
    }

    public Integer getTpmLimit() {
        return tpmLimit;
    }

    public boolean isCacheEnabled() {
        return cacheEnabled;
    }

    public BigDecimal getCacheSimilarityThreshold() {
        return cacheSimilarityThreshold;
    }

    // Applies policy from seed data (idempotent re-seeding on startup).
    public void applyPolicy(
            String keyHint,
            BigDecimal monthlyBudgetUsd,
            int rpmLimit,
            Integer tpmLimit,
            java.util.List<String> modelAllowlist,
            boolean cacheEnabled,
            BigDecimal cacheSimilarityThreshold) {
        this.keyHint = keyHint;
        this.monthlyBudgetUsd = monthlyBudgetUsd;
        this.rpmLimit = rpmLimit;
        this.tpmLimit = tpmLimit;
        this.modelAllowlist = String.join(",", modelAllowlist);
        this.cacheEnabled = cacheEnabled;
        this.cacheSimilarityThreshold = cacheSimilarityThreshold;
        this.active = true;
    }
}
