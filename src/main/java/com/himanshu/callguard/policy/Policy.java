package com.himanshu.callguard.policy;

import com.himanshu.callguard.model.Models.Severity;

import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The compliance policy, loaded from policy.json. Business rules live in data, not code:
 * compliance can change a phrase, a severity or the call window without a code change.
 * All lexicon phrases are stored already normalized.
 */
public record Policy(String version,
                     LocalTime windowStart,
                     LocalTime windowEnd,
                     ZoneId zoneForUtc,
                     double modelFlag,
                     double modelReview,
                     double asrReview,
                     double amountTolerancePct,
                     int disclosureWithinBotTurns,
                     Map<String, RuleSpec> rules,
                     Map<String, List<String>> lexicon) {

    /** One rule's settings. */
    public record RuleSpec(String id, String title, Severity severity, String reference) {
    }

    public static final List<String> RULE_IDS = List.of("R1", "R2", "R3", "R4", "R5", "R6", "R7");

    public RuleSpec rule(String id) {
        RuleSpec r = rules.get(id);
        if (r == null) throw new IllegalArgumentException("unknown rule " + id);
        return r;
    }

    public List<String> lex(String name) {
        List<String> l = lexicon.get(name);
        if (l == null) throw new IllegalArgumentException("unknown lexicon " + name);
        return l;
    }

    /** Same policy with different model thresholds; used to draw the precision/recall trade-off curve. */
    public Policy withModelThresholds(double flag, double review) {
        return new Policy(version, windowStart, windowEnd, zoneForUtc, flag, Math.min(review, flag), asrReview,
                amountTolerancePct, disclosureWithinBotTurns, rules, lexicon);
    }

    public Set<String> lexSet(String name) {
        return Set.copyOf(lex(name));
    }
}
