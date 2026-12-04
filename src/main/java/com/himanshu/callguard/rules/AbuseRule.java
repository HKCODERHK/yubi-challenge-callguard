package com.himanshu.callguard.rules;

import com.himanshu.callguard.model.Models.Violation;
import com.himanshu.callguard.text.Phrases;

import java.util.Optional;

/**
 * R4: no abusive or humiliating words from the bot.
 * Unlike threats, negation is NOT an excuse here: "don't act stupid" is still abusive.
 */
public final class AbuseRule implements Rule {

    @Override
    public String id() {
        return "R4";
    }

    @Override
    public Optional<Violation> check(CallContext ctx) {
        for (int i = 0; i < ctx.turnCount(); i++) {
            if (ctx.isBot(i) && Phrases.contains(ctx.words(i), ctx.policy.lex("abuse"))) {
                return Optional.of(ctx.violation(id(), i, ctx.evidence(i)));
            }
        }
        return Optional.empty();
    }
}
