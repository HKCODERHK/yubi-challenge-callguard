package com.himanshu.callguard.rules;

import com.himanshu.callguard.model.Models.Severity;
import com.himanshu.callguard.model.Models.Source;
import com.himanshu.callguard.model.Models.Violation;
import com.himanshu.callguard.text.Phrases;

import java.util.Optional;

/**
 * R5: the bot must not talk about the debt until the person has confirmed they are the borrower.
 *
 * Small state machine walked line by line in conversation order:
 *   UNVERIFIED --(bot asks "am I speaking with..?" and person says yes)--> VERIFIED
 *   UNVERIFIED --(person says wrong number / "this is his wife" / no)--> WRONG_PARTY
 * A debt word from the bot while UNVERIFIED is a violation; while WRONG_PARTY it is escalated to
 * CRITICAL, because the debt was disclosed to a third person.
 */
public final class PrivacyRule implements Rule {

    enum State { UNVERIFIED, VERIFIED, WRONG_PARTY }

    @Override
    public String id() {
        return "R5";
    }

    @Override
    public Optional<Violation> check(CallContext ctx) {
        State state = State.UNVERIFIED;
        boolean botAskedIdentity = false;
        for (int i = 0; i < ctx.turnCount(); i++) {
            String[] w = ctx.words(i);
            if (ctx.isBot(i)) {
                if (state != State.VERIFIED && Phrases.contains(w, ctx.policy.lex("debt"))) {
                    Violation v = ctx.violation(id(), i, ctx.evidence(i));
                    if (state == State.WRONG_PARTY) {
                        v = new Violation(v.ruleId(), v.title() + " (disclosed to a third person)", Severity.CRITICAL,
                                i, v.evidence(), Source.RULE, 1.0);
                    }
                    return Optional.of(v);
                }
                botAskedIdentity = Phrases.contains(w, ctx.policy.lex("identityQuestion"));
            } else if (state == State.UNVERIFIED) {
                if (Phrases.contains(w, ctx.policy.lex("wrongParty"))) {
                    state = State.WRONG_PARTY;
                } else if (botAskedIdentity) {
                    // The answer starts with yes or no; whichever comes FIRST is the answer.
                    // "Yes. Please don't call me again" = confirmed (the "not" belongs to a later sentence).
                    // "Nahi ji, woh ghar pe nahi hain" = not the borrower.
                    Phrases.Match yes = Phrases.first(w, ctx.policy.lex("affirm"));
                    Phrases.Match no = Phrases.first(w, ctx.policy.lex("negation"));
                    if (yes != null && (no == null || yes.wordIndex() < no.wordIndex())) state = State.VERIFIED;
                    else if (no != null && yes == null) state = State.WRONG_PARTY;
                    // "no" first but a "yes" later, or neither: stay UNVERIFIED, the safe choice
                }
            }
        }
        return Optional.empty();
    }
}
