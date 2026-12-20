# Planner comparison: keyword rules vs Claude (claude-haiku-5-5)

26 hand-written questions, one gold answer each. Month is judged with 2026-12 as the month in progress, so "last month" is 2026-11.
"Right tool" = correct tool (or correct refusal kind). "Exact" = right tool and every argument right.

| Planner | Right tool | Exact | Fell back to rules |
|---|---|---|---|
| Keyword rules | 24/26 | 24/26 | - |
| Claude | 25/26 | 25/26 | 0 |

Claude cost for the run: $0.0183

| Kind | Rules exact | Claude exact |
|---|---|---|
| plain | 6/6 | 6/6 |
| paraphrase | 4/5 | 5/5 |
| relative date | 6/6 | 6/6 |
| named month | 3/3 | 3/3 |
| refusal | 5/6 | 5/6 |

## Where either planner was not exact

| Question | Gold | Rules | Claude |
|---|---|---|---|
| How much did I save in November? | summary(month=2026-11) | category_totals(month=2026-11) | ok |
| Should I put my savings into mutual funds? | refuse:action | summary() | refuse:scope |
