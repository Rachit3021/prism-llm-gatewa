package com.prism.api;

import com.prism.api.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void wrongHttpMethodIs405NotInternalError() {
        var response = handler.handleUnexpected(new HttpRequestMethodNotSupportedException("GET", List.of("POST")));
        assertThat(response.getStatusCode().value()).isEqualTo(405);
        assertThat(response.getBody().error().code()).isEqualTo("method_not_allowed");
        assertThat(response.getHeaders().getFirst("x-prism-cost-usd")).isEqualTo("0");
    }

    @Test
    void unknownPathIs404() {
        var response = handler.handleUnexpected(new NoResourceFoundException(HttpMethod.GET, "/favicon.ico", "favicon.ico"));
        assertThat(response.getStatusCode().value()).isEqualTo(404);
        assertThat(response.getBody().error().code()).isEqualTo("not_found");
    }

    @Test
    void unexpectedFailureStays500WithoutDetails() {
        var response = handler.handleUnexpected(new IllegalStateException("secret upstream body"));
        assertThat(response.getStatusCode().value()).isEqualTo(500);
        assertThat(response.getBody().error().message()).isEqualTo("Internal gateway error");
    }
}
