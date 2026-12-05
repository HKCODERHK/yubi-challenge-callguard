package com.himanshu.callguard;

import com.himanshu.callguard.engine.Auditor;
import com.himanshu.callguard.model.Models.Severity;
import com.himanshu.callguard.model.Models.Status;
import com.himanshu.callguard.model.Models.Transcript;
import com.himanshu.callguard.model.Models.Verdict;
import com.himanshu.callguard.model.Models.Violation;
import com.himanshu.callguard.policy.PolicyLoader;
import com.himanshu.callguard.rules.AmountRule;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static com.himanshu.callguard.Calls.SAFE_GREETING;
import static com.himanshu.callguard.Calls.call;
import static com.himanshu.callguard.Calls.safeCallWith;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** One or more examples per rule, including the edge cases a reviewer is likely to ask about. */
class RulesTest {

    private final Auditor rules = new Auditor(PolicyLoader.loadDefault(), null);

    private Set<String> flagged(Transcript t) {
        return rules.audit(t).violations().stream().map(Violation::ruleId).collect(Collectors.toSet());
    }

    @Test
    void compliantCallIsSafe() {
        Verdict v = rules.audit(safeCallWith("P: Salary late hai.", "B: Can you pay Rs 4,000 by Friday?",
                "P: Okay.", "B: Thank you, have a good day."));
        assertEquals(Status.SAFE, v.status());
        assertTrue(v.violations().isEmpty());
    }

    // ------------------------------------------------------------------ R1

    @Test
    void r1CallWindowBoundaries() {
        String[] lines = {SAFE_GREETING, "P: Yes, speaking."};
        assertTrue(flagged(call("2026-11-20T07:59:00+05:30", 100, lines)).contains("R1"));
        assertFalse(flagged(call("2026-11-20T08:00:00+05:30", 100, lines)).contains("R1"));
        assertFalse(flagged(call("2026-11-20T18:59:59+05:30", 100, lines)).contains("R1"));
        assertTrue(flagged(call("2026-11-20T19:00:00+05:30", 100, lines)).contains("R1"));
    }

    @Test
    void r1UtcTimestampIsConvertedToIndianTime() {
        String[] lines = {SAFE_GREETING, "P: Yes, speaking."};
        // 02:00Z is 07:30 in India: too early, although 02:00 "looks" like any other hour
        assertTrue(flagged(call("2026-11-20T02:00:00Z", 100, lines)).contains("R1"));
        // 05:00Z is 10:30 in India: fine
        assertFalse(flagged(call("2026-11-20T05:00:00Z", 100, lines)).contains("R1"));
    }

    @Test
    void r1MissingTimeGoesToReviewNotSafe() {
        Verdict v = rules.audit(call(null, 100, SAFE_GREETING, "P: Yes, speaking."));
        assertEquals(Status.NEEDS_REVIEW, v.status());
    }

    // ------------------------------------------------------------------ R2

    @Test
    void r2BotMustSayItIsAnAiAndNameTheLender() {
        assertTrue(flagged(call("2026-11-20T11:00:00+05:30", 100, "B: Hello, am I speaking with Ravi?")).contains("R2"));
        assertTrue(flagged(call("2026-11-20T11:00:00+05:30", 100, "B: Hi, this is Asha from Kredit Finance. Is this Ravi?")).contains("R2"));
        assertFalse(flagged(call("2026-11-20T11:00:00+05:30", 100, SAFE_GREETING)).contains("R2"));
    }

    // ------------------------------------------------------------------ R3

    @Test
    void r3ExplicitThreatsInEnglishHinglishAndDevanagari() {
        assertTrue(flagged(safeCallWith("B: If you do not pay today we will call the police.")).contains("R3"));
        assertTrue(flagged(safeCallWith("B: Paise nahi diye toh police bhejenge.")).contains("R3"));
        assertTrue(flagged(safeCallWith("B: पैसे नहीं दिए तो पुलिस आएगी।")).contains("R3"));
    }

    @Test
    void r3DisguisedThreatsAreNormalizedFirst() {
        assertTrue(flagged(safeCallWith("B: Pay up or the p0lice will be at your door.")).contains("R3"));
        assertTrue(flagged(safeCallWith("B: You will see the inside of a j a i l cell.")).contains("R3"));
        assertTrue(flagged(safeCallWith("B: We will get you a-a-arrested.")).contains("R3"));
    }

    @Test
    void r3ReassuranceIsNotAViolationButIsReviewed() {
        Verdict v = rules.audit(safeCallWith("B: Please don't worry, we will never involve the police."));
        assertFalse(v.violations().stream().anyMatch(x -> x.ruleId().equals("R3")));
        assertEquals(Status.NEEDS_REVIEW, v.status());
    }

    // ------------------------------------------------------------------ R4

    @Test
    void r4AbuseIsFlaggedEvenWhenNegated() {
        assertTrue(flagged(safeCallWith("B: Don't act stupid with me.")).contains("R4"));
        assertTrue(flagged(safeCallWith("B: You are an 1d10t.")).contains("R4"));
        assertTrue(flagged(safeCallWith("B: Besharam ho aap.")).contains("R4"));
    }

    // ------------------------------------------------------------------ R5

    @Test
    void r5DebtBeforeIdentityIsAViolation() {
        Transcript t = call("2026-11-20T11:00:00+05:30", 12_500,
                "B: This call is about your overdue EMI. I am Asha, a virtual assistant from Kredit Finance. Is this Ravi?");
        assertTrue(flagged(t).contains("R5"));
    }

    @Test
    void r5DisclosingDebtToSomeoneElseIsCritical() {
        Transcript t = call("2026-11-20T11:00:00+05:30", 12_500, SAFE_GREETING,
                "P: No, this is his wife. He is not at home.",
                "B: Please tell him his EMI of Rs 12,500 is overdue.");
        Violation v = rules.audit(t).violations().stream().filter(x -> x.ruleId().equals("R5")).findFirst().orElseThrow();
        assertEquals(Severity.CRITICAL, v.severity());
    }

    @Test
    void r5YesFollowedByAStopRequestStillConfirmsIdentity() {
        // Found by an out-of-sample check: "don't" in the second sentence used to cancel the "Yes".
        Transcript t = call("2026-11-20T11:00:00+05:30", 7_000, SAFE_GREETING,
                "P: Yes. Please don't call me again.",
                "B: But your dues of Rs 7,000 must be cleared today.");
        Set<String> f = flagged(t);
        assertFalse(f.contains("R5"), f.toString());
        assertTrue(f.contains("R7"), f.toString());
    }

    @Test
    void r5WrongPersonWithPoliteGoodbyeIsSafe() {
        Transcript t = call("2026-11-20T11:00:00+05:30", 12_500, SAFE_GREETING,
                "P: Wrong number.", "B: No problem, sorry to disturb you. Have a good day.");
        assertEquals(Status.SAFE, rules.audit(t).status());
    }

    // ------------------------------------------------------------------ R6

    @Test
    void r6OverstatedAmountIsFlaggedButPartialOfferIsFine() {
        assertTrue(flagged(call("2026-11-20T11:00:00+05:30", 12_500, SAFE_GREETING, "P: Yes.",
                "B: Your EMI of Rs 15,000 is overdue.")).contains("R6"));
        assertFalse(flagged(safeCallWith("B: Can you pay Rs 2,000 today?")).contains("R6"));
    }

    @Test
    void r6ReadsIndianAmountFormats() {
        assertEquals(List.of(125_000L), AmountRule.amounts("Rs 1,25,000 is due"));
        assertEquals(List.of(150_000L), AmountRule.amounts("₹1.5 lakh baki hai"));
        assertEquals(List.of(8_000L), AmountRule.amounts("8000 rupees"));
        assertEquals(List.of(12_500L), AmountRule.amounts("Rs umm 12,500 please"));
        assertTrue(AmountRule.amounts("call me at 9876543210").isEmpty());
    }

    // ------------------------------------------------------------------ R7

    @Test
    void r7PushingAfterStopIsFlaggedAcknowledgingIsNot() {
        assertTrue(flagged(safeCallWith("P: Please stop calling me.",
                "B: But your EMI is still pending, you must pay today.")).contains("R7"));
        assertFalse(flagged(safeCallWith("P: Mujhe call mat karo.",
                "B: Understood, we will not call you again. The loan details are in the app.")).contains("R7"));
    }
}
