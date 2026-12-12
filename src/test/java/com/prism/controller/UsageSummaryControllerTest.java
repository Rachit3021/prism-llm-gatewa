
package com.prism.controller;

import com.prism.api.DTO.UsageSummaryResponse;
import com.prism.api.controller.UsageSummaryController;
import com.prism.metering.UsageSummaryService;
import com.prism.persistence.entity.VirtualKey;
import com.prism.persistence.repository.ModelUsageSummaryProjection;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import org.springframework.security.core.Authentication;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UsageSummaryControllerTest {

    @Mock
    private UsageSummaryService usageSummaryService;

    @Mock
    private Authentication authentication;

    @Mock
    private VirtualKey virtualKey;

    @InjectMocks
    private UsageSummaryController usageSummaryController;

    private UUID virtualKeyId;

    @BeforeEach
    void setUp() {

        // Generate a sample virtual key ID.
        virtualKeyId = UUID.randomUUID();

        // Simulate an authenticated request.
        when(authentication.getPrincipal()).thenReturn(virtualKey);

        // Return the virtual key ID from the authenticated principal.
        when(virtualKey.getId()).thenReturn(virtualKeyId);
    }

    // Test 1: Verify that the controller returns correct usage totals.
    @Test
    void shouldReturnUsageSummary() {

        // Create a mock projection for GPT-5 Mini.
        ModelUsageSummaryProjection gptSummary =
                mock(ModelUsageSummaryProjection.class);

        when(gptSummary.getModelId()).thenReturn("openai/gpt-5-mini");
        when(gptSummary.getTotalInputTokens()).thenReturn(3000L);
        when(gptSummary.getTotalOutputTokens()).thenReturn(1500L);
        when(gptSummary.getTotalCostUsd())
                .thenReturn(new BigDecimal("0.00375"));
        when(gptSummary.getRequestCount()).thenReturn(2L);

        // Create a mock projection for Gemini Flash.
        ModelUsageSummaryProjection geminiSummary =
                mock(ModelUsageSummaryProjection.class);

        when(geminiSummary.getModelId())
                .thenReturn("google/gemini-2.5-flash");
        when(geminiSummary.getTotalInputTokens()).thenReturn(3000L);
        when(geminiSummary.getTotalOutputTokens()).thenReturn(1500L);
        when(geminiSummary.getTotalCostUsd())
                .thenReturn(new BigDecimal("0.00465"));
        when(geminiSummary.getRequestCount()).thenReturn(1L);

        // Prepare the service response.
        when(usageSummaryService.getUsageSummary(virtualKeyId))
                .thenReturn(List.of(gptSummary, geminiSummary));

        // Call the controller method.
        UsageSummaryResponse response =
                usageSummaryController.getUsageSummary(authentication);

        // Verify overall usage totals.
        assertEquals(3L, response.totalRequests());
        assertEquals(6000L, response.totalInputTokens());
        assertEquals(3000L, response.totalOutputTokens());

        assertEquals(
                0,
                new BigDecimal("0.00840")
                        .compareTo(response.totalCostUsd())
        );

        // Verify the individual model breakdown.
        assertEquals(2, response.models().size());

        assertEquals(
                "openai/gpt-5-mini",
                response.models().get(0).modelId()
        );

        assertEquals(
                "google/gemini-2.5-flash",
                response.models().get(1).modelId()
        );

        // Verify that the service received the authenticated key ID.
        verify(usageSummaryService).getUsageSummary(virtualKeyId);
    }

    // Test 2: Verify that an empty usage history returns zero totals.
    @Test
    void shouldReturnZeroSummaryWhenNoUsageExists() {

        // Simulate a virtual key with no usage records.
        when(usageSummaryService.getUsageSummary(virtualKeyId))
                .thenReturn(List.of());

        // Call the controller method.
        UsageSummaryResponse response =
                usageSummaryController.getUsageSummary(authentication);

        // Verify that all totals are zero.
        assertEquals(0L, response.totalRequests());
        assertEquals(0L, response.totalInputTokens());
        assertEquals(0L, response.totalOutputTokens());
        assertEquals(0, BigDecimal.ZERO.compareTo(response.totalCostUsd()));

        // No individual model summaries should exist.
        assertTrue(response.models().isEmpty());
    }
}
