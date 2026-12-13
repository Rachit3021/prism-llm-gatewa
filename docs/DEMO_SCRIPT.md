# Prism: Demo Video Script (≈ 9 minutes)

A step-by-step script for the explainer video, run against the Docker stack with live OpenRouter (LLM
routing judge + real embeddings). Each step lists what to run, what to point at, and what to say. Every
command and expected result below was rehearsed on a fresh stack.

## 0. Before recording (not on camera)

**Screen:** browser (ops console) on the left, a **Git Bash** terminal on the right. Browser zoom ~125%,
terminal font 16–18 pt. Close other tabs and notifications. **Never show `.env`** (it holds your key).

**Clean stack** (from the project folder; `.env` with `OPENROUTER_API_KEY` is read automatically):

```bash
cd ~/IdeaProjects/Prism
docker compose -f docker-compose.demo.yml down -v              # wipe previous data
docker compose -f docker-compose.demo.yml up -d --wait         # fresh start, ~20 s
docker compose -f docker-compose.demo.yml logs gateway | grep "available=true"   # OpenRouter on
```

Open <http://127.0.0.1:8080/>, enter admin token `prism-admin-dev`, go to **Overview** (all zeros).

**Helper** (paste into the terminal once; it prints the status line and Prism's headers):

```bash
chat(){ curl -s -i http://127.0.0.1:8080/v1/chat/completions -H "Authorization: Bearer $1" \
  -H "Content-Type: application/json" -d "{\"model\":\"$2\",\"messages\":[{\"role\":\"user\",\"content\":\"$3\"}]}" \
  | grep -iE "^HTTP|^x-prism"; }
clear
```

Use `127.0.0.1`, not `localhost`: on Windows it avoids a ~2 s IPv6 lookup delay.

## 1. Problem and solution (45 s): README on screen

> "Every team calls LLM providers directly: no shared limits, no budget control, no failover, and the
> same questions are paid for again and again. Prism is one OpenAI-compatible endpoint in front of all
> providers, with virtual keys, budgets, rate limits, failover, smart routing and a semantic cache."

Scroll to the **Architecture** diagram. Then, in the terminal:

```bash
docker compose -f docker-compose.demo.yml ps
```

> "The whole system runs in Docker: the Java gateway, PostgreSQL with pgvector, and two mock providers.
> All four are healthy."

## 2. One request, the header contract (45 s)

```bash
chat prism-sk-search-1a2b3c fast "What is a message queue?"
```

Expect `HTTP 200`, `x-prism-provider: alpha/alpha-small`, `x-prism-cache: miss`, `x-prism-cost-usd`.

> "Same API as OpenAI, so existing SDKs only change their base URL. Every response says which provider
> served it, whether the cache was used, and exactly what it cost."

## 3. Streaming (30 s)

```bash
curl -N http://127.0.0.1:8080/v1/chat/completions -H "Authorization: Bearer prism-sk-research-4d5e6f" \
  -H "Content-Type: application/json" \
  -d '{"model":"fast","stream":true,"messages":[{"role":"user","content":"Tell me about streams"}]}'
```

> "Tokens are forwarded as they arrive, and the stream ends with its cost and `data: [DONE]`."

## 4. Semantic cache (1 min 15 s)

```bash
chat prism-sk-search-1a2b3c fast "How do I reset my password on the dashboard?"                  # miss
chat prism-sk-search-1a2b3c fast "What are the steps to reset my dashboard password?"           # HIT, cost 0
chat prism-sk-search-1a2b3c fast "How do I reset my two-factor authentication on the dashboard?" # miss
chat prism-sk-free-7g8h9i   fast "How do I reset my password on the dashboard?"                # miss: other team
```

> "The paraphrase is a hit and costs zero. The score combines meaning, from real embeddings, with key
> words: here both say reset, dashboard, password. The two-factor question looks similar but means
> something else, so it misses. And the cache never crosses teams: the free tier gets its own answer."

## 5. Keys, allowlist, budget, rate limit (1 min 30 s)

```bash
chat prism-sk-wrong-key fast "hi"                      # 401 unknown key
chat prism-sk-search-1a2b3c smart "hi"                 # 403 model not allowed for this team
chat prism-sk-budget-demo-0j1k2l fast "hi"             # 200
chat prism-sk-budget-demo-0j1k2l fast "hi"             # 200
chat prism-sk-budget-demo-0j1k2l fast "hi"             # 402 budget exceeded
```

> "Every team has its own key with an allowed model list and a monthly budget. This team's budget is a
> thousandth of a cent, so after two tiny requests it is cut off with 402."

Start the load test **at least one minute after step 4** (the free-tier key was used there and its
1-minute window still counts that request; too early and you'll see 9 accepted instead of 10).

```bash
docker compose -f docker-compose.demo.yml run --rm load-test
```

Expect `accepted (200): 10`, `rate limited (429): 20`, `Over-admission check OK`.

```bash
curl -s -H "X-Admin-Token: prism-admin-dev" "http://127.0.0.1:8080/admin/usage?key=prism-sk-free-7g8h9i"
```

Expect `"requests":11`: the 10 from the burst plus the 1 from the cache step, and `"rejected":20`.

> "30 requests at once against a 10-per-minute key: exactly 10 get through, never 11. The usage API
> records them all: 11 requests this month, 10 from the burst and 1 from the cache demo, and 20
> rejections."

## 6. Smart routing with the live LLM judge (1 min 15 s)

```bash
chat prism-sk-research-4d5e6f auto "Prove that there are infinitely many primes."   # x-prism-route: smart
chat prism-sk-research-4d5e6f auto "What is the capital of Japan?"                  # x-prism-route: fast
```

> "With model `auto`, a small LLM judge reads the task: a short but hard proof goes to the smart model,
> an easy fact to the cheap one. The judge costs about a thousandth of a cent per request."

```bash
docker compose -f docker-compose.demo.yml run --rm routing-eval
```

Takes ~20 s. Expect `accuracy: 20/20 = 100%` and `length-only baseline: 7/20 = 35%`.

> "On the 20 labeled prompts it scores 100%, against 35% for routing by length. On a separate hold-out
> set I wrote, it is also 100%."

## 7. Failover live (1 min 30 s)

Switch the browser to **Providers** first.

```bash
curl -s -X POST http://127.0.0.1:9001/admin/config -d '{"mode":"down"}'
chat prism-sk-research-4d5e6f fast "hello"           # beta/beta-small, fallback: true, retries: 2
curl -s -X POST http://127.0.0.1:9001/admin/config -d '{"mode":"ok","latency_ms":3000}'
chat prism-sk-research-4d5e6f fast "hello again"     # alpha too slow (2 s timeout) -> beta
curl -s -X POST http://127.0.0.1:9001/admin/config -d '{"mode":"ok","latency_ms":0}'
chat prism-sk-research-4d5e6f fast "hello once more" # back on alpha
```

> "When alpha fails, Prism retries with backoff, then fails over to beta: the client still gets a 200.
> A slow provider is cut off at the timeout. A provider that keeps failing is skipped until a probe
> succeeds. When alpha recovers, traffic goes back to it."

## 8. Ops console tour (1 min 15 s)

- **Overview**: requests, spend, cache hit rate, rejections, fallbacks; "Needs attention" shows
  budget-demo over its budget.
- **Requests**: filter *Result → Rejected* (401/402/403/429); clear it, click a **fallback** row: the
  detail panel shows beta served it, retries, latency, cost.
- **Teams & budgets**: budget meters per team.
- **Semantic cache**: hit rate per team, embedding model.
- **Smart routing**: click *Short but hard* and *Long but easy*.

## 9. Quality and close (45 s)

Show [docs/VERIFICATION_REPORT.md](VERIFICATION_REPORT.md) and, optionally:

```bash
docker compose -f docker-compose.demo.yml run --rm smoke-test   # 17 passed, 1 warning, 0 failed
```

> "49 unit and integration tests, the provided smoke and load tests, and a routing eval, all recorded in
> the verification report. Trade-offs: rate limits are in memory, so one instance; budgets can be
> overshot by at most one in-flight request; remote embeddings add about 0.7 seconds to cached keys,
> capped by a timeout. The repo also has a no-install demo on GitHub Pages and a Codespaces button."

## Another take

```bash
docker compose -f docker-compose.demo.yml down -v && docker compose -f docker-compose.demo.yml up -d --wait
```

Then reload the console. The load test needs a minute between runs (the key's 1-minute window).
