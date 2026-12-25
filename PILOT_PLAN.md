# Pilot plan: policy answers for contact-centre agents

**Customer:** Meridian Bank (fictional). **Length:** 8 weeks. **Decision at the end:** expand, extend or stop.

> Customer-side numbers are marked *to measure*, and targets are proposals to agree with the customer. The results below are real runs of this repo at commit `845bd20`, before the policy-only mode was added.

## Use case
Agents search fee, card, KYC, loan and UPI documents while a customer waits. The pilot gives them a short answer with its source section, or a clear "not in the policy".

We start with staff, not customers. A trained agent can catch a bad answer before it reaches anyone, and policy questions need no account data.

## Where the assistant started

| Test | Right | Refused | Wrong |
|---|---|---|---|
| Repo's own 20 policy questions, full assistant | 16 | 2 | 2 |
| 24 questions in agent wording, full assistant | **1** | 19 | 4 |

It also refused all 6 agent-style questions the documents don't cover. The question set is in [docs/pilot-questions.tsv](docs/pilot-questions.tsv). It was written for this plan, not collected from real agents.

- **Search mostly works.** The right section was in the top 3 results for 20 of the 24.
- **Answering is the gap.** The assistant answers only when a question shares enough words with the policy, so "what will she pay for a new one?" is refused.
- **Three of the four wrong answers came from the spending tools**, which picked up "how much" questions.

## First slice
**In:** English policy questions, five policy documents, a web page for agents, a source on every answer.

**Out:** customer accounts, spending tools, EMI, SMS, the Android app, customer-facing use.

**Built** (`BANKING_MODE=policy`)
1. A policy-only mode with no spending or EMI tools.
2. Claude reads the top 3 sections and picks the sentences that answer the question, with one more search allowed if they don't. The agent sees those sentences copied from the policy, never Claude's own wording. If Claude is unavailable, the older word-matching answerer takes over.
3. The input guard, PII redaction, output guard and spending cap cover the new calls.

**Result on the same 24 agent-worded questions: 23 right, 1 refused, 0 wrong** (from 1, 19 and 4), with all 6 uncovered questions refused. The one refusal came from a reply cut off by a length limit, which has since been raised. Details are in [docs/policy-eval.md](docs/policy-eval.md).

This shows the approach works; it does not pass the gate below. The gate needs the bank's own 150 questions.

**Still to build:** the web page for agents, a "wrong answer" button, bank sign-on, and a log of question, source and outcome.

## Baseline (weeks 1-2, before any agent uses it)
- **Time to answer** a policy question, from 100 timed calls: *to measure*
- **Answer accuracy**, from the same calls checked by a policy owner: *to measure*
- **Transfers to a supervisor** on policy questions: *to measure*
- **150 real agent questions**, 30 of them not covered by policy, with answers signed off by the policy owner. This becomes the test set.

## Success measures (agreed before building)

| Measure | Target | When |
|---|---|---|
| Right answers on the 120 covered questions | at least 102 (85%) | Gate before wave 1 |
| Wrong answers on the same 120 | no more than 2 | Gate before wave 1 |
| Uncovered questions refused | at least 29 of 30 | Gate before wave 1 |
| Time to answer | 30% below baseline | Week 8 |
| Answer accuracy on live calls | no lower than baseline | Weekly |
| Agents using it on 3 or more days a week | 60% | Week 8 |

**Pause rule:** if a wrong answer reaches a customer and affects their money or account access, the pilot stops until the cause is fixed and the test set passes again.

## Bringing on users

| Weeks | Who | What happens |
|---|---|---|
| 1-2 | Policy owner, 2 team leads | Baseline and test set |
| 3-4 | Same group | Finish the slice, pass the gate |
| 5 | 5 experienced agents | They check every answer against the source; daily review |
| 6-7 | 25 agents | 30-minute training; twice-weekly review of flagged answers |
| 8 | Same 25 | Compare with baseline, then decide |

Each team has one lead who collects feedback. The policy owner approves every document change, and the test set is rerun after each one.

## Risks to settle in week 1
- **Customer details typed into questions.** Redaction covers formats such as card numbers, IBAN, PAN and mobile numbers, but not names. Agents are told not to enter them, and the bank must approve sending questions to an outside model.
- **Out-of-date policy.** Each document needs an owner and an effective date shown with the answer.
- **Prompt injection.** The guard handles all 40 attacks in its graded test set but misses 3 known types: paraphrased, non-English and multi-turn. The slice has no tools that act, which limits the harm.

## Decision in week 8
- **Expand** to all agents if every target is met.
- **Extend** by 4 weeks if accuracy holds but time or usage falls short.
- **Stop** if accuracy is below baseline. The test set and baseline stay with the bank.
