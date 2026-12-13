package com.prism.gateway;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Turns the failover executor's per-attempt failure messages into a short client-facing summary,
 * e.g. {@code "alpha: HTTP 503 x3; beta: timeout"}. Upstream response bodies are deliberately dropped:
 * they can contain provider internals and belong in the server log only.
 */
final class UpstreamFailureSummary {

    private static final Pattern HTTP_STATUS = Pattern.compile("HTTP (\\d{3})");

    private UpstreamFailureSummary() {
    }

    /** Each failure message starts with the provider name, e.g. "alpha returned HTTP 503: ...". */
    static String summarize(List<String> failures) {
        Map<String, Map<String, Integer>> byProvider = new LinkedHashMap<>();
        for (String failure : failures) {
            int space = failure.indexOf(' ');
            String provider = space > 0 ? failure.substring(0, space) : failure;
            byProvider.computeIfAbsent(provider, k -> new LinkedHashMap<>()).merge(category(failure), 1, Integer::sum);
        }
        List<String> parts = new ArrayList<>();
        byProvider.forEach((provider, counts) -> parts.add(provider + ": " + counts.entrySet().stream()
                .map(c -> c.getKey() + (c.getValue() > 1 ? " x" + c.getValue() : ""))
                .collect(Collectors.joining(", "))));
        return String.join("; ", parts);
    }

    private static String category(String failure) {
        Matcher m = HTTP_STATUS.matcher(failure);
        if (m.find()) {
            return "HTTP " + m.group(1);
        }
        String lower = failure.toLowerCase(Locale.ROOT);
        return lower.contains("timed out") || lower.contains("timeout") ? "timeout" : "error";
    }
}
