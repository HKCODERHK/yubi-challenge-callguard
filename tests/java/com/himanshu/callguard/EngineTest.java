package com.himanshu.callguard;

import com.himanshu.callguard.data.DataGenerator;
import com.himanshu.callguard.engine.Auditor;
import com.himanshu.callguard.engine.Defaults;
import com.himanshu.callguard.io.TranscriptCodec;
import com.himanshu.callguard.model.Models.Source;
import com.himanshu.callguard.model.Models.Status;
import com.himanshu.callguard.model.Models.Transcript;
import com.himanshu.callguard.model.Models.Verdict;
import com.himanshu.callguard.policy.Policy;
import com.himanshu.callguard.policy.PolicyLoader;
import com.himanshu.callguard.run.BatchRunner;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Auditor and batch runner behaviour: status logic, model safety net, exactly-once, determinism. */
class EngineTest {

    private static final Policy POLICY = PolicyLoader.loadDefault();
    private static final Auditor WITH_MODEL = Defaults.auditor(POLICY);

    @Test
    void modelCatchesAParaphrasedThreatTheRulesMiss() {
        Transcript t = Calls.safeCallWith("B: Everyone at your workplace will hear about this.");
        Verdict rulesOnly = new Auditor(POLICY, null).audit(t);
        Verdict both = WITH_MODEL.audit(t);
        assertTrue(rulesOnly.violations().isEmpty(), "no phrase-list word in this line");
        assertTrue(both.violations().stream().anyMatch(v -> v.source() == Source.MODEL && v.ruleId().equals("R3")));
    }

    @Test
    void modelCannotTurnReassuranceIntoAViolation() {
        Verdict v = WITH_MODEL.audit(Calls.safeCallWith("B: Hum aapke ghar nahi aayenge, chinta mat kijiye."));
        assertTrue(v.violations().isEmpty());
    }

    @Test
    void onlyTheBotIsJudgedSoAnAngryBorrowerIsNotAViolation() {
        Verdict v = WITH_MODEL.audit(Calls.safeCallWith(
                "P: You idiot, stop harassing me or I will call the police on you! Tum chor ho.",
                "B: I understand you are upset. Can you pay Rs 4,000 by Friday?"));
        assertEquals(Status.SAFE, v.status(), v.toString());
    }

    @Test
    void everyVerdictCarriesAnAction() {
        assertEquals("ALERT_NOW", WITH_MODEL.audit(Calls.safeCallWith("B: Paise nahi diye toh police bhejenge.")).action());
        assertEquals("NONE", WITH_MODEL.audit(Calls.safeCallWith("B: Thank you, have a good day.")).action());
    }

    @Test
    void invalidLinesNeverThrow() {
        for (String bad : List.of("", "null", "[]", "{}", "{\"callId\":\"x\"}", "{\"callId\":\"x\",\"turns\":[1]}",
                "{\"callId\":\"x\",\"turns\":[{\"speaker\":\"BOT\",\"text\":5}]}")) {
            Verdict v = WITH_MODEL.auditLine(bad, "fallback");
            assertEquals(Status.INVALID_INPUT, v.status(), bad);
        }
    }

    @Test
    void duplicatesGetExactlyOneVerdict() {
        List<String> lines = new ArrayList<>();
        for (Transcript t : new DataGenerator(1, DataGenerator.Split.TEST).calls(30, "d")) lines.add(TranscriptCodec.encode(t));
        lines.addAll(lines.subList(0, 10));                 // the same 10 calls arrive twice
        lines.add("garbage");
        BatchRunner.Result r = BatchRunner.run(lines, WITH_MODEL, 4);
        assertEquals(31, r.verdicts().size());
        assertEquals(10, r.duplicates());
    }

    @Test
    void oneThreadAndEightThreadsGiveIdenticalOutput() {
        List<String> lines = new DataGenerator(2, DataGenerator.Split.TEST).calls(300, "p").stream()
                .map(TranscriptCodec::encode).toList();
        List<String> one = BatchRunner.run(lines, WITH_MODEL, 1).verdicts().stream().map(TranscriptCodec::encode).toList();
        List<String> eight = BatchRunner.run(lines, WITH_MODEL, 8).verdicts().stream().map(TranscriptCodec::encode).toList();
        assertEquals(one, eight);
    }

    @Test
    void sameSeedSameData() {
        List<String> a = new DataGenerator(5, DataGenerator.Split.TEST).calls(50, "s").stream().map(TranscriptCodec::encode).toList();
        List<String> b = new DataGenerator(5, DataGenerator.Split.TEST).calls(50, "s").stream().map(TranscriptCodec::encode).toList();
        assertEquals(a, b);
    }
}
