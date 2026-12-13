package com.prism.gateway;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.prism.api.exception.GatewayException;
import com.prism.security.ApiKeyPrincipal;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Request validation, pass-through of unknown fields, allowlists and key masking. */
class ChatRequestAndPolicyTest {

    private final ObjectMapper mapper = new ObjectMapper();

    private ChatRequest parse(String json) throws Exception {
        return ChatRequest.parse(mapper.readTree(json));
    }

    @Test
    void validRequestKeepsUnknownFieldsForPassThrough() throws Exception {
        ChatRequest r = parse("{\"model\":\"fast\",\"top_p\":0.5,\"stream\":true,"
                + "\"messages\":[{\"role\":\"system\",\"content\":\"be brief\"},{\"role\":\"user\",\"content\":\"hi\"}]}");
        assertEquals("fast", r.model());
        assertTrue(r.stream());
        assertEquals(0.5, r.body().path("top_p").asDouble());
        assertEquals("hi", r.lastUserMessage());
        assertEquals(1, r.context().size());
    }

    @Test
    void contentPartsArraysAreReadAsText() throws Exception {
        ChatRequest r = parse("{\"model\":\"fast\",\"messages\":[{\"role\":\"user\",\"content\":"
                + "[{\"type\":\"text\",\"text\":\"hello\"},{\"type\":\"text\",\"text\":\"world\"}]}]}");
        assertEquals("hello\nworld", r.lastUserMessage());
    }

    @Test
    void malformedRequestsAreInvalidRequestErrors() {
        for (String bad : List.of(
                "{\"messages\":[{\"role\":\"user\",\"content\":\"x\"}]}",
                "{\"model\":\"fast\",\"messages\":[]}",
                "{\"model\":\"fast\",\"messages\":[{\"role\":\"wizard\",\"content\":\"x\"}]}",
                "{\"model\":\"fast\",\"temperature\":5,\"messages\":[{\"role\":\"user\",\"content\":\"x\"}]}",
                "{\"model\":\"fast\",\"max_tokens\":0,\"messages\":[{\"role\":\"user\",\"content\":\"x\"}]}",
                "{\"model\":\"fast\",\"stream\":\"yes\",\"messages\":[{\"role\":\"user\",\"content\":\"x\"}]}")) {
            GatewayException e = assertThrows(GatewayException.class, () -> parse(bad), bad);
            assertEquals(400, e.getStatus().value());
            assertEquals("invalid_request_error", e.getType());
        }
    }

    @Test
    void allowlistIsExact() {
        ApiKeyPrincipal key = new ApiKeyPrincipal(UUID.randomUUID(), "h", "search", UUID.randomUUID(),
                BigDecimal.ONE, BigDecimal.ONE, 60, null, List.of("fast"), true, 0.92);
        assertTrue(key.allows("fast"));
        assertFalse(key.allows("smart"));
        assertFalse(key.allows("auto"));
        assertFalse(key.allows("alpha-small"), "concrete models must be allowlisted explicitly");
    }

    @Test
    void rejectionTypesAreDistinct() {
        assertEquals(401, GatewayException.authentication("x").getStatus().value());
        assertEquals(403, GatewayException.modelNotAllowed("smart").getStatus().value());
        assertEquals(404, GatewayException.unknownModel("nope").getStatus().value());
        assertEquals(429, GatewayException.rateLimited("x").getStatus().value());
        assertEquals(402, GatewayException.budgetExceeded("x").getStatus().value());
        assertEquals(502, GatewayException.upstream("x").getStatus().value());
        assertEquals("budget_exceeded", GatewayException.budgetExceeded("x").getType());
        assertEquals("rate_limit_exceeded", GatewayException.rateLimited("x").getType());
    }

    @Test
    void keyHintNeverRevealsTheFullKey() {
        String hint = ApiKeyPrincipal.hint("prism-sk-search-1a2b3c");
        assertEquals("prism-sk-sea…2b3c", hint);
        assertFalse(hint.contains("search-1a2b3c"));
    }
}
