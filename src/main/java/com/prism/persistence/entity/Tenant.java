
package com.prism.persistence.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(name = "tenants")
public class Tenant {

    // Unique database identifier for each tenant.
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    // Name of the customer or organization using Prism.
    @Column(nullable = false, length = 150)
    private String name;

    // New tenants are active unless explicitly changed.
    @Column(nullable = false, length = 20)
    private String status = "ACTIVE";

    // Maximum monthly spending allowed for this tenant.
    @Column(name = "monthly_budget_usd", nullable = false, precision = 12, scale = 6)
    private BigDecimal monthlyBudgetUsd;

    // Time when this tenant was first saved.
    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    // Time when this tenant was last updated.
    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    // JPA requires a protected no-argument constructor.
    protected Tenant() {
    }

    // Public constructor for creating a new tenant in application code.
    public Tenant(String name, BigDecimal monthlyBudgetUsd) {
        this.name = name;
        this.monthlyBudgetUsd = monthlyBudgetUsd;
    }

    // Runs automatically before a new tenant is inserted into the database.
    @PrePersist
    protected void onCreate() {
        OffsetDateTime now = OffsetDateTime.now();

        // Set both timestamps when the record is first created.
        this.createdAt = now;
        this.updatedAt = now;
    }

    // Runs automatically before an existing tenant is updated.
    @PreUpdate
    protected void onUpdate() {
        // Refresh the update timestamp without changing creation time.
        this.updatedAt = OffsetDateTime.now();
    }

    // Returns the tenant's database ID.
    public UUID getId() {
        return id;
    }

    // Returns the tenant's name.
    public String getName() {
        return name;
    }

    // Returns the tenant's current status.
    public String getStatus() {
        return status;
    }

    // Returns the tenant's monthly spending limit.
    public BigDecimal getMonthlyBudgetUsd() {
        return monthlyBudgetUsd;
    }

    // Returns when the tenant was created.
    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    // Returns when the tenant was last updated.
    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }

    // Used by seeding to keep the tenant budget in sync with seed data.
    public void setMonthlyBudgetUsd(BigDecimal monthlyBudgetUsd) {
        this.monthlyBudgetUsd = monthlyBudgetUsd;
    }
}
