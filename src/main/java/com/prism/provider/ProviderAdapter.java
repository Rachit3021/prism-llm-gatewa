package com.prism.provider;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import reactor.core.publisher.Flux;

import java.util.List;

/**
 * Adapter between the gateway core and one upstream provider. The core never talks HTTP
 * to providers directly, so real providers, the Python mock providers, or in-process fakes
 * (in tests) are interchangeable.
 */
public interface ProviderAdapter {

    String name();

    boolean serves(String model);

    /** True when the provider is configured well enough to be called (e.g. has an API key). */
    boolean isAvailable();

    /**
     * Non-streaming chat completion. {@code body} is the caller's OpenAI request; the adapter sets
     * {@code model} and {@code stream=false}. Returns the provider's JSON response.
     * Throws {@link ProviderException} on any failure, including timeouts.
     */
    JsonNode complete(ObjectNode body, String model);

    /**
     * Opens a streaming chat completion and returns once the upstream has accepted the request
     * (HTTP status received), so failover can happen before any byte reaches the client.
     * The returned flux emits SSE {@code data} payloads (JSON chunks, then "[DONE]") as they arrive.
     */
    Flux<String> openStream(ObjectNode body, String model);

    /** Embeddings for semantic caching. Optional: default is unsupported. */
    default List<float[]> embed(String model, List<String> inputs, int dimensions) {
        throw new ProviderException(name(), ProviderException.Kind.PERMANENT, null,
                name() + " does not support embeddings");
    }
}
