# ADR 3: Policy as data

**Status:** accepted

## Context
Regulations, lender preferences and phrase lists change more often than code. Compliance staff should be able to read the policy.

## Decision
`src/main/resources/policy.json` holds the call window, thresholds, rule titles, severities, RBI references and every phrase list (English, Hinglish and Devanagari). `PolicyLoader` validates it at start-up and fails fast with a clear message (unknown severity, start after end, empty list, threshold outside 0..1). Phrases are normalized at load time with the same function used on transcripts. A different file can be passed with `--policy`.

## Consequences
+ Changing the window to 09:00-18:00 or adding a phrase is a reviewed JSON change, not a code change.
+ The policy version is written into every report.
- Rule logic (for example the R5 state machine) is still code; only its parameters are data.









