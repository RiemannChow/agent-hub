# agent-hub

> A conversational data-analysis agent built on **AgentScope Java 2.0 + Spring Boot WebFlux + SeekDB**, demonstrating a clean DDD-layered architecture, ReAct agent orchestration, **A2UI** structured result cards, and hybrid (vector + full-text + scalar) retrieval.

🇨🇳 中文文档 / Chinese documentation: [README.zh-CN.md](README.zh-CN.md)

## Features

- **ReAct orchestration** via AgentScope 2.0 `ReActAgent`, driven by a single Hunyuan (`hy4`) LLM through Tencent LKEAP's Anthropic-compatible gateway.
- **A2UI (Agent-to-UI)**: tools return structured JSON (`type: hybrid | chart | table`) instead of markdown; the frontend renders native cards (bar/pie charts, hybrid-retrieval panels), and the prompt forbids the LLM from re-listing results as text.
- **Hybrid retrieval**: vector (local hashing embedder) + full-text + scalar filtering, fused with Reciprocal Rank Fusion (RRF) for book search; vector nearest-neighbor for conversation memory.
- **Dual memory**: short-term (in-session history) + long-term (an async `MemoryExtractor` distills stable facts, stored and semantically recalled across sessions).
- **Pluggable industry persona**: switch domains (e-commerce analytics / OceanBase knowledge graph) by swapping the `AgentPersona` only.
- **Multi-profile Spring config**: `seekdb` (default), `mongo`, `oceanbase`.
- **Auth**: phone sign-in with a one-time SMS code; sessions held in MongoDB, enforced by a WebFilter.

## Architecture

The codebase follows strict **DDD layering** (dependency points inward, never outward):

![agent-hub DDD architecture](doc/architecture.png)

The layered diagram above is generated from the actual package layout — `presentation → application → domain ← infrastructure`, with external systems reached only by infrastructure adapters.

### ReAct event stream

`ReActAgent` emits 31 typed events; `AgentEventMapper` collapses them into 5 domain events pushed to the browser over SSE:

`Thinking` → `ToolCalling(toolName, args)` → `ToolResult(toolName, result)` → `Token` (streamed answer) → `Completed`

### Tools (seekdb profile)

| Tool | Purpose |
|------|---------|
| `seek_sql_query` | Run SELECT on SeekDB; 2-column aggregate results auto-render as a bar chart (A2UI `type: chart`). |
| `seek_hybrid_search` | Semantic hybrid search over conversation/knowledge-base history. |
| `seek_book_search` | Book hybrid retrieval (vector + full-text + scalar); returns A2UI `type: hybrid` card. |
| `seek_book_count_by_year` | Year-grouped book counts as a bar/pie chart (`type: chart`). |
| `seek_fork_sandbox` | Fork a COW sandbox DB for experimental writes. |
| `save_memory` | Persist a stable fact to long-term memory. |

### A2UI (Agent-to-UI)

Instead of dumping tool output as markdown prose, every tool returns a **typed JSON envelope** carrying a `type` field. The browser mounts the envelope as a native card rather than re-parsing text, so results stay structured and the LLM is explicitly instructed not to re-list them in plain text.

Supported card types:

| `type`   | Rendered as | Produced by |
|----------|-------------|-------------|
| `chart`  | Bar / pie chart (pure CSS) | `seek_sql_query` (2-column aggregates), `seek_book_count_by_year` |
| `hybrid` | Mixed retrieval panel (vector + full-text + scalar hits) | `seek_book_search`, `seek_hybrid_search` |
| `table`  | Markdown / HTML table | scalar query results |

The frontend (`src/main/resources/static/chat.html`) detects an envelope via `isUiJson()` and mounts it with `addUiBlock()`. **No charting library is used** — bar charts are `div` heights, pie charts are CSS `conic-gradient`, fully self-contained.

In chat, **Export JSON** downloads the selected chart or table as a UTF-8 JSON file.
The file contains the original card, including all data rows or chart values.
**Save to dashboard** stores a reusable card for the signed-in user. Both actions
require the server to accept the request first. The default dashboard store keeps
saved cards in memory until eviction or restart.

![A2UI rendered cards](doc/A2UI.png)

### Hybrid retrieval

Retrieval fuses three signals and ranks them together:

- **Vector** — a local hashing `LocalEmbedder` produces embeddings; nearest neighbours recalled by L2 distance.
- **Full-text** — SeekDB searches the title and author using the `ft_document` index and `MATCH(document) AGAINST (? IN BOOLEAN MODE)`.
- **Scalar** — structured filters on `year`, `genre`, `price`, `user_rating`, `reviews`.

Book search fuses vector + full-text + scalar with **Reciprocal Rank Fusion (RRF)**; conversation memory uses vector nearest-neighbour recall. The pipeline is offline-friendly: embeddings are computed at import time (`BookDataImporter`), so no external vector service is required at query time. (Design detail: [`doc/hybrid-search-architecture.html`](doc/hybrid-search-architecture.html).)

The chat UI rendering a hybrid-retrieval card:

![Hybrid search UI](doc/hybrid-search-view.png)

The underlying data model (book metadata + precomputed vector embeddings) in SeekDB:

![Hybrid search data model](doc/hybrid-search-db.png)

## Tech Stack

- Java 21, Spring Boot 3.3.4 (WebFlux, reactive)
- AgentScope Java 2.0.3 (`io.agentscope`)
- OceanBase / SeekDB JDBC, MongoDB reactive driver, Neo4j Java driver
- Reactor (projectreactor)
- Frontend: vanilla HTML/CSS/JS (no framework)

## Prerequisites

- Git (for the pinned Limen submodule)
- JDK 21
- Maven 3.9+
- Docker with Compose v2

## Getting Started

### 1. Start infrastructure

```bash
docker compose up -d
```

The default stack starts SeekDB (`:2881`), MongoDB (`:27017`) and Nacos (`:8848`).
SeekDB runs `plugins/seekdb-init/*.sql` on a fresh volume. **Do not replay the initialization SQL on an existing database.** It drops the conversation and message tables.

A fresh installation starts with empty conversation and e-commerce tables. The application loads the book catalog separately. Existing conversations are preserved on normal application startup.

| Optional service | Start with the default stack | Application setting |
| --- | --- | --- |
| Redis (`:6379`) | `docker compose --profile redis up -d` | `AGENT_STATE_BACKEND=redis` |
| Neo4j (`:7687`) | `docker compose --profile neo4j up -d` | `SPRING_PROFILES_ACTIVE=oceanbase` |

To start all five services as before, run `docker compose --profile redis --profile neo4j up -d`.
Use the same profiles with `down` to stop the stack. Compose profiles only control containers.
If you already use `plugins/neo4j/start.sh`, keep using it to reuse the standalone volumes and avoid a container name conflict.

### 2. Configure the model key

The LLM API key is **never** stored in the repo. Export it as an environment variable:

```bash
export AGENT_MODEL_API_KEY=sk-xxxxxxxxxxxxxxxx
```

(See `.env.example` for the full list.)

### 3. Build

The application requires the Limen Java SDK at compile time even when the gateway is disabled.
Maven Central does not host this version. From the repository root, install the pinned SDK
after cloning and whenever the `libs/limen` revision changes.

```bash
git submodule update --init --recursive
mvn -f libs/limen/sdks/java/pom.xml -DskipTests install
```

Then package the application.

```bash
mvn clean package -DskipTests
```

### 4. Test

```bash
mvn verify                    # unit tests + quality gates
mvn verify -Pintegration      # adds Testcontainers ITs (requires Docker)
```

### 5. Run

```bash
java -jar target/agent-hub-1.0.0.jar
# or, during development:
mvn spring-boot:run
```

### 6. Open the UI

Visit `http://localhost:8080/chat.html` (sign in via SMS code first).

### Container startup

The image runs as UID 10001. The JAR includes the 550-book demo CSV and still accepts a file at `sql/bestsellers_with_categories.csv` as an override.
Mount writable storage at `/app/data/shares` to retain share links across replacements. The Kubernetes sample uses a per-Pod volume.
Create `agent-hub-secret` with `AGENT_SMS_GATEWAY_URL`, `AGENT_MODEL_API_KEY`, `SPRING_DATASOURCE_URL`, `SPRING_DATA_MONGODB_URI` and `NACOS_ADDR` for your deployment. Supply database and gateway credentials as required by your services.

### Profiles

| Profile | Description |
|---------|-------------|
| `seekdb` (default) | E-commerce analytics over SeekDB + MongoDB. |
| `mongo`  | MongoDB for chat, memory and authentication. Set `SPRING_DATA_MONGODB_URI` to select a database. SeekDB search, SQL and sandbox tools are unavailable. |
| `oceanbase` | Neo4j-backed OceanBase knowledge-graph Q&A. |

With Neo4j running, select the OceanBase profile when launching the application.

```bash
java -jar target/agent-hub-1.0.0.jar --spring.profiles.active=oceanbase
```

### Multi-instance state

The default `local` backend keeps quota counters, A2A tasks and approvals in process. To run more
than one replica, set `AGENT_STATE_BACKEND=redis` and `REDIS_HOST`/`REDIS_PORT`; quota, A2A tasks,
push configs, approvals, active turns and signature nonces are then shared. Stop and approval
commands are routed to the owning replica. Redis forwards live SSE events. Each replica buffers
events starting when it subscribes. Reload conversation history for earlier messages.

### Workflow retries and cost

Each call to a workflow node counts against the run's budget, including failed attempts.
The scheduler checks the remaining budget before each retry and can switch to the light
tier. If no tier fits, the run stops with `BUDGET_EXHAUSTED`. Nodes that never started
are marked `SKIPPED`.

A node reports the last tier it used and the sum of its attempt costs for the latest
execution. The run's `costUnits` includes earlier work across resumes. Resuming a run
keeps successful nodes and does not replenish its budget.

The runtime saves completed results and the current attempt's cost before dispatch.
If an executor throws, the run records the failed node and keeps the charge. Resume
retries unfinished work. If the interrupted call reached a remote service, that
service may already have acted on it.

While a workflow is active, overlapping `run` and `resume` requests for the same user
and run ID return the current snapshot. A replacement submission is rejected until
the run stops. This coordination is local to one runtime instance. The default
in-memory store loses its checkpoints on restart.

### Semantic cache invalidation

`POST /api/agent/cache/invalidate` applies to the signed-in user's in-memory cache on the
current instance. For example, the following request removes answers that reference `books`
from every snapshot except `v2`.

```json
{"nextHash": "v2", "affectedRelations": ["books"]}
```

Supply `previousHash` to target one snapshot. A nonempty `nextHash` is always retained,
so sending the same hash in both fields leaves the cache unchanged. An empty relation list
matches every table. Sending `{}` clears all entries for the current user.

## Configuration

| Variable | Required | Default | Description |
|----------|----------|---------|-------------|
| `AGENT_MODEL_API_KEY` | ✅ | — | Hunyuan/LKEAP API key. |
| `AGENT_MODEL_BASE_URL` | ❌ | `https://api.lkeap.cloud.tencent.com/plan/anthropic` | Anthropic-compatible gateway. |
| `AGENT_MODEL_NAME` | ❌ | `hy4-preview` | Model name. |
| `NEO4J_URI` | ❌ (oceanbase) | `bolt://localhost:7687` | Neo4j bolt URI. |
| `NEO4J_USER` | ❌ | `neo4j` | Neo4j user. |
| `NEO4J_PASSWORD` | ❌ | `oceanbase123` | Neo4j password (local demo). |
| `SEEKDB_PASSWORD` | ❌ | (empty) | SeekDB/OceanBase JDBC password. |
| `AGENT_QUOTA_ENABLED` | ❌ | `true` | Enable per-user concurrency and daily token quota. |
| `AGENT_QUOTA_MAX_CONCURRENT` | ❌ | `2` | Max concurrent turns per user. |
| `AGENT_QUOTA_DAILY_TOKENS` | ❌ | `500000` | Daily token budget per user (natural day reset). |
| `AGENT_QUOTA_MAX_TOKENS_PER_TURN` | ❌ | `0` | Per-turn token cap; `0` disables it (default, backwards compatible). |
| `AGENT_ATTACH_MAX_FILES` | ❌ | `5` | Max accepted attachments per turn. |
| `AGENT_ATTACH_MAX_SINGLE_BYTES` | ❌ | `2097152` | Max decoded size of one attachment. |
| `AGENT_ATTACH_MAX_TOTAL_BYTES` | ❌ | `6291456` | Max decoded size of all attachments in a turn. |
| `AGENT_ATTACH_MAX_TEXT_CHARS` | ❌ | `6000` | Max extracted text characters per attachment. |
| `AGENT_ATTACH_PDF_ENABLED` | ❌ | `true` | Allow PDF attachments (bounded text extraction via PDFBox). |
| `AGENT_ATTACH_MAX_PDF_PAGES` | ❌ | `10` | Max PDF pages scanned per attachment. |
| `AGENT_CONSTRAIN_ENABLED` | ❌ | `true` | Enable the pre-execution tool policy gate. |
| `AGENT_VERIFY_ENABLED` | ❌ | `true` | Enable tool-result verification and answer grounding. |
| `AGENT_VERIFY_ANNOTATE` | ❌ | `true` | Annotate failed verification into the tool result. |
| `AGENT_CORRECT_ENABLED` | ❌ | `true` | Enable error classification and bounded recovery. |
| `AGENT_CORRECT_MAX_RECOVERIES` | ❌ | `6` | Hard cap on recoveries per turn; escalation beyond it. |

### Constrain: least-privilege tool policies

Every tool call passes through `ConstrainedAgentTool` before the real tool method runs. Policies
are declared in `ToolPolicyRegistry` (allow/deny/ask, risk level, required parameters, value
allowlists, length and delegation-depth caps). Unknown tools and calls with no caller context are
**denied by default**; a denied call is never executed and returns a `DENIED` tool result with a
human-readable reason so the model can recover. Built-in policies cover every bundled tool, so the
default configuration preserves existing behaviour. `agent.constrain.policies.<tool>.decision`
can override a decision (e.g. temporarily deny a tool) without a code change. High-risk write
tools are marked `ASK` and still go through the existing `ApprovalService` inside the tool.

### Verify: result contracts and answer grounding

- `VerificationGate` checks every tool result before it is fed back to the model: empty results,
  unreasonable numbers and suspicious payloads (prompt injection / credential leaks) are annotated
  with a readable reason so the model can switch tools or explain the limitation.
- A per-turn `verification` SSE event reports whether numeric claims in the answer are traceable
  to a tool result. The UI only surfaces it when grounding fails; grounded turns are unaffected.
- Built-in checks are non-blocking: they never rewrite the assistant answer or fail a turn.

### Correct: classified, bounded recovery

- Tool/turn errors are classified into `TRANSIENT`, `PERMANENT`, `POLICY_DENIED`,
  `VERIFICATION_FAILED`, `BUDGET_EXCEEDED` and `CANCELLED`. Each class maps to a strategy:
  bounded `RETRY`, `CONTINUE` with a correction hint, `COMPENSATE`, `ESCALATE` or `STOP`.
- `RecoveryBudget` caps attempts per turn / error class / tool. Once exhausted the strategy is
  forced to `ESCALATE`, so a turn cannot burn unbounded tokens retrying the same failure.
- Idempotency keys derive deterministically from conversation + turn + tool + sorted arguments,
  making retries safe for write tools.
- Each decision emits a `recovery` SSE event; the UI surfaces only decisions needing attention.

### Human-in-the-loop, attachments and per-turn budget

- Approvals created by a tool can be queried with `GET /api/agent/approvals/{id}` by their owner.
  The chat card polls this endpoint, so reloads and a second tab converge on the same final state,
  and expired approvals are published as a rejection through the command bus.
- The composer accepts images, text/JSON and PDF files. All limits above are configurable via
  environment variables; PDF text extraction is capped by pages and characters and never fails
  the whole turn.
- `AGENT_QUOTA_MAX_TOKENS_PER_TURN` caps a single ReAct turn independently of the daily quota.
  When exceeded, further model calls are interrupted, a `notice` is emitted and a `usage` SSE
  event (tokens used + budget) is shown in the header. The default `0` keeps existing behaviour.

The assistant bubble renderer lives in `static/js/markdown.js` (HTML-escaped first, link schemes
restricted to `http`/`https`/`mailto`, task lists / fenced-code language labels supported) and is
covered by Node unit tests in `src/test/js/markdown.test.js`. Run `node --test src/test/js/*.test.js`
to check both Markdown rendering and A2UI card actions.

## Limen gateway integration

Every tool call already goes through `ConstrainedAgentTool`. With `limen.enabled=true`, the same call is also submitted to the Limen gateway through the pinned `limen-sdk-java` submodule before the real tool runs:

- Local `ConstrainGate` DENY → blocked immediately, no network call.
- Limen DENY → blocked; the reason and `limen_trace_id` are returned in the tool result.
- Limen ESCALATE or local ASK → the tool's existing `ApprovalService` flow still applies.
- Limen ALLOW → the tool executes unchanged.

The gateway receives `session_id = AgentCallContext.conversationId()`, so its per-session state stays continuous across tool calls. Credentials are sent as a bearer token; the SDK never logs them and never retries `POST /v1/invoke`.

| Variable | Default | Purpose |
| --- | --- | --- |
| `LIMEN_ENABLED` | `false` | Enable the external decision step |
| `LIMEN_BASE_URL` | `http://127.0.0.1:8080` | Gateway base URL |
| `LIMEN_TOKEN` | empty | Bearer token; empty means unauthenticated gateway |
| `LIMEN_AGENT_ID` | `seek-react-agent` | `agent_id` shown in the gateway fleet view |
| `LIMEN_FAIL_OPEN` | `false` | When the gateway is unreachable, deny by default |
| `LIMEN_TIMEOUT_MS` | `250` | Decision timeout; a timeout is a degraded deny |

See the [build instructions](#3-build) to install the pinned SDK before running Maven tests.

## Project Structure

```
agent-hub/
├── src/main/java/com/riemann/agent/
│   ├── presentation/   # HTTP/SSE controllers, auth, static UI
│   ├── application/    # use cases: ConversationAppService, MemoryExtractor, AgentEventMapper
│   ├── domain/         # model + ports: Conversation, Message, AgentEvent, AgentPersona, *Repository
│   └── infrastructure/ # adapters: AgentToolkit (@Tool), SeekDb repos, HybridSearch, LocalEmbedder, config
├── src/main/resources/ # application.yml, static/chat.html (A2UI renderer)
├── example/            # Standalone examples, outside the application build
├── plugins/            # pluggable components
│   ├── seekdb-init/    # SeekDB init SQL (docker-mounted to /init)
│   ├── neo4j/          # Neo4j (OceanBase KG) local launcher
│   └── oceanbase-kg/   # (sub-project) Python crawler + knowledge-graph builder
├── doc/                # architecture diagram (architecture.png) & design docs
├── sql/                # Book catalog CSV and optional SeekDB vector index script
├── docker-compose.yml  # SeekDB + MongoDB + Nacos (optional Redis / Neo4j)
└── pom.xml
```

## Sub-projects

- **`plugins/oceanbase-kg/`** — Python tooling that crawls OceanBase docs/code/community and builds the Neo4j knowledge graph. See its own `requirements.txt` / `.env.example`.

## License

[Apache License 2.0](LICENSE).

### Service usage limits

Set `AGENT_QUOTA_SERVICE_DAILY_TOKENS` and `AGENT_QUOTA_SERVICE_CONCURRENCY`
to positive integers to limit aggregate usage alongside per-user quotas.
Both default to zero (disabled). Keep quotas enabled. Configure
`AGENT_QUOTA_MAX_TOKENS_PER_TURN` separately. Alert on the service budget
warnings at 80% and exhaustion. Accounting uses reported model usage.
New turns stop after exhaustion, but in-flight calls can exceed the threshold.
Use a provider spending limit for a hard monetary cap. Local counters reset
on restart. Use persistent Redis with consistent time zones across replicas.

### Retrying chat requests

Supply an optional `clientMessageId` (1–128 ASCII letters, digits or `_.:-`) to
`POST /api/agent/chat`. Generate a fresh ID for each intended turn and reuse it
only to retry that turn, even if the first response never supplied a conversation
ID. The authenticated user and ID identify one attempt across conversations.
Duplicate requests return HTTP 409 with the original conversation in `Location`.
Read that history or wait for the in-flight turn. A conflict does not imply
success. Claims survive failed or cancelled attempts. Reconcile uncertain tool
outcomes before sending a new ID.

The server stores the claim key, conversation ID and creation time in MongoDB
`chat_turn_claims`. Retain claims throughout the replay window, include them in
restore and account deletion procedures, and plan archival before high volume.
The service does not expire claims automatically. Downstream writes and billing
still require their own idempotency guarantees.

### Deploying a reviewed revision

Use the [release runbook](k8s/README.md) and the Docker workflow's
`deployment-<commit>` artifact. The checked-in deployment is a template.

### Invitation-only catalog pilot

The pilot is off by default. In a dedicated installation set
`AGENT_PILOT_ENABLED=true` and supply `AGENT_PILOT_PHONES` privately as a
comma-separated list of invited 11-digit mobile numbers. Restart with the
updated list when membership changes. Use only the seekdb profile,
`AGENT_AUTH_SMS_MODE=http` with a working gateway, `AGENT_WECHAT_DEMO_CONFIRM=false`
and `AGENT_A2A_CLIENT_ENABLED=false`. Other combinations fail startup.

Start with an approved shared catalog. The pilot exposes catalog search and
year counts, excludes general SQL, sandbox, explicit memory tools and peers,
and suppresses sharing. Login, chat history, usage and automatic memory can
still write application state. Set positive service, per-user and per-turn
limits and verify them on staging. Do not load private customer datasets
into a shared pilot. Use a separate installation per private customer.

### Conversation history

The sidebar pages by `updatedAt` and `conversationId` in descending order.
Clients can pass `limit` (1–100) and a literal title filter `q` to
`GET /api/agent/conversations`. Send the last row's epoch milliseconds as
`before` and ID as `beforeId` together for the next page. Omitting the limit
keeps the original all-rows response. SeekDB projects summaries in one query
and indexes up to 65,535 UTF-8 bytes of user prompts for hybrid search.
On an existing installation, back up and rehearse the optional
[history backfill](doc/migrations/001-history.sql) before upgrading. It uses
the first line for old previews and caps concatenated prompts at the TEXT limit.
New writes keep the most recent text. Include the derived fields in deletion
and retention procedures.

### SeekDB memory migration

`MemorySchemaV1` checks database metadata once at repository startup. It creates
a missing memory table or adds missing embedding and content hash columns and
the per-user unique key. Run the upgrade once on a restored copy, then with a
single instance before scaling. Review duplicate key conflicts before retrying.
For restricted runtime roles, apply the listed statements with a migration role
first. A connection outage defers initialization and backfill until a background
retry can connect. Schema conflicts still fail startup when the database is
reachable. Verify migration completion before routing customer requests.
Reads and writes no longer perform schema changes.

Use the [rollout decision record](doc/rollout.md) to interpret chat metrics,
compare staging with the pilot and decide whether to expand the service.
