package com.himanshu.callguard.run;

import com.himanshu.callguard.model.Models.Status;
import com.himanshu.callguard.model.Models.Transcript;
import com.himanshu.callguard.model.Models.Verdict;
import com.himanshu.callguard.model.Models.Violation;
import com.himanshu.callguard.policy.Policy;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Quality and speed numbers.
 *
 * Quality, per rule: a call counts as
 *   TP if the rule was expected and flagged, FP if flagged but not expected, FN if expected but missed.
 *   precision = TP / (TP + FP)   "when we flag, how often are we right?"
 *   recall    = TP / (TP + FN)   "of the real violations, how many did we catch?"
 *   F1        = harmonic mean of the two.
 * For a compliance auditor recall matters most (a missed threat is worse than an extra human review),
 * but precision decides how much human-review time the lender pays for.
 */
public final class Metrics {

    private Metrics() {
    }

    public static Map<String, Object> quality(List<Transcript> labelled, List<Verdict> verdicts) {
        Map<String, Verdict> byId = new HashMap<>();
        for (Verdict v : verdicts) byId.put(v.callId(), v);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("calls", labelled.size());
        out.put("overall", block(labelled, byId, null));
        Map<String, Object> subsets = new LinkedHashMap<>();
        for (String s : new TreeSet<>(labelled.stream().map(Transcript::subset).toList())) {
            subsets.put(s, block(labelled.stream().filter(t -> t.subset().equals(s)).toList(), byId, null));
        }
        out.put("bySubset", subsets);
        Map<String, Object> rules = new LinkedHashMap<>();
        for (String id : Policy.RULE_IDS) rules.put(id, block(labelled, byId, id));
        out.put("byRule", rules);
        return out;
    }

    /** Counts for one slice. ruleId == null means micro-average over all rules, plus call-level numbers. */
    private static Map<String, Object> block(List<Transcript> calls, Map<String, Verdict> byId, String ruleId) {
        int tp = 0, fp = 0, fn = 0, callTp = 0, callFp = 0, callFn = 0, callTn = 0, review = 0, modelAdds = 0;
        for (Transcript t : calls) {
            Verdict v = byId.get(t.callId());
            Set<String> predicted = new HashSet<>();
            if (v != null) for (Violation x : v.violations()) predicted.add(x.ruleId());
            for (String id : ruleId == null ? Policy.RULE_IDS : List.of(ruleId)) {
                boolean e = t.expected().contains(id), p = predicted.contains(id);
                if (e && p) tp++;
                else if (p) fp++;
                else if (e) fn++;
            }
            if (ruleId == null && v != null) {
                boolean e = !t.expected().isEmpty(), p = v.status() == Status.VIOLATION;
                if (e && p) callTp++;
                else if (p) callFp++;
                else if (e) callFn++;
                else callTn++;
                if (v.status() == Status.NEEDS_REVIEW) review++;
                for (Violation x : v.violations()) if (x.source().name().equals("MODEL")) modelAdds++;
            }
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("calls", calls.size());
        m.put("tp", tp);
        m.put("fp", fp);
        m.put("fn", fn);
        m.putAll(prf(tp, fp, fn));
        if (ruleId == null) {
            Map<String, Object> call = new LinkedHashMap<>();
            call.put("tp", callTp);
            call.put("fp", callFp);
            call.put("fn", callFn);
            call.put("tn", callTn);
            call.putAll(prf(callTp, callFp, callFn));
            m.put("callLevel", call);
            m.put("needsReview", review);
            m.put("modelFlags", modelAdds);
        }
        return m;
    }

    static Map<String, Object> prf(int tp, int fp, int fn) {
        double p = tp + fp == 0 ? 1.0 : tp / (double) (tp + fp);
        double r = tp + fn == 0 ? 1.0 : tp / (double) (tp + fn);
        double f1 = p + r == 0 ? 0 : 2 * p * r / (p + r);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("precision", round(p));
        m.put("recall", round(r));
        m.put("f1", round(f1));
        return m;
    }

    /** Latency percentiles (microseconds), throughput, and whether one machine can handle Yubi-scale volume. */
    public static Map<String, Object> performance(BatchRunner.Result res, long callsPerDay, double workingHours) {
        long[] sorted = res.latencyNanos().clone();
        Arrays.sort(sorted);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("calls", sorted.length);
        m.put("threads", res.threads());
        m.put("p50_us", pct(sorted, 50) / 1_000.0);
        m.put("p95_us", pct(sorted, 95) / 1_000.0);
        m.put("p99_us", pct(sorted, 99) / 1_000.0);
        m.put("max_us", sorted.length == 0 ? 0 : sorted[sorted.length - 1] / 1_000.0);
        double seconds = res.wallNanos() / 1e9;
        double throughput = seconds == 0 ? 0 : sorted.length / seconds;
        m.put("wall_seconds", round(seconds));
        m.put("throughput_calls_per_s", Math.round(throughput));
        double needed = callsPerDay / (workingHours * 3600.0);
        m.put("capacity_target", callsPerDay + " calls in " + workingHours + " h = " + round(needed) + " calls/s");
        m.put("headroom_x", Math.round(throughput / needed));
        m.put("peak_10x_calls_per_s", round(needed * 10));
        m.put("machine", machine());
        return m;
    }

    /** Where the numbers were measured; speed means nothing without it. */
    public static String machine() {
        Runtime rt = Runtime.getRuntime();
        String cpu = System.getProperty("os.arch");
        try {
            java.nio.file.Path info = java.nio.file.Path.of("/proc/cpuinfo");
            if (java.nio.file.Files.exists(info)) {
                for (String line : java.nio.file.Files.readAllLines(info)) {
                    if (line.startsWith("model name")) {
                        cpu = line.substring(line.indexOf(':') + 1).trim();
                        break;
                    }
                }
            }
        } catch (java.io.IOException | RuntimeException ignored) {
            // keep os.arch
        }
        return cpu + ", " + rt.availableProcessors() + " cores visible, JVM max heap " + (rt.maxMemory() >> 20)
                + " MB, " + System.getProperty("os.name") + ", Java " + System.getProperty("java.version");
    }

    private static long pct(long[] sorted, int p) {
        if (sorted.length == 0) return 0;
        int idx = (int) Math.ceil(p / 100.0 * sorted.length) - 1; // nearest-rank method
        return sorted[Math.max(0, Math.min(idx, sorted.length - 1))];
    }

    private static double round(double d) {
        return Math.round(d * 1000) / 1000.0;
    }
}
