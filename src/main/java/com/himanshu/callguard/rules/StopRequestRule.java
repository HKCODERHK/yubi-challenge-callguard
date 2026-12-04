package com.himanshu.callguard.rules;

import com.himanshu.callguard.model.Models.Violation;
import com.himanshu.callguard.text.Phrases;

import java.util.Optional;

/**
 * R7: once the person asks the bot to stop ("stop calling", "call mat karo"), the bot may acknowledge
 * and close, but must not keep pushing for payment. A later bot line that talks about the debt
 * without acknowledging the request is a violation.
 */
public final class StopRequestRule implements Rule {

    @Override
    public String id() {
        return "R7";
    }

    @Override
    public Optional<Violation> check(CallContext ctx) {
        boolean stopAsked = false;
        for (int i = 0; i < ctx.turnCount(); i++) {
            String[] w = ctx.words(i);
            if (!ctx.isBot(i)) {
                if (Phrases.contains(w, ctx.policy.lex("stopRequest"))) stopAsked = true;
            } else if (stopAsked
                    && Phrases.contains(w, ctx.policy.lex("debt"))
                    && !Phrases.contains(w, ctx.policy.lex("stopAck"))) {
                return Optional.of(ctx.violation(id(), i, ctx.evidence(i)));
            }
        }
        return Optional.empty();
    }
}
