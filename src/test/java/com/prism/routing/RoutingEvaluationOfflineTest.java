package com.prism.routing;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Offline routing eval over data/routing_eval.jsonl: the heuristic router must beat the
 * length-only baseline, including on the deliberate traps. Labels are used only for scoring.
 */
class RoutingEvaluationOfflineTest {

    private final HeuristicDifficultyClassifier heuristic = new HeuristicDifficultyClassifier();
    private final LengthOnlyDifficultyClassifier lengthOnly = new LengthOnlyDifficultyClassifier();

    private record Case(String id, String expected, String prompt) {
    }

    private static List<Case> cases(String file) throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        List<Case> out = new ArrayList<>();
        for (String line : Files.readAllLines(Path.of("data", file))) {
            if (!line.isBlank()) {
                JsonNode n = mapper.readTree(line);
                out.add(new Case(n.path("id").asText(), n.path("expected_tier").asText(), n.path("prompt").asText()));
            }
        }
        return out;
    }

    private static String tier(Classification c) {
        return Classification.COMPLEX.equals(c.difficulty()) ? "smart" : "fast";
    }

    private double accuracy(DifficultyClassifier classifier, List<Case> cases) {
        long correct = cases.stream().filter(c -> c.expected().equals(tier(classifier.classify(c.prompt())))).count();
        return (double) correct / cases.size();
    }

    @Test
    void heuristicBeatsLengthBaselineOnProvidedEval() throws Exception {
        List<Case> cases = cases("routing_eval.jsonl");
        assertEquals(20, cases.size());
        double heuristicAcc = accuracy(heuristic, cases);
        double baselineAcc = accuracy(lengthOnly, cases);
        System.out.printf("routing_eval.jsonl  heuristic=%.2f  length-only=%.2f%n", heuristicAcc, baselineAcc);
        assertTrue(heuristicAcc >= 0.8, "heuristic accuracy " + heuristicAcc);
        assertTrue(heuristicAcc > baselineAcc);
    }

    @Test
    void heuristicGeneralisesToHeldOutCases() throws Exception {
        // routing_eval_holdout.jsonl was written separately from the classifier's signal design.
        List<Case> cases = cases("routing_eval_holdout.jsonl");
        double heuristicAcc = accuracy(heuristic, cases);
        double baselineAcc = accuracy(lengthOnly, cases);
        System.out.printf("routing_eval_holdout.jsonl  heuristic=%.2f  length-only=%.2f%n", heuristicAcc, baselineAcc);
        assertTrue(heuristicAcc > baselineAcc);
    }

    @Test
    void trapsAreRoutedByTaskNotLength() {
        assertEquals("smart", tier(heuristic.classify("Prove that the square root of 2 is irrational.")));
        assertEquals("smart", tier(heuristic.classify(
                "Prove or disprove: the sum of any five consecutive integers is divisible by 5.")));
        assertEquals("fast", tier(heuristic.classify("Rewrite the following email to sound more polite without "
                + "changing its meaning: 'Send me the Q3 numbers now. I asked for them twice already. I need them "
                + "before my 3pm call and I don't want to chase you again.'")));
    }

    @Test
    void everyDecisionCarriesAReason() {
        Classification c = heuristic.classify("Design a rate limiter for a multi-tenant API.");
        assertTrue(c.reason().contains("design"), c.reason());
        assertEquals("heuristic", c.method());
    }
}
