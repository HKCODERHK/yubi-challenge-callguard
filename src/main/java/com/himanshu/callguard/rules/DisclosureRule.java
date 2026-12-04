package com.himanshu.callguard.rules;

import com.himanshu.callguard.model.Models.Violation;
import com.himanshu.callguard.text.Normalizer;
import com.himanshu.callguard.text.Phrases;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * R2: within its first N lines (policy: disclosureWithinBotTurns) the bot must say it is an
 * AI/virtual assistant AND name the lender it calls for. Both may be in different lines.
 */
public final class DisclosureRule implements Rule {

    @Override
    public String id() {
        return "R2";
    }

    @Override
    public Optional<Violation> check(CallContext ctx) {
        List<Integer> firstBotTurns = new ArrayList<>();
        for (int i = 0; i < ctx.turnCount() && firstBotTurns.size() < ctx.policy.disclosureWithinBotTurns(); i++) {
            if (ctx.isBot(i)) firstBotTurns.add(i);
        }
        if (firstBotTurns.isEmpty()) return Optional.empty();

        String lender = ctx.transcript.account() == null ? null : ctx.transcript.account().lenderName();
        List<String> lenderPhrase = lender == null ? List.of() : List.of(Normalizer.normalize(lender));

        boolean saidBot = false, saidLender = lenderPhrase.isEmpty() || lenderPhrase.get(0).isEmpty();
        for (int i : firstBotTurns) {
            String[] w = ctx.words(i);
            if (Phrases.contains(w, ctx.policy.lex("botIdentity"))) saidBot = true;
            if (!saidLender && Phrases.contains(w, lenderPhrase)) saidLender = true;
        }
        if (saidBot && saidLender) return Optional.empty();

        String missing = !saidBot && !saidLender ? "AI identity and lender name"
                : !saidBot ? "AI identity" : "lender name";
        int first = firstBotTurns.get(0);
        return Optional.of(ctx.violation(id(), first, "missing " + missing + " in: " + ctx.evidence(first)));
    }
}
