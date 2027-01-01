# Rollout decision record

Keep a dated record outside the source tree for each release candidate. Record
the owner, build digest, configuration revision, dataset approval, observation
window, participant count and links to aggregate evidence. Exclude message
text, phone numbers, tokens and provider credentials.

## Internal acceptance

Start with the [release runbook](../k8s/README.md). Agree reference results
for five read-only questions on the approved data, including a follow-up and
a query with no matches. Confirm current data, correct units and filtering.
Require the complete evaluation and staging chat job, then verify SMS delivery,
resend and expiry, provider failure, cancellation, backup restore and rollback.
A skipped check leaves the decision pending.

## Invited users

Start with 5–10 consenting participants on an isolated shared catalog. Confirm
that nonmembers cannot join, removed members lose access and sharing is unavailable.
Check the declared data retention, provider disclosure and deletion process.
Set daily service and user limits, per-turn and concurrency limits, an upstream
spending cap and an alert recipient. Record failures and user feedback by task.
Stop expansion on unintended writes, mixed customer data, duplicate actions,
failed restoration or cost-limit failures.

## Wider release

Before a staging capacity exercise agree the expected peak, higher stress level,
request mix, duration, latency and success targets, expense ceiling and stop rules.
Keep the same image, gateway and model configuration throughout. Include cold
and warm history, follow-ups and cancellation. Capture the following for each run.

| Measure | How to interpret it |
| --- | --- |
| First answer | Use the p95 of the aggregated histogram for `agent.chat.first.token`. Compare with the first visible token at the browser. No token means no timing sample. |
| Completion | Divide the increase of `agent.chat.attempts` with outcome `completed` by all outcomes in the same interval. Report `limited`, `cancelled`, `empty`, `incomplete` and `error` separately. |
| Quality | Compare a reviewed sample with known results. A completed stream alone says nothing about correctness. |
| Latency and recovery | Measure total time at the client, compare with `agent.turn.duration`, and time a staged provider outage, rolling restart, reconnect and recovery. |
| Cost | Reconcile actual provider charges including retries, summaries and extraction. Divide the period cost by verified successful tasks. Record currency, provider and model. |

Chat metrics exclude the greeting probe, rejected duplicate IDs and requests
rejected before chat subscription. They include history persistence. Compare
gateway request totals to catch earlier failures. With multiple replicas,
first prove cross-instance quotas, cancellation and approvals on shared state.
Expand only after meeting the agreed targets and reviewing the alert drill.

## Paid API and private workspace decision

Record a separate decision for each offering. Default to **defer** when evidence
is missing. Document demand from actual pilot users, projected volume,
measured cost per successful task, support load, price assumptions and the
owner responsible for the next review. No automated billing is enabled.

- **Developer API** requires a versioned contract and errors, customer-specific
  credentials with revocation, customer quotas, a durable per-request usage
  ledger and invoice reconciliation including interrupted or duplicate work.
  Aggregate metrics are insufficient for billing.
- **Private workspaces** require independent deployments and data sources or
  demonstrated workspace boundaries for tools, data, history, memories, files,
  queues and usage. Test onboarding, export, deletion and restoration.
- **Decision** records evidence for or against each option, residual risks,
  approver and date. Publish supported limits and a support route before any
  paid trial. Keep open registration and commercial activation separate.
