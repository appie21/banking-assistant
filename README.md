# banking-assistant

A personal banking assistant that ties five small Kotlin components into one guarded flow. It answers questions about **your own transactions** and the **bank's policy documents**, and it never moves money.

```
SMS ──► on-device parser ──► ledger ──► guarded assistant ──► answer
        (genai)              (spend)     │  input guard      (guard)
                                         │  tool policy      (guard)
                         policy docs ────┤  policy search    (rag)
                                         │  EMI calculator   (fintech-domain)
                                         └  output guard     (guard)
```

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
- **Routing is keyword based.** It is the seam where an LLM planner would go; its tool calls would still pass through the same policy.
- **Categories are coarse.** EMI debits and UPI transfers land in "Other", so the anomaly detector can flag them. A known weakness, not hidden.
- **No Android UI and no MCP/AppFunctions exposure yet** (planned; `fintech-mcp` has both for its own tools).
- Personal project, not employer work.
