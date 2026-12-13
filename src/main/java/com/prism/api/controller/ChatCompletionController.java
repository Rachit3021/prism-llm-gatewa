package com.prism.api.controller;

import com.prism.gateway.GatewayService;
import com.prism.security.ApiKeyPrincipal;
import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import java.io.IOException;

/**
 * OpenAI-compatible data plane. All logic lives in {@link GatewayService}.
 *
 * <p>The response is written directly to the servlet output stream on the request's (virtual)
 * thread. This is deliberate: Spring MVC 7 wraps StreamingResponseBody output in a non-flushing
 * stream, which would buffer SSE until the end. Writing directly lets every chunk be flushed to
 * the client the moment it arrives from the provider.
 */
@RestController
@RequestMapping("/v1")
public class ChatCompletionController {

    private final GatewayService gateway;

    public ChatCompletionController(GatewayService gateway) {
        this.gateway = gateway;
    }

    // The body is taken raw so that unknown OpenAI fields pass through to the provider untouched.
    @PostMapping("/chat/completions")
    public void chatCompletions(@RequestBody(required = false) String body, Authentication auth,
                                HttpServletResponse response) throws IOException {
        // Rejections throw before anything is written, so the exception handler still renders them.
        ResponseEntity<StreamingResponseBody> result = gateway.chat((ApiKeyPrincipal) auth.getPrincipal(), body);
        response.setStatus(result.getStatusCode().value());
        result.getHeaders().forEach((name, values) -> values.forEach(v -> response.addHeader(name, v)));
        ServletOutputStream out = response.getOutputStream();
        result.getBody().writeTo(out);
        out.flush();
    }
}
