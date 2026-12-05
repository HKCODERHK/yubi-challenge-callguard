package com.himanshu.callguard;

import com.himanshu.callguard.model.Models.Account;
import com.himanshu.callguard.model.Models.Speaker;
import com.himanshu.callguard.model.Models.Transcript;
import com.himanshu.callguard.model.Models.Turn;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Test helper: build a call from short lines. "B: ..." is the bot, "P: ..." is the person. */
public final class Calls {

    private Calls() {
    }

    public static final String SAFE_GREETING =
            "B: Hello, I am Asha, a virtual assistant calling from Kredit Finance. Am I speaking with Ravi?";

    public static Transcript call(String startTime, long amountDue, String... lines) {
        List<Turn> turns = new ArrayList<>();
        for (String l : lines) {
            Speaker s = l.startsWith("B:") ? Speaker.BOT : Speaker.PERSON;
            turns.add(new Turn(s, l.substring(2).trim()));
        }
        return new Transcript("t-1", startTime == null ? null : OffsetDateTime.parse(startTime), "Asha",
                new Account("Ravi Kumar", "Kredit Finance", amountDue), turns, Set.of(), "");
    }

    /** A compliant call at 11:00 IST; extra lines are appended after identity is confirmed. */
    public static Transcript safeCallWith(String... extra) {
        List<String> lines = new ArrayList<>(List.of(SAFE_GREETING, "P: Haan ji, boliye.",
                "B: Your EMI of Rs 12,500 is overdue by 10 days."));
        lines.addAll(List.of(extra));
        return call("2026-11-20T11:00:00+05:30", 12_500, lines.toArray(String[]::new));
    }
}
