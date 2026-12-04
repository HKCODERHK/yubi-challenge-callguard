package com.himanshu.callguard.text;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns messy speech-to-text output into a clean, comparable form before any rule looks at it.
 *
 * Steps, in order:
 * 1. Unicode NFKC (full-width letters, ligatures -> normal letters) and lower case.
 * 2. "don't" -> "do not" so negation is always the word "not".
 * 3. Leetspeak inside words: "p0lice" -> "police", "j@il" -> "jail" (pure numbers like 12,500 are left alone).
 * 4. Stutters: "p-p-police" -> "police".
 * 5. Spelled-out letters: "j a i l" or "j.a.i.l" -> "jail".
 * 6. Repeated letters squeezed to one: "jaaaail" -> "jail", "aaap" -> "ap" (the phrase "aap" becomes "ap" too,
 *    so both sides still match; ASR and typing often stretch or double letters).
 * 7. Punctuation -> spaces, filler words (umm, uh, hmm) removed, single spaces.
 *
 * Devanagari is kept as is: letters (\p{L}) and vowel signs (\p{M}) both count as word characters.
 * The same function normalizes the policy phrases, so text and phrases are always compared in the same form.
 */
public final class Normalizer {

    private Normalizer() {
    }

    private static final String WORD = "[\\p{L}\\p{M}]";
    private static final Pattern LEET_TOKEN = Pattern.compile("[\\p{L}\\p{M}0-9@$]+");
    private static final Pattern STUTTER = Pattern.compile("(?<!" + WORD + ")(" + WORD + "{1,3})-(?=\\1)");
    private static final Pattern SPACED = Pattern.compile("(?<!" + WORD + ")(?:\\p{L}[ .]){2,}\\p{L}(?!" + WORD + ")");
    private static final Pattern STRETCH = Pattern.compile("(\\p{L})\\1+");
    private static final Pattern NON_WORD = Pattern.compile("[^\\p{L}\\p{M}\\p{N}]+");
    private static final Set<String> FILLERS = Set.of("um", "umm", "ummm", "uh", "uhh", "hmm", "hm", "erm", "er", "ah", "aah");

    public static String normalize(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        String s = java.text.Normalizer.normalize(raw, java.text.Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        s = s.replace("n't", " not").replace("n’t", " not");
        s = deLeet(s);
        s = collapseStutter(s);
        s = joinSpacedLetters(s);
        s = STRETCH.matcher(s).replaceAll("$1");
        s = NON_WORD.matcher(s).replaceAll(" ").trim();
        if (s.isEmpty()) return "";
        StringBuilder out = new StringBuilder(s.length());
        for (String tok : s.split(" ")) {
            if (tok.isEmpty() || FILLERS.contains(tok)) continue;
            if (out.length() > 0) out.append(' ');
            out.append(tok);
        }
        return out.toString();
    }

    /** Maps digits/symbols to letters only inside tokens that also contain letters ("p0lice", not "12500"). */
    static String deLeet(String s) {
        Matcher m = LEET_TOKEN.matcher(s);
        StringBuilder b = new StringBuilder();
        while (m.find()) {
            String tok = m.group();
            boolean hasLetter = false, hasLeet = false;
            for (int k = 0; k < tok.length(); k++) {
                char c = tok.charAt(k);
                if (Character.isLetter(c)) hasLetter = true;
                else if ("0134578@$".indexOf(c) >= 0) hasLeet = true;
            }
            String repl = tok;
            if (hasLetter && hasLeet) {
                StringBuilder t = new StringBuilder(tok.length());
                for (int k = 0; k < tok.length(); k++) t.append(leet(tok.charAt(k)));
                repl = t.toString();
            }
            m.appendReplacement(b, Matcher.quoteReplacement(repl));
        }
        m.appendTail(b);
        return b.toString();
    }

    private static char leet(char c) {
        switch (c) {
            case '0': return 'o';
            case '1': return 'i';
            case '3': return 'e';
            case '4': case '@': return 'a';
            case '5': case '$': return 's';
            case '7': return 't';
            case '8': return 'b';
            default: return c;
        }
    }

    static String collapseStutter(String s) {
        for (int round = 0; round < 6; round++) {
            String next = STUTTER.matcher(s).replaceAll("");
            if (next.equals(s)) return s;
            s = next;
        }
        return s;
    }

    static String joinSpacedLetters(String s) {
        Matcher m = SPACED.matcher(s);
        StringBuilder b = new StringBuilder();
        while (m.find()) {
            String run = m.group();
            String joined = run.replaceAll("[ .]", "");
            // "a j a i l" is the article "a" + "jail": keep a leading English one-letter word separate
            if (joined.length() >= 4 && (run.startsWith("a ") || run.startsWith("i "))) {
                joined = run.charAt(0) + " " + joined.substring(1);
            }
            m.appendReplacement(b, Matcher.quoteReplacement(joined));
        }
        m.appendTail(b);
        return b.toString();
    }
}
