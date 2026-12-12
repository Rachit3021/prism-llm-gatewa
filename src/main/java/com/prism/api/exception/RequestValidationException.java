
package com.prism.api.exception;

// Custom exception for validation errors in Prism API requests
public class RequestValidationException extends RuntimeException {

    // Stores a machine-readable error code
    private final String errorCode;

    // Creates an exception with a message and an error code
    public RequestValidationException(String message, String errorCode) {

        // Passes the error message to the parent RuntimeException class
        super(message);

        // Stores the specific error code
        this.errorCode = errorCode;
    }

    // Returns the error code for the API error response
    public String getErrorCode() {
        return errorCode;
    }
}
