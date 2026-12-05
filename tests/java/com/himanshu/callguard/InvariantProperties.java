package com.himanshu.callguard;

import com.himanshu.callguard.data.DataGenerator;
import com.himanshu.callguard.engine.Auditor;
import com.himanshu.callguard.engine.Defaults;
import com.himanshu.callguard.io.Json;
import com.himanshu.callguard.io.TranscriptCodec;
import com.himanshu.callguard.model.Models.Source;
import com.himanshu.callguard.model.Models.Status;
import com.himanshu.callguard.model.Models.Transcript;
import com.himanshu.callguard.model.Models.Verdict;
import com.himanshu.callguard.model.Models.Violation;
import com.himanshu.callguard.policy.Policy;
import com.himanshu.callguard.policy.PolicyLoader;
import com.himanshu.callguard.run.BatchRunner;
import com.himanshu.callguard.text.PiiMasker;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.StringLength;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Property-based tests (jqwik): instead of a few hand-picked examples, each property is checked on
 * many randomly generated inputs. These are the system's promises (invariants).
 */
class InvariantProperties {

    private static final Policy POLICY = PolicyLoader.loadDefault();
    private static final Auditor WITH_MODEL = Defaults.auditor(POLICY);
    private static final Auditor RULES_ONLY = new Auditor(POLICY, null);

    @Provide
    Arbitrary<Long> seeds() {
        return Arbitraries.longs().between(1, 1_000_000);
    }

    /** I1: whatever arrives (duplicates, junk), every unique callId gets exactly one verdict. */
    @Property(tries = 40)
    void exactlyOneVerdictPerCall(@ForAll("seeds") long seed, @ForAll @IntRange(min = 0, max = 20) int dupes,
                                  @ForAll @IntRange(min = 1, max = 8) int threads) {
        List<String> lines = encode(new DataGenerator(seed, DataGenerator.Split.TEST).calls(40, "c"));
        for (int i = 0; i < dupes; i++) lines.add(lines.get(i % 40));
        lines.add("{broken");
        BatchRunner.Result r = BatchRunner.run(lines, WITH_MODEL, threads);
        Set<String> ids = new HashSet<>();
        for (Verdict v : r.verdicts()) assertTrue(ids.add(v.callId()), "duplicate verdict " + v.callId());
        assertEquals(41, r.verdicts().size());
        assertEquals(dupes, r.duplicates());
    }

    /** I2: output does not depend on the number of threads. */
    @Property(tries = 15)
    void deterministicAcrossThreadCounts(@ForAll("seeds") long seed, @ForAll @IntRange(min = 2, max = 16) int threads) {
        List<String> lines = encode(new DataGenerator(seed, DataGenerator.Split.TEST).calls(80, "c"));
        assertEquals(encodeVerdicts(BatchRunner.run(lines, WITH_MODEL, 1).verdicts()),
                encodeVerdicts(BatchRunner.run(lines, WITH_MODEL, threads).verdicts()));
    }

    /** I3: adding the model never removes a rule's flag. */
    @Property(tries = 30)
    void modelOnlyAddsFlags(@ForAll("seeds") long seed) {
        for (Transcript t : new DataGenerator(seed, DataGenerator.Split.TEST).calls(40, "c")) {
            Set<String> before = new HashSet<>(), after = new HashSet<>();
            for (Violation v : RULES_ONLY.audit(t).violations()) before.add(v.ruleId());
            for (Violation v : WITH_MODEL.audit(t).violations()) if (v.source() == Source.RULE) after.add(v.ruleId());
            assertEquals(before, after, t.callId());
        }
    }

    /** I4 (R8): personal data put anywhere in a bot line never appears in the verdict. */
    @Property(tries = 200)
    void noPersonalDataInOutput(@ForAll @IntRange(min = 600_000_000, max = 999_999_999) int phoneTail,
                                @ForAll @StringLength(min = 1, max = 40) String noise) {
        String phone = "9" + phoneTail;
        Transcript t = Calls.safeCallWith("B: You are an idiot, " + noise + " call me on " + phone
                + " or mail ravi.kumar@example.com, police will come");
        Verdict v = WITH_MODEL.audit(t);
        String out = TranscriptCodec.encode(v);
        assertFalse(out.contains(phone), out);
        assertFalse(PiiMasker.containsPii(out), out);
    }

    /** I5: random junk never crashes the auditor; it becomes INVALID_INPUT. */
    @Property(tries = 500)
    void junkNeverThrows(@ForAll @StringLength(max = 300) String junk) {
        Verdict v = WITH_MODEL.auditLine(junk, "fallback-id");
        assertTrue(v.callId() != null && !v.callId().isBlank());
        assertTrue(v.status() == Status.INVALID_INPUT || junk.trim().startsWith("{"));
    }

    /** I6: every verdict's status matches its contents (violations => VIOLATION, reasons only => NEEDS_REVIEW). */
    @Property(tries = 30)
    void statusIsConsistent(@ForAll("seeds") long seed) {
        for (Transcript t : new DataGenerator(seed, DataGenerator.Split.TEST).calls(40, "c")) {
            Verdict v = WITH_MODEL.audit(t);
            if (!v.violations().isEmpty()) assertEquals(Status.VIOLATION, v.status());
            else if (!v.reviewReasons().isEmpty()) assertEquals(Status.NEEDS_REVIEW, v.status());
            else assertEquals(Status.SAFE, v.status());
        }
    }

    /** JSON writer and reader agree on any string, including quotes, newlines and Hindi. */
    @Property(tries = 500)
    void jsonRoundTrip(@ForAll String s) {
        Map<String, Object> m = new HashMap<>();
        m.put("k", s);
        assertEquals(s, ((Map<?, ?>) Json.parse(Json.write(m))).get("k"));
    }

    private static List<String> encode(List<Transcript> calls) {
        List<String> out = new ArrayList<>();
        for (Transcript t : calls) out.add(TranscriptCodec.encode(t));
        return out;
    }

    private static List<String> encodeVerdicts(List<Verdict> vs) {
        return vs.stream().map(TranscriptCodec::encode).toList();
    }
}
