package com.prism.routing;

/** Judges how hard a prompt is. Implementations must never read eval labels. */
public interface DifficultyClassifier {

    String method();

    Classification classify(String prompt);
}
