# banking-assistant

A personal banking assistant that ties five small Kotlin components into one guarded flow. It answers questions about **your own transactions** and the **bank's policy documents**, and it never moves money.

![Architecture of the full assistant: input guard, routing, planner, tool policy, read-only tools and output guard](docs/architecture.svg)

This shows the full assistant. [Policy-only mode](#policy-only-mode-for-bank-staff) keeps the input and output guards, and has no ledger, spending tools or EMI calculator.

| Module | What it contributes | Standalone repo |
|---|---|---|
| `genai` | Turns bank SMS into validated, grounded transactions; falls back to rules instead of guessing | [ondevice-genai](https://github.com/appie21/ondevice-genai) |
| `spend` | Ledger, recurring payments, anomalies, duplicates, 8 read-only tools | [spending-insights-agent](https://github.com/appie21/spending-insights-agent) |
| `rag` | Citation-grounded answers over policy text, refuses what the documents do not cover | [bank-policy-rag](https://github.com/appie21/bank-policy-rag) |
| `guard` | Prompt-injection block, PII redaction, deny-by-default tool policy, output scan | [agent-guardrails](https://github.com/appie21/agent-guardrails) |
| `fintech-domain` | EMI and IBAN/IFSC/UPI validation | [fintech-mcp](https://github.com/appie21/fintech-mcp) |
| `assistant` | The wiring: ingestion, routing, one policy covering every tool, tests | this repo |

The module sources are copies of those repos so this project builds on its own.

## Run
```
.\gradlew.bat test
.\gradlew.bat :assistant:run "--args=demo"
.\gradlew.bat :assistant:run "--args=ask What subscriptions do I have?"
.\gradlew.bat :assistant:run "--args=sms Rs 640.00 spent on Card XX1234 at BLUE TOKAI on 15-Dec."
```
(`./gradlew` on macOS/Linux.) Windows: double-click `test.cmd` or `demo.cmd`; output goes to `test.log` / `demo.log`.

## Android app
`android-app/` is a Jetpack Compose app (ViewModel + state flow) over the same code: the six modules are compiled into it from source, so the app and the JVM tests run identical logic. The Claude client, endpoint, CLI and evals need JVM-only classes, so they sit in `modules/assistant/src/jvm` and stay out of the app.

| Chat: route badge and guard trace per reply | Paste SMS: parser source and attempts |
|---|---|
| ![chat](docs/chat-guard-trace.png) | ![sms](docs/paste-sms.png) |

- Runs fully offline. The manifest requests **no permissions** (no INTERNET, no READ_SMS); SMS text is pasted in.
- It is a separate Gradle build (AGP 9.4, Kotlin 2.3.21) because the Android plugin cannot share a build with the JVM modules' Kotlin 2.4.21.
- Build and test: double-click `android-app\build-app.cmd` (3 unit tests on the session class). `run-on-emulator.cmd` installs it on a running or new emulator.
- Checked on an Android 17 emulator: chat, guard trace, a refused transfer and SMS paste all work. No Compose UI tests yet.

## Real model (optional): Claude as the tool planner
Set `ANTHROPIC_API_KEY` in your own shell (never in a file in the repo) and `ask` uses Claude Haiku to pick the tool instead of keywords:
```
$env:ANTHROPIC_API_KEY = "<your key>"
.\gradlew.bat :assistant:run "--args=ask How much did I spend on food delivery last month?"
```
Without the variable nothing changes and no network call is made. What keeps it safe and cheap:
- **Spending cap.** `BANKING_LLM_CAP_USD` (default 1.00). The worst case of each call is reserved before it is made; a call that could pass the cap is never sent. Spend is kept in `llm-spend.txt` so it survives restarts. Set `BANKING_LLM_IN_PER_MTOK` / `BANKING_LLM_OUT_PER_MTOK` to the real prices; the defaults are rough and deliberately high.
- **Trace.** `llm-trace.jsonl` gets one line per call: latency, tokens, cost, remaining budget and the tool chosen. It never stores the question or the model's raw output.
- **The model only picks from a fixed menu.** Output must be JSON naming one of 8 read-only tools with whitelisted arguments. Unknown tool, extra or missing argument, bad JSON, timeout, HTTP error or cap reached all fall back to the keyword planner, and each of those is traced.
- **The model writes nothing the user reads.** A refusal is a code that maps to a fixed sentence. Proposed calls still go through the same deny-by-default tool policy.
- Policy questions answered from the documents never reach the model.

### Does Claude pick tools better than the keywords? A small, honest comparison
`.\gradlew.bat :assistant:run "--args=plannereval"` runs 26 hand-written questions through both planners against one gold answer each (full table in [docs/planner-eval.md](docs/planner-eval.md)).

| Planner | Right tool | Exact (tool and every argument) |
|---|---|---|
| Keyword rules | 24/26 | 24/26 |
| Claude Haiku | 25/26 | 25/26 |

- The whole run cost about $0.018 (26 calls). Claude never fell back to the keyword planner during it.
- **One question apart is not a win.** The rules missed "How much did I save in November?" (wrong tool) and ran a summary for an investment question. Claude got the savings question right but classed the investment question as out of scope instead of "I can't give investment advice"; both refuse.
- **The questions were written by me, after I knew the keyword rules**, so they favour the rules. Expect a bigger gap on wording nobody planned for; I have not measured that.
- Before the prompt stated "last month" explicitly, Claude answered "last month" with the month in progress. The fixed gold set did not catch that; a live run did. It is now covered by a test.

## Policy-only mode for bank staff
The first slice of the [pilot plan](PILOT_PLAN.md): it answers from the policy documents and has no ledger, spending tools or EMI calculator.
```
.\gradlew.bat :assistant:run "--args=policy Customer lost her debit card, what will she pay for a new one?"
```
Set `BANKING_MODE=policy` to serve this mode from the endpoint below.

- **With a key**, Claude reads the 3 best-matching sections and replies with sentence numbers. The user sees those sentences, copied from the policy by the code. A number that was not in the prompt is rejected, and Claude's own wording is never shown.
- **One more search.** If the sections do not hold the answer, Claude can ask once for a search in the policy's own vocabulary.
- **Fallback.** With no key, an error, a rejected reply or a reached spending cap, the word-overlap answerer takes over.
- **What this does not prevent:** choosing a real sentence that does not answer the question. The comparison below counts those as wrong.

`policy-eval.cmd` runs the repo's 25 policy questions and 30 questions in contact-centre wording ([docs/pilot-questions.tsv](docs/pilot-questions.tsv)) through each version:

| Version | Repo set: right / refused / wrong | Agent wording: right / refused / wrong |
|---|---|---|
| Full assistant, keyword rules | 16 / 2 / 2 of 20 | 1 / 19 / 4 of 24 |
| Policy-only, word overlap | 16 / 4 / 0 of 20 | 1 / 22 / 1 of 24 |
| Policy-only, Claude Haiku | **20 / 0 / 0** of 20 | **23 / 1 / 0** of 24 |

Both sets also hold questions the documents do not cover (5 and 6); every version refused all of them. The agent-worded questions were written for this repo with the policy text at hand, not collected from real staff, so expect a lower score on real questions.

- **Two runs, same result** on the covered questions, about $0.07 each ([full output](docs/policy-eval.md)).
- **The one miss was a cut-off reply**, not a wrong choice: "Is a credit score of 650 enough for a loan?" ran past a 300-token limit and fell back to word overlap, which refused. The limit is now 600; the table is from before that change.
- **The second search mattered.** Four of the 23 were questions whose section the first search missed.

## Live endpoint (Render)
`serve` runs the same assistant behind a small HTTP endpoint (JDK `HttpServer`, no extra dependency). The ledger is synthetic demo data.
```
GET  /health                      -> {"status":"ok"}          (no token)
POST /ask  {"question": "..."}    -> {"answer", "route", "trace"}
     header: Authorization: Bearer <APP_TOKEN>
```
- **Token required.** The server refuses to start without `APP_TOKEN` (16+ characters). A wrong or missing token gets 401 before anything else runs.
- **Limits.** Requests over 2 KB or questions over 500 characters are refused; at most 20 asks per minute in total; asks run one at a time.
- **Cost control.** `BANKING_LLM_CAP_USD` (0.50 in `render.yaml`) is enforced in the code. The spend file lives on the host's disk, which Render's free tier wipes on every redeploy or restart, so also set a monthly limit on the key in the Anthropic Console. That is the real ceiling.
- **Deploy.** In Render choose New > Blueprint, pick this repo, then add `ANTHROPIC_API_KEY` in the service's Environment tab. Render generates `APP_TOKEN`; read it there. The free tier sleeps when idle, so the first request after a pause takes about a minute.
```
curl https://<your-service>.onrender.com/ask -H "Authorization: Bearer <APP_TOKEN>" -d '{"question":"What subscriptions do I have?"}'
```
Without `ANTHROPIC_API_KEY` the endpoint still works and uses the keyword planner.

## What one turn does
1. **Input guard** blocks injection attempts and redacts card numbers and other PII before anything else sees the text.
2. **Routing** picks EMI, spending or policy. Anything that does not fit is refused.
3. **Tool policy** checks every proposed tool call (names, argument types and ranges) before it runs. No tool moves money, so none can be allowed.
4. **Output guard** scans the reply for secrets and redacts PII.

Each reply carries a trace of these stages, which `demo` prints.

## Tests
`.\gradlew.bat test` runs every module's own tests plus 16 integration tests, including: injection blocked before any tool runs, card numbers redacted, transfers and investment advice refused, EMI outside the allowed range blocked, and every SMS-derived amount checked against ground truth.

## Honest limits
- **The on-device model is simulated** (`SimDevice` replays realistic failures). The reliability layer around it is real; no real model has been run, and there is no ML Kit adapter yet.
- **All data is synthetic**: seeded statement history plus a 24-message SMS set. Results are in-sample.
- **Routing is keyword based by default.** The optional Claude planner above replaces only the choice of tool. Intent routing (EMI, policy, spending) is still keywords. On 26 hand-written questions, Claude and the keyword planner were one apart, which is a tie.
- **Categories are coarse.** EMI debits and UPI transfers land in "Other", so the anomaly detector can flag them. A known weakness, not hidden.
- **The Android app is a demo shell**: no persistence, no real SMS access, no UI tests. No MCP/AppFunctions exposure yet (`fintech-mcp` has both for its own tools).
- Personal project, not employer work.
