# Try Prism in 5 minutes

Works the same in **GitHub Codespaces**, on the **live DigitalOcean deployment**, and **locally with
Docker**. Every step is a copy-paste command or a click in the ops console.

## 0. Pick where to run it

| Where | Start it | `BASE` to use below |
|---|---|---|
| **GitHub Codespaces** (nothing to install) | On the repo page: **Code → Codespaces → Create codespace on main**. The stack starts automatically (first start ~3–5 min) and the console opens in a new tab. | `http://localhost:8080` (in the Codespace terminal) |
| **Live deployment** | Nothing to start: use the URL and admin token you were given. | the given URL, e.g. `http://203.0.113.10:8080` |
| **Local Docker** | `docker compose -f docker-compose.demo.yml up -d --build` | `http://localhost:8080` |

In a terminal, set:

```bash
BASE=http://localhost:8080        # or the live URL
chat(){ curl -s -i "$BASE/v1/chat/completions" -H "Authorization: Bearer $1" \
  -H "Content-Type: application/json" -d "{\"model\":\"$2\",\"messages\":[{\"role\":\"user\",\"content\":\"$3\"}]}" \
  | grep -iE "^HTTP|^x-prism|\"content\"|\"message\""; }
```

**Ops console:** open `BASE` in the browser (admin token `prism-admin-dev`, unless you were given another).

## 1. A completion with the header contract

```bash
chat prism-sk-search-1a2b3c fast "What is a message queue?"
```
Look for `x-prism-provider`, `x-prism-cache`, `x-prism-fallback` and `x-prism-cost-usd`.

## 2. Streaming, token by token

```bash
curl -N "$BASE/v1/chat/completions" -H "Authorization: Bearer prism-sk-research-4d5e6f" \
  -H "Content-Type: application/json" \
  -d '{"model":"fast","stream":true,"messages":[{"role":"user","content":"Explain streaming"}]}'
```

## 3. Semantic cache: a paraphrase hits, other tenants never share

```bash
chat prism-sk-search-1a2b3c fast "How do I reset my password on the dashboard?"         # miss
chat prism-sk-search-1a2b3c fast "What are the steps to reset my dashboard password?"   # hit
chat prism-sk-free-7g8h9i   fast "How do I reset my password on the dashboard?"         # miss: other team
```

## 4. Policy: allowlist, budget, rate limit

```bash
chat prism-sk-search-1a2b3c smart "hi"        # 403 model_not_allowed
chat prism-sk-budget-demo-0j1k2l fast "hi"    # 200 the first time, then 402 budget_exceeded
for i in $(seq 1 12); do chat prism-sk-free-7g8h9i fast "ping $i" | head -1; done   # 10 x 200, then 429
```

## 5. Smart routing (`auto`)

```bash
chat prism-sk-research-4d5e6f auto "Prove that the square root of 2 is irrational."   # x-prism-route: smart
chat prism-sk-research-4d5e6f auto "What is the capital of Japan?"                    # x-prism-route: fast
```
Or use the console: **Smart routing → Short but hard / Long but easy → Run eval**.

## 6. Live failover (Codespaces or local Docker; on the live server, run it over SSH)

```bash
curl -s -X POST http://localhost:9001/admin/config -d '{"mode":"down"}'   # take provider alpha down
chat prism-sk-research-4d5e6f fast "hello"                               # served by beta, x-prism-fallback: true
curl -s -X POST http://localhost:9001/admin/config -d '{"mode":"ok"}'     # restore alpha
```
Watch **Providers** in the console: alpha turns *Degraded* and then recovers.

## 7. The course's verification scripts (Codespaces or local)

```bash
python scripts/smoke_test.py  --url $BASE --key prism-sk-search-1a2b3c --model fast
python scripts/load_test.py   --url $BASE --key prism-sk-free-7g8h9i --model fast --requests 30 --concurrency 10 --rpm-limit 10
curl -s -H "X-Admin-Token: prism-admin-dev" "$BASE/admin/usage?key=prism-sk-free-7g8h9i"
python scripts/routing_eval.py --url $BASE
```

> Without an `OPENROUTER_API_KEY`, `auto` uses the offline heuristic router (100% on the provided eval,
> 80% on the hold-out set) and the cache uses offline lexical embeddings. Everything else is identical.
> Results with OpenRouter enabled are in [VERIFICATION_REPORT.md](VERIFICATION_REPORT.md).
