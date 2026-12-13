package com.prism.cache;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Offline substitute for a semantic embedding: an L2-normalised, hashed bag of content words.
 *
 * <p>Normalisation removes function words and question framing ("how do I", "what are the steps
 * to"), lower-cases, and applies light suffix stemming, so paraphrases built from the same
 * content words land close together while different intents ("password" vs "two-factor
 * authentication") stay apart. It cannot see synonyms ("refund" vs "money back"): that is what
 * the remote embedding model is for.
 */
public final class LexicalEmbedder {

    public static final String KIND_PREFIX = "lexical_v1";

    private static final Pattern TOKEN = Pattern.compile("[a-z0-9]+");

    // Function words plus question/instruction framing that does not change intent.
    private static final Set<String> STOPWORDS = Set.of(
            "a", "an", "the", "and", "or", "but", "if", "then", "of", "to", "in", "on", "at", "by", "for",
            "with", "from", "into", "about", "as", "is", "are", "was", "were", "be", "been", "being", "am",
            "do", "does", "did", "can", "could", "should", "would", "will", "shall", "may", "might", "must",
            "i", "me", "my", "we", "our", "you", "your", "it", "its", "this", "that", "these", "those",
            "what", "which", "who", "whom", "how", "when", "where", "why", "there", "here",
            "please", "tell", "explain", "steps", "step", "way", "ways", "process", "procedure",
            "need", "want", "know", "help", "some", "any", "so", "just", "also", "get", "go");

    private LexicalEmbedder() {
    }

    public static float[] embed(String text, int dimensions) {
        float[] v = new float[dimensions];
        if (text == null) {
            return v;
        }
        Matcher m = TOKEN.matcher(text.toLowerCase(Locale.ROOT));
        int count = 0;
        while (m.find()) {
            String token = m.group();
            if (STOPWORDS.contains(token)) {
                continue;
            }
            String stem = stem(token);
            v[Math.floorMod(stem.hashCode(), dimensions)] += 1.0f;
            count++;
        }
        if (count == 0) {
            return v;
        }
        double norm = 0;
        for (float x : v) {
            norm += x * x;
        }
        norm = Math.sqrt(norm);
        for (int i = 0; i < v.length; i++) {
            v[i] = (float) (v[i] / norm);
        }
        return v;
    }

    static String stem(String t) {
        if (t.length() > 5 && t.endsWith("ing")) {
            return t.substring(0, t.length() - 3);
        }
        if (t.length() > 4 && t.endsWith("ies")) {
            return t.substring(0, t.length() - 3) + "y";
        }
        if (t.length() > 4 && t.endsWith("ed")) {
            return t.substring(0, t.length() - 2);
        }
        if (t.length() > 3 && t.endsWith("s") && !t.endsWith("ss")) {
            return t.substring(0, t.length() - 1);
        }
        return t;
    }

    public static double cosine(float[] a, float[] b) {
        double dot = 0, na = 0, nb = 0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            na += a[i] * a[i];
            nb += b[i] * b[i];
        }
        return na == 0 || nb == 0 ? 0 : dot / (Math.sqrt(na) * Math.sqrt(nb));
    }
}
