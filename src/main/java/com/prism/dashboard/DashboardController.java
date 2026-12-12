
package com.prism.dashboard;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

import java.util.List;
import java.util.Map;

// Handles browser requests for the Prism dashboard.
@Controller
public class DashboardController {

    // Displays the dashboard using sample analytics data.
    @GetMapping("/dashboard")
    public String showDashboard(Model model) {

        // Sample monthly overview metrics.
        model.addAttribute("totalRequests", 1250L);
        model.addAttribute("totalInputTokens", 850000L);
        model.addAttribute("totalOutputTokens", 420000L);
        model.addAttribute("totalCost", 12.75);

        // Sample model-wise usage data.
        List<Map<String, Object>> modelUsages = List.of(

                Map.of(
                        "modelId", "openai/gpt-5-mini",
                        "requests", 850L,
                        "inputTokens", 600000L,
                        "outputTokens", 300000L,
                        "cost", 8.50
                ),

                Map.of(
                        "modelId", "google/gemini-2.5-flash",
                        "requests", 300L,
                        "inputTokens", 180000L,
                        "outputTokens", 90000L,
                        "cost", 3.25
                ),

                Map.of(
                        "modelId", "openai/gpt-4.1-nano",
                        "requests", 100L,
                        "inputTokens", 70000L,
                        "outputTokens", 30000L,
                        "cost", 1.00
                )
        );

        // Pass model-wise usage data to the Thymeleaf template.
        model.addAttribute("modelUsages", modelUsages);

        // Return the dashboard HTML page.
        return "dashboard";
    }
}
