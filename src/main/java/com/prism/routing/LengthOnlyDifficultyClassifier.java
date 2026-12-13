package com.prism.routing;

import org.springframework.stereotype.Component;

/** Baseline: long prompts are "complex". Used only by the routing eval for comparison. */
@Component
public class LengthOnlyDifficultyClassifier implements DifficultyClassifier {

    static final int COMPLEX_LENGTH_THRESHOLD = 180;

    @Override
    public String method() {
        return "length";
    }

    @Override
    public Classification classify(String prompt) {
        int length = prompt == null ? 0 : prompt.trim().length();
        boolean complex = length > COMPLEX_LENGTH_THRESHOLD;
        return new Classification(complex ? Classification.COMPLEX : Classification.SIMPLE,
                "length " + length + (complex ? " > " : " <= ") + COMPLEX_LENGTH_THRESHOLD + " chars",
                method(), null);
    }
}
