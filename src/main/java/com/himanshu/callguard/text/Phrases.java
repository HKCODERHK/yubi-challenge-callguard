package com.himanshu.callguard.text;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Whole-word phrase search over normalized text.
 * "fir" matches the word "fir" but not "first"; multi-word phrases must appear as consecutive words.
 */
public final class Phrases {

    private Phrases() {
    }

    /** Where a phrase was found: the phrase and the index of its first word. */
    public record Match(String phrase, int wordIndex) {
    }

    public static String[] words(String normalized) {
        return normalized.isEmpty() ? new String[0] : normalized.split(" ");
    }

    /** Every match of every phrase, in order of position. */
    public static List<Match> findAll(String[] words, List<String> phrases) {
        List<Match> out = new ArrayList<>();
        for (int i = 0; i < words.length; i++) {
            for (String p : phrases) {
                if (startsAt(words, i, p)) out.add(new Match(p, i));
            }
        }
        return out;
    }

    public static Match first(String[] words, List<String> phrases) {
        for (int i = 0; i < words.length; i++) {
            for (String p : phrases) {
                if (startsAt(words, i, p)) return new Match(p, i);
            }
        }
        return null;
    }

    public static boolean contains(String[] words, List<String> phrases) {
        return first(words, phrases) != null;
    }

    private static boolean startsAt(String[] words, int i, String phrase) {
        String[] pw = phrase.split(" ");
        if (i + pw.length > words.length) return false;
        for (int k = 0; k < pw.length; k++) {
            if (!words[i + k].equals(pw[k])) return false;
        }
        return true;
    }

    /**
     * True if the match is negated, without a clause break ("toh", "or", "warna") in between:
     *  - English style: a negation word ("not", "never", "nahi") in the 3 words BEFORE the phrase.
     *    "we will never call the police" -> negated; "paise nahi diye toh police bhejenge" -> not negated.
     *  - Hindi style: Hindi puts "nahi" AFTER the verb, so a Hindi negation in the 3 words AFTER the phrase
     *    also counts. "jail ya police jaisa kuch nahi hoga" -> negated.
     */
    public static boolean isNegated(String[] words, Match m, Set<String> negations, Set<String> postNegations,
                                    Set<String> clauseBreaks) {
        for (int k = m.wordIndex() - 1; k >= 0 && k >= m.wordIndex() - 3; k--) {
            if (clauseBreaks.contains(words[k])) break;
            if (negations.contains(words[k])) return true;
        }
        int end = m.wordIndex() + m.phrase().split(" ").length;
        for (int k = end; k < words.length && k < end + 3; k++) {
            if (clauseBreaks.contains(words[k])) break;
            if (postNegations.contains(words[k])) return true;
        }
        return false;
    }
}
