package com.himanshu.callguard.engine;

import com.himanshu.callguard.io.TranscriptCodec;
import com.himanshu.callguard.ml.NaiveBayes;
import com.himanshu.callguard.model.Models.Severity;
import com.himanshu.callguard.model.Models.Source;
import com.himanshu.callguard.model.Models.Status;
import com.himanshu.callguard.model.Models.Transcript;
import com.himanshu.callguard.model.Models.Verdict;
import com.himanshu.callguard.model.Models.Violation;
import com.himanshu.callguard.policy.Policy;
import com.himanshu.callguard.rules.CallContext;
import com.himanshu.callguard.rules.Rule;
import com.himanshu.callguard.rules.RuleSet;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Gives exactly one verdict per call.
 *
 * Stage 1, rules: fast, exact, explainable checks from policy.json.
 * Stage 2, model: Naive Bayes looks at each bot line for threats/abuse the phrase list missed.
 *   p >= modelFlag   -> adds a MODEL violation
 *   p >= modelReview -> adds a review reason
 *   The model can only add; a RULE violation is never removed (invariant).
 * Then: any violation -> VIOLATION; else any review reason -> NEEDS_REVIEW; else SAFE.
 *
 * The auditor never throws: bad input becomes an INVALID_INPUT verdict.
 * It holds no mutable state, so one instance is shared safely by all worker threads.
 */
public final class Auditor {

    private static final List<String> MODEL_RULES = List.of("R3", "R4");

    private final Policy policy;
    private final List<Rule> rules;
    private final NaiveBayes model; // may be null: rules only

    public Auditor(Policy policy, NaiveBayes model) {
        this.policy = policy;
        this.rules = RuleSet.all();
        this.model = model;
    }

    public Policy policy() {
        return policy;
    }

    /** Parses and audits one JSON line. */
    public Verdict auditLine(String jsonLine, String fallbackId) {
        Transcript t;
        try {
            t = TranscriptCodec.decode(jsonLine);
        } catch (TranscriptCodec.InvalidTranscriptException e) {
            String id = TranscriptCodec.peekCallId(jsonLine);
            return invalid(id != null ? id : fallbackId, e.getMessage());
        }
        return audit(t);
    }

    public Verdict audit(Transcript t) {
        try {
            return doAudit(t);
        } catch (RuntimeException e) {
            // Defensive: a bug in one rule must not crash the batch or silently pass the call.
            return invalid(t.callId(), "internal error while auditing: " + e.getClass().getSimpleName());
        }
    }

    private Verdict doAudit(Transcript t) {
        CallContext ctx = new CallContext(t, policy);
        List<Violation> found = new ArrayList<>();
        Set<String> flagged = new HashSet<>();

        for (Rule rule : rules) {
            Optional<Violation> v = rule.check(ctx);
            if (v.isPresent()) {
                found.add(v.get());
                flagged.add(rule.id());
            }
        }

        for (int i = 0; i < ctx.turnCount(); i++) {
            double asr = ctx.turn(i).asrConfidence();
            if (asr < policy.asrReview()) {
                ctx.review(String.format(Locale.ROOT, "low speech-to-text confidence %.2f at turn %d: words may be wrong", asr, i));
            }
        }

        if (model != null) {
            Set<Integer> ruleTurns = new HashSet<>();
            for (Violation v : found) ruleTurns.add(v.turnIndex());
            Set<String> negations = new HashSet<>(policy.lex("negation"));
            negations.addAll(policy.lex("postNegation"));
            for (int i = 0; i < ctx.turnCount(); i++) {
                // The model is a safety net for bot lines the rules found clean; a line a rule already
                // flagged does not need a second, possibly different, label from the model.
                if (!ctx.isBot(i) || ruleTurns.contains(i)) continue;
                // Bag-of-words cannot read negation ("we will NEVER involve the police" looks like a
                // threat to it), so on a line with a negation word the model may only ask for review.
                boolean hasNegation = false;
                for (String w : ctx.words(i)) hasNegation |= negations.contains(w);
                Map<String, Double> p = model.predict(ctx.turn(i).text());
                for (String ruleId : MODEL_RULES) {
                    if (flagged.contains(ruleId)) continue; // rule already caught it: keep the RULE flag
                    double prob = p.getOrDefault(ruleId, 0.0);
                    if (prob >= policy.modelFlag() && !hasNegation) {
                        Policy.RuleSpec spec = policy.rule(ruleId);
                        found.add(new Violation(ruleId, spec.title(), spec.severity(), i, ctx.evidence(i),
                                Source.MODEL, round4(prob)));
                        flagged.add(ruleId);
                    } else if (prob >= policy.modelReview()) {
                        ctx.review(String.format(Locale.ROOT, "model suspects %s (p=%.2f) at turn %d", ruleId, prob, i));
                    }
                }
            }
        }

        found.sort(Comparator.comparingInt(Violation::turnIndex).thenComparing(Violation::ruleId));
        Severity max = found.stream().map(Violation::severity).max(Comparator.naturalOrder()).orElse(null);
        Status status = !found.isEmpty() ? Status.VIOLATION
                : !ctx.reviewReasons().isEmpty() ? Status.NEEDS_REVIEW
                : Status.SAFE;
        return new Verdict(t.callId(), status, max, found, ctx.reviewReasons());
    }

    public static Verdict invalid(String callId, String reason) {
        return new Verdict(callId, Status.INVALID_INPUT, null, List.of(), List.of(reason));
    }

    private static double round4(double d) {
        return Math.round(d * 10_000) / 10_000.0;
    }
}
