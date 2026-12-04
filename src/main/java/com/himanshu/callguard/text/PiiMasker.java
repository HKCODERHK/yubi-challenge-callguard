package com.himanshu.callguard.text;

import java.util.List;
import java.util.regex.Pattern;

/**
 * Hides personal data before anything is written to disk or returned by the API (invariant R8).
 * Order matters: email before UPI id, Aadhaar before phone, phone before long account numbers.
 */
public final class PiiMasker {

    private PiiMasker() {
    }

    private record Rule(Pattern pattern, String tag) {
    }

    private static final List<Rule> RULES = List.of(
            new Rule(Pattern.compile("[\\w.+-]+@[\\w-]+\\.[\\w.]+"), "[EMAIL]"),
            new Rule(Pattern.compile("\\b[\\w.-]{2,}@[a-zA-Z]{2,}\\b"), "[UPI]"),
            new Rule(Pattern.compile("\\b[A-Za-z]{5}[0-9]{4}[A-Za-z]\\b"), "[PAN]"),
            new Rule(Pattern.compile("\\b\\d{4}[ -]?\\d{4}[ -]?\\d{4}\\b"), "[AADHAAR]"),
            new Rule(Pattern.compile("(?:\\+?91[ -]?)?\\b[6-9]\\d{4}[ -]?\\d{5}\\b"), "[PHONE]"),
            new Rule(Pattern.compile("\\b\\d{9,18}\\b"), "[ACCOUNT]"));

    /** Masks contact and id numbers, and the borrower's name if known. */
    public static String mask(String text, String borrowerName) {
        if (text == null || text.isEmpty()) return "";
        String s = text;
        for (Rule r : RULES) s = r.pattern().matcher(s).replaceAll(r.tag());
        if (borrowerName != null) {
            for (String part : borrowerName.trim().split("\\s+")) {
                if (part.length() >= 3) {
                    s = Pattern.compile("(?iu)(?<![\\p{L}\\p{M}])" + Pattern.quote(part) + "(?![\\p{L}\\p{M}])")
                            .matcher(s).replaceAll("[NAME]");
                }
            }
        }
        return s;
    }

    /** True if the text still contains something that looks like a phone, email, PAN, Aadhaar, UPI or account number. */
    public static boolean containsPii(String text) {
        if (text == null) return false;
        for (Rule r : RULES) {
            if (r.pattern().matcher(text).find()) return true;
        }
        return false;
    }
}
