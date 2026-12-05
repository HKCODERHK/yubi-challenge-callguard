# ADR 4: Synthetic data with disjoint train and test wording

**Status:** accepted

## Context
No real call recordings are available (and real ones would be personal data). The challenge disqualifies over-fitted solutions and runs on out-of-sample data.

## Decision
`data/DataGenerator` builds labelled calls from templates with a fixed seed. Every template pool is split into TRAIN and TEST sentences that share no sentence. The model trains only on TRAIN; all reported quality numbers are on TEST calls. Three subsets show where the system is strong or weak: clean, noisy (simulated ASR errors: fillers, stutters, stretched letters, dropped small words, low confidence) and adversarial (leetspeak, spaced letters, Devanagari, paraphrases, and hard negatives that look scary but are fine). The report also shows in-sample numbers so the generalization gap is visible.

## Consequences
+ Reproducible: same seed, same data, same numbers.
+ Ground truth is known by construction.
- Templates are written by the same team as the rules, so real calls will be harder. The first production step is a labelled sample of real calls.
- Some fixes were made after reading test-set errors (see docs/EVALUATION_LOG.md), so test numbers are slightly optimistic.
