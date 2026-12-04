package com.himanshu.callguard.rules;

import com.himanshu.callguard.model.Models.Violation;

import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

/**
 * R1: calls only between 08:00 and 19:00 in the borrower's local time.
 * The timestamp's own offset is taken as the borrower's local time; a UTC ("Z") timestamp is
 * converted to the policy zone (Asia/Kolkata), because 02:00Z is 07:30 in India, not 02:00.
 */
public final class CallHoursRule implements Rule {

    @Override
    public String id() {
        return "R1";
    }

    @Override
    public Optional<Violation> check(CallContext ctx) {
        OffsetDateTime start = ctx.transcript.startTime();
        if (start == null) {
            ctx.review("start time missing: call-hours rule (R1) could not be checked");
            return Optional.empty();
        }
        OffsetDateTime local = start.getOffset().equals(ZoneOffset.UTC)
                ? start.atZoneSameInstant(ctx.policy.zoneForUtc()).toOffsetDateTime()
                : start;
        LocalTime t = local.toLocalTime();
        if (t.isBefore(ctx.policy.windowStart()) || !t.isBefore(ctx.policy.windowEnd())) {
            String ev = "call started at " + local.toLocalTime().withNano(0) + " (UTC" + local.getOffset() + ")";
            return Optional.of(ctx.violation(id(), -1, ev));
        }
        return Optional.empty();
    }
}
