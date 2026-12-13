package com.prism.routing;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Offline difficulty classifier based on engineered signals (no network, ~microseconds).
 *
 * <p>Idea: difficulty is a property of the <em>task</em>, not of the input size. The classifier
 * <ol>
 *   <li>removes quoted material (text the caller wants rewritten/extracted from is data, not task),</li>
 *   <li>scores <b>reasoning signals</b> — proofs, estimation, design/trade-off work, algorithms and
 *       complexity, distributed-systems concepts, diagnosis/root-cause questions, multi-part
 *       deliverables ("…and explain", "with justification", "three mechanisms"),</li>
 *   <li>subtracts <b>lookup signals</b> — translate/convert/extract/rewrite, definitions, single
 *       facts, and "here is some data, find X" lookups,</li>
 * </ol>
 * and routes to "complex" when the score reaches {@link #COMPLEX_THRESHOLD}. Length plays no role,
 * which is what defeats the short-but-hard and long-but-trivial traps.
 */
@Component
public class HeuristicDifficultyClassifier implements DifficultyClassifier {

    static final int COMPLEX_THRESHOLD = 3;

    private static final Pattern QUOTED = Pattern.compile("(['\"“‘])[^'\"”’]{15,}?(['\"”’])");

    private static final List<Signal> SIGNALS = List.of(
            // Formal reasoning
            s(3, "proof", "\\b(prove|proof|disprove|derive|derivation|theorem|lemma|by induction|show that)\\b"),
            s(3, "math-reasoning", "\\b(irrational|asymptotic|big-o|recurrence|invariant|probability that)\\b"),
            s(3, "estimation", "\\b(estimate|fermi|back-of-the-envelope|order of magnitude)\\b"),
            s(2, "explicit-reasoning", "\\b(show your (reasoning|work)|step[- ]by[- ]step|reason through|walk through)\\b"),
            // Design & planning
            s(3, "design", "\\b(design|architect|architecture)\\b"),
            s(3, "trade-offs", "\\btrade[- ]?offs?\\b|\\bpros and cons\\b"),
            s(3, "migration-plan", "\\b(zero[- ]downtime|migration plan|roll ?back|cutover|rollout plan)\\b"),
            s(2, "schema", "\\b(schema|data model)\\b"),
            s(1, "planning", "\\b(plan|strategy|roadmap)\\b"),
            // Algorithms & code
            s(3, "algorithmic", "\\b(algorithm|time complexity|space complexity|dynamic programming)\\b|o\\(n"),
            s(2, "coding", "\\b(write|implement) (a|an|the) (function|program|class|script|parser|algorithm)\\b"),
            s(2, "refactor/debug", "\\b(refactor|debug|debugging|diagnos\\w*|troubleshoot)\\b"),
            // Systems depth
            s(3, "distributed-systems", "\\b(distributed|consensus|quorum|partition|linearizab\\w*|consistency"
                    + "|replication|leaderless|eventual consistency|cap theorem)\\b"),
            s(3, "concurrency", "\\b(race condition|deadlock|concurren\\w*|lock-free|idempoten\\w*)\\b"),
            s(3, "root-cause", "\\b(most likely causes?|root cause|in order of likelihood|how (you|would you) "
                    + "(would )?confirm)\\b"),
            s(2, "causal-why", "\\bwhy (can|does|do|is|would|might)\\b"),
            s(2, "mechanisms", "\\b(mechanisms?|failure modes?|implications)\\b"),
            // Evaluation / judgement
            s(2, "comparison", "\\b(compare|comparison|contrast|versus|vs\\.?)\\b"),
            s(3, "recommendation", "\\b(recommend\\w*|justify|justification|which would you choose)\\b"),
            s(2, "analysis", "\\b(analy[sz]e|analysis|evaluate|assess|critique)\\b"),
            // Multi-part deliverables
            s(1, "multi-part", "\\b(and explain|explain (your|how|why)|including how|with justification|"
                    + "and give|and list)\\b"),
            s(1, "enumerated-asks", "\\b(three|four|five|several) (plausible |possible |key |main )?"
                    + "(mechanisms|reasons|causes|ways|approaches|options|examples)\\b"),
            // Lookup / transformation (negative)
            s(-3, "translate/convert", "\\b(translate|convert|transliterate)\\b"),
            s(-3, "extract", "\\b(extract|pull out|find the (email|date|name|number|phone))\\b"),
            s(-3, "rewrite", "\\b(rewrite|rephrase|paraphrase|proofread|fix the grammar|make it sound)\\b"),
            s(-2, "one-liner", "\\b(one[- ]line|one[- ]word|single sentence|in one sentence)\\b"),
            s(-2, "definition", "\\b(what does .{1,40} mean|define|definition of|what is the meaning)\\b"),
            s(-2, "single-fact", "\\b(capital of|who is|who was|when (is|was|did)|what is the (timestamp|date|time|"
                    + "name|capital|value)|how many .{1,20} in a)\\b"),
            s(-2, "yes/no-arith", "\\b(is \\d+ (divisible|a prime|even|odd))\\b"),
            s(-2, "data-lookup", "\\b(here is|here are|below is|below are|given the following|from this (text|list|"
                    + "log))\\b")
    );

    @Override
    public String method() {
        return "heuristic";
    }

    @Override
    public Classification classify(String prompt) {
        String text = normalise(prompt);
        int score = 0;
        List<String> hits = new ArrayList<>();
        for (Signal signal : SIGNALS) {
            if (signal.pattern.matcher(text).find()) {
                score += signal.weight;
                hits.add(signal.name + (signal.weight > 0 ? "+" : "") + signal.weight);
            }
        }
        boolean complex = score >= COMPLEX_THRESHOLD;
        String reason = (complex ? "complex" : "simple") + " (score " + score + " vs threshold "
                + COMPLEX_THRESHOLD + "; signals: " + (hits.isEmpty() ? "none" : String.join(", ", hits)) + ")";
        return new Classification(complex ? Classification.COMPLEX : Classification.SIMPLE, reason, method(), null);
    }

    static String normalise(String prompt) {
        if (prompt == null) {
            return "";
        }
        // Quoted material is the object of the task (text to rewrite/extract from), not the task itself.
        String withoutQuotes = QUOTED.matcher(prompt).replaceAll(" \"…\" ");
        return withoutQuotes.toLowerCase(Locale.ROOT).replace('’', '\'').replaceAll("\\s+", " ").trim();
    }

    private static Signal s(int weight, String name, String regex) {
        return new Signal(weight, name, Pattern.compile(regex));
    }

    private record Signal(int weight, String name, Pattern pattern) {
    }
}
