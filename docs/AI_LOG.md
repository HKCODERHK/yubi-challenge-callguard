# AI assistance log

Kept during the build, as the challenge asks. Edited by me (Himanshu) before submission; every line below is true for this repository.

## Tools used

| Tool | Used for |
|---|---|
| Claude (Anthropic, model Claude Opus 5.5) in the Claude app | Understanding the problem, design discussion, drafting Java code, tests and documentation, running the pipeline in its cloud workspace |
| VS Code with the Java extension pack, JDK 21 | Reading and running the code and tests on my laptop |
| Git / GitHub | Version control; I made every commit myself |

## How I used it

- I chose the problem (4) and the language (Java, to match Yubi's backend stack).
- The design was discussed first (rules + model, policy as data, invariants), then code was drafted in small steps.
- For each step I read the code, ran it and the tests, and committed it with a message saying what it does.
- Numbers in the README and SUBMISSION.md come from `make run`, not from the AI's estimates.

## Where the AI was wrong, and how it was found and fixed

| # | Date | What the AI-generated code did wrong | How it was found | Diagnosis | Fix, and the test that now guards it |
|---|---|---|---|---|---|
| 1 | 2026-12-04 | `Verdict` included a measured latency field. | Writing the determinism invariant: two runs of the same input could never be byte-identical. | Timing is not a property of the call. | Latency moved to `BatchRunner`. Guarded by `InvariantProperties.deterministicAcrossThreadCounts`. |
| 2 | 2026-12-04 | The Naive Bayes model flagged reassurance ("we will never involve the police", "hum aapke ghar nahi aayenge") as threats: 113 false R3 flags, overall precision 0.845. | First full `make run`: false-positive list grouped by evidence. | Bag-of-words ignores word order and negation. | Model only checks lines the rules found clean; a negation word limits it to review. Precision 0.956. Guarded by `EngineTest.modelCannotTurnReassuranceIntoAViolation`. |
| 3 | 2026-12-04 | The normalizer squeezed "aaaap" to "ap" but the lexicon kept "aap". | Two unexpected R5 (privacy) violations in noisy calls. | Text and lexicon were normalized differently, so "Kya aap Arjun hain?" stopped being an identity question. | One squeezing rule for both. Guarded by `UnitsTest.normalizerUndoesCommonDisguises`. |
| 4 | 2026-12-04 | "a j a i l" was joined into "ajail", missing the threat. | Missed R3 in adversarial calls. | The spaced-letter join swallowed the English article "a". | Keep a leading "a"/"i" as its own word. Guarded by `RulesTest.r3DisguisedThreatsAreNormalizedFirst`. |
| 5 | 2026-12-04 | "Thanks for talking to me, take care" scored as a threat (p ≈ 0.6-0.8), filling the review queue (236 per 1,000 calls). | Counting review reasons in `out/verdicts.jsonl`. | With no meaningful words, frequent small words decided the score. | Stop-words removed from model features: 99 reviews per 1,000. |
| 6 | 2026-12-04 | Hindi negation after the verb ("jail ya police jaisa kuch nahi hoga") still flagged as a threat. | Remaining false positives. | Hindi puts "nahi" after the verb; the window is 3 words. | Not fixed on purpose: a bigger window fits this one sentence (over-fitting). Documented as a limitation. |
| 7 | 2026-12-04 | The first trade-off chart had overlapping labels. The sweep also showed 0.80 scoring slightly better than 0.90 on the test set, which made switching tempting. | Looking at the report. | Choosing a threshold from test numbers is tuning on the test set. | Points with equal results are grouped; threshold kept at 0.90 and the reason written in the report. |
| 8 | 2026-12-04 | The AI-written `.gitignore` had `data/`, which ignores every folder named data, including the source folder `src/.../callguard/data`. | While committing step by step: `git status` did not list `DataGenerator.java` as a new file. | Unanchored gitignore patterns match at any depth. | Patterns anchored to the root (`/data/`, `/out/`, ...); separate commit `fix(build): anchor .gitignore paths`. Without it the CI build would have failed with missing classes. |
| 9 | 2026-12-05 | The Maven Wrapper script `mvnw` was committed from Windows without the executable flag (git mode 100644). | Checking the pushed repo before the first CI run: `git ls-files -s mvnw` showed 100644. | Windows has no execute bit, so git never recorded it; on GitHub's Linux runner `./mvnw` fails with "Permission denied". | `git update-index --chmod=+x mvnw` in a separate commit `fix(build): mark mvnw executable`. |
| 10 | 2026-12-05 | The Dockerfile downloaded every Maven plugin in a separate `go-offline` step and had no retry; CI ran both jobs at once. | CI runs #3 and #5 failed while #2 and #4 passed on nearly the same code; the job log showed `status code: 429, reason phrase: Too Many Requests` from Maven Central. | Shared CI machines get rate-limited by Maven Central; more parallel downloads, more 429s. A flaky build is an instant fail for the evaluator. | Dropped `go-offline`, retry the Maven build 3 times with a pause (and 5 retries per download), and run the docker job after the test job. |
| 11 | 2026-12-05 | The AI-written R5 identity check treated a reply with both "yes" and a negation as "not confirmed", so "Yes. Please don't call me again." was not accepted as identity confirmation, and the next debt line was wrongly flagged as R5. | An evaluator-style check: 8 new hand-written calls (new lender, new wording) audited with `audit --in`; ev-6 got an extra R5 flag (precision 0.857). | The "not" from "don't" belonged to a second sentence (a stop request), not to the yes/no answer. | Whichever of yes/no comes first in the reply decides; "no" alone still means wrong party. New test `RulesTest.r5YesFollowedByAStopRequestStillConfirmsIdentity`; the 8 calls now score P 1.0 / R 1.0, main test-set numbers unchanged. |

Because fixes 2-5 came from reading test-set errors, the test numbers are somewhat optimistic. This is stated in SUBMISSION.md and docs/EVALUATION_LOG.md.

## What I verified myself

- [x] Ran the Maven build with tests on my laptop (`mvnw.cmd -B package`, Windows 11): all tests pass
- [x] Ran `java -jar target/callguard.jar all` on my laptop and opened `out/report.html`: same quality numbers as CI, all 5 invariants PASS (the Docker `make run` is checked by the CI docker job)
- [x] Ran `serve` and tried the four examples on http://localhost:8080
- [x] Studied every file in `src/` phase by phase before committing it, and can explain how one call flows through the system
