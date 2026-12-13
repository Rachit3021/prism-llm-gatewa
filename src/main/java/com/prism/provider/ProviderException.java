package com.prism.provider;

/**
 * A classified upstream failure. The kind drives the failover policy:
 * <ul>
 *   <li>{@link Kind#TRANSIENT} (5xx, 408, connection errors, malformed bodies): retried on the
 *       same provider with exponential backoff, then failover.</li>
 *   <li>{@link Kind#RATE_LIMITED} (429) and {@link Kind#TIMEOUT}: fail over immediately; retrying a
 *       throttled or hung provider only adds latency.</li>
 *   <li>{@link Kind#PERMANENT} (other 4xx, e.g. unknown model, bad auth): no retry, try next provider.</li>
 * </ul>
 * Messages never include provider credentials.
 */
public class ProviderException extends RuntimeException {

    public enum Kind { TRANSIENT, RATE_LIMITED, TIMEOUT, PERMANENT }

    private final String provider;
    private final Kind kind;
    private final Integer httpStatus;

    public ProviderException(String provider, Kind kind, Integer httpStatus, String message) {
        super(message);
        this.provider = provider;
        this.kind = kind;
        this.httpStatus = httpStatus;
    }

    public static ProviderException fromStatus(String provider, int status, String body) {
        Kind kind;
        if (status == 429) {
            kind = Kind.RATE_LIMITED;
        } else if (status == 408 || status >= 500) {
            kind = Kind.TRANSIENT;
        } else {
            kind = Kind.PERMANENT;
        }
        return new ProviderException(provider, kind, status,
                provider + " returned HTTP " + status + summarize(body));
    }

    private static String summarize(String body) {
        if (body == null || body.isBlank()) {
            return "";
        }
        String oneLine = body.replaceAll("\\s+", " ").trim();
        return ": " + (oneLine.length() > 200 ? oneLine.substring(0, 200) + "…" : oneLine);
    }

    public String provider() {
        return provider;
    }

    public Kind kind() {
        return kind;
    }

    public Integer httpStatus() {
        return httpStatus;
    }

    public boolean retryableOnSameProvider() {
        return kind == Kind.TRANSIENT;
    }
}
