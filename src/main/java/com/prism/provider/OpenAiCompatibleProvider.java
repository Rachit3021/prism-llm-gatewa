package com.prism.provider;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.prism.config.GatewayConfig;
import io.netty.channel.ChannelOption;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.netty.http.client.HttpClient;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeoutException;

/**
 * Adapter for any OpenAI-compatible upstream (the mock providers, OpenRouter, ...).
 *
 * <p>Every call is bounded: connect timeout, a timeout for the upstream to start responding,
 * and for streams an idle timeout between chunks, so a slow or dead provider can never hang
 * the gateway.
 */
public class OpenAiCompatibleProvider implements ProviderAdapter {

    private static final ParameterizedTypeReference<ServerSentEvent<String>> SSE =
            new ParameterizedTypeReference<>() {
            };

    private final GatewayConfig.ProviderSpec spec;
    private final WebClient client;
    private final ObjectMapper mapper;
    private final Set<String> models;
    private final Duration timeout;
    private final Duration streamIdleTimeout;

    public OpenAiCompatibleProvider(GatewayConfig.ProviderSpec spec, WebClient.Builder builder, ObjectMapper mapper) {
        this.spec = spec;
        this.mapper = mapper;
        this.models = Set.copyOf(spec.models());
        this.timeout = Duration.ofMillis(spec.timeoutMs());
        this.streamIdleTimeout = Duration.ofMillis(Math.max(5000, spec.timeoutMs() * 5 / 2));
        HttpClient http = HttpClient.create()
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, (int) Math.min(spec.timeoutMs(), 3000));
        this.client = builder.clone()
                .baseUrl(spec.baseUrl())
                .clientConnector(new ReactorClientHttpConnector(http))
                .codecs(c -> c.defaultCodecs().maxInMemorySize(16 * 1024 * 1024))
                .build();
    }

    @Override
    public String name() {
        return spec.name();
    }

    @Override
    public boolean serves(String model) {
        return models.contains(model);
    }

    @Override
    public boolean isAvailable() {
        return spec.hasApiKey() && spec.baseUrl() != null && !spec.baseUrl().isBlank();
    }

    @Override
    public JsonNode complete(ObjectNode body, String model) {
        requireAvailable();
        ObjectNode upstreamBody = body.deepCopy();
        upstreamBody.put("model", model);
        upstreamBody.put("stream", false);
        upstreamBody.remove("stream_options");
        try {
            String raw = client.post()
                    .uri("/chat/completions")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + spec.apiKey())
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .bodyValue(mapper.writeValueAsString(upstreamBody))
                    .retrieve()
                    .onStatus(s -> s.isError(), this::toException)
                    .bodyToMono(String.class)
                    .timeout(timeout)
                    .block();
            if (raw == null || raw.isBlank()) {
                throw new ProviderException(name(), ProviderException.Kind.TRANSIENT, null, name() + " returned an empty body");
            }
            JsonNode json = mapper.readTree(raw);
            if (!json.has("choices")) {
                throw new ProviderException(name(), ProviderException.Kind.TRANSIENT, null,
                        name() + " returned a response without choices");
            }
            return json;
        } catch (ProviderException e) {
            throw e;
        } catch (Exception e) {
            throw classify(e);
        }
    }

    @Override
    public Flux<String> openStream(ObjectNode body, String model) {
        requireAvailable();
        ObjectNode upstreamBody = body.deepCopy();
        upstreamBody.put("model", model);
        upstreamBody.put("stream", true);
        // Ask for usage in the final chunk so streamed requests can be metered.
        upstreamBody.putObject("stream_options").put("include_usage", true);
        ResponseEntity<Flux<ServerSentEvent<String>>> entity;
        try {
            entity = client.post()
                    .uri("/chat/completions")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + spec.apiKey())
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.TEXT_EVENT_STREAM)
                    .bodyValue(mapper.writeValueAsString(upstreamBody))
                    .retrieve()
                    .onStatus(s -> s.isError(), this::toException)
                    .toEntityFlux(SSE)
                    // Bound the wait for the upstream to accept the request (status + headers).
                    .timeout(timeout)
                    .block();
        } catch (ProviderException e) {
            throw e;
        } catch (Exception e) {
            throw classify(e);
        }
        if (entity == null || entity.getBody() == null) {
            throw new ProviderException(name(), ProviderException.Kind.TRANSIENT, null, name() + " returned no stream");
        }
        return entity.getBody()
                // Idle timeout between chunks: a provider that goes silent mid-stream is cut off.
                .timeout(streamIdleTimeout)
                .mapNotNull(ServerSentEvent::data)
                .map(String::trim)
                .filter(d -> !d.isEmpty())
                .onErrorMap(e -> !(e instanceof ProviderException), this::classify);
    }

    @Override
    public List<float[]> embed(String model, List<String> inputs, int dimensions) {
        requireAvailable();
        try {
            ObjectNode req = mapper.createObjectNode();
            req.put("model", model);
            var arr = req.putArray("input");
            inputs.forEach(arr::add);
            String raw = client.post()
                    .uri("/embeddings")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + spec.apiKey())
                    .contentType(MediaType.APPLICATION_JSON)
                    .bodyValue(mapper.writeValueAsString(req))
                    .retrieve()
                    .onStatus(s -> s.isError(), this::toException)
                    .bodyToMono(String.class)
                    .timeout(timeout)
                    .block();
            JsonNode data = mapper.readTree(raw).path("data");
            List<float[]> out = new ArrayList<>();
            for (JsonNode item : data) {
                JsonNode emb = item.path("embedding");
                float[] v = new float[emb.size()];
                for (int i = 0; i < v.length; i++) {
                    v[i] = (float) emb.get(i).asDouble();
                }
                if (v.length != dimensions) {
                    throw new ProviderException(name(), ProviderException.Kind.PERMANENT, null,
                            "Embedding dimension " + v.length + " != expected " + dimensions);
                }
                out.add(v);
            }
            if (out.size() != inputs.size()) {
                throw new ProviderException(name(), ProviderException.Kind.TRANSIENT, null,
                        name() + " returned " + out.size() + " embeddings for " + inputs.size() + " inputs");
            }
            return out;
        } catch (ProviderException e) {
            throw e;
        } catch (Exception e) {
            throw classify(e);
        }
    }

    private void requireAvailable() {
        if (!isAvailable()) {
            throw new ProviderException(name(), ProviderException.Kind.PERMANENT, null,
                    name() + " is not configured (missing API key or base URL)");
        }
    }

    private Mono<? extends Throwable> toException(ClientResponse response) {
        int status = response.statusCode().value();
        return response.bodyToMono(String.class)
                .defaultIfEmpty("")
                .map(body -> ProviderException.fromStatus(name(), status, body));
    }

    private ProviderException classify(Throwable e) {
        if (e instanceof ProviderException pe) {
            return pe;
        }
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof ProviderException pe) {
                return pe;
            }
            if (t instanceof TimeoutException) {
                return new ProviderException(name(), ProviderException.Kind.TIMEOUT, null,
                        name() + " timed out after " + timeout.toMillis() + "ms");
            }
            if (t instanceof WebClientRequestException) {
                return new ProviderException(name(), ProviderException.Kind.TRANSIENT, null,
                        name() + " connection failed: " + t.getClass().getSimpleName());
            }
        }
        return new ProviderException(name(), ProviderException.Kind.TRANSIENT, null,
                name() + " call failed: " + e.getClass().getSimpleName());
    }
}
