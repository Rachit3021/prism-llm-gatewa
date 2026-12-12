
package com.prism.persistence.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

// Marks this class as a JPA entity mapped to a database table.
@Entity
@Table(name = "usage_records")
public class UsageRecord {

    // Primary key generated automatically by PostgreSQL.
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    // Each usage record belongs to one virtual API key.
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "virtual_key_id", nullable = false)
    private VirtualKey virtualKey;

    // The model that processed the request.
    @Column(name = "model_id", nullable = false, length = 150)
    private String modelId;

    // Number of input tokens consumed.
    @Column(name = "input_tokens", nullable = false)
    private long inputTokens;

    // Number of output tokens generated.
    @Column(name = "output_tokens", nullable = false)
    private long outputTokens;

    // Total cost in USD, with database precision of 18 digits and 12 decimal places.
    @Column(name = "cost_usd", nullable = false, precision = 18, scale = 12)
    private BigDecimal costUsd;

    // Timestamp when the usage record was created.
    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    // Required by JPA when loading entities from the database.
    protected UsageRecord() {
    }

    // Constructor used by our application when recording API usage.
    public UsageRecord(
            VirtualKey virtualKey,
            String modelId,
            long inputTokens,
            long outputTokens,
            BigDecimal costUsd
    ) {
        this.virtualKey = virtualKey;
        this.modelId = modelId;
        this.inputTokens = inputTokens;
        this.outputTokens = outputTokens;
        this.costUsd = costUsd;
    }

    // Automatically sets the creation timestamp before inserting the record.
    @PrePersist
    protected void onCreate() {
        if (createdAt == null) {
            createdAt = OffsetDateTime.now();
        }
    }

    public UUID getId() {
        return id;
    }

    public VirtualKey getVirtualKey() {
        return virtualKey;
    }

    public String getModelId() {
        return modelId;
    }

    public long getInputTokens() {
        return inputTokens;
    }

    public long getOutputTokens() {
        return outputTokens;
    }

    public BigDecimal getCostUsd() {
        return costUsd;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }
}
