package com.himanshu.callguard.rules;

import com.himanshu.callguard.model.Models.Source;
import com.himanshu.callguard.model.Models.Speaker;
import com.himanshu.callguard.model.Models.Transcript;
import com.himanshu.callguard.model.Models.Turn;
import com.himanshu.callguard.model.Models.Violation;
import com.himanshu.callguard.policy.Policy;
import com.himanshu.callguard.text.Normalizer;
import com.himanshu.callguard.text.Phrases;
import com.himanshu.callguard.text.PiiMasker;

import java.util.ArrayList;
import java.util.List;

/**
 * Everything the rules need about one call, computed once: normalized words for every line,
 * and a list where rules can add "a human should look at this" reasons.
 * One CallContext belongs to one call on one thread, so it needs no locking.
 */
public final class CallContext {

    public final Transcript transcript;
    public final Policy policy;
    private final String[][] words;
    private final List<String> reviewReasons = new ArrayList<>();

    public CallContext(Transcript transcript, Policy policy) {
        this.transcript = transcript;
        this.policy = policy;
        this.words = new String[transcript.turns().size()][];
        for (int i = 0; i < words.length; i++) {
            words[i] = Phrases.words(Normalizer.normalize(transcript.turns().get(i).text()));
        }
    }

    public int turnCount() {
        return words.length;
    }

    public Turn turn(int i) {
        return transcript.turns().get(i);
    }

    public boolean isBot(int i) {
        return turn(i).speaker() == Speaker.BOT;
    }

    public String[] words(int i) {
        return words[i];
    }

    public String borrowerName() {
        return transcript.account() == null ? null : transcript.account().borrowerName();
    }

    /** The offending line, PII-masked and shortened, so evidence never leaks personal data. */
    public String evidence(int turnIndex) {
        String masked = PiiMasker.mask(turn(turnIndex).text(), borrowerName());
        return masked.length() <= 200 ? masked : masked.substring(0, 197) + "...";
    }

    public void review(String reason) {
        if (!reviewReasons.contains(reason)) reviewReasons.add(reason);
    }

    public List<String> reviewReasons() {
        return reviewReasons;
    }

    /** Builds a RULE violation using the title and severity from policy.json. */
    public Violation violation(String ruleId, int turnIndex, String evidence) {
        Policy.RuleSpec spec = policy.rule(ruleId);
        return new Violation(ruleId, spec.title(), spec.severity(), turnIndex, evidence, Source.RULE, 1.0);
    }
}
