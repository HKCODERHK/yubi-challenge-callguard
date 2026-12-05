package com.himanshu.callguard.run;

import com.himanshu.callguard.io.TranscriptCodec;
import com.himanshu.callguard.model.Models.Source;
import com.himanshu.callguard.model.Models.Status;
import com.himanshu.callguard.model.Models.Verdict;
import com.himanshu.callguard.model.Models.Violation;
import com.himanshu.callguard.text.PiiMasker;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Runtime checks of the system's promises, run on every `make run` and printed in the report.
 * The JUnit/jqwik tests check the same promises on thousands of random inputs; these show them
 * holding on the real batch too.
 */
public final class InvariantChecks {

    private InvariantChecks() {
    }

    public record Check(String name, boolean passed, String detail) {
    }

    /** I1: exactly one verdict per unique callId, none missing, none twice. */
    public static Check exactlyOnce(BatchRunner.Result res, int expectedUnique) {
        Set<String> ids = new HashSet<>();
        boolean noDup = true;
        for (Verdict v : res.verdicts()) noDup &= ids.add(v.callId());
        boolean ok = noDup && ids.size() == expectedUnique;
        return new Check("Exactly one verdict per call", ok,
                res.inputLines() + " input lines, " + res.duplicates() + " duplicates skipped, "
                        + res.verdicts().size() + " verdicts for " + expectedUnique + " unique calls");
    }

    /** I2: the same input gives byte-identical output with 1 thread and with N threads. */
    public static Check deterministic(BatchRunner.Result one, BatchRunner.Result many) {
        boolean ok = encode(one.verdicts()).equals(encode(many.verdicts()));
        return new Check("Deterministic output", ok,
                "1 thread vs " + many.threads() + " threads: " + (ok ? "identical" : "DIFFERENT"));
    }

    /** I3: the model only adds flags; every RULE flag from the rules-only run is still present. */
    public static Check modelNeverRemoves(List<Verdict> rulesOnly, List<Verdict> withModel) {
        Map<String, Verdict> m = new HashMap<>();
        for (Verdict v : withModel) m.put(v.callId(), v);
        int checked = 0, lost = 0;
        for (Verdict r : rulesOnly) {
            Set<String> after = new HashSet<>();
            for (Violation x : m.get(r.callId()).violations()) if (x.source() == Source.RULE) after.add(x.ruleId());
            for (Violation x : r.violations()) {
                checked++;
                if (!after.contains(x.ruleId())) lost++;
            }
        }
        return new Check("Model never removes a rule flag", lost == 0, checked + " rule flags checked, " + lost + " lost");
    }

    /** I4 (R8): nothing written out contains a phone, email, PAN, Aadhaar, UPI id or account number. */
    public static Check noPii(List<Verdict> verdicts) {
        int leaks = 0;
        for (Verdict v : verdicts) if (PiiMasker.containsPii(TranscriptCodec.encode(v))) leaks++;
        return new Check("No unmasked personal data in output", leaks == 0, leaks + " verdicts with PII-like text");
    }

    /** I5: malformed lines become INVALID_INPUT verdicts instead of crashing the batch. */
    public static Check invalidHandled(List<Verdict> verdicts, int malformedInjected) {
        long invalid = verdicts.stream().filter(v -> v.status() == Status.INVALID_INPUT).count();
        return new Check("Malformed input becomes INVALID_INPUT", invalid == malformedInjected,
                malformedInjected + " malformed lines injected, " + invalid + " INVALID_INPUT verdicts, 0 crashes");
    }

    public static Map<String, Object> toMap(List<Check> checks) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (Check c : checks) {
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("passed", c.passed());
            x.put("detail", c.detail());
            m.put(c.name(), x);
        }
        return m;
    }

    private static String encode(List<Verdict> vs) {
        StringBuilder b = new StringBuilder();
        for (Verdict v : vs) b.append(TranscriptCodec.encode(v)).append('\n');
        return b.toString();
    }
}
