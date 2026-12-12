
package com.prism.provider;

import com.prism.api.DTO.ChatCompletionRequest;
import com.prism.api.DTO.ChatCompletionResponse;
import com.prism.orchestration.ModelPricingConfiguration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;

import reactor.core.publisher.Mono;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class OpenRouterProviderTest {

    private ExchangeFunction exchangeFunction;

    private OpenRouterProvider provider;

    private static final String API_KEY = "test-api-key";

    private static final String BASE_URL =
            "https://openrouter.ai/api/v1";

    // Prepare a mocked HTTP client before every test.
    @BeforeEach
    void setUp() {

        // Mock the component responsible for executing HTTP requests.
        exchangeFunction = mock(ExchangeFunction.class);

        // Create a WebClient builder using the mocked HTTP exchange.
        WebClient.Builder webClientBuilder = WebClient.builder()
                .exchangeFunction(exchangeFunction);

        // Create model pricing configuration for the test.
        ModelPricingConfiguration configuration =
                new ModelPricingConfiguration(
                        List.of(
                                new ModelPricingConfiguration.ModelPricing(
                                        "openai/gpt-5-mini",
                                        "openrouter",
                                        new BigDecimal("0.25"),
                                        new BigDecimal("2.00")
                                ),
                                new ModelPricingConfiguration.ModelPricing(
                                        "google/gemini-2.5-flash",
                                        "openrouter",
                                        new BigDecimal("0.30"),
                                        new BigDecimal("2.50")
                                ),
                                new ModelPricingConfiguration.ModelPricing(
                                        "test/mock-model",
                                        "mock",
                                        BigDecimal.ZERO,
                                        BigDecimal.ZERO
                                )
                        )
                );

        // Instantiate the provider with test configuration.
        provider = new OpenRouterProvider(
                webClientBuilder,
                configuration,
                BASE_URL,
                API_KEY
        );
    }

    // Test that the provider returns its configured name.
    @Test
    void getProviderNameShouldReturnOpenRouter() {

        assertEquals("openrouter", provider.getProviderName());
    }

    // Test that only configured OpenRouter models are supported.
    @Test
    void supportsModelShouldRecognizeConfiguredModels() {

        assertTrue(provider.supportsModel("openai/gpt-5-mini"));

        assertTrue(provider.supportsModel("google/gemini-2.5-flash"));

        assertFalse(provider.supportsModel("test/mock-model"));

        assertFalse(provider.supportsModel("unknown/model"));

        assertFalse(provider.supportsModel(null));
    }

    // Test that a successful OpenRouter response is parsed correctly.
    @Test
    void createChatCompletionShouldReturnParsedResponse() {

        String responseJson = """
                {
                  "id": "chatcmpl-test123",
                  "object": "chat.completion",
                  "created": 1797000000,
                  "model": "openai/gpt-5-mini",
                  "choices": [
                    {
                      "index": 0,
                      "message": {
                        "role": "assistant",
                        "content": "Hello from OpenRouter!"
                      },
                      "finish_reason": "stop"
                    }
                  ],
                  "usage": {
                    "prompt_tokens": 10,
                    "completion_tokens": 8,
                    "total_tokens": 18
                  }
                }
                """;

        // Configure the mocked HTTP client to return HTTP 200.
        ClientResponse clientResponse = ClientResponse
                .create(HttpStatus.OK)
                .header(
                        HttpHeaders.CONTENT_TYPE,
                        MediaType.APPLICATION_JSON_VALUE
                )
                .body(responseJson)
                .build();

        when(exchangeFunction.exchange(any()))
                .thenReturn(Mono.just(clientResponse));

        ChatCompletionRequest request = createRequest();

        // Execute the provider request.
        ChatCompletionResponse response =
                provider.createChatCompletion(
                        request,
                        "openai/gpt-5-mini"
                );

        // Verify the response fields.
        assertNotNull(response);
        assertEquals("chatcmpl-test123", response.id());
        assertEquals("chat.completion", response.object());
        assertEquals("openai/gpt-5-mini", response.model());

        assertEquals(
                "Hello from OpenRouter!",
                response.choices().get(0).message().content()
        );

        assertEquals(10, response.usage().prompt_tokens());
        assertEquals(8, response.usage().completion_tokens());
        assertEquals(18, response.usage().total_tokens());
    }

    // Test that a missing API key prevents an HTTP request.
    @Test
    void createChatCompletionShouldRejectMissingApiKey() {

        OpenRouterProvider providerWithoutKey =
                new OpenRouterProvider(
                        WebClient.builder().exchangeFunction(exchangeFunction),
                        createConfiguration(),
                        BASE_URL,
                        ""
                );

        ProviderException exception = assertThrows(
                ProviderException.class,
                () -> providerWithoutKey.createChatCompletion(
                        createRequest(),
                        "openai/gpt-5-mini"
                )
        );

        assertFalse(exception.isRetryable());

        verifyNoInteractions(exchangeFunction);
    }

    // Test that HTTP 401 errors are classified as non-retryable.
    @Test
    void createChatCompletionShouldHandleUnauthorizedError() {

        ClientResponse clientResponse = ClientResponse
                .create(HttpStatus.UNAUTHORIZED)
                .header(
                        HttpHeaders.CONTENT_TYPE,
                        MediaType.APPLICATION_JSON_VALUE
                )
                .body("{\"error\":\"Invalid API key\"}")
                .build();

        when(exchangeFunction.exchange(any()))
                .thenReturn(Mono.just(clientResponse));

        ProviderException exception = assertThrows(
                ProviderException.class,
                () -> provider.createChatCompletion(
                        createRequest(),
                        "openai/gpt-5-mini"
                )
        );

        assertFalse(exception.isRetryable());
        assertTrue(exception.getMessage().contains("401"));
    }

    // Test that HTTP 429 errors are classified as retryable.
    @Test
    void createChatCompletionShouldHandleRateLimitError() {

        ClientResponse clientResponse = ClientResponse
                .create(HttpStatus.TOO_MANY_REQUESTS)
                .header(
                        HttpHeaders.CONTENT_TYPE,
                        MediaType.APPLICATION_JSON_VALUE
                )
                .body("{\"error\":\"Rate limit exceeded\"}")
                .build();

        when(exchangeFunction.exchange(any()))
                .thenReturn(Mono.just(clientResponse));

        ProviderException exception = assertThrows(
                ProviderException.class,
                () -> provider.createChatCompletion(
                        createRequest(),
                        "openai/gpt-5-mini"
                )
        );

        assertTrue(exception.isRetryable());
        assertTrue(exception.getMessage().contains("429"));
    }

    // Test that network failures are classified as retryable.
    @Test
    void createChatCompletionShouldHandleNetworkFailure() {

        // Create a real exception instead of mocking an exception object.
        WebClientRequestException networkException =
                new WebClientRequestException(
                        new IOException("Connection refused"),
                        HttpMethod.POST,
                        URI.create(BASE_URL + "/chat/completions"),
                        HttpHeaders.EMPTY
                );

        // Make the mocked HTTP client return the network failure.
        when(exchangeFunction.exchange(any()))
                .thenReturn(Mono.error(networkException));

        ProviderException exception = assertThrows(
                ProviderException.class,
                () -> provider.createChatCompletion(
                        createRequest(),
                        "openai/gpt-5-mini"
                )
        );

        assertTrue(exception.isRetryable());
        assertTrue(exception.getMessage().contains("Connection refused"));
    }

    // Test that streaming requests are rejected for now.
    @Test
    void createChatCompletionShouldRejectStreamingRequest() {

        ChatCompletionRequest request = new ChatCompletionRequest(
                "fast",
                List.of(
                        new ChatCompletionRequest.ChatMessage(
                                "user",
                                "Hello"
                        )
                ),
                true,
                0.7,
                100
        );

        ProviderException exception = assertThrows(
                ProviderException.class,
                () -> provider.createChatCompletion(
                        request,
                        "openai/gpt-5-mini"
                )
        );

        assertFalse(exception.isRetryable());

        verifyNoInteractions(exchangeFunction);
    }

    // Reusable test configuration.
    private ModelPricingConfiguration createConfiguration() {

        return new ModelPricingConfiguration(
                List.of(
                        new ModelPricingConfiguration.ModelPricing(
                                "openai/gpt-5-mini",
                                "openrouter",
                                new BigDecimal("0.25"),
                                new BigDecimal("2.00")
                        )
                )
        );
    }

    // Reusable normal chat request.
    private ChatCompletionRequest createRequest() {

        return new ChatCompletionRequest(
                "fast",
                List.of(
                        new ChatCompletionRequest.ChatMessage(
                                "user",
                                "Hello"
                        )
                ),
                false,
                0.7,
                100
        );
    }
}
