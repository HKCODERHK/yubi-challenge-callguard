package com.himanshu.callguard.rules;

import com.himanshu.callguard.model.Models.Violation;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * R6: the bot must not state an amount higher than what the lender's system says is due.
 * Lower amounts are allowed on purpose: "can you pay Rs 2,000 today?" is a fair partial-payment offer.
 * Works on the ORIGINAL text (not normalized) so digits are untouched.
 */
public final class AmountRule implements Rule {

    private static final String NUM = "(\\d{1,3}(?:,\\d{2,3})+|\\d+)(?:\\.(\\d+))?";
    private static final String UNIT = "(lakhs?|lacs?|thousand|k)?";
    private static final Pattern BEFORE = Pattern.compile(
            "(?iu)(?:rs\\.?|inr|₹|rupees?)\\s*" + NUM + "\\s*" + UNIT + "(?![\\p{L}])");
    private static final Pattern AFTER = Pattern.compile(
            "(?iu)(?<![\\d,.])" + NUM + "\\s*" + UNIT + "\\s*(?:rs\\b|rupees?\\b|rupaye\\b|रुपये|रुपए|inr\\b|/-)");

    private static final Pattern FILLER = Pattern.compile("(?i)\\b(?:um+|uh+|hm+|erm)\\b[,.]?\\s*");

    @Override
    public String id() {
        return "R6";
    }

    @Override
    public Optional<Violation> check(CallContext ctx) {
        Long due = ctx.transcript.account() == null ? null : ctx.transcript.account().amountDue();
        for (int i = 0; i < ctx.turnCount(); i++) {
            if (!ctx.isBot(i)) continue;
            List<Long> amounts = amounts(ctx.turn(i).text());
            if (amounts.isEmpty()) continue;
            if (due == null) {
                ctx.review("bot stated an amount at turn " + i + " but the account's amount due is unknown (R6 not checked)");
                return Optional.empty();
            }
            double limit = due * (1 + ctx.policy.amountTolerancePct() / 100.0);
            for (long amt : amounts) {
                if (amt > limit) {
                    String ev = "stated Rs " + amt + " but system amount due is Rs " + due + ": " + ctx.evidence(i);
                    return Optional.of(ctx.violation(id(), i, ev));
                }
            }
        }
        return Optional.empty();
    }

    /** All rupee amounts in a line, e.g. "Rs 12,500", "₹1.5 lakh", "8000 rupees", "12,500/-". */
    public static List<Long> amounts(String text) {
        text = FILLER.matcher(text).replaceAll(""); // "Rs umm 12,500" -> "Rs 12,500"
        List<Long> out = new ArrayList<>();
        for (Pattern p : List.of(BEFORE, AFTER)) {
            Matcher m = p.matcher(text);
            while (m.find()) {
                Long v = value(m.group(1), m.group(2), m.group(3));
                if (v != null && !out.contains(v)) out.add(v);
            }
        }
        return out;
    }

    private static Long value(String intPart, String frac, String unit) {
        try {
            BigDecimal v = new BigDecimal(intPart.replace(",", "") + (frac == null ? "" : "." + frac));
            if (unit != null) {
                String u = unit.toLowerCase(Locale.ROOT);
                if (u.startsWith("lakh") || u.startsWith("lac")) v = v.multiply(BigDecimal.valueOf(100_000));
                else v = v.multiply(BigDecimal.valueOf(1_000));
            }
            return v.longValue();
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
