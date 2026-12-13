package com.prism.security;

import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** Writes OpenAI-style error bodies from servlet filters (which run before MVC exception handling). */
final class JsonErrorWriter {

    private JsonErrorWriter() {
    }

    static void write(HttpServletResponse response, int status, String message, String type, String code)
            throws IOException {
        response.setStatus(status);
        // Header contract on every response: a rejected request was not served or cached and costs 0.
        response.setHeader("x-prism-provider", "none");
        response.setHeader("x-prism-cache", "bypass");
        response.setHeader("x-prism-fallback", "false");
        response.setHeader("x-prism-cost-usd", "0");
        response.setContentType("application/json");
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write("{\"error\":{\"message\":\"" + escape(message) + "\",\"type\":\"" + type
                + "\",\"code\":\"" + code + "\"}}");
    }

    private static String escape(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
