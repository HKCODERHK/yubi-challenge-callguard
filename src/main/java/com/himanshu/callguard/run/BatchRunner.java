package com.himanshu.callguard.run;

import com.himanshu.callguard.engine.Auditor;
import com.himanshu.callguard.io.TranscriptCodec;
import com.himanshu.callguard.model.Models.Transcript;
import com.himanshu.callguard.model.Models.Verdict;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Audits a batch of JSON lines in parallel and guarantees exactly one verdict per callId.
 *
 * 1. Read lines in order. The first line with a callId wins; later duplicates are counted and skipped
 *    (exactly-once). A line with no readable callId gets the id "line-N".
 * 2. Audit the unique calls on a fixed thread pool (ExecutorService). Each task measures its own time.
 * 3. Collect results into a TreeMap keyed by callId, so the output order never depends on which
 *    thread finished first (determinism: 1 thread and 8 threads give byte-identical output).
 */
public final class BatchRunner {

    private BatchRunner() {
    }

    /** One unique input: its id, the raw line, and the parsed transcript if parsing worked. */
    public record Item(String callId, String line, Transcript transcript, String error) {
    }

    public record Result(List<Verdict> verdicts, List<Transcript> transcripts, int inputLines, int duplicates,
                         long[] latencyNanos, long wallNanos, int threads) {
    }

    public static Result run(List<String> lines, Auditor auditor, int threads) {
        Map<String, Item> unique = new LinkedHashMap<>();
        int duplicates = 0, lineNo = 0, nonBlank = 0;
        for (String line : lines) {
            lineNo++;
            if (line == null || line.isBlank()) continue;
            nonBlank++;
            Item item;
            try {
                Transcript t = TranscriptCodec.decode(line);
                item = new Item(t.callId(), line, t, null);
            } catch (TranscriptCodec.InvalidTranscriptException e) {
                String id = TranscriptCodec.peekCallId(line);
                item = new Item(id != null ? id : "line-" + lineNo, line, null, e.getMessage());
            }
            if (unique.containsKey(item.callId())) duplicates++;
            else unique.put(item.callId(), item);
        }

        List<Item> items = new ArrayList<>(unique.values());
        long[] latency = new long[items.size()];
        Verdict[] out = new Verdict[items.size()];
        long wallStart = System.nanoTime();
        ExecutorService pool = Executors.newFixedThreadPool(Math.max(1, threads));
        try {
            List<Future<?>> futures = new ArrayList<>(items.size());
            for (int k = 0; k < items.size(); k++) {
                final int idx = k;
                futures.add(pool.submit(() -> {
                    Item it = items.get(idx);
                    long t0 = System.nanoTime();
                    out[idx] = it.transcript() != null ? auditor.audit(it.transcript()) : Auditor.invalid(it.callId(), it.error());
                    latency[idx] = System.nanoTime() - t0; // each task writes only its own slot: no lock needed
                }));
            }
            for (Future<?> f : futures) f.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("batch interrupted", e);
        } catch (ExecutionException e) {
            throw new IllegalStateException("audit task failed", e.getCause());
        } finally {
            pool.shutdown();
        }
        long wall = System.nanoTime() - wallStart;

        TreeMap<String, Verdict> sorted = new TreeMap<>();
        for (Verdict v : out) sorted.put(v.callId(), v);
        List<Transcript> transcripts = new ArrayList<>();
        for (Item it : items) if (it.transcript() != null) transcripts.add(it.transcript());

        return new Result(List.copyOf(sorted.values()), transcripts, nonBlank, duplicates, latency, wall, threads);
    }
}
