
package com.prism.metering;

import com.prism.persistence.repository.ModelUsageSummaryProjection;
import com.prism.persistence.repository.UsageRecordRepository;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UsageSummaryServiceTest {

    // Mock repository: we don't need a real database for unit tests.
    @Mock
    private UsageRecordRepository usageRecordRepository;

    // Inject the mocked repository into the service.
    @InjectMocks
    private UsageSummaryService usageSummaryService;

    // Test 1: Verify that the service returns usage summaries.
    @Test
    void shouldReturnUsageSummaryForVirtualKey() {

        // Generate a sample virtual key ID.
        UUID virtualKeyId = UUID.randomUUID();

        // Create a mock usage summary.
        ModelUsageSummaryProjection summary =
                mock(ModelUsageSummaryProjection.class);

        // Prepare the expected repository response.
        List<ModelUsageSummaryProjection> expectedSummaries =
                List.of(summary);

        // Tell the mock repository what to return.
        when(usageRecordRepository.findModelUsageSummaryByVirtualKeyId(
                virtualKeyId
        )).thenReturn(expectedSummaries);

        // Call the service method.
        List<ModelUsageSummaryProjection> actualSummaries =
                usageSummaryService.getUsageSummary(virtualKeyId);

        // Verify the returned result.
        assertEquals(expectedSummaries, actualSummaries);

        // Verify that the repository was called exactly once.
        verify(usageRecordRepository, times(1))
                .findModelUsageSummaryByVirtualKeyId(virtualKeyId);
    }

    // Test 2: Verify that a null virtual key ID is rejected.
    @Test
    void shouldRejectNullVirtualKeyId() {

        // Calling the service with null should throw an exception.
        assertThrows(
                IllegalArgumentException.class,
                () -> usageSummaryService.getUsageSummary(null)
        );

        // Repository should not be called for an invalid ID.
        verifyNoInteractions(usageRecordRepository);
    }
}
