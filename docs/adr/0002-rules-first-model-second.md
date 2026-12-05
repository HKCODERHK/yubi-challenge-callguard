# ADR 2: Rules first, model as a safety net that can only add

**Status:** accepted

## Context
Compliance needs to explain every flag ("which rule, which line"). Rules are exact but miss paraphrases ("uniformed officers will visit you"). A model catches some paraphrases but makes mistakes no one can explain line by line.

## Decision
1. Stage 1: seven rules from `policy.json`. Each reports at most one violation per call with the exact line.
2. Stage 2: a Multinomial Naive Bayes model (written from scratch, unigrams + bigrams, Laplace smoothing, stop-words removed) scores each bot line for threat (R3) and abuse (R4).
   - It only looks at bot lines the rules found clean.
   - p >= 0.90 adds a MODEL violation (with p shown); p >= 0.60 adds a review reason.
   - On a line with a negation word it may only ask for review (bag-of-words cannot read "never").
   - It can never remove or change a rule's flag (tested invariant).

## Why Naive Bayes and not an LLM or a transformer
Microseconds per line, deterministic, no GPU, no external API (no call data leaves the lender), and its decision can be explained by listing the words that pushed it. An LLM judge is a good future second opinion for the review queue only.

## Consequences
+ Rules-only F1 0.965 → rules + model 0.970 on unseen wording; recall 0.975 → 0.985.
- The model's gain is small on this data; most of the value is in normalization and rules. Stated honestly in SUBMISSION.md.
