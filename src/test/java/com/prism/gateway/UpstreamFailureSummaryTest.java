package com.prism.gateway;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class UpstreamFailureSummaryTest {

    @Test
    void groupsFailuresPerProviderWithoutUpstreamBodies() {
        String summary = UpstreamFailureSummary.summarize(List.of(
                "alpha returned HTTP 503: {\"error\": \"secret upstream detail\"}",
                "alpha returned HTTP 503: {\"error\": \"secret upstream detail\"}",
                "alpha returned HTTP 503: {\"error\": \"secret upstream detail\"}",
                "beta timed out after 2000 ms"));
        assertEquals("alpha: HTTP 503 x3; beta: timeout", summary);
        assertFalse(summary.contains("secret"));
    }
}
