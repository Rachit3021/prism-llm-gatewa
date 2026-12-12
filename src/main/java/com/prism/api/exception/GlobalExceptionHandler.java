
package com.prism.api.exception;

import com.prism.api.DTO.ChatCompletionError;
import com.prism.metering.BudgetExceededException;
import com.prism.metering.RateLimitExceededException;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

// Handles exceptions globally across REST controllers.
@RestControllerAdvice
public class GlobalExceptionHandler {

    // Handles custom request validation errors.
    @ExceptionHandler(RequestValidationException.class)
    public ResponseEntity<ChatCompletionError> handleValidationException(
            RequestValidationException exception) {

        ChatCompletionError error = new ChatCompletionError(
                new ChatCompletionError.ErrorDetail(
                        exception.getMessage(),
                        "invalid_request_error",
                        exception.getErrorCode()
                )
        );

        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .body(error);
    }

    // Handles general invalid argument errors.
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ChatCompletionError> handleIllegalArgument(
            IllegalArgumentException exception) {

        ChatCompletionError error = new ChatCompletionError(
                new ChatCompletionError.ErrorDetail(
                        exception.getMessage(),
                        "invalid_request_error",
                        "invalid_request"
                )
        );

        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .body(error);
    }

    // Handles monthly budget limit violations.
    @ExceptionHandler(BudgetExceededException.class)
    public ResponseEntity<ChatCompletionError> handleBudgetExceeded(
            BudgetExceededException exception) {

        ChatCompletionError error = new ChatCompletionError(
                new ChatCompletionError.ErrorDetail(
                        exception.getMessage(),
                        "insufficient_quota",
                        "insufficient_quota"
                )
        );

        return ResponseEntity
                .status(HttpStatus.TOO_MANY_REQUESTS)
                .body(error);
    }

    // Handles requests-per-minute limit violations.
    @ExceptionHandler(RateLimitExceededException.class)
    public ResponseEntity<ChatCompletionError> handleRateLimitExceeded(
            RateLimitExceededException exception) {

        ChatCompletionError error = new ChatCompletionError(
                new ChatCompletionError.ErrorDetail(
                        exception.getMessage(),
                        "rate_limit_error",
                        "rate_limit_exceeded"
                )
        );

        return ResponseEntity
                .status(HttpStatus.TOO_MANY_REQUESTS)
                .body(error);
    }
}
