package com.prism.gateway;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.prism.api.exception.GatewayException;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * A validated OpenAI chat-completions request. The original JSON is kept so that every field
 * the caller sent (top_p, tools, response_format, ...) is forwarded upstream unchanged; the
 * gateway only rewrites {@code model} and {@code stream}.
 */
public record ChatRequest(ObjectNode body, String model, boolean stream, List<Message> messages) {

    private static final Set<String> ROLES = Set.of("system", "developer", "user", "assistant", "tool");

    public record Message(String role, String content) {
    }

    public static ChatRequest parse(JsonNode json) {
        if (json == null || !json.isObject()) {
            throw GatewayException.invalidRequest("Request body must be a JSON object");
        }
        ObjectNode body = (ObjectNode) json;
        JsonNode model = body.get("model");
        if (model == null || !model.isTextual() || model.asText().isBlank()) {
            throw GatewayException.invalidRequest("'model' is required");
        }
        JsonNode messages = body.get("messages");
        if (messages == null || !messages.isArray() || messages.isEmpty()) {
            throw GatewayException.invalidRequest("'messages' must be a non-empty array");
        }
        List<Message> parsed = new ArrayList<>();
        for (JsonNode m : messages) {
            String role = m.path("role").asText("");
            if (!ROLES.contains(role)) {
                throw GatewayException.invalidRequest("Unsupported message role: '" + role + "'");
            }
            parsed.add(new Message(role, textOf(m.get("content"))));
        }
        JsonNode temperature = body.get("temperature");
        if (temperature != null && !temperature.isNull()
                && (!temperature.isNumber() || temperature.asDouble() < 0 || temperature.asDouble() > 2)) {
            throw GatewayException.invalidRequest("'temperature' must be a number between 0 and 2");
        }
        JsonNode maxTokens = body.get("max_tokens");
        if (maxTokens != null && !maxTokens.isNull() && (!maxTokens.canConvertToInt() || maxTokens.asInt() <= 0)) {
            throw GatewayException.invalidRequest("'max_tokens' must be a positive integer");
        }
        JsonNode stream = body.get("stream");
        if (stream != null && !stream.isNull() && !stream.isBoolean()) {
            throw GatewayException.invalidRequest("'stream' must be a boolean");
        }
        return new ChatRequest(body, model.asText().trim(), stream != null && stream.asBoolean(false),
                List.copyOf(parsed));
    }

    /** Message content may be a string or an array of content parts; text parts are concatenated. */
    private static String textOf(JsonNode content) {
        if (content == null || content.isNull()) {
            return "";
        }
        if (content.isTextual()) {
            return content.asText();
        }
        if (content.isArray()) {
            StringBuilder sb = new StringBuilder();
            for (JsonNode part : content) {
                if ("text".equals(part.path("type").asText())) {
                    if (!sb.isEmpty()) {
                        sb.append('\n');
                    }
                    sb.append(part.path("text").asText());
                }
            }
            return sb.toString();
        }
        return content.toString();
    }

    /** The last user message: the "question" used for routing and cache matching. */
    public String lastUserMessage() {
        for (int i = messages.size() - 1; i >= 0; i--) {
            if ("user".equals(messages.get(i).role())) {
                return messages.get(i).content();
            }
        }
        return messages.get(messages.size() - 1).content();
    }

    /** Every message before the last user message (system prompt and earlier turns). */
    public List<Message> context() {
        for (int i = messages.size() - 1; i >= 0; i--) {
            if ("user".equals(messages.get(i).role())) {
                return messages.subList(0, i);
            }
        }
        return List.of();
    }
}
