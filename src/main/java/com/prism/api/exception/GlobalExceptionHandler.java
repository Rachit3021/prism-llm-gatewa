package com.prism.api.exception;

import com.prism.api.DTO.ChatCompletionError;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Maps every failure to an OpenAI-style error body: {"error": {"message", "type", "code"}}. */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(GatewayException.class)
    public ResponseEntity<ChatCompletionError> handleGateway(GatewayException e) {
        return error(e.getStatus(), e.getMessage(), e.getType(), e.getCode());
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, HttpMediaTypeNotSupportedException.class})
    public ResponseEntity<ChatCompletionError> handleUnreadable(Exception e) {
        return error(HttpStatus.BAD_REQUEST, "Request body must be valid JSON", "invalid_request_error",
                "invalid_json");
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ChatCompletionError> handleIllegalArgument(IllegalArgumentException e) {
        return error(HttpStatus.BAD_REQUEST, e.getMessage(), "invalid_request_error", "invalid_request");
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ChatCompletionError> handleUnexpected(Exception e) {
        // Spring MVC's own client errors (unknown path, wrong HTTP method, missing parameter, ...) carry
        // their real 4xx status: answer with it instead of a 500, and don't log them as server errors.
        if (e instanceof ErrorResponse er && er.getStatusCode().is4xxClientError()) {
            HttpStatus status = HttpStatus.valueOf(er.getStatusCode().value());
            String detail = er.getBody().getDetail();
            return error(status, detail != null ? detail : status.getReasonPhrase(), "invalid_request_error",
                    clientErrorCode(status));
        }
        // Never echo internal details (which could include upstream data) to the client.
        log.error("Unhandled error", e);
        return error(HttpStatus.INTERNAL_SERVER_ERROR, "Internal gateway error", "server_error", "internal_error");
    }

    private static String clientErrorCode(HttpStatus status) {
        return switch (status) {
            case NOT_FOUND -> "not_found";
            case METHOD_NOT_ALLOWED -> "method_not_allowed";
            default -> "invalid_request";
        };
    }

    public static ResponseEntity<ChatCompletionError> error(HttpStatus status, String message, String type,
                                                            String code) {
        // Header contract on every response: a rejected/failed request was not served or cached and costs 0.
        return ResponseEntity.status(status)
                .contentType(MediaType.APPLICATION_JSON)
                .header("x-prism-provider", "none")
                .header("x-prism-cache", "bypass")
                .header("x-prism-fallback", "false")
                .header("x-prism-cost-usd", "0")
                .body(new ChatCompletionError(new ChatCompletionError.ErrorDetail(message, type, code)));
    }
}
