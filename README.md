# Prism — LLM Gateway and Semantic Cache

Prism is an OpenAI-compatible gateway that sits between applications and model providers. One
endpoint, `POST /v1/chat/completions`, handles virtual keys, per-key allowlists, rate limits and
monthly budgets, routes `fast` / `smart` aliases across providers with retries and failover, routes
`auto` traffic by **judging prompt difficulty**, streams tokens end-to-end, serves semantically
similar repeats from a **per-key semantic cache**, and meters every request, token and dollar.

Built with Java 21 · Spring Boot 4 · PostgreSQL 16 + pgvector · Flyway · WebClient (Reactor Netty).

## Try it without installing anything

| Option | How |
|---|---|
| **Console demo** (instant, read-only) | **<https://rachit3021.github.io/prism-llm-gatewa/>**: the ops console on GitHub Pages, showing a snapshot of a real test run (requests, failover drill, cache hits, rate-limit and budget rejections, routing eval). Nothing to start; nothing is live. |
| **GitHub Codespaces** (one click, runs in the browser) | [![Open in GitHub Codespaces](https://github.com/codespaces/badge.svg)](https://codespaces.new/Rachit3021/prism-llm-gatewa?quickstart=1) <br>Starts PostgreSQL, both mock providers and the gateway, then opens the ops console (first start ~3–5 min). Admin token: `prism-admin-dev`. |
| **Docker** (only Docker needed: no Java, Maven or Python) | `docker compose -f docker-compose.demo.yml up -d --build`, then open <http://localhost:8080>. Full guide: [Run with Docker](#run-with-docker). |
| **Live link for a review call** | The author can share a temporary public link to a running copy (Cloudflare quick tunnel, no OpenRouter key). |

Then follow **[docs/TRY_IT.md](docs/TRY_IT.md)**: a 5-minute walkthrough of streaming, the cache, budgets, rate
limits, smart routing and live failover.

- [Run with Docker](#run-with-docker)
- [Run from source](#run-from-source-development)
- [Seeded demo keys](#seeded-demo-keys)
- [API](#api)
- [Architecture](#architecture)
- [Design decisions](#design-decisions)
- [Verification](#verification)
- [Known limitations](#known-limitations)

---

## Run with Docker

The whole solution runs in Docker with one command: **no Java, Maven, Python or PostgreSQL** needed on your
machine, only [Docker](https://docs.docker.com/get-docker/) (Docker Desktop on Windows/macOS, or Docker
Engine + the Compose plugin on Linux; Compose v2.20+).

### What runs

`docker-compose.demo.yml` starts four containers on a private network:

| Container | Image | Role | Host port |
|---|---|---|---|
| `gateway` | built from [`Dockerfile`](Dockerfile) (or the prebuilt `ghcr.io/rachit3021/prism-llm-gatewa`) | Prism: API, ops console, admin API | `8080` |
| `postgres` | `pgvector/pgvector:pg16` | tenants, keys, usage, request logs, semantic cache (pgvector) | not exposed |
| `alpha` | `python:3.12-slim` + `scripts/mock_provider.py` | mock provider #1 (primary), with failure injection | `127.0.0.1:9001` |
| `beta` | `python:3.12-slim` + `scripts/mock_provider.py` | mock provider #2 (fallback) | `127.0.0.1:9002` |

```
 client ──► gateway :8080 ──► alpha :9001 ─┐ mock OpenAI-compatible providers
                │        └──► beta  :9002 ─┘ (alpha fails → beta serves)
                │        └──► OpenRouter (optional: LLM routing judge + embeddings)
                ▼
            postgres (pgvector)
```

Every container has a health check. The gateway starts only after PostgreSQL and both mocks are healthy, and
reports healthy itself once `GET /healthz` returns 200 (schema migrated, demo keys seeded, database reachable).

### 1. Start

```bash
git clone https://github.com/Rachit3021/prism-llm-gatewa.git
cd prism-llm-gatewa
docker compose -f docker-compose.demo.yml up -d --build --wait
```

The first build downloads Maven dependencies and takes 3–5 minutes; later starts take seconds. `--wait`
returns when all containers are healthy. Faster alternative, skipping the Java build by pulling the image
GitHub Actions publishes on every push:

```bash
docker compose -f docker-compose.demo.yml pull
docker compose -f docker-compose.demo.yml up -d --no-build --wait
```

### 2. Check it

```bash
docker compose -f docker-compose.demo.yml ps          # all four: (healthy)
curl http://localhost:8080/healthz                     # {"status":"ok","database":"up"}
```

- **Ops console:** <http://localhost:8080> · admin token `prism-admin-dev` (see [configuration](#configuration-docker)).
- **First request:**

  ```bash
  curl -i http://localhost:8080/v1/chat/completions \
    -H "Authorization: Bearer prism-sk-search-1a2b3c" -H "Content-Type: application/json" \
    -d '{"model":"fast","messages":[{"role":"user","content":"What is a message queue?"}]}'
  ```

  Look for the `x-prism-provider`, `x-prism-cache`, `x-prism-fallback` and `x-prism-cost-usd` headers. Send
  it again: `x-prism-cache: hit`, cost `0`.

The four [seeded demo keys](#seeded-demo-keys) are created automatically on first start.

### 3. Run the provided tests (in containers)

The test scripts run in throwaway Python containers on the same network, so no Python is needed:

```bash
docker compose -f docker-compose.demo.yml run --rm smoke-test     # contract checks: expect 0 failed
docker compose -f docker-compose.demo.yml run --rm load-test      # 30-request burst at a 10 RPM key: 10 accepted, 20 x 429
docker compose -f docker-compose.demo.yml run --rm routing-eval   # smart routing vs the length-only baseline
docker compose -f docker-compose.demo.yml run --rm routing-eval --file routing_eval_holdout.jsonl
```

They belong to the `test` profile, so `up` never starts them. Results recorded for this repository are in
[docs/VERIFICATION_REPORT.md](docs/VERIFICATION_REPORT.md). The load test uses the free-tier key's 1-minute
window: wait a minute before running it again.

### 4. Try failover

The mocks' failure-injection API is published on localhost only:

```bash
curl -X POST http://localhost:9001/admin/config -d '{"mode":"down"}'    # alpha fails every request
curl -si http://localhost:8080/v1/chat/completions \
  -H "Authorization: Bearer prism-sk-research-4d5e6f" -H "Content-Type: application/json" \
  -d '{"model":"fast","messages":[{"role":"user","content":"hi"}]}' | grep -i x-prism
#   x-prism-provider: beta/beta-small   x-prism-fallback: true
curl -X POST http://localhost:9001/admin/config -d '{"mode":"ok"}'      # restore
```

Other settings: `{"mode":"rate_limited"}` (every request → 429), `{"fail_rate":0.5}` (half fail with 500),
`{"latency_ms":3000}` (slower than the gateway's timeout → failover). Reset with
`{"mode":"ok","fail_rate":0,"latency_ms":0}`. More steps:
[docs/TRY_IT.md](docs/TRY_IT.md).

### Configuration (Docker)

Set variables in your shell or in a `.env` file next to `docker-compose.demo.yml` (Compose reads it
automatically; it is git-ignored). Restart with `up -d` after a change.

| Variable | Default | Purpose |
|---|---|---|
| `PRISM_ADMIN_TOKEN` | `prism-admin-dev` | admin API / ops console token. **Change it** if the port is reachable by others. |
| `OPENROUTER_API_KEY` | *(empty)* | enables the LLM routing judge and remote embeddings. Without it, the offline heuristic router and lexical embedder are used; everything else is identical. |
| `OPENROUTER_BASE_URL` | `https://openrouter.ai/api/v1` | OpenRouter endpoint |
| `PRISM_PORT` | `8080` | host port of the gateway |
| `ALPHA_PORT` / `BETA_PORT` | `9001` / `9002` | host ports of the mocks' control API (bound to 127.0.0.1) |
| `PRISM_JAVA_OPTS` | `-XX:MaxRAMPercentage=75` | JVM options, e.g. `-Xmx300m -XX:+UseSerialGC` on a 1 GB machine |
| `PRISM_IMAGE` | `ghcr.io/rachit3021/prism-llm-gatewa:latest` | gateway image to pull or tag the local build as |

Example `.env`:

```properties
PRISM_ADMIN_TOKEN=change-me-to-a-long-random-string
OPENROUTER_API_KEY=sk-or-...
PRISM_PORT=8080
```

The database credentials are internal to the Compose network (PostgreSQL's port is not published).
Gateway behaviour (providers, aliases, fallback chains, retries, cache threshold, router) is configured by the
[data files](#data-files-data) baked into the image; rebuild with `--build` after editing them.

### Logs, stop, reset

```bash
docker compose -f docker-compose.demo.yml logs -f gateway     # follow gateway logs
docker compose -f docker-compose.demo.yml stop                # stop, keep data
docker compose -f docker-compose.demo.yml down                # remove containers, keep the database volume
docker compose -f docker-compose.demo.yml down -v             # remove everything, including the database
```

### The gateway image

- **Multi-stage build** ([`Dockerfile`](Dockerfile)): Maven + JDK 21 compiles the jar; only the jar and
  `data/` are copied into an `eclipse-temurin:21-jre` runtime image (about 600 MB, no build tools).
- Dependencies are resolved in their own layer, so code changes rebuild in seconds.
- Runs as a **non-root** user (uid 10001); has a Docker `HEALTHCHECK` on `/healthz`.
- Secrets never enter the image: `.env`, `.git` and build output are excluded by [`.dockerignore`](.dockerignore);
  keys are passed as environment variables at run time.
- Unit tests are not run during the image build (the integration tests need a live PostgreSQL); run them with
  `./mvnw test` (see below).
- Published for `linux/amd64` by [GitHub Actions](.github/workflows/docker-image.yml) on every push to `main`.

Standalone, against your own PostgreSQL with pgvector:

```bash
docker build -t prism-gateway .
docker run -p 8080:8080 \
  -e DB_URL=jdbc:postgresql://<host>:5432/prism -e DB_USER=prism_user -e DB_PASSWORD=<password> \
  -e PRISM_ALPHA_URL=http://<alpha-host>:9001/v1 -e PRISM_BETA_URL=http://<beta-host>:9002/v1 \
  -e PRISM_ADMIN_TOKEN=<token> prism-gateway
```

### Troubleshooting

| Symptom | Fix |
|---|---|
| `port is already allocated` | Another program uses 8080/9001/9002: set `PRISM_PORT`, `ALPHA_PORT`, `BETA_PORT` in `.env`. |
| `gateway` stays `starting`/`unhealthy` | `docker compose -f docker-compose.demo.yml logs gateway`; usually the database is still initialising: wait, or `down -v` and start again. |
| Console shows "Admin token rejected" | Enter the value of `PRISM_ADMIN_TOKEN` (default `prism-admin-dev`). |
| Build fails downloading dependencies | Network/proxy issue during the Maven stage; retry, or use the prebuilt image (`pull` + `up --no-build`). |
| Load test shows fewer than 10 accepted | The key's 1-minute window still holds an earlier run: wait a minute. |
| Out of memory on a small machine | Set `PRISM_JAVA_OPTS="-Xmx300m -Xss512k -XX:+UseSerialGC"`. |

---

## Run from source (development)

Prerequisites: Java 21+, Docker (for PostgreSQL), Python 3.9+ (for the mock providers and the provided scripts).

```bash
# 1. Database (PostgreSQL 16 with pgvector)
docker compose up -d

# 2. Two mock providers (two terminals) — free, offline, OpenAI-compatible, with failure injection
python scripts/mock_provider.py --port 9001 --name alpha
python scripts/mock_provider.py --port 9002 --name beta

# 3. Optional: OpenRouter key for the LLM routing judge and real embeddings
cp .env.example .env        # then set OPENROUTER_API_KEY=... (or set it as an env var / IntelliJ run config)

# 4. The gateway (Flyway migrates the schema; seed keys are loaded on startup)
./mvnw spring-boot:run      # Windows: mvnw.cmd spring-boot:run
```

Open the ops console at <http://localhost:8080/> (admin token `prism-admin-dev`).

```bash
curl -s http://localhost:8080/v1/chat/completions \
  -H "Authorization: Bearer prism-sk-search-1a2b3c" -H "Content-Type: application/json" \
  -d '{"model":"fast","messages":[{"role":"user","content":"What is a message queue?"}]}' -i
```

### Configuration

| Variable | Default | Purpose |
|---|---|---|
| `DB_URL` / `DB_USER` / `DB_PASSWORD` | `jdbc:postgresql://localhost:5432/prism` / `prism_user` / `prism_dev_password` | database |
| `OPENROUTER_API_KEY` (or `OPENAI_API_KEY`) | *(unset)* | enables the LLM routing judge and remote embeddings |
| `OPENROUTER_BASE_URL` (or `OPENAI_BASE_URL`) | `https://openrouter.ai/api/v1` | OpenRouter endpoint |
| `PRISM_ADMIN_TOKEN` | `prism-admin-dev` | admin API / console token |
| `PRISM_DATA_DIR` | `data` | location of the data files below |
| `PRISM_ALPHA_URL`, `PRISM_BETA_URL` | `http://localhost:9001/v1`, `:9002/v1` | mock provider URLs |

Values can also be placed in a git-ignored `.env` file in the project root (properties format).
Without an OpenRouter key everything still works: routing uses the offline heuristic and the cache
uses the offline lexical embedder.

### Data files (`data/`)

| File | Use |
|---|---|
| `model_pricing.json` | price table (USD / 1M tokens). Provided prices for the mock models; OpenRouter models appended. |
| `seed_keys.json` | four seed tenants — loaded idempotently at startup (only SHA-256 hashes are stored). |
| `gateway_config.json` | providers, aliases + fallback chains, retry, degradation, router and cache settings. Derived from `gateway_config.sample.json`, same names; secrets come from `${ENV}` placeholders. |
| `routing_eval.jsonl` | the 20 provided labeled routing cases. |
| `routing_eval_holdout.jsonl` | 20 extra labeled cases written separately, to measure generalisation honestly. |

---

## Seeded demo keys

| Key | Team | Allowlist | RPM | Budget | Cache |
|---|---|---|---|---|---|
| `prism-sk-search-1a2b3c` | search | fast | 60 | $50 | on, 0.92 |
| `prism-sk-research-4d5e6f` | research | fast, smart, auto | 300 | $500 | off |
| `prism-sk-free-7g8h9i` | free-tier | fast | 10 | $5 | on, 0.85 |
| `prism-sk-budget-demo-0j1k2l` | budget-demo | fast | 60 | $0.00001 | off |

---

## API

### Data plane — `POST /v1/chat/completions`

OpenAI-compatible request and response. The raw request JSON is forwarded upstream unchanged
(`top_p`, `tools`, `response_format`, … pass through); the gateway only rewrites `model` and
`stream`. `model` may be an alias (`fast`, `smart`, `auto`) or a concrete model that is on the key's
allowlist.

**Response headers**

| Header | Meaning |
|---|---|
| `x-prism-provider` | provider/model that served it, e.g. `alpha/alpha-small` (for cache hits: the entry's origin) |
| `x-prism-cache` | `hit`, `miss`, or `bypass` (cache disabled for the key, or time-sensitive prompt) |
| `x-prism-fallback` | `true` only when a fallback model in the chain served it |
| `x-prism-cost-usd` | billed cost (answer + any routing-judge call); `0` for cache hits and rejections. Streams can't carry it as a header (headers precede the body, as `API_CONTRACT.md` allows), so they end with an SSE comment `: x-prism-cost-usd <cost>` just before `data: [DONE]`, which SDKs ignore, and the cost is in the request log and usage API |
| `x-prism-request-id` | request log id |
| `x-prism-retries` | upstream retries performed |
| `x-prism-route` | `auto` only: the chosen tier |
| `x-prism-cache-similarity` | cache hits only |

**Streaming** (`"stream": true`): `text/event-stream`, upstream chunks forwarded as they arrive,
terminated by `data: [DONE]`. Usage is captured from the final upstream chunk (the gateway requests
`stream_options.include_usage`).

**Errors** also carry the header contract (`x-prism-provider: none`, `x-prism-cache: bypass`,
`x-prism-fallback: false`, `x-prism-cost-usd: 0`). OpenAI-style body `{"error": {"message", "type", "code"}}`, checked in this order:

| # | Case | Status | `type` | Log status |
|---|---|---|---|---|
| 1 | missing / unknown / disabled key | 401 | `authentication_error` | `rejected_auth` |
| 2 | malformed body | 400 | `invalid_request_error` | `rejected_invalid` |
| 3 | unknown model or alias | 404 | `not_found_error` | `rejected_unknown_model` |
| 4 | model not on the key's allowlist | 403 | `model_not_allowed` | `rejected_allowlist` |
| 5 | requests/min or tokens/min exceeded | 429 | `rate_limit_exceeded` | `rejected_rate_limit` |
| 6 | monthly budget exhausted | 402 | `budget_exceeded` | `rejected_budget` |
| 7 | every provider in the chain failed | 502 | `upstream_error` | `upstream_error` |

A 502 says which providers failed and how (e.g. `alpha: HTTP 503 x3; beta: HTTP 503 x3`) but never
includes upstream response bodies; those go to the server log only.

### Admin plane (header `X-Admin-Token: <token>`)

| Endpoint | Description |
|---|---|
| `GET /admin/usage?key=&from=&to=` | totals for a key over a window (inclusive UTC dates, default: this month): requests, prompt/completion tokens, cost, cache hits/misses, rejections, errors, fallbacks, month-to-date spend. Without `key`: one row per key. |
| `GET /admin/logs?key=&limit=` | recent request log entries, newest first |
| `GET /admin/cache/stats` | hits, misses, hit rate — overall and per key, entry counts, embedding mode |
| `GET /healthz` *(public, no token)* | `200 {"status":"ok","database":"up"}` when the gateway and its database are up, else `503`; used by the Docker health checks |
| `GET /admin/providers/health` | per-provider error rate, p50/p95 latency, healthy/degraded, alias chains, active router |
| `POST /admin/routing/eval?classifier=&file=` | runs a labeled eval file through a classifier (`router`, `llm`, `heuristic`, `length`) |
| `POST /admin/routing/classify` | `{"prompt": "..."}` → tier, method, reason (no upstream call) |

The **ops console** (`/`) is a single static page (`src/main/resources/static/console.html`, no build
step) over the admin API. It auto-refreshes every 5 s and has light and dark themes:

| Page | Shows |
|---|---|
| Overview | month totals (requests, spend, cache hit rate, rejections, fallbacks), an outcome bar (model / cache / rejected / failed), alerts for degraded providers and teams at 80% or more of their budget, latest requests |
| Requests | the request log with team / result filters and search; click a row for full detail: routing, fallback, retries, cache similarity, tokens, cost split, gateway vs upstream latency, error |
| Teams & budgets | per key: allowlist, rate limit, budget meter (amber at 80%, red when exhausted), requests, tokens, cache hits, rejections, errors |
| Semantic cache | hit / miss / bypass totals, per-team threshold, stored answers and hit rate, how matching works |
| Providers | per-provider health, error rate, p50 / p95 over 60 s, fallback chains, how failover works |
| Smart routing | "Try the router" on any prompt, and run either eval set against the live router, the heuristic or the length-only baseline |

---

## Architecture

```
client ──► VirtualKeyAuthenticationFilter ──► ChatCompletionController ──► GatewayService
            (SHA-256 key lookup, 401 + log)                                   │
                                                                              ├─ ChatRequest.parse      validation
                                                                              ├─ ModelCatalog           alias / model → chain
                                                                              ├─ ApiKeyPrincipal        allowlist
                                                                              ├─ RateLimiter            sliding window (rpm, tpm)
                                                                              ├─ BudgetLedger           monthly spend (atomic upsert)
                                                                              ├─ SemanticCacheService   pgvector, per-key scope
                                                                              ├─ AutoRouter             LLM judge → heuristic fallback
                                                                              ├─ FailoverExecutor       retries, backoff, failover, health
                                                                              │     └─ ProviderAdapter  OpenAiCompatibleProvider ×3
                                                                              │                         (alpha, beta, openrouter)
                                                                              ├─ PriceTable             cost from provider usage
                                                                              └─ RequestLogService      one row per request
```

| Package | Responsibility |
|---|---|
| `api` | controllers (data plane, admin, console), error mapping |
| `gateway` | the request pipeline, request parsing, request trace |
| `provider` | adapter interface, OpenAI-compatible adapter, registry, failover, health tracking |
| `routing` | model catalog, `auto` router, classifiers (LLM, heuristic, length baseline), routing eval |
| `cache` | semantic cache, embedding service, lexical embedder |
| `metering` | rate limiter, budget ledger, request log, usage queries |
| `security` | virtual-key and admin-token filters, key hashing |
| `config` | data-file loading, seeding |

**Storage** (PostgreSQL, Flyway `V1`–`V5`): `tenants`, `virtual_keys` (hash + policy),
`request_logs`, `key_monthly_usage`, `semantic_cache_entries` (`vector(1536)`).

---

## Design decisions

### Routing, retries and failover
- Aliases resolve to an ordered chain: `fast` = `alpha-small → beta-small`, `smart` = `alpha-large → beta-large`.
  A concrete model name has a chain of one (no silent substitution).
- Per provider: up to `retry.max_attempts` (3) attempts with exponential backoff (200 ms, 400 ms) for
  **transient** errors (5xx, 408, connection failures, malformed bodies).
- **Timeouts and 429s fail over immediately** — re-calling a hung or throttled provider only adds latency.
  Other 4xx skip to the next model.
- Every upstream call is bounded: connect timeout, a per-provider `timeout_ms` (2 s for the mocks) to
  start responding, and for streams an idle timeout between chunks. A slow provider can never hang a client.
- **Passive health / circuit breaker**: a provider with ≥ 4 attempts and ≥ 50% errors in the last 60 s
  is *degraded* and moved to the end of the chain; one probe request is let through after 5 s without
  traffic to it, and a successful probe restores it immediately.
- `x-prism-fallback: true` and `fallback = true` in the log whenever a non-primary model served.

### Smart routing (`auto`)
`auto` classifies the last user message as *simple* or *complex*, maps it through
`model_aliases.auto.route_by_difficulty` (simple → `fast`, complex → `smart`), then uses the normal
chain with failover. The decision and its reason go into `route_reason` in the request log.

- **LLM judge** (default when an OpenRouter key is set): `openai/gpt-4.1-nano`, temperature 0, JSON
  output, the prompt passed as delimited untrusted data (prompt-injection resistant), 6 s timeout,
  very long prompts truncated head+tail to 4 000 chars. Its cost is billed to the key and included in
  `x-prism-cost-usd`.
- **Heuristic** (offline fallback, or `routing.classifier = heuristic`): weighted signals on the
  *task*, never on length — quoted text and pasted data are discounted; proofs, estimation, design,
  trade-offs, algorithms/complexity, distributed-systems concepts, root-cause and multi-part asks push
  towards complex; translate/convert/extract/rewrite, definitions, single facts and "here is data,
  find X" push towards simple.
- Any judge failure (no key, timeout, bad JSON) falls back to the heuristic; the reason records it.
- Eval labels are only read by `RoutingEvalService`, never by a classifier.

### Semantic cache
- **Scope**: virtual key + requested model/alias + embedding kind + *context hash*. Entries are never
  shared across keys (no cross-tenant leakage). The context hash covers every message before the last
  user turn (system prompt, history) and the prompt's **anchor tokens** — tokens containing digits
  (IDs, amounts, versions, error codes) — so "refund order 1234" never reuses "refund order 5678".
- **Matching**: the last user message is embedded; the 5 nearest entries in scope are re-scored as
  max(embedding cosine, lexical content-word cosine) and the best is a hit when that score ≥ the key's
  `similarity_threshold` from `seed_keys.json`. The lexical term steadies reworded prompts that use the
  same content words, so they don't flip between hit and miss on embedding noise right at the
  threshold. It can't create a hit from topic overlap: a different content word lowers both scores.
  Exact scan within the scope (no ANN index), which is correct and fast at gateway cache sizes.
- **Embeddings**: `openai/text-embedding-3-small` (1536-d) via OpenRouter; if unavailable, an offline
  lexical embedder (hashed bag of content words, stop-word and question-framing removal, light
  stemming). Vectors carry an `embedding_kind`; different kinds are never compared. Embedding cost is
  treated as gateway overhead and not billed. `embedding_timeout_ms` (3 s) caps the wait. Past it,
  the lookup uses the lexical embedder (a miss), so the cache can never stall a request.
- **Policy**: only complete successful answers are stored (not truncated `length` finishes); keys with
  the cache disabled and time-sensitive prompts ("current", "today", "status of", …) bypass it.
  Streaming requests are cached too (the streamed content is assembled after it has been forwarded),
  and a streaming cache hit is replayed as SSE chunks.
- **Eviction**: TTL (`ttl_hours`, 24 h) checked on lookup; expired rows purged hourly. `hit_count`
  and `last_hit_at` are tracked per entry.
- **Multi-turn**: the full history must match exactly (context hash) and the last user message must
  match semantically — conservative: no false hits across different conversations.

### Budget accounting
- Cost = provider-reported `usage` × price table, at 12 decimal places, never client-declared tokens.
- `key_monthly_usage` holds one row per key per UTC calendar month; each request does one atomic
  `INSERT … ON CONFLICT DO UPDATE SET cost = cost + ?`, so concurrent requests are always both counted.
  The budget check is a single primary-key read (no log scans). A new month starts a new row.
- **Admission rule**: admitted while `spend < budget` (key and tenant). The final cost is only known
  after the provider answers, so requests admitted concurrently — and streams already in flight — may
  overshoot by at most their own cost each (bounded by the key's RPM × max request cost). This is why
  the budget-demo key lets exactly one request through.
- The usage API aggregates `request_logs`, the same rows whose cost is returned in
  `x-prism-cost-usd`, so client-side sums reconcile exactly.

### Rate limiting
Sliding-window log per key, in memory. The check and the slot claim happen in one synchronized block
per key — no read-then-write gap, so a burst can never be over-admitted. Exactly `rpm` requests are
admitted in any rolling 60 s window. Tokens/minute is enforced on admission against tokens already
consumed in the window. Cache hits count towards RPM.

### Streaming
The controller writes directly to the servlet output stream on a virtual thread and flushes after
every chunk (Spring MVC 7 wraps `StreamingResponseBody` in a non-flushing stream, which would buffer).
Failover is possible only until the upstream accepts the request; once bytes reach the client the
gateway never splices another provider's output. If the provider dies mid-stream, the client gets an
error event (`type: upstream_error`, `code: stream_interrupted`) followed by `data: [DONE]`, and the
request is logged as `stream_error` with whatever usage was received.

### Request log and privacy
One row per data-plane request, including every rejection: key (masked hint, never the raw key),
requested/resolved model, provider, status, tokens, cost (and the routing judge's share), cache result
and similarity, fallback, retries, route reason, total and upstream latency, error. Prompt and
response bodies are **not** logged. They are stored only in the cache table (needed to serve hits),
scoped per key and expiring with the TTL. Provider API keys never appear in responses, logs, errors or
the console.

---

## Verification

```bash
python scripts/smoke_test.py   --url http://localhost:8080 --key prism-sk-search-1a2b3c --model fast
python scripts/load_test.py    --url http://localhost:8080 --key prism-sk-free-7g8h9i --model fast \
                               --requests 30 --concurrency 10 --rpm-limit 10
curl -s -H "X-Admin-Token: prism-admin-dev" "http://localhost:8080/admin/usage?key=prism-sk-free-7g8h9i"
python scripts/routing_eval.py                                   # live auto router on routing_eval.jsonl
python scripts/routing_eval.py --file routing_eval_holdout.jsonl
./mvnw test                                                      # unit + integration tests (needs the DB)
```

Failure drill (mock failure injection, no restarts):

```bash
curl -s -X POST http://localhost:9001/admin/config -d '{"mode": "down"}'                     # → beta, fallback
curl -s -X POST http://localhost:9001/admin/config -d '{"mode": "ok", "latency_ms": 3000}'    # → timeout, beta
curl -s -X POST http://localhost:9001/admin/config -d '{"latency_ms": 0, "fail_rate": 0.3}'  # → retries absorb
curl -s -X POST http://localhost:9001/admin/config -d '{"mode": "ok", "fail_rate": 0}'       # → back to alpha
```

Results are in [docs/VERIFICATION_REPORT.md](docs/VERIFICATION_REPORT.md); the demo script is in
[docs/DEMO_SCRIPT.md](docs/DEMO_SCRIPT.md).

Automated tests cover cost math and header reconciliation, the rate limiter under 64-thread
contention, cache decisions (sample pairs, near-miss, anchors, history, system prompts),
allowlists and error types, retry/backoff/failover/circuit-breaker behaviour with in-process fake
providers, and routing accuracy against the length-only baseline on both eval sets.

---

## Known limitations

- **Single instance**: rate-limit windows and provider health live in memory. Multiple gateway
  instances would need Redis (or similar) for both.
- **Budget overshoot**: bounded but possible under concurrency and for in-flight streams (see above);
  a reservation scheme would remove it at the cost of rejecting requests whose cost is unknown upfront.
- **Remote embeddings cost latency**: ~0.7 s per cache lookup (p50 overhead 712 ms vs 7.5 ms with
  the cache off). Worth it against real models, where a hit saves seconds and money; set
  `semantic_cache.embedding: "lexical"` for ~10 ms overhead.
- **Lexical fallback embeddings** do not understand synonyms ("refund" vs "money back"); real
  semantic matching needs the remote embedding model.
- **Heuristic router** keyword signals miss reasoning questions phrased without typical markers
  (see the hold-out misses in the verification report); the LLM judge covers these when configured.
- The cache keys on the requested alias, so an answer served by a fallback model is cached under the
  alias like any other answer.
- Admin authentication is a single shared token (sufficient for the demo; no per-user RBAC).
- Mid-stream provider failure ends the stream with an error event rather than resuming elsewhere
  (by design: no output splicing).
