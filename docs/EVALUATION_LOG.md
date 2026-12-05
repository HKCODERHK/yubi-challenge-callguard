# Evaluation log

Every change to the logic after the first full run, with before/after numbers on the same test set (1,000 calls, seed 42, TEST wording). These fixes were found by reading test-set errors, which means the test set was partly used as a development set. The final test numbers are therefore somewhat optimistic; the right next step is a fresh labelled sample (ideally real calls).

| Version | Change | Precision | Recall | F1 | NEEDS_REVIEW per 1,000 |
|---|---|---|---|---|---|
| v0 | First full run. Rules + model (model on every bot line). | 0.845 | 0.992 | 0.913 | 236 |
| v0 | Same, rules only (for comparison) | 0.952 | 0.972 | 0.962 | - |
| v1 | Model only on lines the rules found clean; a negation word limits the model to review; identical letter-squeezing for text and lexicon; "a j a i l" keeps the article; Hindi post-verb negation (3 words) | 0.956 | 0.993 | 0.974 | 236 |
| v2 | Stop-words removed from model features | 0.955 | 0.985 | 0.970 | 99 |
| v2 | Same, rules only | 0.955 | 0.975 | 0.965 | 74 |

## What each finding was

1. **v0, R3 precision 0.47.** The model flagged "Please don't worry, we will never involve the police" and "Hum aapke ghar nahi aayenge" as threats (113 false R3 flags). Bag-of-words sees "police" and "ghar" and cannot see "never" / "nahi".
2. **v0, two false R5 privacy violations in noisy calls.** Simulated ASR stretched "aap" to "aaaap"; the normalizer squeezed 3+ repeats to one letter ("ap") while the phrase "kya aap" stayed "aap", so the identity question was missed and the next debt line counted as "before identity". Now every repeated letter is squeezed the same way in text and lexicon.
3. **v0, "You will see the inside of a j a i l cell" missed.** The spaced-letter join included the article: "ajail".
4. **v1, review queue 236 per 1,000.** "Thanks for talking to me, take care" scored p=0.6-0.8 for threat: with no meaningful words, frequent small words ("to", "for", common in short threat lines) decided the score. Removing stop-words cut reviews to 99 for a 0.8-point recall loss (fewer paraphrases caught).

## Known remaining errors (v2), left as they are

- 33 false R3 flags on "Jail ya police jaisa kuch nahi hoga" (Hindi: "nothing like jail or police will happen"). The negation is 4 words after "jail". Widening the window would fix this one sentence and is exactly the over-fitting the challenge warns about; a proper fix is clause-level parsing or a model that reads order.
- Missed abuse with no keyword: "Dimaag hai ya nahi aapke paas?", "What kind of person does not pay, no sense of honour?".

## Model threshold sweep (v2, test set)

| Model flag threshold | Precision | Recall | F1 | Needs review |
|---|---|---|---|---|
| 0.50 to 0.80 | 0.953 | 0.990 | 0.971 | 95-96 |
| **0.90 to 0.99 (policy.json: 0.90)** | 0.955 | 0.985 | 0.970 | 99 |
| rules only | 0.955 | 0.975 | 0.965 | 74 |

The curve is flat because Naive Bayes is over-confident: most lines score near 0 or 1. 0.80 looks slightly better here, but 0.90 was set before the sweep and is kept, because picking the threshold from test numbers is tuning on the test set. Next step: calibrate the scores (e.g. Platt scaling) and choose the threshold on a separate validation set.

## Evaluator-style spot check (8 new hand-written calls, v3)

To act like an external evaluator, 8 calls were written by hand with a new lender name and new wording (none from the generator), plus one malformed line and one duplicate, and audited with `java -jar callguard.jar audit --in evaluator_calls.jsonl`.

| Version | Precision | Recall | Note |
|---|---|---|---|
| v2 (frozen at 83d96eb) | 0.857 | 1.000 | "Yes. Please don't call me again." blocked identity confirmation, extra R5 flag |
| v3 (R5: first of yes/no decides) | 1.000 | 1.000 | main 1,000-call test set unchanged (P 0.955, R 0.985, F1 0.970) |

Eight calls are far too few to claim real-world accuracy; the point is that the system handles unseen wording, a malformed line and a duplicate without crashing, and that the one error found was fixed with a regression test rather than a phrase added for that sentence.
