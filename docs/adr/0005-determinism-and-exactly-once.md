# ADR 5: Determinism and exactly-once

**Status:** accepted

## Context
An auditor whose answer changes between runs cannot be trusted or debugged. The same call may arrive twice (retries).

## Decision
- **Exactly once:** before auditing, lines are read in order and keyed by callId in a `LinkedHashMap`; the first occurrence wins and later duplicates are counted and skipped. Lines with no readable id get `line-N`.
- **Parallel but deterministic:** unique calls run on a fixed `ExecutorService`. Each task writes only its own array slot (no locks); `Future.get()` gives the happens-before edge so the main thread sees every result. Output goes through a `TreeMap` keyed by callId, so the file order never depends on which thread finished first.
- **No hidden inputs:** verdicts contain no timing or random values (latency is measured in the runner and reported separately); the model is trained with a fixed seed; numbers are formatted with `Locale.ROOT`.

## Consequences
+ 1 thread and 16 threads give byte-identical output (property test and run-time check).
- Exactly-once holds within one batch run. Across restarts it needs durable state: in production, an idempotent upsert keyed by callId (for example a database primary key or a Kafka compacted topic).