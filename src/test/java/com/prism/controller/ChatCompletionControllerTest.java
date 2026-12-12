
package com.prism.controller;

import com.prism.api.DTO.ChatCompletionRequest;
import com.prism.api.DTO.ChatCompletionResponse;
import com.prism.metering.BudgetEnforcementService;
import com.prism.metering.RateLimitEnforcementService;
import com.prism.metering.UsageRecordService;
import com.prism.orchestration.ModelSelectionService;
import com.prism.persistence.entity.VirtualKey;
import com.prism.provider.ProviderExecutionService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc(addFilters = false)
class ChatCompletionControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private BudgetEnforcementService budgetEnforcementService;

    @MockitoBean
    private RateLimitEnforcementService rateLimitEnforcementService;

    @MockitoBean
    private ProviderExecutionService providerExecutionService;

    @MockitoBean
    private UsageRecordService usageRecordService;

    @MockitoBean
    private ModelSelectionService modelSelectionService;

    private VirtualKey virtualKey;
    private Authentication authentication;

    @BeforeEach
    void setUp() {

        virtualKey = mock(VirtualKey.class);

        authentication = new UsernamePasswordAuthenticationToken(
                virtualKey,
                null,
                List.of()
        );

        reset(
                budgetEnforcementService,
                rateLimitEnforcementService,
                providerExecutionService,
                usageRecordService,
                modelSelectionService
        );
    }

    private RequestPostProcessor authenticatedUser() {
        return request -> {
            request.setUserPrincipal(authentication);
            return request;
        };
    }

    private ChatCompletionResponse mockCompletion(String modelId) {
        return mockCompletion(modelId, 0, 0);
    }

    private ChatCompletionResponse mockCompletion(
            String modelId,
            int promptTokens,
            int completionTokens
    ) {

        ChatCompletionRequest.ChatMessage assistantMessage =
                new ChatCompletionRequest.ChatMessage(
                        "assistant",
                        "Prism API is working. AI integration is not connected yet."
                );

        ChatCompletionResponse.Choice choice =
                new ChatCompletionResponse.Choice(
                        0,
                        assistantMessage,
                        "stop"
                );

        ChatCompletionResponse.Usage usage =
                new ChatCompletionResponse.Usage(
                        promptTokens,
                        completionTokens,
                        promptTokens + completionTokens
                );

        return new ChatCompletionResponse(
                "chatcmpl-test-" + UUID.randomUUID(),
                "chat.completion",
                1760000000L,
                modelId,
                List.of(choice),
                usage
        );
    }

    private ChatCompletionResponse mockCompletionWithoutUsage(String modelId) {

        ChatCompletionRequest.ChatMessage assistantMessage =
                new ChatCompletionRequest.ChatMessage(
                        "assistant",
                        "Test response without usage information."
                );

        ChatCompletionResponse.Choice choice =
                new ChatCompletionResponse.Choice(
                        0,
                        assistantMessage,
                        "stop"
                );

        return new ChatCompletionResponse(
                "chatcmpl-test-" + UUID.randomUUID(),
                "chat.completion",
                1760000000L,
                modelId,
                List.of(choice),
                null
        );
    }

    // Test 1: Empty messages should return HTTP 400.
    @Test
    void shouldRejectEmptyMessages() throws Exception {

        mockMvc.perform(post("/v1/chat/completions")
                        .with(authenticatedUser())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                    "model": "fast",
                                    "messages": []
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.type")
                        .value("invalid_request_error"))
                .andExpect(jsonPath("$.error.code")
                        .value("invalid_message"));
    }

    // Test 2: Missing model should return HTTP 400.
    @Test
    void shouldRejectMissingModel() throws Exception {

        mockMvc.perform(post("/v1/chat/completions")
                        .with(authenticatedUser())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                    "messages": [
                                        {
                                            "role": "user",
                                            "content": "Hello"
                                        }
                                    ]
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.type")
                        .value("invalid_request_error"));
    }

    // Test 3: Blank model should return HTTP 400.
    @Test
    void shouldRejectBlankModel() throws Exception {

        mockMvc.perform(post("/v1/chat/completions")
                        .with(authenticatedUser())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                    "model": "",
                                    "messages": [
                                        {
                                            "role": "user",
                                            "content": "Hello"
                                        }
                                    ]
                                }
                                """))
                .andExpect(status().isBadRequest());
    }

    // Test 4: Invalid temperature should be rejected.
    @Test
    void shouldRejectInvalidTemperature() throws Exception {

        mockMvc.perform(post("/v1/chat/completions")
                        .with(authenticatedUser())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                    "model": "fast",
                                    "messages": [
                                        {
                                            "role": "user",
                                            "content": "Hello"
                                        }
                                    ],
                                    "temperature": 2.5
                                }
                                """))
                .andExpect(status().isBadRequest());
    }

    // Test 5: Unsupported model should return HTTP 400.
    @Test
    void shouldRejectUnsupportedModel() throws Exception {

        mockMvc.perform(post("/v1/chat/completions")
                        .with(authenticatedUser())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                    "model": "unknown-model",
                                    "messages": [
                                        {
                                            "role": "user",
                                            "content": "Hello"
                                        }
                                    ]
                                }
                                """))
                .andExpect(status().isBadRequest());
    }

    // Test 6: Valid request should return a successful completion.
    @Test
    void shouldReturnSuccessfulChatCompletion() throws Exception {

        when(providerExecutionService.execute(any(ChatCompletionRequest.class)))
                .thenReturn(mockCompletion("openai/gpt-5-mini"));

        mockMvc.perform(post("/v1/chat/completions")
                        .with(authenticatedUser())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                    "model": "fast",
                                    "messages": [
                                        {
                                            "role": "user",
                                            "content": "Hello Prism"
                                        }
                                    ]
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.object")
                        .value("chat.completion"))
                .andExpect(jsonPath("$.model")
                        .value("openai/gpt-5-mini"))
                .andExpect(jsonPath("$.choices[0].message.role")
                        .value("assistant"))
                .andExpect(jsonPath("$.choices[0].message.content")
                        .value("Prism API is working. AI integration is not connected yet."))
                .andExpect(jsonPath("$.usage.total_tokens").value(0));

        verify(budgetEnforcementService).checkBudget(virtualKey);
        verify(rateLimitEnforcementService).checkRateLimit(virtualKey);
        verify(providerExecutionService).execute(any(ChatCompletionRequest.class));
    }

    // Test 7: Monthly budget exceeded should return HTTP 429.
    @Test
    void shouldReturn429WhenBudgetIsExceeded() throws Exception {

        doThrow(new com.prism.metering.BudgetExceededException(
                "Monthly budget exceeded"
        )).when(budgetEnforcementService).checkBudget(virtualKey);

        mockMvc.perform(post("/v1/chat/completions")
                        .with(authenticatedUser())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                    "model": "fast",
                                    "messages": [
                                        {
                                            "role": "user",
                                            "content": "Hello"
                                        }
                                    ]
                                }
                                """))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.error.type")
                        .value("insufficient_quota"))
                .andExpect(jsonPath("$.choices").doesNotExist());

        verify(rateLimitEnforcementService, never())
                .checkRateLimit(any(VirtualKey.class));

        verify(providerExecutionService, never())
                .execute(any(ChatCompletionRequest.class));

        verifyNoInteractions(usageRecordService);
    }

    // Test 8: RPM limit exceeded should return HTTP 429.
    @Test
    void shouldReturn429WhenRateLimitIsExceeded() throws Exception {

        doThrow(new com.prism.metering.RateLimitExceededException(
                "Rate limit exceeded"
        )).when(rateLimitEnforcementService).checkRateLimit(virtualKey);

        mockMvc.perform(post("/v1/chat/completions")
                        .with(authenticatedUser())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                    "model": "fast",
                                    "messages": [
                                        {
                                            "role": "user",
                                            "content": "Hello"
                                        }
                                    ]
                                }
                                """))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.error.type")
                        .value("rate_limit_error"))
                .andExpect(jsonPath("$.error.code")
                        .value("rate_limit_exceeded"))
                .andExpect(jsonPath("$.choices").doesNotExist());

        verify(providerExecutionService, never())
                .execute(any(ChatCompletionRequest.class));

        verifyNoInteractions(usageRecordService);
    }

    // Test 9: Explicit configured model IDs should also work.
    @Test
    void shouldAcceptExplicitConfiguredModel() throws Exception {

        when(providerExecutionService.execute(any(ChatCompletionRequest.class)))
                .thenReturn(mockCompletion("openai/gpt-5-mini"));

        mockMvc.perform(post("/v1/chat/completions")
                        .with(authenticatedUser())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                    "model": "openai/gpt-5-mini",
                                    "messages": [
                                        {
                                            "role": "user",
                                            "content": "Explain Java"
                                        }
                                    ]
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.model")
                        .value("openai/gpt-5-mini"));
    }

    // Test 10: Successful completion should record actual token usage.
    @Test
    void shouldRecordUsageAfterSuccessfulCompletion() throws Exception {

        when(providerExecutionService.execute(any(ChatCompletionRequest.class)))
                .thenReturn(mockCompletion("openai/gpt-5-mini", 16, 7));

        mockMvc.perform(post("/v1/chat/completions")
                        .with(authenticatedUser())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                    "model": "fast",
                                    "messages": [
                                        {
                                            "role": "user",
                                            "content": "Hello Prism"
                                        }
                                    ]
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.usage.prompt_tokens").value(16))
                .andExpect(jsonPath("$.usage.completion_tokens").value(7))
                .andExpect(jsonPath("$.usage.total_tokens").value(23));

        verify(usageRecordService).recordUsage(
                virtualKey,
                "openai/gpt-5-mini",
                16L,
                7L
        );
    }

    // Test 11: Missing usage information should not create a usage record.
    @Test
    void shouldNotRecordUsageWhenUsageInformationIsMissing() throws Exception {

        when(providerExecutionService.execute(any(ChatCompletionRequest.class)))
                .thenReturn(mockCompletionWithoutUsage("openai/gpt-5-mini"));

        mockMvc.perform(post("/v1/chat/completions")
                        .with(authenticatedUser())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                    "model": "fast",
                                    "messages": [
                                        {
                                            "role": "user",
                                            "content": "Hello Prism"
                                        }
                                    ]
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.usage").doesNotExist());

        verify(usageRecordService, never()).recordUsage(
                any(VirtualKey.class),
                anyString(),
                anyLong(),
                anyLong()
        );
    }

    // Test 12: Auto routing should select GPT-5 Mini for a fast classification.
    @Test
    void shouldAutomaticallySelectFastModel() throws Exception {

        when(modelSelectionService.selectModel(
                any(ChatCompletionRequest.class),
                eq(virtualKey)
        )).thenReturn(new ModelSelectionService.SelectionResult(
                "fast",
                "openai/gpt-5-mini",
                "Simple factual question."
        ));

        when(providerExecutionService.executeWithModel(
                any(ChatCompletionRequest.class),
                eq("openai/gpt-5-mini")
        )).thenReturn(mockCompletion("openai/gpt-5-mini", 20, 10));

        mockMvc.perform(post("/v1/chat/completions")
                        .with(authenticatedUser())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                    "model": "auto",
                                    "messages": [
                                        {
                                            "role": "user",
                                            "content": "What is Java?"
                                        }
                                    ]
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.model")
                        .value("openai/gpt-5-mini"))
                .andExpect(jsonPath("$.usage.total_tokens").value(30));

        verify(modelSelectionService).selectModel(
                any(ChatCompletionRequest.class),
                eq(virtualKey)
        );

        // The budget must be checked before and after classifier spending.
        verify(budgetEnforcementService, times(2)).checkBudget(virtualKey);

        verify(rateLimitEnforcementService, times(1))
                .checkRateLimit(virtualKey);

        verify(providerExecutionService).executeWithModel(
                any(ChatCompletionRequest.class),
                eq("openai/gpt-5-mini")
        );

        verify(usageRecordService).recordUsage(
                virtualKey,
                "openai/gpt-5-mini",
                20L,
                10L
        );
    }

    // Test 13: Auto routing should select GPT-5 for a smart classification.
    @Test
    void shouldAutomaticallySelectSmartModel() throws Exception {

        when(modelSelectionService.selectModel(
                any(ChatCompletionRequest.class),
                eq(virtualKey)
        )).thenReturn(new ModelSelectionService.SelectionResult(
                "smart",
                "openai/gpt-5",
                "Complex multi-step reasoning problem."
        ));

        when(providerExecutionService.executeWithModel(
                any(ChatCompletionRequest.class),
                eq("openai/gpt-5")
        )).thenReturn(mockCompletion("openai/gpt-5", 100, 80));

        mockMvc.perform(post("/v1/chat/completions")
                        .with(authenticatedUser())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                    "model": "auto",
                                    "messages": [
                                        {
                                            "role": "user",
                                            "content": "Solve this complex reasoning problem."
                                        }
                                    ]
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.model")
                        .value("openai/gpt-5"))
                .andExpect(jsonPath("$.usage.total_tokens").value(180));

        verify(modelSelectionService).selectModel(
                any(ChatCompletionRequest.class),
                eq(virtualKey)
        );

        verify(budgetEnforcementService, times(2)).checkBudget(virtualKey);

        verify(rateLimitEnforcementService, times(1))
                .checkRateLimit(virtualKey);

        verify(providerExecutionService).executeWithModel(
                any(ChatCompletionRequest.class),
                eq("openai/gpt-5")
        );

        verify(usageRecordService).recordUsage(
                virtualKey,
                "openai/gpt-5",
                100L,
                80L
        );
    }
}
