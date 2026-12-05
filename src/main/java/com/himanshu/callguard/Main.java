package com.himanshu.callguard;

import com.himanshu.callguard.data.DataGenerator;
import com.himanshu.callguard.engine.Auditor;
import com.himanshu.callguard.engine.Defaults;
import com.himanshu.callguard.io.TranscriptCodec;
import com.himanshu.callguard.model.Models.Transcript;
import com.himanshu.callguard.policy.Policy;
import com.himanshu.callguard.policy.PolicyLoader;
import com.himanshu.callguard.run.ApiServer;
import com.himanshu.callguard.run.BatchRunner;
import com.himanshu.callguard.run.InvariantChecks;
import com.himanshu.callguard.run.Metrics;
import com.himanshu.callguard.run.ReportWriter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Command line entry point.
 *
 *   java -jar callguard.jar all                       generate data, audit, check invariants, write report
 *   java -jar callguard.jar generate --split test --n 1000 --seed 42 --out data/test_calls.jsonl
 *   java -jar callguard.jar audit --in calls.jsonl --out out [--threads 8] [--policy p.json] [--no-model]
 *   java -jar callguard.jar serve [--port 8080]
 */
public final class Main {

    private static final long CALLS_PER_DAY = 100_000;  // capacity target used in the report
    private static final double WORKING_HOURS = 11;      // 08:00-19:00 calling window

    public static void main(String[] args) throws Exception {
        String cmd = args.length == 0 ? "all" : args[0];
        Map<String, String> opt = options(args);
        switch (cmd) {
            case "all" -> all(opt);
            case "generate" -> generate(opt);
            case "audit" -> audit(opt);
            case "serve" -> serve(opt);
            default -> {
                System.err.println("unknown command '" + cmd + "'. Use: all | generate | audit | serve");
                System.exit(2);
            }
        }
    }

    // ------------------------------------------------------------------ all

    private static void all(Map<String, String> opt) throws IOException {
        long t0 = System.nanoTime();
        int threads = Integer.parseInt(opt.getOrDefault("threads", String.valueOf(Math.max(2, Runtime.getRuntime().availableProcessors()))));
        int n = Integer.parseInt(opt.getOrDefault("n", "1000"));
        int stressN = Integer.parseInt(opt.getOrDefault("stress", "20000"));
        Path data = Path.of(opt.getOrDefault("data", "data"));
        Path out = Path.of(opt.getOrDefault("out", "out"));
        Policy policy = policy(opt);

        say("1/6 Generating synthetic calls (train wording seed %d, test wording seed %d)", Defaults.TRAIN_SEED, Defaults.TEST_SEED);
        List<Transcript> test = new DataGenerator(Defaults.TEST_SEED, DataGenerator.Split.TEST).calls(n, "test");
        List<Transcript> trainCalls = new DataGenerator(Defaults.TRAIN_SEED, DataGenerator.Split.TRAIN).calls(n / 2, "train");
        List<String> sample = new ArrayList<>();
        for (Transcript t : test) sample.add(TranscriptCodec.encode(t));
        for (int i = 0; i < 5; i++) sample.add(sample.get(i * 7));               // duplicates: same call sent twice
        List<String> malformed = List.of(
                "{\"callId\":\"bad-1\",\"turns\":[{\"speaker\":\"BOT\",\"text\":\"hi\"}",  // cut-off JSON
                "{\"callId\":\"bad-2\",\"turns\":[]}",                                    // no turns
                "{\"callId\":\"bad-3\",\"turns\":[{\"speaker\":\"ALIEN\",\"text\":\"hi\"}]}",
                "{\"callId\":\"bad-4\",\"startTime\":\"yesterday\",\"turns\":[{\"speaker\":\"BOT\",\"text\":\"hi\"}]}",
                "not json at all");
        sample.addAll(malformed);
        write(data.resolve("sample_calls.jsonl"), sample);
        write(data.resolve("train_calls.jsonl"), trainCalls.stream().map(TranscriptCodec::encode).toList());

        say("2/6 Training Naive Bayes on TRAIN wording only");
        Auditor auditor = Defaults.auditor(policy);
        Auditor rulesOnly = new Auditor(policy, null);

        say("3/6 Auditing %d lines on %d threads", sample.size(), threads);
        BatchRunner.Result main = BatchRunner.run(sample, auditor, threads);
        BatchRunner.Result single = BatchRunner.run(sample, auditor, 1);
        BatchRunner.Result noModel = BatchRunner.run(sample, rulesOnly, threads);
        BatchRunner.Result inSample = BatchRunner.run(write(trainCalls), auditor, threads);

        say("4/6 Stress test: %d fresh calls", stressN);
        List<String> stress = write(new DataGenerator(Defaults.STRESS_SEED, DataGenerator.Split.TEST).calls(stressN, "stress"));
        BatchRunner.run(stress.subList(0, Math.min(2000, stress.size())), auditor, threads); // JIT warm-up
        BatchRunner.Result stressRes = BatchRunner.run(stress, auditor, threads);

        say("5/6 Checking invariants");
        List<InvariantChecks.Check> checks = List.of(
                InvariantChecks.exactlyOnce(main, n + malformed.size()),
                InvariantChecks.deterministic(single, main),
                InvariantChecks.modelNeverRemoves(noModel.verdicts(), main.verdicts()),
                InvariantChecks.noPii(main.verdicts()),
                InvariantChecks.invalidHandled(main.verdicts(), malformed.size()));

        Map<String, Object> metrics = new LinkedHashMap<>();
        metrics.put("policyVersion", policy.version());
        metrics.put("outOfSample", Metrics.quality(test, main.verdicts()));
        metrics.put("rulesOnly", Metrics.quality(test, noModel.verdicts()));
        metrics.put("inSample", Metrics.quality(trainCalls, inSample.verdicts()));
        metrics.put("performance", Metrics.performance(stressRes, CALLS_PER_DAY, WORKING_HOURS));
        metrics.put("thresholdSweep", sweep(policy, sample, threads, test));
        metrics.put("invariants", InvariantChecks.toMap(checks));

        say("6/6 Writing %s/verdicts.jsonl, review_queue.jsonl, metrics.json, report.html", out);
        ReportWriter.verdicts(out, main.verdicts());
        ReportWriter.metrics(out, metrics);
        ReportWriter.html(out, policy, main.verdicts(), metrics, checks);

        printSummary(metrics, checks);
        say("Done in %.1f s", (System.nanoTime() - t0) / 1e9);
        if (checks.stream().anyMatch(c -> !c.passed())) System.exit(1);
    }

    /**
     * Precision/recall trade-off: rerun the test set with different model thresholds.
     * Lower threshold = the model flags more = higher recall, lower precision, more human reviews.
     */
    @SuppressWarnings("unchecked")
    private static List<Object> sweep(Policy policy, List<String> sample, int threads, List<Transcript> test) {
        List<Object> rows = new ArrayList<>();
        com.himanshu.callguard.ml.NaiveBayes model = Defaults.model();
        double[] flags = {0.50, 0.60, 0.70, 0.80, 0.90, 0.95, 0.99, 1.01};
        for (double f : flags) {
            Policy p = f > 1 ? policy : policy.withModelThresholds(f, policy.modelReview());
            Auditor a = f > 1 ? new Auditor(policy, null) : new Auditor(p, model);
            Map<String, Object> overall = (Map<String, Object>) Metrics.quality(test, BatchRunner.run(sample, a, threads).verdicts()).get("overall");
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("modelFlagThreshold", f > 1 ? "rules only" : String.format(Locale.ROOT, "%.2f", f));
            row.put("precision", overall.get("precision"));
            row.put("recall", overall.get("recall"));
            row.put("f1", overall.get("f1"));
            row.put("needsReview", overall.get("needsReview"));
            row.put("chosen", Math.abs(f - policy.modelFlag()) < 1e-9);
            rows.add(row);
        }
        return rows;
    }

    @SuppressWarnings("unchecked")
    private static void printSummary(Map<String, Object> metrics, List<InvariantChecks.Check> checks) {
        System.out.println();
        System.out.println("Invariants");
        for (InvariantChecks.Check c : checks) {
            System.out.printf(Locale.ROOT, "  [%s] %-40s %s%n", c.passed() ? "PASS" : "FAIL", c.name(), c.detail());
        }
        Map<String, Object> test = (Map<String, Object>) metrics.get("outOfSample");
        System.out.println();
        System.out.println("Quality on unseen wording (test set)");
        System.out.printf(Locale.ROOT, "  %-18s %6s %9s %7s %6s%n", "slice", "calls", "precision", "recall", "f1");
        Map<String, Object> subsets = (Map<String, Object>) test.get("bySubset");
        for (Map.Entry<String, Object> e : subsets.entrySet()) line(e.getKey(), (Map<String, Object>) e.getValue());
        line("ALL", (Map<String, Object>) test.get("overall"));
        line("rules only", (Map<String, Object>) ((Map<String, Object>) metrics.get("rulesOnly")).get("overall"));
        line("in-sample", (Map<String, Object>) ((Map<String, Object>) metrics.get("inSample")).get("overall"));
        Map<String, Object> byRule = (Map<String, Object>) test.get("byRule");
        for (String id : Policy.RULE_IDS) line(id, (Map<String, Object>) byRule.get(id));
        Map<String, Object> p = (Map<String, Object>) metrics.get("performance");
        System.out.println();
        System.out.printf(Locale.ROOT, "Performance: %s calls, p50 %s us, p95 %s us, p99 %s us, %s calls/s on %s threads%n",
                p.get("calls"), p.get("p50_us"), p.get("p95_us"), p.get("p99_us"), p.get("throughput_calls_per_s"), p.get("threads"));
        System.out.printf(Locale.ROOT, "Capacity: %s -> %sx headroom on this machine%n", p.get("capacity_target"), p.get("headroom_x"));
        System.out.println("Machine: " + p.get("machine"));
        System.out.println();
        System.out.println("Model threshold trade-off (test set)");
        for (Object o : (List<Object>) metrics.get("thresholdSweep")) {
            Map<String, Object> r = (Map<String, Object>) o;
            System.out.printf(Locale.ROOT, "  %-11s P %-6s R %-6s F1 %-6s reviews %s%s%n", r.get("modelFlagThreshold"), r.get("precision"),
                    r.get("recall"), r.get("f1"), r.get("needsReview"), Boolean.TRUE.equals(r.get("chosen")) ? "   <- policy.json" : "");
        }
    }

    private static void line(String name, Map<String, Object> m) {
        System.out.printf(Locale.ROOT, "  %-18s %6s %9s %7s %6s%n", name, m.get("calls"), m.get("precision"), m.get("recall"), m.get("f1"));
    }

    // --------------------------------------------------------- other commands

    private static void generate(Map<String, String> opt) throws IOException {
        DataGenerator.Split split = DataGenerator.Split.valueOf(opt.getOrDefault("split", "test").toUpperCase(Locale.ROOT));
        long seed = Long.parseLong(opt.getOrDefault("seed", String.valueOf(Defaults.TEST_SEED)));
        int n = Integer.parseInt(opt.getOrDefault("n", "1000"));
        Path outFile = Path.of(opt.getOrDefault("out", "data/" + split.name().toLowerCase(Locale.ROOT) + "_calls.jsonl"));
        write(outFile, write(new DataGenerator(seed, split).calls(n, split.name().toLowerCase(Locale.ROOT))));
        say("wrote %d calls to %s", n, outFile);
    }

    private static void audit(Map<String, String> opt) throws IOException {
        if (!opt.containsKey("in")) throw new IllegalArgumentException("audit needs --in <file.jsonl>");
        Path in = Path.of(opt.get("in"));
        Path out = Path.of(opt.getOrDefault("out", "out"));
        int threads = Integer.parseInt(opt.getOrDefault("threads", "4"));
        Policy policy = policy(opt);
        Auditor auditor = opt.containsKey("no-model") ? new Auditor(policy, null) : Defaults.auditor(policy);
        BatchRunner.Result res = BatchRunner.run(Files.readAllLines(in, StandardCharsets.UTF_8), auditor, threads);
        ReportWriter.verdicts(out, res.verdicts());
        Map<String, Long> counts = new HashMap<>();
        res.verdicts().forEach(v -> counts.merge(v.status().name(), 1L, Long::sum));
        say("%d verdicts (%d duplicates skipped) -> %s/verdicts.jsonl  %s", res.verdicts().size(), res.duplicates(), out, counts);
        if (res.transcripts().stream().anyMatch(t -> !t.expected().isEmpty())) {
            ReportWriter.metrics(out, Map.of("quality", Metrics.quality(res.transcripts(), res.verdicts()),
                    "performance", Metrics.performance(res, CALLS_PER_DAY, WORKING_HOURS)));
            say("labelled input detected: wrote %s/metrics.json", out);
        }
    }

    private static void serve(Map<String, String> opt) throws IOException {
        int port = Integer.parseInt(opt.getOrDefault("port", "8080"));
        ApiServer server = new ApiServer(Defaults.auditor(policy(opt)), port, Path.of(opt.getOrDefault("out", "out")));
        server.start();
        say("CallGuard is running: open http://localhost:%d  (Ctrl+C to stop)", server.port());
    }

    // ------------------------------------------------------------- helpers

    private static Policy policy(Map<String, String> opt) throws IOException {
        return opt.containsKey("policy") ? PolicyLoader.load(Path.of(opt.get("policy"))) : PolicyLoader.loadDefault();
    }

    private static Map<String, String> options(String[] args) {
        Map<String, String> m = new HashMap<>();
        for (int i = 1; i < args.length; i++) {
            if (!args[i].startsWith("--")) throw new IllegalArgumentException("unexpected argument " + args[i]);
            String key = args[i].substring(2);
            if (i + 1 < args.length && !args[i + 1].startsWith("--")) m.put(key, args[++i]);
            else m.put(key, "true");
        }
        return m;
    }

    private static List<String> write(List<Transcript> calls) {
        return calls.stream().map(TranscriptCodec::encode).toList();
    }

    private static void write(Path file, List<String> lines) throws IOException {
        if (file.getParent() != null) Files.createDirectories(file.getParent());
        Files.write(file, lines, StandardCharsets.UTF_8);
    }

    private static void say(String fmt, Object... a) {
        System.out.println(String.format(Locale.ROOT, fmt, a));
    }
}
