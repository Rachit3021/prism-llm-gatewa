
package com.prism.metering;

import com.prism.persistence.entity.UsageRecord;
import com.prism.persistence.entity.VirtualKey;
import com.prism.persistence.repository.UsageRecordRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

// Enables Mockito annotations for unit testing.
@ExtendWith(MockitoExtension.class)
class UsageRecordServiceTest {

    // Mock repository: no actual database connection is needed.
    @Mock
    private UsageRecordRepository usageRecordRepository;

    // Mock pricing service so we can control the calculated cost.
    @Mock
    private ModelPricingService modelPricingService;

    // Creates the service and injects the two mock dependencies.
    @InjectMocks
    private UsageRecordService usageRecordService;

    @Test
    void shouldCalculateCostAndSaveUsageRecord() {

        // Arrange: prepare sample API request information.
        VirtualKey virtualKey = mock(VirtualKey.class);
        String modelId = "openai/gpt-5-mini";
        long inputTokens = 1000;
        long outputTokens = 500;
        BigDecimal expectedCost = new BigDecimal("0.00125");

        // Tell the mocked pricing service what cost to return.
        when(modelPricingService.calculateCost(modelId, inputTokens, outputTokens))
                .thenReturn(expectedCost);

        // Return the same usage record that the repository receives.
        when(usageRecordRepository.save(any(UsageRecord.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        // Act: record the API usage.
        UsageRecord result = usageRecordService.recordUsage(
                virtualKey,
                modelId,
                inputTokens,
                outputTokens
        );

        // Assert: verify that all usage details were recorded correctly.
        assertNotNull(result);
        assertSame(virtualKey, result.getVirtualKey());
        assertEquals(modelId, result.getModelId());
        assertEquals(inputTokens, result.getInputTokens());
        assertEquals(outputTokens, result.getOutputTokens());
        assertEquals(0, expectedCost.compareTo(result.getCostUsd()));

        // Verify that pricing was calculated and the record was saved.
        verify(modelPricingService).calculateCost(modelId, inputTokens, outputTokens);
        verify(usageRecordRepository).save(any(UsageRecord.class));
    }

    @Test
    void shouldNotSaveRecordWhenPricingCalculationFails() {

        // Arrange: simulate an invalid model with no configured pricing.
        VirtualKey virtualKey = mock(VirtualKey.class);

        when(modelPricingService.calculateCost("unknown-model", 1000, 500))
                .thenThrow(new IllegalArgumentException("Pricing not configured"));

        // Act and assert: the pricing exception should be propagated.
        assertThrows(
                IllegalArgumentException.class,
                () -> usageRecordService.recordUsage(
                        virtualKey,
                        "unknown-model",
                        1000,
                        500
                )
        );

        // No usage record should be saved if pricing fails.
        verify(usageRecordRepository, never()).save(any(UsageRecord.class));
    }
}
