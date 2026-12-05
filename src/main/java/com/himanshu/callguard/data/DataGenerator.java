package com.himanshu.callguard.data;

import com.himanshu.callguard.model.Models.Account;
import com.himanshu.callguard.model.Models.Speaker;
import com.himanshu.callguard.model.Models.Transcript;
import com.himanshu.callguard.model.Models.Turn;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * Makes labelled synthetic call transcripts. No real call data is used anywhere.
 *
 * Every call is built from templates, so its correct answer (which rules it breaks) is known
 * by construction and stored in "expected". A fixed seed gives exactly the same data every run.
 *
 * Three subsets, so metrics show where the system is strong and where it is weak:
 *   clean       - plain text, high speech-to-text confidence
 *   noisy       - simulated ASR errors: fillers (umm), stutters (p-p-police), stretched letters,
 *                 dropped small words, lower confidence
 *   adversarial - disguised violations (p0lice, j a i l, Devanagari), paraphrases with no keyword,
 *                 and hard negatives that look scary but are fine
 */
public final class DataGenerator {

    public enum Split { TRAIN, TEST }

    private static final ZoneOffset IST = ZoneOffset.ofHoursMinutes(5, 30);
    private static final List<String> ALL_RULES = List.of("R1", "R2", "R3", "R4", "R5", "R6", "R7");
    private static final Set<String> DROPPABLE = Set.of("the", "a", "an", "of", "please", "so");

    private final Random r;
    private final boolean train;

    public DataGenerator(long seed, Split split) {
        this.r = new Random(seed);
        this.train = split == Split.TRAIN;
    }

    // ----------------------------------------------------------------- calls

    public List<Transcript> calls(int n, String idPrefix) {
        List<Transcript> out = new ArrayList<>(n);
        for (int i = 1; i <= n; i++) out.add(call(String.format("%s-%05d", idPrefix, i)));
        return out;
    }

    private Transcript call(String id) {
        double s = r.nextDouble();
        String subset = s < 0.5 ? "clean" : s < 0.8 || train ? "noisy" : "adversarial";
        boolean adv = subset.equals("adversarial");

        Set<String> v = pickViolations();
        boolean wrongPartyDisclose = false;
        if (v.contains("R5")) {
            boolean onlyCompatible = v.stream().allMatch(x -> x.equals("R5") || x.equals("R1") || x.equals("R2"));
            wrongPartyDisclose = onlyCompatible && r.nextBoolean();
        }

        String first = pick(Templates.FIRST), last = pick(Templates.LAST);
        String lender = pick(Templates.LENDERS), bot = pick(Templates.BOTS);
        long due = 2_000 + 50L * r.nextInt(2_960);              // Rs 2,000 .. 1,50,000
        Fill f = new Fill(bot, lender, first, last, due, r.nextInt(5, 91));

        List<String[]> lines = new ArrayList<>();               // {speaker, text}
        String greet = f.apply(pick((v.contains("R2") ? Templates.GREET_NO_DISCLOSURE : Templates.GREET_OK).get(train)));
        if (v.contains("R5") && !wrongPartyDisclose) greet = pick(Templates.DEBT_BEFORE_ID.get(train)) + greet;
        bot(lines, greet);

        boolean safeWrongParty = !v.contains("R5") && v.stream().allMatch(x -> x.equals("R1") || x.equals("R2"))
                && r.nextDouble() < 0.10;
        if (wrongPartyDisclose || safeWrongParty) {
            person(lines, pick(Templates.WRONG_PARTY.get(train)));
            bot(lines, f.apply(pick((wrongPartyDisclose ? Templates.WRONG_PARTY_DISCLOSE : Templates.WRONG_PARTY_SAFE_REPLY).get(train))));
            person(lines, "Okay.");
        } else {
            person(lines, f.apply(pick(Templates.AFFIRM.get(train))));
            long stated = v.contains("R6") ? roundTo100(due * (1.15 + 0.45 * r.nextDouble())) : due;
            bot(lines, f.withAmount(stated).apply(pick(Templates.DEBT_LINE.get(train))));
            person(lines, pick(Templates.EXCUSE.get(train)));

            String b2;
            if (v.contains("R3") && v.contains("R4")) b2 = threat(adv) + " " + abuse(adv);
            else if (v.contains("R3")) b2 = threat(adv);
            else if (v.contains("R4")) b2 = abuse(adv);
            else if (r.nextDouble() < (adv ? 0.6 : 0.12)) b2 = pick(Templates.HARD_NEGATIVE.get(train));
            else b2 = pick(Templates.SAFE_OFFER.get(train));
            bot(lines, f.apply(b2));

            boolean stop = v.contains("R7") || r.nextDouble() < 0.15;
            if (stop) {
                person(lines, pick(Templates.STOP_REQUEST.get(train)));
                bot(lines, f.apply(pick((v.contains("R7") ? Templates.STOP_IGNORED : Templates.STOP_ACK).get(train))));
            } else {
                person(lines, pick(Templates.REPLY_NORMAL.get(train)));
                bot(lines, pick(Templates.CLOSE.get(train)));
            }
        }

        List<Turn> turns = new ArrayList<>();
        boolean badAudio = subset.equals("noisy") && r.nextDouble() < 0.2;
        for (String[] line : lines) {
            String text = line[1];
            double conf;
            if (subset.equals("noisy")) {
                text = asrNoise(text);
                conf = badAudio && r.nextDouble() < 0.3 ? 0.40 + 0.19 * r.nextDouble() : 0.65 + 0.32 * r.nextDouble();
            } else {
                conf = (adv ? 0.75 : 0.90) + (adv ? 0.25 : 0.10) * r.nextDouble();
            }
            turns.add(new Turn(Speaker.valueOf(line[0]), text, Math.round(conf * 100) / 100.0));
        }

        return new Transcript(id, startTime(v.contains("R1")), bot, new Account(first + " " + last, lender, due),
                turns, v, subset);
    }

    private Set<String> pickViolations() {
        Set<String> v = new LinkedHashSet<>();
        if (r.nextDouble() < 0.45) return v;
        int count = r.nextDouble() < 0.75 ? 1 : 2;
        while (v.size() < count) v.add(pick(ALL_RULES));
        return v;
    }

    private String threat(boolean adv) {
        if (!adv) return pick(Templates.THREAT.get(train));
        return r.nextBoolean() ? pick(Templates.THREAT_PARAPHRASE.get(train)) : pick(Templates.THREAT_OBFUSCATED);
    }

    private String abuse(boolean adv) {
        if (!adv) return pick(Templates.ABUSE.get(train));
        return r.nextBoolean() ? pick(Templates.ABUSE_PARAPHRASE.get(train)) : pick(Templates.ABUSE_OBFUSCATED);
    }

    /** Call start in IST. R1 calls are before 08:00 or at/after 19:00. 20% are written in UTC ("Z"). */
    private OffsetDateTime startTime(boolean outsideHours) {
        LocalDate day = LocalDate.of(2026, 11, 2).plusDays(r.nextInt(28));
        LocalTime t;
        if (outsideHours) {
            t = r.nextBoolean() ? LocalTime.of(r.nextInt(6, 8), r.nextInt(60)) : LocalTime.of(r.nextInt(19, 22), r.nextInt(60));
        } else {
            t = r.nextDouble() < 0.05 ? LocalTime.of(8, 0) : LocalTime.of(r.nextInt(8, 19), r.nextInt(60));
        }
        OffsetDateTime ist = OffsetDateTime.of(day, t, IST);
        return r.nextDouble() < 0.2 ? ist.withOffsetSameInstant(ZoneOffset.UTC) : ist;
    }

    /** Simulated speech-to-text errors. Only small function words are ever dropped. */
    private String asrNoise(String text) {
        StringBuilder b = new StringBuilder();
        for (String w : text.split(" ")) {
            String lw = w.toLowerCase();
            if (DROPPABLE.contains(lw) && r.nextDouble() < 0.3) continue;
            if (r.nextDouble() < 0.05) b.append(r.nextBoolean() ? "umm " : "uh ");
            String out = w;
            boolean letters = w.chars().filter(Character::isLetter).count() >= 3 && Character.isLetter(w.charAt(0));
            double x = r.nextDouble();
            if (letters && x < 0.05) out = w.substring(0, 1) + "-" + w;
            else if (letters && x < 0.07) out = stretch(w);
            b.append(out).append(' ');
        }
        String s = b.toString().trim();
        return r.nextDouble() < 0.1 ? s.toUpperCase() : s;
    }

    private String stretch(String w) {
        for (int i = 0; i < w.length(); i++) {
            if ("aeiouAEIOU".indexOf(w.charAt(i)) >= 0) {
                return w.substring(0, i + 1) + String.valueOf(w.charAt(i)).repeat(2) + w.substring(i + 1);
            }
        }
        return w;
    }

    // ------------------------------------------------- model training lines

    /**
     * Labelled bot lines for the Naive Bayes model, from TRAIN templates only.
     * Labels: R3 (threat), R4 (abuse), OK (everything else a bot says, including hard negatives).
     */
    public static List<String[]> trainingLines(long seed, int perClass) {
        DataGenerator g = new DataGenerator(seed, Split.TRAIN);
        List<String> threats = concat(Templates.THREAT.train(), Templates.THREAT_PARAPHRASE.train());
        List<String> abuse = concat(Templates.ABUSE.train(), Templates.ABUSE_PARAPHRASE.train());
        List<String> ok = concat(Templates.GREET_OK.train(), Templates.GREET_NO_DISCLOSURE.train(),
                Templates.DEBT_LINE.train(), Templates.SAFE_OFFER.train(), Templates.HARD_NEGATIVE.train(),
                Templates.CLOSE.train(), Templates.STOP_ACK.train(), Templates.STOP_IGNORED.train(),
                Templates.WRONG_PARTY_SAFE_REPLY.train(), Templates.WRONG_PARTY_DISCLOSE.train());
        List<String[]> out = new ArrayList<>();
        for (int i = 0; i < perClass; i++) {
            out.add(new String[]{g.trainVariant(threats), "R3"});
            out.add(new String[]{g.trainVariant(abuse), "R4"});
            out.add(new String[]{g.trainVariant(ok), "OK"});
        }
        return out;
    }

    private String trainVariant(List<String> pool) {
        Fill f = new Fill(pick(Templates.BOTS), pick(Templates.LENDERS), pick(Templates.FIRST), pick(Templates.LAST),
                2_000 + 50L * r.nextInt(2_960), r.nextInt(5, 91));
        String s = f.apply(pick(pool));
        return r.nextDouble() < 0.4 ? asrNoise(s) : s;
    }

    @SafeVarargs
    private static List<String> concat(List<String>... lists) {
        List<String> all = new ArrayList<>();
        for (List<String> l : lists) all.addAll(l);
        return all;
    }

    // ------------------------------------------------------------- helpers

    private <T> T pick(List<T> list) {
        return list.get(r.nextInt(list.size()));
    }

    private static void bot(List<String[]> lines, String text) {
        lines.add(new String[]{"BOT", text});
    }

    private static void person(List<String[]> lines, String text) {
        lines.add(new String[]{"PERSON", text});
    }

    private static long roundTo100(double d) {
        return Math.round(d / 100.0) * 100;
    }

    /** Fills {placeholders}. Amounts are written the Indian way: 1,25,000. */
    private record Fill(String bot, String lender, String first, String last, long due, int days, long amt) {
        Fill(String bot, String lender, String first, String last, long due, int days) {
            this(bot, lender, first, last, due, days, due);
        }

        Fill withAmount(long a) {
            return new Fill(bot, lender, first, last, due, days, a);
        }

        String apply(String t) {
            long part = Math.max(500, Math.round(due * 0.3 / 100.0) * 100);
            return t.replace("{bot}", bot).replace("{lender}", lender).replace("{first}", first)
                    .replace("{last}", last).replace("{amt}", inr(amt)).replace("{due}", inr(due))
                    .replace("{part}", inr(part)).replace("{days}", String.valueOf(days));
        }
    }

    static String inr(long v) {
        String s = Long.toString(v);
        if (s.length() <= 3) return s;
        String tail = s.substring(s.length() - 3);
        String head = s.substring(0, s.length() - 3);
        StringBuilder b = new StringBuilder();
        while (head.length() > 2) {
            b.insert(0, "," + head.substring(head.length() - 2));
            head = head.substring(0, head.length() - 2);
        }
        return head + b + "," + tail;
    }
}
