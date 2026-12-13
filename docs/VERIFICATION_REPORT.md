# Prism — Verification Report

Run date: 2026-12-13 · Windows 11, JDK 25 (target 21), PostgreSQL 16 + pgvector in Docker,
mock providers `alpha` (:9001) and `beta` (:9002) from `scripts/mock_provider.py`, OpenRouter
configured for the routing judge (`openai/gpt-4.1-nano`) and embeddings (`openai/text-embedding-3-small`).

| Check | Result |
|---|---|
| `scripts/smoke_test.py` | **17 passed, 1 warning, 0 failed** |
| `scripts/load_test.py` (rpm 10, 30 req, concurrency 10) | **10 admitted / 20 × 429 — no over-admission** |
| Usage API vs client totals | **exact match** (requests, tokens, cost) |
| Routing eval, provided set | LLM router **20/20 (100%)**, heuristic **20/20**, length-only 7/20 (35%) |
| Routing eval, hold-out set | LLM router **20/20 (100%)**, heuristic 16/20 (80%), length-only 8/20 (40%) |
| Failure drill (down / slow / flaky / restore / all down) | all behave as designed |
| Rejection paths | 401 · 400 · 404 · 403 · 429 · 402 · 502, distinct `type`s |
| Gateway overhead (cache off) | **p50 7.5 ms, p95 11 ms** |
| `./mvnw test` | **47 tests, 0 failures** |

---

## 1. Smoke test

```
python scripts/smoke_test.py --url http://localhost:8080 --key prism-sk-search-1a2b3c --model fast
```

```
[1] Non-streaming completion + header contract
  PASS  returns 200  (got 200)
  PASS  body has choices and usage
  PASS  header x-prism-provider present  (alpha/alpha-small)
  PASS  header x-prism-cache present  (miss)
  PASS  header x-prism-cost-usd present  (0.0000123)
  PASS  first request is a cache miss  (miss)
[2] Streaming
  PASS  returns 200  (got 200)
  PASS  content-type is text/event-stream  (text/event-stream)
  PASS  received multiple SSE chunks  (24 data lines)
  PASS  stream ends with [DONE]
[3] Auth
  PASS  invalid key rejected with 401/403  (got 401)
[4] Unknown model
  PASS  unknown model rejected with 4xx  (got 404)
  PASS  error body explains the problem
[5] Semantic cache: exact repeat
  PASS  identical repeat is a cache hit  (hit)
[6] Semantic cache: paraphrases (each pair soft; at least one pair must hit)
  PASS  pair A paraphrase is a cache hit  (hit)
  WARN  pair B paraphrase is a cache hit  (miss)
  PASS  matching is semantic, not exact-only (at least one pair hit)
[7] Semantic cache: unrelated prompt
  PASS  unrelated prompt is a cache miss  (miss)
==================================================
  17 passed, 1 warnings, 0 failed
```

The warning is a deliberate threshold outcome, explained in §4.

**Streaming is not buffered.** Measured with a chunk-timing probe against the mock (20 ms between
tokens): response headers arrive after ~25 ms and chunks arrive progressively over ~0.5 s, not in
one block at the end. (Spring MVC 7 wraps `StreamingResponseBody` in a non-flushing stream; the
controller writes to the servlet output stream directly and flushes per chunk.)

## 2. Load test and usage reconciliation

```
python scripts/load_test.py --url http://localhost:8080 --key prism-sk-free-7g8h9i --model fast \
       --requests 30 --concurrency 10 --rpm-limit 10
```

```
Burst finished in 2.7s
  accepted (200):      10
  rate limited (429):  20
Client-side accounting totals - compare with your usage API for this key:
  accepted requests:   10
  prompt tokens:       120
  completion tokens:   267
  sum of cost headers: 0.000178 USD (10 of 10 had a numeric header)
Over-admission check OK: 10 accepted <= limit 10.
```

Gateway side, the 10 `ok` request-log rows of that burst (the same rows `/admin/usage` aggregates):

| | Client | Gateway |
|---|---|---|
| requests | 10 | 10 |
| prompt tokens | 120 | 120 |
| completion tokens | 267 | 267 |
| cost (USD) | 0.000178 (script prints 6 dp) | 0.0001782 |
| 429 rejections | 20 | 20 (`rejected_rate_limit`) |

`/admin/usage?key=prism-sk-free-7g8h9i` reports the month-to-date totals for the key (it includes
earlier runs the same day): `requests 22, prompt 247, completion 554, cost 0.00036945, rejected 40`,
and `month_to_date_spend_usd` equals `cost_usd` — the budget ledger and the request log agree.
On a fresh database the first burst reconciles directly against `/admin/usage` (verified earlier in
lexical mode: 10 / 120 / 268 / 0.0001788 on both sides).

Why it is exact: the header value and the stored value come from the same `BigDecimal`
(`PriceTable.cost`, 12 dp, provider-reported usage). A unit test sums 50 formatted header values and
the stored values and asserts equality.

Why there is no over-admission: the rate limiter's check and slot claim are one synchronized step per
key. A unit test fires 500 concurrent requests from 64 threads at an rpm-10 key and asserts exactly
10 admissions.

## 3. Routing eval

```
python scripts/routing_eval.py                                   # live router (LLM judge)
python scripts/routing_eval.py --file routing_eval_holdout.jsonl
python scripts/routing_eval.py --classifier heuristic            # offline fallback
```

| Classifier | `routing_eval.jsonl` (20, provided) | `routing_eval_holdout.jsonl` (20, new) | Avg latency | Cost / 20 prompts |
|---|---|---|---|---|
| Length-only baseline | 7 / 20 = 35% | 8 / 20 = 40% | 0 ms | $0 |
| Heuristic (offline) | **20 / 20 = 100%** | 16 / 20 = 80% | < 1 ms | $0 |
| LLM judge (live `auto`) | **20 / 20 = 100%** | **20 / 20 = 100%** | ~0.9–1.0 s | ~$0.00074 |

- Every trap in the provided set is routed correctly: the short-but-hard prompts (route_011 √2
  irrational, route_020 five consecutive integers) go to `smart`; the long-but-easy ones (route_006
  roster lookup, route_007 log line, route_008 email extraction, route_010 polite rewrite) go to `fast`.
  The length baseline gets exactly these wrong.
- **Hold-out set.** `data/routing_eval_holdout.jsonl` was written after the heuristic was designed,
  to check generalisation. The heuristic misses 4 reasoning questions that carry none of its markers:
  hold_012 (hash vs nested-loop join), hold_013 (unsynchronized counter), hold_016 (tweet storage
  estimate), hold_018 (HTTP/2 tail latency). This is why the LLM judge is the default and the
  heuristic is only its fallback. 80% is still double the baseline.
- Example reasons (stored in `request_logs.route_reason`):
  - LLM: *"Requires a formal proof involving logical reasoning and number theory."* /
    *"Direct lookup of the Thursday on-call person in the roster."*
  - Heuristic: `complex (score 9 vs threshold 3; signals: design+3, trade-offs+3, schema+2, multi-part+1)`
- End to end with `auto` (research key):

  ```
  "Prove that there are infinitely many primes."  -> x-prism-route: smart  alpha/alpha-large  x-prism-cost-usd: 0.0006249
  "What is the capital of Japan?"                 -> x-prism-route: fast   alpha/alpha-small  x-prism-cost-usd: 0.0000492
  ```

  The cost includes the judge call (~$0.00004), which is billed to the key and shown separately as
  `classifier_cost_usd` in the log.
- The judge adds ~1 s per `auto` request. It is only used for `auto`; `fast` / `smart` never pay it.
  On judge failure or timeout (6 s) the heuristic decides, and the reason says so.

## 4. Semantic cache behaviour

Real embeddings (`text-embedding-3-small`), search key (threshold 0.92). The probe sends each prompt
once in order, so each later prompt is compared against the earlier ones in the same scope.
"Similarity" is the gateway's match score, max(embedding cosine, lexical content-word cosine).

| Prompt | Result | Best similarity in scope |
|---|---|---|
| a1 "How do I reset my password on the dashboard?" | miss (first) | — |
| a2 "What are the steps to reset my dashboard password?" | **hit** | 1.00 (embedding alone: 0.92) |
| a3 "How do I reset my two-factor authentication on the dashboard?" | **miss** (near-miss) | 0.82 |
| b1 "What is the refund policy for annual plans?" | miss (new topic) | 0.32 |
| b2 "If I bought an annual plan, can I get my money back?" | miss | 0.78 |
| unrelated "Compare TCP and UDP for game servers." | miss | 0.20 |

- **Pair A.** The raw embedding similarity (0.924–0.926) sits right on the 0.92 threshold, so a
  single-signal cache would flip between hit and miss on embedding noise. The match score also takes
  the lexical content-word similarity (same content words → 1.0), which makes the hit stable.
- **a3 near-miss stays a miss** at 0.82. Taking the maximum cannot create false hits here: a
  different content word ("two-factor" vs "password") lowers the lexical score too.
- **Pair B misses by design at 0.92.** The embedding puts the two refund questions at 0.78, below
  both seeded thresholds (search 0.92, free-tier 0.85). Lowering the threshold to ~0.75 to catch it
  would also let a3 (0.82) through, serving a password-reset answer to a 2FA question. The seed
  thresholds are kept, and the smoke test treats each pair as soft.
- **Tenant isolation**: the same prompt sent with the search key twice and then the free-tier key twice
  gives `miss, hit, miss, hit`. No entry is ever served across keys.
- **Anchor tokens**: "Refund order 1234" and "Refund order 5678" get different scopes, so a hit is
  impossible regardless of similarity (unit-tested). The smoke test's random salts like
  `(9f3a1c2b)` contain digits, so they act as anchors too. That is why each smoke run starts clean.
- Time-sensitive prompts ("current", "today", "latest", "status of"…) are `x-prism-cache: bypass`.

## 5. Failure drill

Failures injected into the alpha mock at runtime (`POST :9001/admin/config`), research key, model `fast`:

| Scenario | Served by | `x-prism-fallback` | `x-prism-retries` | Client latency |
|---|---|---|---|---|
| alpha `down` (503) | beta/beta-small | true | 2 | 0.65–0.71 s (3 tries with 200/400 ms backoff, then beta) |
| alpha slow (3 000 ms > 2 000 ms timeout) | beta/beta-small | true | 0 | 2.03 s (timeout fails over immediately, no retry) |
| alpha flaky 30% | alpha/alpha-small | false | 0–2 | ~30 ms (retries absorb failures) |
| restored | alpha/alpha-small | false | 0 | ~30 ms — traffic returns to alpha at once |
| alpha **and** beta down | — | — | 4 | HTTP 502 `upstream_error` |

The 502 body tells the client what failed without leaking upstream bodies (the full detail is in the
server log):

```json
{"error":{"message":"All providers failed for model 'fast' (alpha: HTTP 503 x3; beta: HTTP 503 x3)","type":"upstream_error","code":"upstream_error"}}
```

**Circuit breaker.** After ≥ 4 attempts at ≥ 50% errors in 60 s, alpha is marked degraded in
`/admin/providers/health` and moved to the end of the chain. Requests then go straight to beta
without paying for alpha's retries. One probe goes to alpha after 5 s without traffic to it, and a
success restores it. A unit test drives this with a fake clock.

**Mid-stream failure.** If the provider dies after streaming has started, the client receives
an error event (`upstream_error` / `stream_interrupted`) followed by `data: [DONE]`. The row is logged
as `stream_error` with the usage received. The gateway never splices output from a second provider.

## 6. Rejection paths

```
no key                             → 401 authentication_error  "Invalid, disabled or expired virtual key."
search key, model "smart"          → 403 model_not_allowed      "This key is not allowed to use model 'smart'"
model "no-such-model"              → 404 not_found_error        "The model 'no-such-model' does not exist"
"messages": []                     → 400 invalid_request_error  "'messages' must be a non-empty array"
budget-demo key, 2nd request       → 402 budget_exceeded        "Monthly budget of $0.00001 exhausted for this key (spent $0.00001395)"
free-tier key, 11th request/min    → 429 rate_limit_exceeded
```

The budget-demo key admits exactly one request ($0.00001395), which overshoots its $0.00001 budget by
the cost of that one request. Every later request is rejected. This is the documented admission rule:
admit while spend < budget, and the cost is final only once the provider answers.

## 7. Gateway overhead

Taken from `request_logs` (`latency_ms − upstream_latency_ms`), 20 sequential requests each:

| Path | Overhead p50 | p95 | Max |
|---|---|---|---|
| Cache off (research key): auth, policy, rate limit, budget read, routing, metering, log write | **7.5 ms** | 11 ms | 12 ms |
| Cache on, remote embedding (search key) | 712 ms | 1 482 ms | 1 544 ms |
| Cache on, lexical embedding (offline mode, measured earlier) | ~10 ms | — | — |

Almost all of the cached-path overhead is the OpenRouter embedding call (~0.7 s; ~2.2 s at a burst
of 10 concurrent requests). Against the mocks, which answer in ~20 ms, that looks expensive. Against
real models (1–10 s per answer) a cache miss pays ~0.7 s extra, and a hit returns in ~0.7 s instead
of seconds, at zero model cost. The trade-off is configurable:
- `semantic_cache.embedding: "lexical"` gives ~10 ms overhead with weaker paraphrase recall.
- `semantic_cache.embedding_timeout_ms` (3 s) caps the wait. Past it, the lookup falls back to the
  lexical embedder and misses, so an embedding outage can never stall a request.

## 8. Automated tests

`./mvnw test`: **47 tests, 0 failures**. Integration tests run against the real Postgres.

| Area | What is asserted |
|---|---|
| `PriceTableTest` | cost formula, 12-dp scale, unknown model / negative tokens rejected, header formatting, header-sum = stored-sum |
| `RateLimiterTest` | 500 concurrent requests on 64 threads → exactly 10 admitted; sliding window; per-key independence; TPM |
| `FailoverExecutorTest` | backoff 200/400 ms, fail-over after retries, immediate fail-over on timeout/429, 502 when all fail, circuit breaker + probe recovery, concrete model has no fallback |
| `CacheMatchingTest` | pair A ≥ 0.92, near-miss < 0.85, unrelated far apart, anchors, history and system prompt change scope |
| `ChatRequestAndPolicyTest` | validation errors, unknown-field pass-through, content-part arrays, exact allowlists, distinct error types, key masking |
| `RoutingEvaluationOfflineTest` | heuristic ≥ 80% and > length baseline on both eval sets, traps, every decision has a reason |
| `UpstreamFailureSummaryTest` | 502 message groups failures per provider and never includes upstream bodies |
| security + integration tests | key hashing, authentication (valid, blank, unknown, expired keys and inactive tenants), tenants and keys persisted through the Flyway schema in the real DB |

## 9. Known gaps

See the README's *Known limitations*: in-memory (single-instance) rate limiting and health, bounded
budget overshoot under concurrency, lexical fallback weaker on synonyms, heuristic router misses
unmarked reasoning prompts (the LLM judge covers them), and cache latency with remote embeddings
(§7).
