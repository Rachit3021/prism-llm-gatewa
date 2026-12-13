package com.prism.api.exception;

import com.prism.gateway.RequestStatus;
import org.springframework.http.HttpStatus;

/**
 * A data-plane rejection with a distinct, documented OpenAI-style error type.
 * Each factory method maps one rejection case to its HTTP status, error type and log status.
 */
public class GatewayException extends RuntimeException {

    private final HttpStatus status;
    private final String type;
    private final String code;
    private final RequestStatus logStatus;

    public GatewayException(HttpStatus status, String type, String code, RequestStatus logStatus, String message) {
        super(message);
        this.status = status;
        this.type = type;
        this.code = code;
        this.logStatus = logStatus;
    }

    public static GatewayException authentication(String message) {
        return new GatewayException(HttpStatus.UNAUTHORIZED, "authentication_error", "invalid_api_key",
                RequestStatus.REJECTED_AUTH, message);
    }

    public static GatewayException invalidRequest(String message) {
        return new GatewayException(HttpStatus.BAD_REQUEST, "invalid_request_error", "invalid_request",
                RequestStatus.REJECTED_INVALID, message);
    }

    public static GatewayException unknownModel(String model) {
        return new GatewayException(HttpStatus.NOT_FOUND, "not_found_error", "model_not_found",
                RequestStatus.REJECTED_UNKNOWN_MODEL, "The model '" + model + "' does not exist");
    }

    public static GatewayException modelNotAllowed(String model) {
        return new GatewayException(HttpStatus.FORBIDDEN, "model_not_allowed", "model_not_allowed",
                RequestStatus.REJECTED_ALLOWLIST, "This key is not allowed to use model '" + model + "'");
    }

    public static GatewayException rateLimited(String message) {
        return new GatewayException(HttpStatus.TOO_MANY_REQUESTS, "rate_limit_exceeded", "rate_limit_exceeded",
                RequestStatus.REJECTED_RATE_LIMIT, message);
    }

    public static GatewayException budgetExceeded(String message) {
        return new GatewayException(HttpStatus.PAYMENT_REQUIRED, "budget_exceeded", "budget_exceeded",
                RequestStatus.REJECTED_BUDGET, message);
    }

    public static GatewayException upstream(String message) {
        return new GatewayException(HttpStatus.BAD_GATEWAY, "upstream_error", "upstream_error",
                RequestStatus.UPSTREAM_ERROR, message);
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getType() {
        return type;
    }

    public String getCode() {
        return code;
    }

    public RequestStatus getLogStatus() {
        return logStatus;
    }
}
