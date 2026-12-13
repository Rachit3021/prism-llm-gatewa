package com.prism.routing;

import java.math.BigDecimal;

/**
 * A routing decision for the auto alias.
 *
 * @param difficulty "simple" or "complex"
 * @param reason     human-readable explanation, stored in request_logs.route_reason
 * @param method     which classifier produced it (llm, heuristic, length)
 * @param costUsd    cost of the classification itself (non-zero only for the LLM judge)
 */
public record Classification(String difficulty, String reason, String method, BigDecimal costUsd) {

    public static final String SIMPLE = "simple";
    public static final String COMPLEX = "complex";

    public Classification {
        if (!SIMPLE.equals(difficulty) && !COMPLEX.equals(difficulty)) {
            throw new IllegalArgumentException("difficulty must be simple or complex: " + difficulty);
        }
        costUsd = costUsd == null ? BigDecimal.ZERO : costUsd;
    }
}
