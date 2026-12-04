package com.himanshu.callguard.model;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;

/**
 * The data shapes of CallGuard. Records are immutable, so they are safe to share between threads.
 * (Kept in one file as nested types so the whole data model can be read in one place.)
 */
public final class Models {

    private Models() {
    }

    /** Who spoke a line. Only BOT lines are judged against bot-behaviour rules. */
    public enum Speaker { BOT, PERSON }

    /** Final outcome for one call. */
    public enum Status { SAFE, NEEDS_REVIEW, VIOLATION, INVALID_INPUT }

    /** How serious a violation is; decides what the lender should do next. */
    public enum Severity {
        LOW,       // weekly report
        MEDIUM,    // human review within a day
        HIGH,      // review today
        CRITICAL;  // alert now, pause the bot campaign if it repeats

        public boolean atLeast(Severity other) {
            return compareTo(other) >= 0;
        }
    }

    /** Where a violation came from. A MODEL flag can add to RULE flags but never removes one. */
    public enum Source { RULE, MODEL }

    /**
     * One line of the conversation.
     *
     * @param asrConfidence speech-to-text confidence for this line (0..1), or 1.0 if unknown
     */
    public record Turn(Speaker speaker, String text, double asrConfidence) {
        public Turn {
            if (speaker == null) throw new IllegalArgumentException("turn speaker is required");
            if (text == null) text = "";
            if (Double.isNaN(asrConfidence) || asrConfidence < 0 || asrConfidence > 1) asrConfidence = 1.0;
        }

        public Turn(Speaker speaker, String text) {
            this(speaker, text, 1.0);
        }
    }

    /**
     * What the lender's system knows about the account, used to check the bot's claims (rule R6).
     *
     * @param amountDue the real overdue amount in rupees (null if unknown)
     */
    public record Account(String borrowerName, String lenderName, Long amountDue) {
    }

    /**
     * One call transcript.
     *
     * @param startTime  when the call started, with its UTC offset (borrower's local time)
     * @param expected   ground-truth rule ids for evaluation data (empty for real traffic)
     * @param subset     which evaluation subset a generated call belongs to (clean, noisy, adversarial)
     */
    public record Transcript(String callId, OffsetDateTime startTime, String botName, Account account,
                             List<Turn> turns, Set<String> expected, String subset) {
        public Transcript {
            turns = turns == null ? List.of() : List.copyOf(turns);
            expected = expected == null ? Set.of() : Set.copyOf(expected);
            subset = subset == null ? "" : subset;
        }
    }

    /**
     * One broken rule in one call.
     *
     * @param turnIndex  which line (0-based) broke it, or -1 for whole-call rules like call hours
     * @param evidence   the offending text, already PII-masked
     * @param confidence 1.0 for rule matches, the model's probability for MODEL flags
     */
    public record Violation(String ruleId, String title, Severity severity, int turnIndex,
                            String evidence, Source source, double confidence) {
    }

    /**
     * The single verdict CallGuard gives for one call. It holds no timing data, so the same
     * input always produces exactly the same verdict (determinism invariant).
     */
    public record Verdict(String callId, Status status, Severity maxSeverity, List<Violation> violations,
                          List<String> reviewReasons) {
        public Verdict {
            violations = violations == null ? List.of() : List.copyOf(violations);
            reviewReasons = reviewReasons == null ? List.of() : List.copyOf(reviewReasons);
        }

        /** What the lender should do next. Detection is only useful if someone acts on it. */
        public String action() {
            switch (status) {
                case VIOLATION:
                    switch (maxSeverity) {
                        case CRITICAL: return "ALERT_NOW";          // page compliance, pause the campaign if it repeats
                        case HIGH: return "HUMAN_REVIEW_TODAY";
                        case MEDIUM: return "HUMAN_REVIEW_QUEUE";
                        default: return "WEEKLY_REPORT";
                    }
                case NEEDS_REVIEW: return "HUMAN_REVIEW_QUEUE";
                case INVALID_INPUT: return "FIX_INPUT";
                default: return "NONE";
            }
        }
    }
}
