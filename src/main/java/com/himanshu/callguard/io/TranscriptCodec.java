package com.himanshu.callguard.io;

import com.himanshu.callguard.model.Models.Account;
import com.himanshu.callguard.model.Models.Speaker;
import com.himanshu.callguard.model.Models.Transcript;
import com.himanshu.callguard.model.Models.Turn;
import com.himanshu.callguard.model.Models.Verdict;
import com.himanshu.callguard.model.Models.Violation;

import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Converts between JSON lines and the model records, and validates input.
 * Bad input raises {@link InvalidTranscriptException} with a reason; the auditor turns that into an
 * INVALID_INPUT verdict, so one bad line never stops a batch.
 */
public final class TranscriptCodec {

    private TranscriptCodec() {
    }

    public static final int MAX_TURNS = 500;
    public static final int MAX_TEXT = 5_000;
    public static final int MAX_ID = 128;

    public static final class InvalidTranscriptException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        public InvalidTranscriptException(String message) {
            super(message);
        }
    }

    public static Transcript decode(String jsonLine) {
        Object root;
        try {
            root = Json.parse(jsonLine);
        } catch (Json.JsonException e) {
            throw new InvalidTranscriptException("malformed JSON: " + e.getMessage());
        }
        if (!(root instanceof Map<?, ?> m)) throw new InvalidTranscriptException("a transcript must be a JSON object");
        return fromMap(m);
    }

    /** Best effort: the callId of a line even if the rest is broken, so duplicates of bad lines are still detected. */
    public static String peekCallId(String jsonLine) {
        try {
            Object root = Json.parse(jsonLine);
            if (root instanceof Map<?, ?> m && m.get("callId") instanceof String s && !s.isBlank() && s.length() <= MAX_ID) {
                return s.trim();
            }
        } catch (RuntimeException ignored) {
            // fall through
        }
        return null;
    }

    public static Transcript fromMap(Map<?, ?> m) {
        String callId = requireString(m, "callId");
        if (callId.length() > MAX_ID) throw new InvalidTranscriptException("callId longer than " + MAX_ID);

        OffsetDateTime start = null;
        Object st = m.get("startTime");
        if (st != null) {
            if (!(st instanceof String s)) throw new InvalidTranscriptException("startTime must be a string");
            try {
                start = OffsetDateTime.parse(s);
            } catch (DateTimeParseException e) {
                throw new InvalidTranscriptException("startTime must be ISO-8601 with an offset, e.g. 2026-11-20T10:15:00+05:30");
            }
        }

        Account account = null;
        Object a = m.get("account");
        if (a != null) {
            if (!(a instanceof Map<?, ?> am)) throw new InvalidTranscriptException("account must be an object");
            Long due = null;
            Object d = am.get("amountDue");
            if (d != null) {
                if (!(d instanceof Number n) || n.doubleValue() < 0) throw new InvalidTranscriptException("account.amountDue must be a non-negative number");
                due = Math.round(n.doubleValue());
            }
            account = new Account(optString(am, "borrowerName"), optString(am, "lenderName"), due);
        }

        Object t = m.get("turns");
        if (!(t instanceof List<?> list) || list.isEmpty()) throw new InvalidTranscriptException("turns must be a non-empty array");
        if (list.size() > MAX_TURNS) throw new InvalidTranscriptException("more than " + MAX_TURNS + " turns");
        List<Turn> turns = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            if (!(list.get(i) instanceof Map<?, ?> tm)) throw new InvalidTranscriptException("turn " + i + " must be an object");
            Speaker sp = speaker(tm.get("speaker"), i);
            Object text = tm.get("text");
            if (!(text instanceof String ts)) throw new InvalidTranscriptException("turn " + i + " text must be a string");
            if (ts.length() > MAX_TEXT) throw new InvalidTranscriptException("turn " + i + " text longer than " + MAX_TEXT);
            double conf = 1.0;
            Object c = tm.get("asr");
            if (c != null) {
                if (!(c instanceof Number n) || n.doubleValue() < 0 || n.doubleValue() > 1) {
                    throw new InvalidTranscriptException("turn " + i + " asr must be a number from 0 to 1");
                }
                conf = n.doubleValue();
            }
            turns.add(new Turn(sp, ts, conf));
        }

        Set<String> expected = new LinkedHashSet<>();
        if (m.get("expected") instanceof List<?> ex) {
            for (Object o : ex) if (o instanceof String s) expected.add(s);
        }
        return new Transcript(callId.trim(), start, optString(m, "botName"), account, turns, expected, optString(m, "subset"));
    }

    private static Speaker speaker(Object o, int i) {
        if (!(o instanceof String s)) throw new InvalidTranscriptException("turn " + i + " speaker is required");
        switch (s.trim().toUpperCase(Locale.ROOT)) {
            case "BOT": case "AGENT": case "ASSISTANT": return Speaker.BOT;
            case "PERSON": case "CUSTOMER": case "BORROWER": case "USER": return Speaker.PERSON;
            default: throw new InvalidTranscriptException("turn " + i + " speaker must be BOT or PERSON");
        }
    }

    private static String requireString(Map<?, ?> m, String key) {
        Object v = m.get(key);
        if (!(v instanceof String s) || s.isBlank()) throw new InvalidTranscriptException(key + " is required");
        return s;
    }

    private static String optString(Map<?, ?> m, String key) {
        return m.get(key) instanceof String s ? s : null;
    }

    // ------------------------------------------------------------ encoding

    public static Map<String, Object> toMap(Transcript t) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("callId", t.callId());
        if (t.startTime() != null) m.put("startTime", t.startTime().toString());
        if (t.botName() != null) m.put("botName", t.botName());
        if (t.account() != null) {
            Map<String, Object> a = new LinkedHashMap<>();
            a.put("borrowerName", t.account().borrowerName());
            a.put("lenderName", t.account().lenderName());
            a.put("amountDue", t.account().amountDue());
            m.put("account", a);
        }
        List<Object> turns = new ArrayList<>();
        for (Turn turn : t.turns()) {
            Map<String, Object> tm = new LinkedHashMap<>();
            tm.put("speaker", turn.speaker());
            tm.put("text", turn.text());
            if (turn.asrConfidence() < 1.0) tm.put("asr", turn.asrConfidence());
            turns.add(tm);
        }
        m.put("turns", turns);
        if (!t.expected().isEmpty()) m.put("expected", t.expected().stream().sorted().toList());
        if (!t.subset().isEmpty()) m.put("subset", t.subset());
        return m;
    }

    public static String encode(Transcript t) {
        return Json.write(toMap(t));
    }

    public static Map<String, Object> toMap(Verdict v) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("callId", v.callId());
        m.put("status", v.status());
        m.put("maxSeverity", v.maxSeverity());
        m.put("action", v.action());
        List<Object> vs = new ArrayList<>();
        for (Violation x : v.violations()) {
            Map<String, Object> vm = new LinkedHashMap<>();
            vm.put("rule", x.ruleId());
            vm.put("title", x.title());
            vm.put("severity", x.severity());
            vm.put("turn", x.turnIndex());
            vm.put("evidence", x.evidence());
            vm.put("source", x.source());
            vm.put("confidence", x.confidence());
            vs.add(vm);
        }
        m.put("violations", vs);
        m.put("reviewReasons", v.reviewReasons());
        return m;
    }

    public static String encode(Verdict v) {
        return Json.write(toMap(v));
    }
}
