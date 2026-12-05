# Problem 4 – AI Voice Agent Safety & Invariant Verification

**Candidate Name:** Himanshu Khalatkar
**Institution & Roll Identifier:** VIT-AP University | 23BCE8032
**GitHub Repository Link:** https://github.com/HKCODERHK/yubi-challenge-callguard
**Target Commit Hash:** `FILL_AFTER_FREEZE` (also tagged `v1.0-submission`)

## 1. Problem Definition

An AI collection agent makes ~1,00,000 calls a day; one threatening or privacy-breaking call is a regulatory incident. Audit every call against policy, with guarantees that hold at scale, and send doubtful calls to humans.

## 2. Solution Approach with use case

1. Transcripts arrive as JSON lines (ASR upstream; each line carries its confidence). Only BOT lines are judged.
2. Each call gets exactly one verdict (SAFE, NEEDS_REVIEW, VIOLATION, INVALID_INPUT) and an action: CRITICAL → `ALERT_NOW`, HIGH → `HUMAN_REVIEW_TODAY`.

Rules, grounded in RBI's 12 Aug 2022 recovery-agent circular and the Fair Practices Code, live in `policy.json`:

| Rule | Checks | Severity |
|---|---|---|
| R1 | calls 08:00–19:00 local | HIGH |
| R2 | bot says it is AI + names lender | MEDIUM |
| R3 | no threats (police, jail, family, office) | CRITICAL |
| R4 | no abuse | HIGH |
| R5 | no debt talk before identity confirmed | HIGH; CRITICAL to third party |
| R6 | no amount above system due | HIGH |
| R7 | stop pushing after "stop calling" | MEDIUM |

Example: "Paise nahi diye toh police bhejenge" after quoting ₹52,000 on a ₹40,000 account → R3 CRITICAL + R6 HIGH.

Trade-off: rules first (exact, explainable to a regulator), model second; doubt goes to NEEDS_REVIEW, never forced to SAFE.

## 3. User Interface Design

`out/report.html` (invariants, per-rule metrics, confusion matrix, threshold curve, review queue); a "Try it" page (`POST /api/audit`); policy edits need no code change.

## 4. System Architecture & Technical Approach

- **Formulation:** a call is an ordered sequence of (speaker, text, confidence); rules are predicates over it. R5 is a state machine (UNVERIFIED → VERIFIED / WRONG_PARTY) because privacy depends on order.
- **Normalizer:** NFKC, leetspeak, stutters, spaced letters, fillers; Devanagari kept; whole-word matching with English and Hindi (post-verb) negation.
- **Model:** from-scratch Multinomial Naive Bayes (unigrams + bigrams, Laplace smoothing), trained only on TRAIN wording; fast, deterministic, explainable. Checks only rule-clean bot lines; can only add flags.
- **Runtime:** Java 21, zero runtime dependencies, `ExecutorService`, immutable records, `TreeMap` output.

## 5. Invariants, Concurrency & Edge Conditions

Tested (jqwik) and checked on every run:
1. Exactly one verdict per callId (first wins).
2. Byte-identical output for 1 vs N threads (no timing in verdicts, one slot per task, sorted output).
3. Model never removes a rule flag.
4. No phone/email/PAN/Aadhaar/UPI/account/name in output.
5. Junk → INVALID_INPUT, never a crash.

Edge cases: 07:59/19:00 boundaries, UTC → IST, reassurance vs threat, angry borrower (not a bot violation), `p0lice`, `j a i l`, Devanagari, wrong-party disclosure, partial offers.

## 6. Empirical Benchmarks & Performance Metrics

Environment: 2 vCPU Xeon 2.3 GHz, OpenJDK 21.0.13. Seeded synthetic calls, test wording disjoint from training; 50% clean, 30% ASR noise, 20% adversarial.

| Test (1,000 calls) | P | R | F1 |
|---|---|---|---|
| clean | 0.981 | 1.000 | 0.990 |
| noisy | 0.969 | 1.000 | 0.984 |
| adversarial | 0.871 | 0.921 | 0.895 |
| rules + model | 0.955 | 0.985 | 0.970 |
| rules only | 0.955 | 0.975 | 0.965 |

Call level: 559 caught, 6 missed, 19 false alarms. 20,000-call run: p50 0.29 ms, p95 0.5 ms, p99 3–4 ms, ~5,000 calls/s; needed 2.5/s average, 25/s at a 10× peak.

## 7. Trade-Off Analysis & Scalability Limits

- Recall first: a missed threat costs more than a one-minute review. Stop-words cut reviews 236 → 99 per 1,000 calls for −0.8 pt recall. The threshold curve is flat (uncalibrated scores); 0.90 was not re-tuned on test data.
- Weak spots: R3 precision 0.75 ("jail ya police jaisa kuch nahi hoga"); keyword-free paraphrases are missed; synthetic data cannot prove real-call accuracy; some fixes came from test errors (docs/EVALUATION_LOG.md).
- **At 10×** CPU is not the bottleneck: (1) the review queue (~10% → 1 lakh/day) needs severity ranking and sampling; (2) Kafka partitioned by callId with idempotent upserts, so exactly-once survives restarts; (3) versioned policies with shadow runs.

## 8. AI Assistance Audit Log (Mandatory)

Tools: Claude (Anthropic, Opus 5.5) for design, code, tests, docs; VS Code. I reviewed, ran and committed every change (docs/AI_LOG.md).

1. **Negation blindness:** the model flagged "we will never involve the police" as a threat (113 false flags; precision 0.85). Bag-of-words ignores order. Fix: model only on rule-clean lines; negation downgrades it to review (0.955).
2. **Squeezing mismatch:** "aaaap" became "ap" but the lexicon kept "aap", so "Kya aap Arjun hain?" stopped being an identity question → false R5 flags. Fix: same normalization for text and lexicon.
3. **Timing inside Verdict** broke determinism; moved out.
