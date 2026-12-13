package com.prism.gateway;

/** Outcome of a data-plane request, as recorded in request_logs.status. */
public enum RequestStatus {
    OK("ok"),
    CACHE_HIT("cache_hit"),
    REJECTED_AUTH("rejected_auth"),
    REJECTED_INVALID("rejected_invalid"),
    REJECTED_UNKNOWN_MODEL("rejected_unknown_model"),
    REJECTED_ALLOWLIST("rejected_allowlist"),
    REJECTED_RATE_LIMIT("rejected_rate_limit"),
    REJECTED_BUDGET("rejected_budget"),
    UPSTREAM_ERROR("upstream_error"),
    STREAM_ERROR("stream_error"),
    INTERNAL_ERROR("internal_error");

    private final String value;

    RequestStatus(String value) {
        this.value = value;
    }

    public String value() {
        return value;
    }
}
