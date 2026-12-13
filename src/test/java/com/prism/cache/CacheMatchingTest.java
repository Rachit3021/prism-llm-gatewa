package com.prism.cache;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.prism.gateway.ChatRequest;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Cache decisions: similarity of the provided sample pairs and the exact-match scope (context + anchors). */
class CacheMatchingTest {

    private static final int DIMS = 1536;
    private final ObjectMapper mapper = new ObjectMapper();

    private static double sim(String a, String b) {
        return LexicalEmbedder.cosine(LexicalEmbedder.embed(a, DIMS), LexicalEmbedder.embed(b, DIMS));
    }

    private ChatRequest request(String json) throws Exception {
        return ChatRequest.parse(mapper.readTree(json));
    }

    @Test
    void paraphrasePairAHitsAtTheStrictestSeedThreshold() {
        double s = sim("How do I reset my password on the dashboard?",
                "What are the steps to reset my dashboard password?");
        assertTrue(s >= 0.92, "pair A similarity " + s);
    }

    @Test
    void nearMissWithDifferentIntentStaysBelowThreshold() {
        double s = sim("How do I reset my password on the dashboard?",
                "How do I reset my two-factor authentication on the dashboard?");
        assertTrue(s < 0.85, "a1 vs a3 similarity " + s);
    }

    @Test
    void unrelatedPromptsAreFarApart() {
        assertTrue(sim("What is the refund policy for annual plans?", "Compare TCP and UDP for game servers.") < 0.3);
    }

    @Test
    void anchorsMakeNumbersAndIdsPartOfTheExactScope() throws Exception {
        ChatRequest a = request("{\"model\":\"fast\",\"messages\":[{\"role\":\"user\",\"content\":\"Refund order 1234\"}]}");
        ChatRequest b = request("{\"model\":\"fast\",\"messages\":[{\"role\":\"user\",\"content\":\"Refund order 5678\"}]}");
        ChatRequest c = request("{\"model\":\"fast\",\"messages\":[{\"role\":\"user\",\"content\":\"Please refund order 1234\"}]}");
        assertNotEquals(SemanticCacheService.contextHash(a), SemanticCacheService.contextHash(b));
        assertEquals(SemanticCacheService.contextHash(a), SemanticCacheService.contextHash(c));
    }

    @Test
    void conversationHistoryMustMatchExactly() throws Exception {
        String q = "{\"role\":\"user\",\"content\":\"What happens when the pool is exhausted?\"}";
        ChatRequest withHistory = request("{\"model\":\"fast\",\"messages\":[{\"role\":\"user\",\"content\":"
                + "\"What is connection pooling?\"},{\"role\":\"assistant\",\"content\":\"It reuses connections.\"},"
                + q + "]}");
        ChatRequest standalone = request("{\"model\":\"fast\",\"messages\":[" + q + "]}");
        assertEquals(withHistory.lastUserMessage(), standalone.lastUserMessage());
        assertNotEquals(SemanticCacheService.contextHash(withHistory), SemanticCacheService.contextHash(standalone));
    }

    @Test
    void differentSystemPromptsDoNotShareEntries() throws Exception {
        ChatRequest pirate = request("{\"model\":\"fast\",\"messages\":[{\"role\":\"system\",\"content\":\"Talk like a pirate\"},"
                + "{\"role\":\"user\",\"content\":\"What is DNS?\"}]}");
        ChatRequest plain = request("{\"model\":\"fast\",\"messages\":[{\"role\":\"user\",\"content\":\"What is DNS?\"}]}");
        assertNotEquals(SemanticCacheService.contextHash(pirate), SemanticCacheService.contextHash(plain));
    }
}
