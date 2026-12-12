
package com.prism.metering;

import com.prism.persistence.repository.ModelUsageSummaryProjection;
import com.prism.persistence.repository.UsageRecordRepository;

import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

@Service
public class UsageSummaryService {

    // Repository used to retrieve aggregated usage information.
    private final UsageRecordRepository usageRecordRepository;

    // Constructor injection: Spring provides the repository automatically.
    public UsageSummaryService(UsageRecordRepository usageRecordRepository) {
        this.usageRecordRepository = usageRecordRepository;
    }

    // Retrieves usage summaries grouped by model for a virtual key.
    public List<ModelUsageSummaryProjection> getUsageSummary(UUID virtualKeyId) {

        // Prevent queries with a missing virtual key ID.
        if (virtualKeyId == null) {
            throw new IllegalArgumentException("Virtual key ID cannot be null");
        }

        // Delegate aggregation to the repository.
        return usageRecordRepository.findModelUsageSummaryByVirtualKeyId(
                virtualKeyId
        );
    }
}
