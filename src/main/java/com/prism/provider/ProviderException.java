
package com.prism.provider;

// Represents an error returned by an AI provider.
public class ProviderException extends RuntimeException {

    // Indicates whether Prism should retry this provider request.
    private final boolean retryable;

    // Creates a provider exception with a message and retry decision.
    public ProviderException(String message, boolean retryable) {
        super(message);
        this.retryable = retryable;
    }

    // Allows the execution service to check whether retry is appropriate.
    public boolean isRetryable() {
        return retryable;
    }
}
