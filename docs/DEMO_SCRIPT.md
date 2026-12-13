# Prism — Demo Script (≈ 8 minutes)

A step-by-step script for the explainer video. Each step lists what to run, what to point at, and
one line to say. Use Git Bash (or any bash). Use `127.0.0.1` rather than `localhost` on Windows,
which avoids a ~2 s IPv6 lookup delay in Python/curl.

## 0. Before recording

```bash
docker compose up -d
python scripts/mock_provider.py --port 9001 --name alpha     # terminal 1
python scripts/mock_provider.py --port 9002 --name beta      # terminal 2
./mvnw spring-boot:run                                       # terminal 3 (.env holds OPENROUTER_API_KEY)
```

Open <http://127.0.0.1:8080/> (the ops console) in a browser next to the terminal. Define a helper:

```bash
chat(){ curl -s -i http://127.0.0.1:8080/v1/chat/completions -H "Authorization: Bearer $1" \
  -H "Content-Type: application/json" -d "{\"model\":\"$2\",\"messages\":[{\"role\":\"user\",\"content\":\"$3\"}]}" \
  | grep -iE "^HTTP|^x-prism|\"content\"|\"message\""; }
```

## 1. Problem (30 s)
> "Every team calls LLM providers directly: no shared limits, no budget control, no failover, and the
> same questions get paid for again and again. Prism is one OpenAI-compatible endpoint in front of all
> providers."

Show the architecture diagram in the README.

## 2. One request, full header contract (45 s)

```bash
chat prism-sk-search-1a2b3c fast "What is a message queue?"
```
Point at `x-prism-provider: alpha/alpha-small`, `x-prism-cache: miss`, `x-prism-cost-usd`.
> "Same API as OpenAI. Existing SDKs only change their base URL."

## 3. Streaming (30 s)

```bash
curl -N http://127.0.0.1:8080/v1/chat/completions -H "Authorization: Bearer prism-sk-research-4d5e6f" \
  -H "Content-Type: application/json" -d '{"model":"fast","stream":true,"messages":[{"role":"user","content":"Tell me about streams"}]}'
```
> "Tokens are forwarded as they arrive, ending with data: [DONE]."

## 4. Semantic cache (1 min)

```bash
chat prism-sk-search-1a2b3c fast "How do I reset my password on the dashboard?"
chat prism-sk-search-1a2b3c fast "What are the steps to reset my dashboard password?"           # hit
chat prism-sk-search-1a2b3c fast "How do I reset my two-factor authentication on the dashboard?" # miss
chat prism-sk-free-7g8h9i   fast "How do I reset my password on the dashboard?"                # miss: other tenant
```
> "Paraphrases hit and cost zero. A near-miss with a different intent does not. Entries never cross
> keys. Numbers like order IDs must match exactly."

## 5. Policy: allowlist, budget, rate limit (1 min)

```bash
chat prism-sk-search-1a2b3c smart "hi"                # 403 model_not_allowed
chat prism-sk-budget-demo-0j1k2l fast "hi"            # 402 budget_exceeded (after its one request)
python scripts/load_test.py --url http://127.0.0.1:8080 --key prism-sk-free-7g8h9i --model fast \
       --requests 30 --concurrency 10 --rpm-limit 10
curl -s -H "X-Admin-Token: prism-admin-dev" "http://127.0.0.1:8080/admin/usage?key=prism-sk-free-7g8h9i"
```
> "Exactly 10 of 30 admitted, never 11. The usage API matches the client's own totals to the token
> and the cent."

## 6. Smart routing (1 min)

```bash
chat prism-sk-research-4d5e6f auto "Prove that there are infinitely many primes."   # x-prism-route: smart
chat prism-sk-research-4d5e6f auto "What is the capital of Japan?"                  # x-prism-route: fast
PYTHONIOENCODING=utf-8 python scripts/routing_eval.py
```
> "Short but hard goes to smart, long but easy goes to fast. The judge reads the task, not the length:
> 100% on the provided set versus 35% for the length-only baseline, and 100% on a separate hold-out set."

## 7. Failover live (1.5 min)

Keep the console's *Providers* panel visible.

```bash
curl -s -X POST http://127.0.0.1:9001/admin/config -d '{"mode":"down"}'
chat prism-sk-research-4d5e6f fast "hello"     # beta/beta-small, x-prism-fallback: true, retries 2
curl -s -X POST http://127.0.0.1:9001/admin/config -d '{"mode":"ok","latency_ms":3000}'
chat prism-sk-research-4d5e6f fast "hello"     # 2 s timeout -> beta
curl -s -X POST http://127.0.0.1:9001/admin/config -d '{"mode":"ok","latency_ms":0}'
chat prism-sk-research-4d5e6f fast "hello"     # back on alpha
```
> "Retries with backoff for transient errors, immediate failover on timeouts, and a circuit breaker
> that stops sending traffic to a sick provider until a probe succeeds."

## 8. Ops console (45 s)

Walk the console's sidebar:
- **Overview**: totals, the outcome bar, and "Needs attention" (budget-demo shows as exhausted).
- **Requests**: filter *Result → Rejected*, then click a fallback row to show the detail panel
  (served by beta, retries, gateway vs upstream latency).
- **Teams & budgets**: budget meters.
- **Smart routing**: click *Short but hard* and *Long but easy*, then *Run eval* to show 100% vs 35%.

## 9. Close (30 s)
> "Trade-offs: rate limits live in memory (one instance); budgets can be overshot by at most one
> in-flight request per concurrent slot; remote embeddings add ~0.7 s to cached keys, capped by a
> timeout. All of it is in the verification report."
