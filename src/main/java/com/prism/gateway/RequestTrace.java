package com.prism.gateway;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Mutable per-request trace, filled in as the request moves through the pipeline and
 * written exactly once to request_logs when the request finishes (success or rejection).
 */
public class RequestTrace {

    private final UUID requestId = UUID.randomUUID();
    private final long startNanos = System.nanoTime();

    public UUID virtualKeyId;
    public String keyHint;
    public String requestedModel;
    public String resolvedProvider;
    public String resolvedModel;
    public RequestStatus status = RequestStatus.INTERNAL_ERROR;
    public int httpStatus = 500;
    public boolean stream;
    public long promptTokens;
    public long completionTokens;
    public BigDecimal costUsd = BigDecimal.ZERO;
    public BigDecimal classifierCostUsd = BigDecimal.ZERO;
    public String cache;            // hit / miss / bypass; null for rejections
    public Double cacheSimilarity;
    public boolean fallback;
    public String routeReason;
    public int retries;
    public Long upstreamLatencyMs;
    public String errorMessage;

    public UUID requestId() {
        return requestId;
    }

    public long elapsedMs() {
        return (System.nanoTime() - startNanos) / 1_000_000;
    }

    /** Total billed cost: final answer plus any classifier call made for routing. */
    public BigDecimal totalCost() {
        return costUsd.add(classifierCostUsd);
    }
}
