package com.prism.api.DTO;

// Represents an error response returned by Prism
public record ChatCompletionError(

        // Contains the main error details
        ErrorDetail error

) {

    // Represents the details of an individual error
    public record ErrorDetail(

            // Machine-readable error category
            String message,

            // Error type, such as authentication_error
            String type,

            // Specific error code for client applications
            String code

    ) {
    }
}