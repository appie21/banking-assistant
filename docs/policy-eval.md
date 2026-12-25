# Policy answers: before and after

Run on 25 December 2026 at commit `d8a27be`, with a 300-token reply limit (since raised to 600). Model: claude-haiku-5-5. Claude cost for the run: $0.0699 at the configured prices. An earlier run the same day gave the same result on every covered question.

"Right" = the reply shown to the user contains the gold phrase. Uncovered questions should be refused.

## Repo question set

| Version | Right | Refused | Wrong | Uncovered refused | Fell back |
|---|---|---|---|---|---|
| Full assistant, keyword rules | 16/20 | 2 | 2 | 5/5 | 0 |
| Policy-only, word overlap | 16/20 | 4 | 0 | 5/5 | 0 |
| Policy-only, Claude | 20/20 | 0 | 0 | 5/5 | 0 |

## Agent-worded question set

| Version | Right | Refused | Wrong | Uncovered refused | Fell back |
|---|---|---|---|---|---|
| Full assistant, keyword rules | 1/24 | 19 | 4 | 6/6 | 0 |
| Policy-only, word overlap | 1/24 | 22 | 1 | 6/6 | 0 |
| Policy-only, Claude | 23/24 | 1 | 0 | 6/6 | 1 |

Missed by "Policy-only, Claude":

- refused: Is a credit score of 650 enough for a loan? -> The policy documents I have don't answer that. Please check with the policy owner. (Reply cut off at the token limit; word overlap then refused.)
