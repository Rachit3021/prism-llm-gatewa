
package com.prism.orchestration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import com.prism.api.DTO.ChatCompletionRequest;
import com.prism.api.DTO.ChatCompletionRequest.ChatMessage;

import com.prism.provider.AIProvider;
import com.prism.provider.OpenRouterProvider;
import com.prism.provider.ProviderExecutionService;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.web.reactive.function.client.WebClient;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringJUnitConfig
@ContextConfiguration(classes = {
        RoutingEvaluationTest.EvaluationConfiguration.class,
        ModelPricingConfigurationLoader.class
})
class RoutingEvaluationTest {

    @Autowired
    private ModelDifficultyClassifier difficultyClassifier;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    @EnabledIfSystemProperty(
            named = "prism.live-routing-evaluation",
            matches = "true"
    )
    void evaluateRoutingAccuracy() throws Exception {

        // Load the evaluation dataset.
        InputStream inputStream =
                getClass().getResourceAsStream("/routing_eval.jsonl");

        if (inputStream == null) {
            throw new IllegalStateException(
                    "routing_eval.jsonl not found in src/test/resources"
            );
        }

        List<EvaluationResult> results = new ArrayList<>();

        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(
                        inputStream,
                        StandardCharsets.UTF_8
                ))) {

            String line;

            while ((line = reader.readLine()) != null) {

                if (line.isBlank()) {
                    continue;
                }

                // Parse one JSONL evaluation case.
                JsonNode json = objectMapper.readTree(line);

                String id = json.get("id").asText();
                String expectedTier =
                        json.get("expected_tier").asText();
                String prompt = json.get("prompt").asText();

                // Create a request using automatic model routing.
                ChatCompletionRequest request =
                        new ChatCompletionRequest(
                                "auto",
                                List.of(
                                        new ChatMessage("user", prompt)
                                ),
                                false,
                                0.0,
                                null
                        );

                // Run the actual difficulty classifier.
                ModelDifficultyClassifier.Classification classification =
                        difficultyClassifier.classify(request);

                String actualTier = classification.tier();

                boolean correct =
                        expectedTier.equalsIgnoreCase(actualTier);

                // Store the evaluation result.
                results.add(
                        new EvaluationResult(
                                id,
                                expectedTier,
                                actualTier,
                                correct,
                                classification.reason()
                        )
                );

                System.out.println(
                        id
                                + " | Expected: " + expectedTier
                                + " | Actual: " + actualTier
                                + " | Correct: " + correct
                );

                System.out.println(
                        "Reason: " + classification.reason()
                );
            }
        }

        // Calculate evaluation accuracy.
        long correctCount = results.stream()
                .filter(EvaluationResult::correct)
                .count();

        long incorrectCount =
                results.size() - correctCount;

        double accuracy = results.isEmpty()
                ? 0.0
                : correctCount * 100.0 / results.size();

        // Print the final evaluation report.
        System.out.println("\n========== ROUTING EVALUATION ==========");
        System.out.println("Total cases: " + results.size());
        System.out.println("Correct: " + correctCount);
        System.out.println("Incorrect: " + incorrectCount);
        System.out.println("Accuracy: " + accuracy + "%");
        System.out.println("========================================");

        // Ensure the dataset contains exactly 20 cases.
        assertEquals(
                20,
                results.size(),
                "Expected exactly 20 evaluation cases"
        );
    }

    @Configuration
    static class EvaluationConfiguration {

        // Create the model registry using loaded pricing configuration.
        @Bean
        ModelRegistry modelRegistry(
                ModelPricingConfiguration pricingConfiguration) {

            return new ModelRegistry(pricingConfiguration);
        }

        // Create the model routing service.
        @Bean
        ModelRoutingService modelRoutingService(
                ModelRegistry modelRegistry) {

            return new ModelRoutingService(modelRegistry);
        }

        // Register the OpenRouter HTTP client builder.
        @Bean
        WebClient.Builder webClientBuilder() {
            return WebClient.builder();
        }

        // Register the OpenRouter provider.
        @Bean
        OpenRouterProvider openRouterProvider(
                WebClient.Builder webClientBuilder,
                ModelPricingConfiguration pricingConfiguration,
                @Value("${openrouter.base-url}") String baseUrl,
                @Value("${openrouter.api-key:}") String apiKey) {

            return new OpenRouterProvider(
                    webClientBuilder,
                    pricingConfiguration,
                    baseUrl,
                    apiKey
            );
        }

        // Create the provider execution service.
        @Bean
        ProviderExecutionService providerExecutionService(
                List<AIProvider> providers,
                ModelRoutingService routingService,
                ModelRegistry modelRegistry) {

            return new ProviderExecutionService(
                    providers,
                    routingService,
                    modelRegistry
            );
        }

        // Create the difficulty classifier.
        @Bean
        ModelDifficultyClassifier modelDifficultyClassifier(
                ObjectMapper objectMapper,
                ProviderExecutionService providerExecutionService) {

            return new ModelDifficultyClassifier(
                    objectMapper,
                    providerExecutionService
            );
        }
    }

    // Represents one evaluation result.
    private record EvaluationResult(
            String id,
            String expectedTier,
            String actualTier,
            boolean correct,
            String reason
    ) {
    }
}
