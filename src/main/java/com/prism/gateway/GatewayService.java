package com.prism.gateway;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.prism.api.exception.GatewayException;
import com.prism.cache.SemanticCacheService;
import com.prism.config.PriceTable;
import com.prism.metering.BudgetLedger;
import com.prism.metering.RateLimiter;
import com.prism.metering.RequestLogService;
import com.prism.provider.FailoverExecutor;
import com.prism.routing.AutoRouter;
import com.prism.routing.ModelCatalog;
import com.prism.security.ApiKeyPrincipal;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
import reactor.core.publisher.Flux;

import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * The data-plane pipeline behind POST /v1/chat/completions.
 *
 * <p>Order of checks (documented contract):
 * <ol>
 *   <li>authentication (in {@code VirtualKeyAuthenticationFilter}) → 401 authentication_error</li>
 *   <li>request validation → 400 invalid_request_error</li>
 *   <li>model exists → 404 not_found_error</li>
 *   <li>model on the key's allowlist → 403 model_not_allowed</li>
 *   <li>requests/tokens per minute → 429 rate_limit_exceeded</li>
 *   <li>monthly budget → 402 budget_exceeded</li>
 *   <li>semantic cache lookup (hit → served at $0)</li>
 *   <li>auto routing (classify difficulty → tier)</li>
 *   <li>upstream call with retries and failover → 502 upstream_error if every provider fails</li>
 *   <li>metering (cost from provider-reported usage × price table) and request logging</li>
 * </ol>
 */
@Service
public class GatewayService {

    public static final String H_PROVIDER = "x-prism-provider";
    public static final String H_CACHE = "x-prism-cache";
    public static final String H_FALLBACK = "x-prism-fallback";
    public static final String H_COST = "x-prism-cost-usd";
    public static final String H_REQUEST_ID = "x-prism-request-id";
    public static final String H_ROUTE = "x-prism-route";
    public static final String H_RETRIES = "x-prism-retries";
    public static final String H_SIMILARITY = "x-prism-cache-similarity";

    private static final Logger log = LoggerFactory.getLogger(GatewayService.class);

    private final ObjectMapper mapper;
    private final ModelCatalog catalog;
    private final RateLimiter rateLimiter;
    private final BudgetLedger budget;
    private final SemanticCacheService cache;
    private final AutoRouter autoRouter;
    private final FailoverExecutor failover;
    private final PriceTable prices;
    private final RequestLogService requestLog;

    public GatewayService(ObjectMapper mapper, ModelCatalog catalog, RateLimiter rateLimiter, BudgetLedger budget,
                          SemanticCacheService cache, AutoRouter autoRouter, FailoverExecutor failover,
                          PriceTable prices, RequestLogService requestLog) {
        this.mapper = mapper;
        this.catalog = catalog;
        this.rateLimiter = rateLimiter;
        this.budget = budget;
        this.cache = cache;
        this.autoRouter = autoRouter;
        this.failover = failover;
        this.prices = prices;
        this.requestLog = requestLog;
    }

    public ResponseEntity<StreamingResponseBody> chat(ApiKeyPrincipal key, String rawBody) {
        RequestTrace trace = new RequestTrace();
        trace.virtualKeyId = key.keyId();
        trace.keyHint = key.keyHint();
        boolean handedOffToStream = false;
        try {
            ChatRequest request = ChatRequest.parse(parseJson(rawBody));
            trace.requestedModel = request.model();
            trace.stream = request.stream();

            // Admission: model, allowlist, rate limit, budget.
            if (!catalog.exists(request.model())) {
                throw GatewayException.unknownModel(request.model());
            }
            if (!key.allows(request.model())) {
                throw GatewayException.modelNotAllowed(request.model());
            }
            rateLimiter.acquire(key);
            budget.checkBudget(key);

            // Semantic cache (scoped to this key + requested model).
            Optional<String> bypass = cache.bypassReason(key, request);
            if (bypass.isEmpty()) {
                SemanticCacheService.Lookup lookup = cache.lookup(key, request.model(), request);
                if (lookup.hit().isPresent()) {
                    return serveCacheHit(key, request, lookup.hit().get(), trace);
                }
                trace.cache = "miss";
                // Nearest candidate's similarity, recorded so near-misses can be diagnosed from the log.
                trace.cacheSimilarity = lookup.nearestSimilarity() == null ? null : round(lookup.nearestSimilarity());
            } else {
                trace.cache = "bypass";
            }

            // Routing: alias/model chain, or classify difficulty for auto.
            List<String> chain;
            String routeTier = null;
            if (catalog.isAuto(request.model())) {
                AutoRouter.Decision decision = autoRouter.route(request.lastUserMessage());
                routeTier = decision.tier();
                trace.routeReason = decision.reason();
                trace.classifierCostUsd = decision.classification().costUsd();
                chain = catalog.chainFor(decision.tier()).orElseThrow();
                log.info("auto routed to tier '{}': {}", decision.tier(), decision.reason());
            } else {
                chain = catalog.chainFor(request.model()).orElseThrow();
            }

            if (request.stream()) {
                ResponseEntity<StreamingResponseBody> response = startStream(key, request, chain, routeTier, trace);
                handedOffToStream = true; // the stream writer logs the trace when it finishes
                return response;
            }
            return complete(key, request, chain, routeTier, trace, bypass.isEmpty());

        } catch (GatewayException e) {
            trace.status = e.getLogStatus();
            trace.httpStatus = e.getStatus().value();
            trace.errorMessage = e.getMessage();
            if (e.getLogStatus().value().startsWith("rejected_")) {
                trace.cache = null;
            }
            throw e;
        } catch (RuntimeException e) {
            trace.status = RequestStatus.INTERNAL_ERROR;
            trace.httpStatus = 500;
            trace.errorMessage = e.getClass().getSimpleName();
            throw e;
        } finally {
            if (!handedOffToStream) {
                requestLog.record(trace);
            }
        }
    }

    // ------------------------------------------------------------------ non-streaming

    private ResponseEntity<StreamingResponseBody> complete(ApiKeyPrincipal key, ChatRequest request, List<String> chain,
                                            String routeTier, RequestTrace trace, boolean cacheable) {
        FailoverExecutor.Outcome<JsonNode> outcome;
        try {
            outcome = failover.complete(request.body(), chain);
        } catch (FailoverExecutor.AllProvidersFailedException e) {
            trace.retries = e.retries();
            throw upstreamFailure(request, e);
        }
        trace.resolvedProvider = outcome.provider();
        trace.resolvedModel = outcome.model();
        trace.fallback = outcome.fallback();
        trace.retries = outcome.retries();
        trace.upstreamLatencyMs = outcome.upstreamLatencyMs();

        JsonNode response = outcome.value();
        JsonNode usage = response.path("usage");
        if (usage.isObject()) {
            trace.promptTokens = usage.path("prompt_tokens").asLong(0);
            trace.completionTokens = usage.path("completion_tokens").asLong(0);
            trace.costUsd = prices.cost(outcome.model(), trace.promptTokens, trace.completionTokens);
        } else {
            trace.errorMessage = "provider response had no usage; cost recorded as 0";
            log.warn("Provider {} returned no usage for model {}", outcome.provider(), outcome.model());
        }
        BigDecimal total = trace.totalCost();
        budget.record(key.keyId(), trace.promptTokens, trace.completionTokens, total);
        rateLimiter.recordTokens(key.keyId(), trace.promptTokens + trace.completionTokens);
        trace.status = RequestStatus.OK;
        trace.httpStatus = 200;

        String body = write(response);
        if (cacheable && isCompleteAnswer(response)) {
            cache.store(key, request.model(), request, body, outcome.provider(), outcome.model());
        }

        HttpHeaders headers = baseHeaders(trace, outcome.provider() + "/" + outcome.model(), trace.cache,
                outcome.fallback(), routeTier);
        headers.set(H_COST, PriceTable.format(total));
        return json(body, headers);
    }

    /** JSON responses are written through the same StreamingResponseBody type as SSE (one handler type). */
    private static ResponseEntity<StreamingResponseBody> json(String body, HttpHeaders headers) {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setContentLength(bytes.length);
        StreamingResponseBody writer = out -> out.write(bytes);
        return new ResponseEntity<>(writer, headers, HttpStatus.OK);
    }

    private static boolean isCompleteAnswer(JsonNode response) {
        JsonNode choice = response.path("choices").path(0);
        String content = choice.path("message").path("content").asText("");
        return !content.isBlank() && !"length".equals(choice.path("finish_reason").asText());
    }

    // ------------------------------------------------------------------ cache hits

    private ResponseEntity<StreamingResponseBody> serveCacheHit(ApiKeyPrincipal key, ChatRequest request, SemanticCacheService.Hit hit,
                                            RequestTrace trace) {
        trace.cache = "hit";
        trace.cacheSimilarity = round(hit.similarity());
        trace.status = RequestStatus.CACHE_HIT;
        trace.httpStatus = 200;
        trace.routeReason = "served from semantic cache (similarity " + round(hit.similarity()) + ")";
        budget.record(key.keyId(), 0, 0, BigDecimal.ZERO);

        String provider = hit.provider() + "/" + hit.servedModel();
        HttpHeaders headers = baseHeaders(trace, provider, "hit", false, null);
        headers.set(H_COST, "0");
        headers.set(H_SIMILARITY, String.valueOf(round(hit.similarity())));

        if (!request.stream()) {
            return json(hit.responseJson(), headers);
        }
        // Streaming request served from cache: replay the stored answer as SSE chunks.
        headers.setContentType(MediaType.TEXT_EVENT_STREAM);
        headers.setCacheControl("no-cache");
        StreamingResponseBody body = out -> {
            JsonNode cached = mapper.readTree(hit.responseJson());
            String id = cached.path("id").asText("chatcmpl-cache");
            String model = cached.path("model").asText(hit.servedModel());
            String content = cached.path("choices").path(0).path("message").path("content").asText("");
            writeEvent(out, chunk(id, model, mapper.createObjectNode().put("role", "assistant").put("content", ""), null));
            for (String piece : content.split("(?<= )")) {
                writeEvent(out, chunk(id, model, mapper.createObjectNode().put("content", piece), null));
            }
            writeEvent(out, chunk(id, model, mapper.createObjectNode(), "stop"));
            writeEvent(out, "[DONE]");
        };
        return new ResponseEntity<>(body, headers, HttpStatus.OK);
    }

    private String chunk(String id, String model, ObjectNode delta, String finishReason) {
        return write(chunkNode(id, model, delta, finishReason));
    }

    private ObjectNode chunkNode(String id, String model, ObjectNode delta, String finishReason) {
        ObjectNode node = mapper.createObjectNode();
        node.put("id", id);
        node.put("object", "chat.completion.chunk");
        node.put("model", model);
        ObjectNode choice = node.putArray("choices").addObject();
        choice.put("index", 0);
        choice.set("delta", delta);
        if (finishReason == null) {
            choice.putNull("finish_reason");
        } else {
            choice.put("finish_reason", finishReason);
        }
        return node;
    }

    // ------------------------------------------------------------------ streaming

    private ResponseEntity<StreamingResponseBody> startStream(ApiKeyPrincipal key, ChatRequest request,
                                                              List<String> chain, String routeTier,
                                                              RequestTrace trace) {
        FailoverExecutor.Outcome<Flux<String>> outcome;
        try {
            // Blocks only until an upstream accepts the request, so failover happens before any byte is sent.
            outcome = failover.openStream(request.body(), chain);
        } catch (FailoverExecutor.AllProvidersFailedException e) {
            trace.retries = e.retries();
            throw upstreamFailure(request, e);
        }
        trace.resolvedProvider = outcome.provider();
        trace.resolvedModel = outcome.model();
        trace.fallback = outcome.fallback();
        trace.retries = outcome.retries();
        trace.upstreamLatencyMs = outcome.upstreamLatencyMs();
        boolean cacheable = "miss".equals(trace.cache);

        HttpHeaders headers = baseHeaders(trace, outcome.provider() + "/" + outcome.model(), trace.cache,
                outcome.fallback(), routeTier);
        headers.setContentType(MediaType.TEXT_EVENT_STREAM);
        headers.setCacheControl("no-cache");
        headers.set("X-Accel-Buffering", "no"); // keep reverse proxies from buffering the stream

        StreamingResponseBody body = out -> pipeStream(out, outcome, key, request, trace, cacheable);
        return new ResponseEntity<>(body, headers, HttpStatus.OK);
    }

    /** Forwards each upstream chunk to the client as soon as it arrives; meters on completion. */
    private void pipeStream(OutputStream out, FailoverExecutor.Outcome<Flux<String>> outcome, ApiKeyPrincipal key,
                            ChatRequest request, RequestTrace trace, boolean cacheable) {
        StringBuilder content = new StringBuilder();
        String completionId = null;
        String finishReason = null;
        boolean sawDone = false;
        boolean clientGone = false;
        try (Stream<String> chunks = outcome.value().toStream(1)) {
            var it = chunks.iterator();
            while (it.hasNext()) {
                String data = it.next();
                if ("[DONE]".equals(data)) {
                    sawDone = true;
                    break;
                }
                try {
                    JsonNode node = mapper.readTree(data);
                    if (completionId == null) {
                        completionId = node.path("id").asText(null);
                    }
                    JsonNode choice = node.path("choices").path(0);
                    String piece = choice.path("delta").path("content").asText("");
                    content.append(piece);
                    if (choice.hasNonNull("finish_reason")) {
                        finishReason = choice.path("finish_reason").asText();
                    }
                    JsonNode usage = node.path("usage");
                    if (usage.isObject()) {
                        trace.promptTokens = usage.path("prompt_tokens").asLong(0);
                        trace.completionTokens = usage.path("completion_tokens").asLong(0);
                    }
                } catch (Exception ignored) {
                    // Non-JSON keep-alive or comment payloads are forwarded untouched.
                }
                writeEvent(out, data);
            }
            // Headers went out before the cost was known: report it as an SSE comment (ignored by SDKs).
            if (trace.promptTokens > 0 || trace.completionTokens > 0) {
                BigDecimal streamed = prices.cost(outcome.model(), trace.promptTokens, trace.completionTokens)
                        .add(trace.classifierCostUsd == null ? BigDecimal.ZERO : trace.classifierCostUsd);
                out.write((": x-prism-cost-usd " + PriceTable.format(streamed) + "\n\n")
                        .getBytes(StandardCharsets.UTF_8));
            }
            writeEvent(out, "[DONE]");
            trace.status = RequestStatus.OK;
            trace.httpStatus = 200;
        } catch (IOException clientDisconnected) {
            // Closing the Java stream cancels the upstream subscription.
            clientGone = true;
            trace.status = RequestStatus.STREAM_ERROR;
            trace.httpStatus = 200;
            trace.errorMessage = "client disconnected mid-stream";
        } catch (RuntimeException upstreamFailure) {
            // Provider died mid-stream: terminate the client stream with an error event (no splicing).
            trace.status = RequestStatus.STREAM_ERROR;
            trace.httpStatus = 200;
            trace.errorMessage = "upstream failed mid-stream: " + upstreamFailure.getMessage();
            try {
                ObjectNode err = mapper.createObjectNode();
                err.putObject("error").put("message", "Upstream provider failed mid-stream")
                        .put("type", "upstream_error").put("code", "stream_interrupted");
                writeEvent(out, write(err));
                writeEvent(out, "[DONE]");
            } catch (IOException ignored) {
                clientGone = true;
            }
        } finally {
            settleStream(key, request, trace, outcome, content, completionId, finishReason, cacheable && !clientGone);
        }
    }

    private void settleStream(ApiKeyPrincipal key, ChatRequest request, RequestTrace trace,
                              FailoverExecutor.Outcome<Flux<String>> outcome, StringBuilder content,
                              String completionId, String finishReason, boolean cacheable) {
        try {
            if (trace.promptTokens > 0 || trace.completionTokens > 0) {
                trace.costUsd = prices.cost(outcome.model(), trace.promptTokens, trace.completionTokens);
            } else if (trace.status == RequestStatus.OK) {
                trace.errorMessage = "stream had no usage chunk; cost recorded as 0";
            }
            // In-flight streams are billed even if they push spend past the budget (documented).
            budget.record(key.keyId(), trace.promptTokens, trace.completionTokens, trace.totalCost());
            rateLimiter.recordTokens(key.keyId(), trace.promptTokens + trace.completionTokens);

            if (cacheable && trace.status == RequestStatus.OK && !content.isEmpty() && !"length".equals(finishReason)) {
                ObjectNode resp = mapper.createObjectNode();
                resp.put("id", completionId == null ? "chatcmpl-" + trace.requestId() : completionId);
                resp.put("object", "chat.completion");
                resp.put("model", outcome.model());
                ObjectNode choice = resp.putArray("choices").addObject();
                choice.put("index", 0);
                choice.putObject("message").put("role", "assistant").put("content", content.toString());
                choice.put("finish_reason", finishReason == null ? "stop" : finishReason);
                resp.putObject("usage").put("prompt_tokens", trace.promptTokens)
                        .put("completion_tokens", trace.completionTokens)
                        .put("total_tokens", trace.promptTokens + trace.completionTokens);
                cache.store(key, request.model(), request, write(resp), outcome.provider(), outcome.model());
            }
        } catch (Exception e) {
            log.error("Failed to settle streamed request {}", trace.requestId(), e);
        } finally {
            requestLog.record(trace);
        }
    }

    // ------------------------------------------------------------------ helpers

    private HttpHeaders baseHeaders(RequestTrace trace, String provider, String cacheState, boolean fallback,
                                    String routeTier) {
        HttpHeaders headers = new HttpHeaders();
        headers.set(H_PROVIDER, provider);
        headers.set(H_CACHE, cacheState == null ? "bypass" : cacheState);
        headers.set(H_FALLBACK, String.valueOf(fallback));
        headers.set(H_REQUEST_ID, trace.requestId().toString());
        headers.set(H_RETRIES, String.valueOf(trace.retries));
        if (routeTier != null) {
            headers.set(H_ROUTE, routeTier);
        }
        return headers;
    }

    private GatewayException upstreamFailure(ChatRequest request, FailoverExecutor.AllProvidersFailedException e) {
        log.warn("All providers failed for model '{}': {}", request.model(), String.join("; ", e.failures()));
        return GatewayException.upstream("All providers failed for model '" + request.model() + "' ("
                + UpstreamFailureSummary.summarize(e.failures()) + ")");
    }

    private static void writeEvent(OutputStream out, String data) throws IOException {
        out.write(("data: " + data + "\n\n").getBytes(StandardCharsets.UTF_8));
        out.flush();
    }

    private JsonNode parseJson(String raw) {
        if (raw == null || raw.isBlank()) {
            throw GatewayException.invalidRequest("Request body is required");
        }
        try {
            return mapper.readTree(raw);
        } catch (Exception e) {
            throw GatewayException.invalidRequest("Request body must be valid JSON");
        }
    }

    private String write(JsonNode node) {
        try {
            return mapper.writeValueAsString(node);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialise JSON", e);
        }
    }

    private static double round(double v) {
        return Math.round(v * 10000.0) / 10000.0;
    }
}
