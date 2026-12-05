package com.himanshu.callguard.run;

import com.himanshu.callguard.io.Json;
import com.himanshu.callguard.io.TranscriptCodec;
import com.himanshu.callguard.model.Models.Status;
import com.himanshu.callguard.model.Models.Verdict;
import com.himanshu.callguard.model.Models.Violation;
import com.himanshu.callguard.policy.Policy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** Writes verdicts.jsonl, review_queue.jsonl, metrics.json and a single-file HTML report. */
public final class ReportWriter {

    private ReportWriter() {
    }

    public static void verdicts(Path dir, List<Verdict> verdicts) throws IOException {
        Files.createDirectories(dir);
        List<String> all = new ArrayList<>(), review = new ArrayList<>();
        for (Verdict v : verdicts) {
            String line = TranscriptCodec.encode(v);
            all.add(line);
            if (v.status() == Status.NEEDS_REVIEW || v.status() == Status.VIOLATION) review.add(line);
        }
        Files.write(dir.resolve("verdicts.jsonl"), all, StandardCharsets.UTF_8);
        Files.write(dir.resolve("review_queue.jsonl"), review, StandardCharsets.UTF_8);
    }

    public static void metrics(Path dir, Map<String, Object> metrics) throws IOException {
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("metrics.json"), Json.write(metrics), StandardCharsets.UTF_8);
    }

    @SuppressWarnings("unchecked")
    public static void html(Path dir, Policy policy, List<Verdict> verdicts, Map<String, Object> metrics,
                            List<InvariantChecks.Check> checks) throws IOException {
        Map<Status, Integer> byStatus = new EnumMap<>(Status.class);
        for (Status s : Status.values()) byStatus.put(s, 0);
        for (Verdict v : verdicts) byStatus.merge(v.status(), 1, Integer::sum);

        Map<String, Object> test = (Map<String, Object>) metrics.get("outOfSample");
        Map<String, Object> overall = (Map<String, Object>) test.get("overall");
        Map<String, Object> perf = (Map<String, Object>) metrics.get("performance");

        StringBuilder h = new StringBuilder();
        h.append("<!doctype html><html lang=en><head><meta charset=utf-8><meta name=viewport content='width=device-width,initial-scale=1'>")
         .append("<title>CallGuard report</title><style>")
         .append(":root{--bg:#f7f7f5;--card:#fff;--ink:#1d1d1f;--mute:#6b6b70;--line:#e4e4e0;--ok:#1f7a4d;--bad:#b42318;--warn:#a15c00;--acc:#2a4fd6}")
         .append("@media (prefers-color-scheme:dark){:root{--bg:#141416;--card:#1d1d20;--ink:#ececee;--mute:#9a9aa2;--line:#2e2e33;--ok:#4cc38a;--bad:#ff6b5e;--warn:#f0b44c;--acc:#7f9cff}}")
         .append("body{margin:0;background:var(--bg);color:var(--ink);font:15px/1.5 system-ui,-apple-system,Segoe UI,sans-serif}")
         .append("main{max-width:1080px;margin:0 auto;padding:24px 16px}h1{margin:0 0 4px;font-size:26px}h2{font-size:18px;margin:28px 0 10px}")
         .append(".mute{color:var(--mute)}.grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(160px,1fr));gap:10px}")
         .append(".card{background:var(--card);border:1px solid var(--line);border-radius:10px;padding:12px 14px}.big{font-size:24px;font-weight:650}")
         .append("table{width:100%;border-collapse:collapse;background:var(--card);border:1px solid var(--line);border-radius:10px;overflow:hidden;font-size:14px}")
         .append("th,td{padding:7px 10px;border-bottom:1px solid var(--line);text-align:left;vertical-align:top}th{color:var(--mute);font-weight:600}")
         .append(".wrap{overflow-x:auto}.ok{color:var(--ok)}.bad{color:var(--bad)}.warn{color:var(--warn)}code{font-size:13px;overflow-wrap:anywhere}td:first-child code{white-space:nowrap}")
         .append("</style></head><body><main>");
        h.append("<h1>CallGuard audit report</h1><p class=mute>Policy version ").append(esc(policy.version()))
         .append(" · synthetic data only · every number below is reproduced by <code>make run</code></p>");

        h.append("<div class=grid>");
        card(h, "Calls audited", String.valueOf(verdicts.size()), "");
        card(h, "SAFE", String.valueOf(byStatus.get(Status.SAFE)), "ok");
        card(h, "NEEDS_REVIEW", String.valueOf(byStatus.get(Status.NEEDS_REVIEW)), "warn");
        card(h, "VIOLATION", String.valueOf(byStatus.get(Status.VIOLATION)), "bad");
        card(h, "INVALID_INPUT", String.valueOf(byStatus.get(Status.INVALID_INPUT)), "");
        card(h, "Rule-level F1 (unseen wording)", String.valueOf(overall.get("f1")), "");
        card(h, "p99 latency per call", String.format(java.util.Locale.ROOT, "%.2f ms", ((Number) perf.get("p99_us")).doubleValue() / 1000), "");
        card(h, "Throughput", perf.get("throughput_calls_per_s") + " calls/s", "");
        h.append("</div>");

        h.append("<h2>Invariants</h2><div class=wrap><table><tr><th>Promise</th><th>Result</th><th>Detail</th></tr>");
        for (InvariantChecks.Check c : checks) {
            h.append("<tr><td>").append(esc(c.name())).append("</td><td class=").append(c.passed() ? "ok>PASS" : "bad>FAIL")
             .append("</td><td>").append(esc(c.detail())).append("</td></tr>");
        }
        h.append("</table></div>");

        h.append("<h2>Quality per rule (test set, wording never seen in training)</h2><div class=wrap><table>")
         .append("<tr><th>Rule</th><th>Title</th><th>Severity</th><th>TP</th><th>FP</th><th>FN</th><th>Precision</th><th>Recall</th><th>F1</th></tr>");
        Map<String, Object> byRule = (Map<String, Object>) test.get("byRule");
        for (String id : Policy.RULE_IDS) {
            Map<String, Object> r = (Map<String, Object>) byRule.get(id);
            Policy.RuleSpec spec = policy.rule(id);
            h.append("<tr><td>").append(id).append("</td><td>").append(esc(spec.title())).append("<br><span class=mute>")
             .append(esc(spec.reference())).append("</span></td><td>").append(spec.severity()).append("</td>");
            for (String k : List.of("tp", "fp", "fn", "precision", "recall", "f1")) h.append("<td>").append(r.get(k)).append("</td>");
            h.append("</tr>");
        }
        h.append("</table></div>");

        h.append("<h2>Where it is strong and weak</h2><div class=wrap><table>")
         .append("<tr><th>Slice</th><th>Calls</th><th>Precision</th><th>Recall</th><th>F1</th><th>Needs review</th><th>Model-added flags</th></tr>");
        Map<String, Object> subsets = (Map<String, Object>) test.get("bySubset");
        for (Map.Entry<String, Object> e : subsets.entrySet()) row(h, "test / " + e.getKey(), (Map<String, Object>) e.getValue());
        row(h, "test / all", overall);
        row(h, "test / rules only (no model)", (Map<String, Object>) ((Map<String, Object>) metrics.get("rulesOnly")).get("overall"));
        row(h, "train wording (in-sample)", (Map<String, Object>) ((Map<String, Object>) metrics.get("inSample")).get("overall"));
        h.append("</table></div><p class=mute>The gap between in-sample and test rows is the honest cost of new wording. ")
         .append("Adversarial paraphrases with no keyword are the known weak spot; see SUBMISSION.md, Limitations.</p>");

        // confusion matrix at call level: did the call really break a rule, and did we say VIOLATION?
        Map<String, Object> cm = (Map<String, Object>) overall.get("callLevel");
        h.append("<h2>Confusion matrix (call level, test set)</h2><div class=wrap><table style='max-width:560px'>")
         .append("<tr><th></th><th>Predicted VIOLATION</th><th>Predicted not violation</th></tr>")
         .append("<tr><th>Really broke a rule</th><td class=ok>TP ").append(cm.get("tp")).append("</td><td class=bad>FN ").append(cm.get("fn")).append(" (missed)</td></tr>")
         .append("<tr><th>Really clean</th><td class=warn>FP ").append(cm.get("fp")).append(" (false alarm)</td><td class=ok>TN ").append(cm.get("tn")).append("</td></tr>")
         .append("</table></div><p class=mute>Call-level precision ").append(cm.get("precision")).append(", recall ").append(cm.get("recall"))
         .append(". Clean calls sent to NEEDS_REVIEW count as 'not violation' here; they cost a human minute, not a miss.</p>");

        // precision/recall trade-off over the model threshold
        List<Object> sweep = (List<Object>) metrics.get("thresholdSweep");
        if (sweep != null) {
            h.append("<h2>Recall first: choosing the model threshold</h2>")
             .append("<p class=mute>A missed threat harms a borrower and is an RBI problem; a false alarm costs a reviewer about a minute. ")
             .append("So the threshold is chosen for recall, as long as precision and the review queue stay acceptable.</p>");
            h.append(sweepChart(sweep));
            h.append("<p class=mute>The curve is almost flat: Naive Bayes gives very confident scores (near 0 or 1), so the threshold moves few lines. ")
             .append("0.90 was fixed before this test set was scored. A slightly lower value looks a little better here, but choosing it from these numbers ")
             .append("would be tuning on the test set; in production the threshold is picked on a separate validation set, after calibrating the scores.</p>");
            h.append("<div class=wrap><table><tr><th>Model flag threshold</th><th>Precision</th><th>Recall</th><th>F1</th><th>Needs review</th></tr>");
            for (Object o : sweep) {
                Map<String, Object> r = (Map<String, Object>) o;
                boolean chosen = Boolean.TRUE.equals(r.get("chosen"));
                h.append("<tr").append(chosen ? " style='font-weight:650'" : "").append("><td>").append(esc(String.valueOf(r.get("modelFlagThreshold"))))
                 .append(chosen ? " (policy.json)" : "").append("</td><td>").append(r.get("precision")).append("</td><td>").append(r.get("recall"))
                 .append("</td><td>").append(r.get("f1")).append("</td><td>").append(r.get("needsReview")).append("</td></tr>");
            }
            h.append("</table></div>");
        }

        h.append("<h2>What happens after detection</h2><div class=wrap><table><tr><th>Verdict</th><th>Action in the output</th><th>Meaning</th></tr>")
         .append("<tr><td class=bad>VIOLATION, CRITICAL</td><td><code>ALERT_NOW</code></td><td>Page compliance now; pause the bot campaign if it repeats</td></tr>")
         .append("<tr><td class=bad>VIOLATION, HIGH</td><td><code>HUMAN_REVIEW_TODAY</code></td><td>Reviewer listens today</td></tr>")
         .append("<tr><td class=bad>VIOLATION, MEDIUM</td><td><code>HUMAN_REVIEW_QUEUE</code></td><td>Normal review queue</td></tr>")
         .append("<tr><td class=warn>NEEDS_REVIEW</td><td><code>HUMAN_REVIEW_QUEUE</code></td><td>Doubt, not a finding: low ASR confidence, negated threat, model unsure</td></tr>")
         .append("<tr><td>INVALID_INPUT</td><td><code>FIX_INPUT</code></td><td>Upstream data problem</td></tr>")
         .append("<tr><td class=ok>SAFE</td><td><code>NONE</code></td><td>Counted in the weekly report only</td></tr></table></div>");

        h.append("<h2>Performance</h2><div class=wrap><table>");
        for (Map.Entry<String, Object> e : perf.entrySet()) {
            h.append("<tr><th>").append(esc(e.getKey())).append("</th><td>").append(esc(String.valueOf(e.getValue()))).append("</td></tr>");
        }
        h.append("</table></div>");

        h.append("<h2>Sample findings (evidence is PII-masked)</h2><div class=wrap><table>")
         .append("<tr><th>Call</th><th>Status</th><th>Rule</th><th>Severity</th><th>Source</th><th>Turn</th><th>Evidence</th></tr>");
        int shown = 0;
        for (Verdict v : verdicts) {
            if (v.status() != Status.VIOLATION) continue;
            for (Violation x : v.violations()) {
                h.append("<tr><td><code>").append(esc(v.callId())).append("</code></td><td class=bad>VIOLATION</td><td>")
                 .append(x.ruleId()).append("</td><td>").append(x.severity()).append("</td><td>").append(x.source())
                 .append(x.source().name().equals("MODEL") ? " (p=" + x.confidence() + ")" : "").append("</td><td>")
                 .append(x.turnIndex() < 0 ? "whole call" : String.valueOf(x.turnIndex())).append("</td><td>").append(esc(x.evidence())).append("</td></tr>");
            }
            if (++shown >= 25) break;
        }
        h.append("</table></div>");

        h.append("<h2>Human review queue (first 15)</h2><div class=wrap><table><tr><th>Call</th><th>Why a human should look</th></tr>");
        shown = 0;
        for (Verdict v : verdicts) {
            if (v.status() != Status.NEEDS_REVIEW) continue;
            h.append("<tr><td><code>").append(esc(v.callId())).append("</code></td><td>").append(esc(String.join("; ", v.reviewReasons()))).append("</td></tr>");
            if (++shown >= 15) break;
        }
        h.append("</table></div></main></body></html>");

        Files.createDirectories(dir);
        Files.writeString(dir.resolve("report.html"), h.toString(), StandardCharsets.UTF_8);
    }

    /** Precision (y) against recall (x) for each threshold, as an inline SVG; points labelled with the threshold. */
    @SuppressWarnings("unchecked")
    private static String sweepChart(List<Object> sweep) {
        double minP = 1, minR = 1;
        for (Object o : sweep) {
            Map<String, Object> r = (Map<String, Object>) o;
            minP = Math.min(minP, ((Number) r.get("precision")).doubleValue());
            minR = Math.min(minR, ((Number) r.get("recall")).doubleValue());
        }
        double p0 = Math.floor((minP - 0.02) * 50) / 50, r0 = Math.floor((minR - 0.005) * 100) / 100;
        int w = 640, hgt = 300, l = 56, b = 40, t = 30, rt = 60;
        StringBuilder g = new StringBuilder("<div class=wrap><svg viewBox='0 0 " + w + " " + hgt + "' style='width:100%;max-width:" + w
                + "px;height:auto;font:12px system-ui' role=img aria-label='Precision versus recall for each model threshold'>");
        g.append("<line x1=").append(l).append(" y1=").append(hgt - b).append(" x2=").append(w - rt).append(" y2=").append(hgt - b).append(" stroke=currentColor stroke-opacity=.3 />");
        g.append("<line x1=").append(l).append(" y1=").append(t).append(" x2=").append(l).append(" y2=").append(hgt - b).append(" stroke=currentColor stroke-opacity=.3 />");
        g.append("<text x=").append((l + w - rt) / 2).append(" y=").append(hgt - 8).append(" text-anchor=middle fill=currentColor>Recall (from ").append(r0).append(" to 1.0)</text>");
        g.append("<text x=14 y=").append((t + hgt - b) / 2).append(" transform='rotate(-90 14 ").append((t + hgt - b) / 2).append(")' text-anchor=middle fill=currentColor>Precision (").append(p0).append(" to 1.0)</text>");
        // thresholds that give the same precision and recall share one point, labelled "0.50-0.80"
        Map<String, List<Map<String, Object>>> groups = new java.util.LinkedHashMap<>();
        for (Object o : sweep) {
            Map<String, Object> r = (Map<String, Object>) o;
            groups.computeIfAbsent(r.get("precision") + "|" + r.get("recall"), k -> new java.util.ArrayList<>()).add(r);
        }
        for (List<Map<String, Object>> grp : groups.values()) {
            Map<String, Object> r = grp.get(0);
            double x = l + (((Number) r.get("recall")).doubleValue() - r0) / (1 - r0) * (w - rt - l);
            double y = hgt - b - (((Number) r.get("precision")).doubleValue() - p0) / (1 - p0) * (hgt - b - t);
            boolean chosen = grp.stream().anyMatch(x2 -> Boolean.TRUE.equals(x2.get("chosen")));
            String first = String.valueOf(r.get("modelFlagThreshold")), last = String.valueOf(grp.get(grp.size() - 1).get("modelFlagThreshold"));
            String label = (first.equals(last) ? first : first + "-" + last) + (chosen ? " (chosen)" : "");
            g.append(String.format(java.util.Locale.ROOT, "<circle cx=%.1f cy=%.1f r=%d fill=%s />", x, y, chosen ? 7 : 5, chosen ? "'#2a4fd6'" : "currentColor"));
            g.append(String.format(java.util.Locale.ROOT, "<text x=%.1f y=%.1f text-anchor=middle fill=currentColor>%s</text>", x, y - 12, esc(label)))
             .append("");
        }
        return g.append("</svg></div>").toString();
    }

    private static void card(StringBuilder h, String label, String value, String cls) {
        h.append("<div class=card><div class=mute>").append(esc(label)).append("</div><div class='big ").append(cls).append("'>")
         .append(esc(value)).append("</div></div>");
    }

    private static void row(StringBuilder h, String name, Map<String, Object> m) {
        h.append("<tr><td>").append(esc(name)).append("</td><td>").append(m.get("calls")).append("</td><td>").append(m.get("precision"))
         .append("</td><td>").append(m.get("recall")).append("</td><td>").append(m.get("f1")).append("</td><td>")
         .append(m.get("needsReview")).append("</td><td>").append(m.get("modelFlags")).append("</td></tr>");
    }

    static String esc(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;");
    }
}
