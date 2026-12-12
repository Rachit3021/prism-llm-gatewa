package com.prism.api.DTO;

// Represents the error response returned by Prism
public record ChatCompletionErrorResponse(

        // Contains the actual error information
        ErrorDetail error

) {

    // Describes one API error
    public record ErrorDetail(

            // Human-readable explanation of the error
            String message,

            // Category of the error, such as authentication_error
            String type,

            // Request parameter associated with the error, if applicable
            String param,

            // Machine-readable error code
            String code

    ) {
    }
}