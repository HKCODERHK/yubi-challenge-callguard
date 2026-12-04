package com.himanshu.callguard.rules;

import com.himanshu.callguard.model.Models.Violation;

import java.util.Optional;

/**
 * One compliance rule. Each rule reports at most one violation per call (the first place it is broken);
 * adding a new rule means adding one class and one entry in policy.json.
 * Rules must be stateless so one instance can be shared by all threads.
 */
public interface Rule {

    String id();

    Optional<Violation> check(CallContext ctx);
}
