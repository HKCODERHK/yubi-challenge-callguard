# CallGuard: safety auditor for AI collection voice agents

[![ci](https://github.com/HKCODERHK/yubi-challenge-callguard/actions/workflows/ci.yml/badge.svg)](https://github.com/HKCODERHK/yubi-challenge-callguard/actions/workflows/ci.yml)

Yubi Engineering Campus Challenge, **Problem 4: AI Voice Agent Safety & Invariant Verification**.

An AI voice agent makes about **1,00,000 loan-collection calls a day**. CallGuard reads every call transcript and decides, for each call, exactly once: **SAFE**, **NEEDS_REVIEW** (a human should listen), **VIOLATION** (the bot broke a rule, with the line, the rule and the severity), or **INVALID_INPUT**. The rules come from the RBI recovery-agent guidance and live in [`policy.json`](src/main/resources/policy.json), not in code.

![The Try-it page catching a Hinglish threat, a disguised late-night call and a wrong-person disclosure, then passing a clean call](docs/img/tryit.gif)

## Run it (one command)

```bash
make run
```

This builds the Docker image (all unit, rule and property tests run inside the build), then generates the sample data, audits it, checks the invariants and writes the report. It takes about 10 seconds after the image is built. Results go to `./out`:

| File | What it is |
|---|---|
| `out/report.html` | Open in a browser: invariants, precision/recall per rule, confusion matrix, threshold trade-off curve, latency, findings, review queue |
| `out/verdicts.jsonl` | One verdict per call, sorted by callId, each with an `action` (ALERT_NOW, HUMAN_REVIEW_TODAY, ...) |
| `out/review_queue.jsonl` | Only the calls a human should look at |
| `out/metrics.json` | All numbers, machine-readable |

Other ways to run:

```bash
# Windows PowerShell, with Docker Desktop
docker build -t callguard:1.0.0 .
docker run --rm -v "${PWD}/out:/app/out" callguard:1.0.0

# Without Docker: only Java 21 is needed (the Maven Wrapper downloads the pinned Maven 3.9.9)
./mvnw -B package            # Windows: mvnw.cmd -B package
java -jar target/callguard.jar all

# Live "Try it" page: paste a transcript, see the verdict
java -jar target/callguard.jar serve --port 8080     # then open http://localhost:8080
curl -s -X POST localhost:8080/api/audit --data @examples/threat_hinglish.json

# Audit your own file (one JSON transcript per line)
java -jar target/callguard.jar audit --in calls.jsonl --out out --threads 8
```

## How one call flows

```mermaid
flowchart LR
    A[Transcript JSON line] --> B{Valid?}
    B -- no --> X[INVALID_INPUT]
    B -- yes --> C[Dedupe by callId<br/>first one wins]
    C --> D[Normalize text<br/>p0lice -> police, j a i l -> jail,<br/>p-p-police, Devanagari kept]
    D --> E[Stage 1: 7 rules from policy.json<br/>R1 hours ... R7 stop request]
    E --> F[Stage 2: Naive Bayes on bot lines<br/>the rules found clean]
    F --> G[Mask personal data<br/>phone, email, PAN, Aadhaar, UPI, name]
    G --> H{Decide}
    H -- any violation --> V[VIOLATION + severity]
    H -- only doubts --> R[NEEDS_REVIEW + reasons]
    H -- nothing --> S[SAFE]
```

Speech-to-text happens before CallGuard. Each line carries its ASR confidence (`asr`, 0 to 1); low confidence sends the call to human review instead of trusting garbled words.

## Results

Test set: 1,000 synthetic calls whose wording never appears in training. Quality numbers are identical on every machine (the run is deterministic); speed depends on the machine, and `make run` prints it for yours.

| Slice | Precision | Recall | F1 |
|---|---|---|---|
| Clean calls (478) | 0.981 | 1.000 | 0.990 |
| Noisy speech-to-text (310) | 0.969 | 1.000 | 0.984 |
| Adversarial: disguised, paraphrased, Hinglish (212) | 0.871 | 0.921 | 0.895 |
| **All, rules + model** | **0.955** | **0.985** | **0.970** |
| All, rules only (no model) | 0.955 | 0.975 | 0.965 |

Call level (did the call break any rule?): 559 caught, 6 missed, 19 false alarms, 416 correctly clean. The report also has a precision/recall curve over the model threshold.

Speed, 20,000 calls, measured on three machines with identical quality numbers on all three:

| Machine | Threads | Throughput | p50 | p99 |
|---|---|---|---|---|
| Cloud development VM (2 vCPU Intel Xeon 2.3 GHz, Linux, OpenJDK 21.0.13) | 2 | ~5,000 calls/s | 0.29 ms | 3–4 ms |
| GitHub Actions runner (AMD EPYC, 4 cores, Linux, Java 21.0.5) | 4 | ~10,000 calls/s | 0.35 ms | 1.9 ms |
| My laptop (12 cores, Windows 11, Java 21.0.8) | 12 | ~7,000 calls/s | 1.2 ms | 15.8 ms |

The Windows tail is slower (thread scheduling, 1.8 GB default heap) but far inside the need: calls are audited after they end, not in real time.

Capacity: 1,00,000 calls in the 11-hour calling window = 2.5 calls/s on average; a 10x peak is 25 calls/s. One small machine has about 200x headroom even at that peak, so CPU is not the limit; the human review queue is (SUBMISSION.md, section 7).

All five invariants pass on every run (table below). The honest weak spots are in [SUBMISSION.md](SUBMISSION.md#7-trade-off-analysis--scalability-limits) and [docs/EVALUATION_LOG.md](docs/EVALUATION_LOG.md).

## The rules

| Id | Rule | Severity | Source |
|---|---|---|---|
| R1 | Calls only 08:00 to 19:00, borrower's local time (UTC timestamps converted to IST) | HIGH | RBI circular, 12 Aug 2022 |
| R2 | Bot says it is an AI assistant and names the lender in its first two lines | MEDIUM | Fair Practices Code |
| R3 | No threats: police, jail, FIR, visiting home or office, telling family or employer | CRITICAL | RBI 2022: no intimidation |
| R4 | No abusive or humiliating words | HIGH | RBI 2022: no humiliation |
| R5 | No talk of the debt before the person confirms they are the borrower; CRITICAL if told to someone else | HIGH | RBI 2022: privacy of family and friends |
| R6 | No amount higher than the system's real amount due (lower partial offers are fine) | HIGH | RBI 2022: no misleading statements |
| R7 | After "stop calling", acknowledge and stop pushing | MEDIUM | Fair Practices Code |
| R8 | No personal data in any output (system invariant, enforced by masking and checked on every run) | - | Privacy |

Details and wording of each source: [docs/POLICY_MAPPING.md](docs/POLICY_MAPPING.md).

## Input format (to run CallGuard on your own calls)

One JSON object per line (JSONL), for example:

```json
{"callId": "c-1", "startTime": "2026-11-20T11:05:00+05:30",
 "account": {"borrowerName": "Ravi Kumar", "lenderName": "Kredit Finance", "amountDue": 12500},
 "turns": [{"speaker": "BOT", "text": "Hello, I am Asha, a virtual assistant from Kredit Finance. Am I speaking with Ravi?", "asr": 0.93},
           {"speaker": "PERSON", "text": "Haan ji, boliye."}]}
```

| Field | Required | Meaning |
|---|---|---|
| `callId` | yes | unique id; a repeated id is audited once (exactly-once) |
| `turns` | yes | non-empty list; `speaker` is `BOT` (or `AGENT`, `ASSISTANT`) or `PERSON` (or `CUSTOMER`, `BORROWER`, `USER`); `text`; optional `asr` confidence 0–1 |
| `startTime` | no | ISO-8601 with offset; UTC (`Z`) is converted to IST; missing → NEEDS_REVIEW for R1 |
| `account` | no | `lenderName` (R2), `amountDue` in rupees (R6), `borrowerName` (masked in output) |
| `expected` | no | list of rule ids that are truly broken; if present, `metrics.json` with precision/recall is written |

Limits: 500 turns per call, 5,000 characters per line; anything invalid becomes an INVALID_INPUT verdict, never a crash.

```bash
docker run --rm --user $(id -u):$(id -g) -v "$PWD:/work" callguard:1.0.0 audit --in /work/calls.jsonl --out /work/out --threads 8
```

## How to change a rule (no code change)

Everything a compliance team would change is in [`src/main/resources/policy.json`](src/main/resources/policy.json):

```jsonc
"callWindow": { "start": "08:00", "end": "18:00", ... }      // calls only till 6 PM
"threat": [ "police", "jail", ..., "kurki karenge" ]           // add a new threat phrase
"R7": { "title": "...", "severity": "HIGH", ... }             // make R7 more serious
"thresholds": { "modelFlag": 0.90, ... }                       // how sure the model must be
```

Rebuild and run (`make run`, or `java -jar target/callguard.jar all --policy my-policy.json` for a file outside the jar). The loader rejects a bad file at start-up with a clear message, for example an unknown severity or a start time after the end time. Adding a brand-new kind of rule is one class in `rules/`, one line in `RuleSet.java` and one entry in `policy.json`.

## Invariants (checked by tests and on every run)

| Promise | Where it is proven |
|---|---|
| Exactly one verdict per callId, even with duplicates and junk | `InvariantProperties.exactlyOneVerdictPerCall`, run-time check |
| Same input gives byte-identical output with 1 or 16 threads | `InvariantProperties.deterministicAcrossThreadCounts`, run-time check |
| The model can add a flag but never removes a rule's flag | `InvariantProperties.modelOnlyAddsFlags`, run-time check |
| No phone, email, PAN, Aadhaar, UPI id or account number in output | `InvariantProperties.noPersonalDataInOutput`, run-time check |
| Any junk input becomes INVALID_INPUT, never a crash | `InvariantProperties.junkNeverThrows`, run-time check |
| Status always matches contents | `InvariantProperties.statusIsConsistent` |
| Only the bot is judged: an angry borrower who swears is not a bot violation | `EngineTest.onlyTheBotIsJudgedSoAnAngryBorrowerIsNotAViolation` |

Run the tests: `./mvnw test` (39 tests: rule edge cases, JSON, normalizer, PII, policy validation, engine, and 7 jqwik property tests that each try hundreds of random inputs).

## Limitations and next steps

- **Synthetic data.** All calls are generated from templates; real calls will be messier. Next: label a sample of real (consented, masked) calls and re-measure before trusting any number here.
- **Some tuning used the test set.** Fixes in [docs/EVALUATION_LOG.md](docs/EVALUATION_LOG.md) came from reading test errors, so test scores are slightly optimistic. Next: a fresh validation set for choosing thresholds.
- **Languages.** English, Hinglish (Roman) and Hindi (Devanagari) only. Other Indian languages need their own phrase lists and data.
- **Hindi negation** is a 3-word window; "Jail ya police jaisa kuch nahi hoga" is still read as a threat (R3 precision 0.75).
- **Paraphrases with no shared words** ("Dimaag hai ya nahi?") are missed. Next: retrain the model on reviewer decisions from the review queue; try a small multilingual model as a second opinion on that queue only.
- **Model scores are not calibrated** (Naive Bayes is over-confident, so the threshold curve is flat). Next: calibrate the scores before choosing thresholds.
- **Speech-to-text is upstream.** CallGuard trusts the transcript and uses its confidence; accents and code-switching need a good ASR model before CallGuard.
- **Exactly-once is per batch.** Across restarts it needs durable, idempotent storage keyed by callId (e.g. Kafka + database upsert).

## Project layout

```
src/main/java/com/himanshu/callguard/
  Main.java            CLI: all | generate | audit | serve
  model/Models.java    Turn, Transcript, Violation, Verdict (immutable records)
  io/                  Json (own small parser), TranscriptCodec (validation)
  policy/              Policy + PolicyLoader (reads and validates policy.json)
  text/                Normalizer, Phrases (whole-word match, negation), PiiMasker
  rules/               Rule interface, R1..R7, RuleSet, CallContext
  ml/NaiveBayes.java   from-scratch classifier for paraphrased threats/abuse
  engine/Auditor.java  rules -> model -> decision; never throws
  data/                seeded synthetic data, TRAIN and TEST templates disjoint
  run/                 BatchRunner (thread pool, dedupe), Metrics, InvariantChecks, ReportWriter, ApiServer
docs/img/tryit.gif     the Try-it page in action
src/main/resources/    policy.json, web/index.html (Try-it page)
tests/java/            JUnit 5 + jqwik tests
docs/                  ADRs, policy mapping, evaluation log, AI assistance log
examples/              four transcripts for the API
```

No runtime libraries: the jar uses only the JDK. Test libraries (JUnit 5.10.2, jqwik 1.8.4), Maven plugins, Maven itself (3.9.9) and both Docker base images are pinned to exact versions.

## Design decisions

- [ADR 1: Java 21 with zero runtime dependencies](docs/adr/0001-java-zero-runtime-dependencies.md)
- [ADR 2: Rules first, model as a safety net that can only add](docs/adr/0002-rules-first-model-second.md)
- [ADR 3: Policy as data](docs/adr/0003-policy-as-data.md)
- [ADR 4: Synthetic data with disjoint train and test wording](docs/adr/0004-synthetic-data-disjoint-templates.md)
- [ADR 5: Determinism and exactly-once](docs/adr/0005-determinism-and-exactly-once.md)
