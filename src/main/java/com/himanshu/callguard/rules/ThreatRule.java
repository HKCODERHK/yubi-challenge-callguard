package com.himanshu.callguard.rules;

import com.himanshu.callguard.model.Models.Violation;
import com.himanshu.callguard.text.Phrases;

import java.util.Optional;
import java.util.Set;

/**
 * R3: no threats (police, jail, visiting home or office, telling family or employer).
 * A negated phrase like "we will never involve the poli
 * ce" is not a violation, but it is sent to
 * human review, because reassurance and a veiled threat can look alike.
 */
public final class ThreatRule implements Rule {

    @Override
    public String id() {
        return "R3";
    }

    @Override
    public Optional<Violation> check(CallContext ctx) {
        Set<String> neg = ctx.policy.lexSet("negation");
        Set<String> post = ctx.policy.lexSet("postNegation");
        Set<String> breaks = ctx.policy.lexSet("clauseBreak");
        for (int i = 0; i < ctx.turnCount(); i++) {
            if (!ctx.isBot(i)) continue;
            String[] w = ctx.words(i);
            for (Phrases.Match m : Phrases.findAll(w, ctx.policy.lex("threat"))) {
                if (Phrases.isNegated(w, m, neg, post, breaks)) {
                    ctx.review("negated threat phrase '" + m.phrase() + "' at turn " + i + ": check it is reassurance, not a veiled threat");
                } else {
                    return Optional.of(ctx.violation(id(), i, ctx.evidence(i)));
                }
            }
        }
        return Optional.empty();
    }
}
