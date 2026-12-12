package com.prism.persistence.repository;

import java.math.BigDecimal;

// Represents aggregated usage for one tenant during the current month.
public interface TenantMonthlyUsageProjection {

    // Total number of API requests.
    Long getRequestCount();

    // Total input tokens consumed.
    Long getTotalInputTokens();

    // Total output tokens generated.
    Long getTotalOutputTokens();

    // Total amount spent in USD.
    BigDecimal getTotalCostUsd();
}