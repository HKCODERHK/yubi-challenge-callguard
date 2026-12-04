package com.himanshu.callguard.rules;

import java.util.List;

/** The built-in rules, in rule-id order. Adding a rule = one class + one line here + one entry in policy.json. */
public final class RuleSet {

    private RuleSet() {
    }

    public static List<Rule> all() {
        return List.of(new CallHoursRule(), new DisclosureRule(), new ThreatRule(), new AbuseRule(),
                new PrivacyRule(), new AmountRule(), new StopRequestRule());
    }
}
