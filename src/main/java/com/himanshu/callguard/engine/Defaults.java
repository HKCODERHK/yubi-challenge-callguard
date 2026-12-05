package com.himanshu.callguard.engine;

import com.himanshu.callguard.data.DataGenerator;
import com.himanshu.callguard.ml.NaiveBayes;
import com.himanshu.callguard.policy.Policy;

/** One place for the fixed seeds and sizes, so every run (CLI, server, tests) builds the same model. */
public final class Defaults {

    private Defaults() {
    }

    public static final long TRAIN_SEED = 7;
    public static final long TEST_SEED = 42;
    public static final long STRESS_SEED = 99;
    public static final int LINES_PER_CLASS = 300;

    /** Trains Naive Bayes on TRAIN-template lines only. Takes well under a second. */
    public static NaiveBayes model() {
        NaiveBayes nb = new NaiveBayes(1.0);
        for (String[] row : DataGenerator.trainingLines(TRAIN_SEED, LINES_PER_CLASS)) nb.add(row[0], row[1]);
        return nb;
    }

    public static Auditor auditor(Policy policy) {
        return new Auditor(policy, model());
    }
}
