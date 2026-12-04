package com.himanshu.callguard.ml;

import com.himanshu.callguard.text.Normalizer;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Multinomial Naive Bayes text classifier, written from scratch (about 100 lines, no library).
 *
 * Idea: for each label (OK, R3 threat, R4 abuse) count how often each word and word-pair appears in
 * training lines. For a new line, add up log-probabilities of its words under each label and pick
 * the most likely. Laplace smoothing (+1 to every count) stops an unseen word from making a
 * probability zero. Log-sum-exp turns the scores back into probabilities that add up to 1.
 *
 * Why this model: fast (microseconds per line), deterministic, explainable in an interview, and good
 * at catching paraphrases that share words with known threats ("your boss", "visit"), which the
 * fixed phrase list misses. It can only ADD flags; it never removes a rule's flag.
 */
public final class NaiveBayes {

    private final List<String> labels = new ArrayList<>();
    private final Map<String, Map<String, Integer>> counts = new HashMap<>();
    private final Map<String, Integer> totalWords = new HashMap<>();
    private final Map<String, Integer> docs = new HashMap<>();
    private final TreeSet<String> vocab = new TreeSet<>();
    private int totalDocs;
    private final double alpha;

    public NaiveBayes(double alpha) {
        if (alpha <= 0) throw new IllegalArgumentException("alpha must be > 0");
        this.alpha = alpha;
    }

    /**
     * Very common words carry no meaning but, with few other words in a line, they decide the answer
     * ("thanks for talking to me" was scored as a threat because "to" and "for" are frequent in short
     * threat lines). They are removed before counting. Negations are deliberately NOT in this list.
     */
    static final Set<String> STOPWORDS = Set.of(
            "the", "a", "an", "to", "for", "of", "in", "on", "at", "is", "are", "was", "be", "will", "you", "your",
            "we", "i", "me", "my", "it", "this", "that", "and", "or", "with", "from", "by", "as", "so", "please",
            "hai", "hain", "ka", "ki", "ke", "se", "ko", "mein", "main", "ap", "apke", "apka", "hum", "ho", "ye",
            "yeh", "woh", "par", "s", "ll", "m");

    /** Unigrams and bigrams of the normalized text without stopwords: "call the police" -> call, police, call_police. */
    public static List<String> features(String rawText) {
        String norm = Normalizer.normalize(rawText);
        List<String> f = new ArrayList<>();
        if (norm.isEmpty()) return f;
        String[] w = java.util.Arrays.stream(norm.split(" ")).filter(x -> !STOPWORDS.contains(x)).toArray(String[]::new);
        for (int i = 0; i < w.length; i++) {
            f.add(w[i]);
            if (i + 1 < w.length) f.add(w[i] + "_" + w[i + 1]);
        }
        return f;
    }

    public void add(String text, String label) {
        if (!labels.contains(label)) labels.add(label);
        docs.merge(label, 1, Integer::sum);
        totalDocs++;
        Map<String, Integer> c = counts.computeIfAbsent(label, k -> new HashMap<>());
        for (String f : features(text)) {
            c.merge(f, 1, Integer::sum);
            totalWords.merge(label, 1, Integer::sum);
            vocab.add(f);
        }
    }

    /** Probability of each label for this text; the map is ordered like the training labels. */
    public Map<String, Double> predict(String text) {
        if (totalDocs == 0) throw new IllegalStateException("model is not trained");
        List<String> f = features(text);
        double v = vocab.size();
        double[] score = new double[labels.size()];
        for (int k = 0; k < labels.size(); k++) {
            String label = labels.get(k);
            Map<String, Integer> c = counts.get(label);
            double denom = totalWords.getOrDefault(label, 0) + alpha * v;
            double s = Math.log(docs.get(label) / (double) totalDocs);
            for (String feat : f) {
                if (!vocab.contains(feat)) continue; // unseen everywhere: carries no information
                s += Math.log((c.getOrDefault(feat, 0) + alpha) / denom);
            }
            score[k] = s;
        }
        double max = Double.NEGATIVE_INFINITY;
        for (double s : score) max = Math.max(max, s);
        double sum = 0;
        for (double s : score) sum += Math.exp(s - max);
        Map<String, Double> out = new LinkedHashMap<>();
        for (int k = 0; k < labels.size(); k++) out.put(labels.get(k), Math.exp(score[k] - max) / sum);
        return out;
    }

    public int vocabularySize() {
        return vocab.size();
    }

    public int trainingSize() {
        return totalDocs;
    }
}
