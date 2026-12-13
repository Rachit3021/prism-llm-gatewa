#!/usr/bin/env python3
"""Regenerates deploy/pages/demo-snapshot.json, the data behind the GitHub Pages console demo.

Run it against a FRESH demo stack (docker-compose.demo.yml) so the snapshot shows only this traffic:

    docker compose -f docker-compose.demo.yml up -d
    python scripts/make_demo_snapshot.py --url http://localhost:8080 --token prism-admin-dev

It sends a scripted mix of traffic (everyday questions, cache repeats, streaming, auto routing, a failover
drill against the mock providers, rate-limit and budget rejections), then saves what the console's admin
APIs return. Optionally, --router-url/--router-token point at a gateway with OPENROUTER_API_KEY set, so
the recorded "Live router" eval and sample classifications use the real LLM judge (about $0.001).
Standard library only.
"""
import argparse
import datetime
import json
import time
import urllib.error
import urllib.request

KEYS = {"search": "prism-sk-search-1a2b3c", "research": "prism-sk-research-4d5e6f",
        "free": "prism-sk-free-7g8h9i", "budget": "prism-sk-budget-demo-0j1k2l"}
SAMPLES = ["Prove that the square root of 2 is irrational.",
           "Here is our on-call roster: Mon Asha, Tue Ben, Wed Chen, Thu Dana, Fri Eli, Sat Fatima, Sun Gus. "
           "Who is on call on Thursday?"]  # the console's "Try the router" sample buttons
EVAL_FILES = ["routing_eval.jsonl", "routing_eval_holdout.jsonl"]


def http(url, method="GET", body=None, headers=None, timeout=120):
    req = urllib.request.Request(url, method=method, data=json.dumps(body).encode() if body is not None else None,
                                 headers={"Content-Type": "application/json", **(headers or {})})
    try:
        with urllib.request.urlopen(req, timeout=timeout) as r:
            raw = r.read()
            return r.status, (json.loads(raw) if raw[:1] in (b"{", b"[") else None)
    except urllib.error.HTTPError as e:
        e.read()
        return e.code, None


def generate_traffic(base, alpha_admin):
    def chat(team, model, content, stream=False, system=None):
        msgs = ([{"role": "system", "content": system}] if system else []) + [{"role": "user", "content": content}]
        status, _ = http(base + "/v1/chat/completions", "POST", {"model": model, "stream": stream, "messages": msgs},
                         {"Authorization": "Bearer " + KEYS.get(team, team)}, timeout=30)
        time.sleep(0.3)
        return status

    def alpha(config):
        http(alpha_admin, "POST", config, timeout=5)

    out = []
    everyday = ["What is a message queue and when should I use one?", "Explain how server-sent events work.",
                "What is the capital of Australia?", "How do I reverse a list in Python?",
                "What does HTTP status 429 mean?", "Summarise what a CDN does in two sentences."]
    out += [chat("search", "fast", q) for q in everyday]
    out.append(chat("search", "fast", everyday[1], stream=True))
    out += [chat("search", "fast", q) for q in everyday[:1] + [everyday[0].lower().rstrip("?")] + everyday[2:5]]
    out.append(chat("search", "smart", "Is smart allowed for search?"))     # 403: model not in allowlist
    out.append(chat("prism-sk-not-a-real-key", "fast", "hello"))           # 401: unknown key
    for q in [SAMPLES[0], "Translate 'good morning' into Spanish.",
              "Design a rate limiter for a multi-tenant API. Compare token bucket and sliding window and pick one.",
              "Here is our on-call roster: Mon Asha, Tue Ben, Wed Chen, Thu Dana, Fri Eli. Who is on call on Thursday?",
              "Analyse the trade-offs between eventual and strong consistency for a payments ledger, with failure scenarios.",
              "Convert 72 Fahrenheit to Celsius."]:
        out.append(chat("research", "auto", q))
    out.append(chat("research", "smart", "Review this design: a single Postgres primary for 50k writes/sec.",
                    system="You are a senior backend engineer. Be concise."))
    out.append(chat("research", "fast", "List three uses of Redis.", stream=True))
    alpha({"mode": "down"})                                                  # failover drill
    out += [chat("research", "fast", f"Failover check: what is {t}?") for t in ["DNS", "TLS", "a load balancer"]]
    alpha({"mode": "ok", "fail_rate": 0.5})                                  # flaky: half the calls fail
    out += [chat("research", "fast", f"Flaky provider request {i}: define latency.") for i in range(1, 5)]
    alpha({"mode": "ok", "fail_rate": 0, "latency_ms": 0})
    out.append(chat("research", "fast", "Provider restored: what is an API gateway?"))
    out += [chat("budget", "fast", q) for q in ["This should exceed the tiny budget.", "And this one too."]]
    for i in range(14):                                                      # burst past 10 requests/minute
        status, _ = http(base + "/v1/chat/completions", "POST",
                         {"model": "fast", "messages": [{"role": "user", "content": f"Free tier question {i + 1}: what is {i + 2} squared?"}]},
                         {"Authorization": "Bearer " + KEYS["free"]}, timeout=30)
        out.append(status)
    print("traffic statuses:", {s: out.count(s) for s in sorted(set(out))})


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--url", default="http://localhost:8080", help="demo gateway (fresh database)")
    ap.add_argument("--token", default="prism-admin-dev", help="its admin token")
    ap.add_argument("--alpha-admin", default="http://localhost:9001/admin/config", help="mock alpha control URL")
    ap.add_argument("--router-url", help="gateway with OpenRouter configured, for the LLM-judge eval (optional)")
    ap.add_argument("--router-token", default="prism-admin-dev")
    ap.add_argument("--no-traffic", action="store_true", help="only capture, don't send traffic")
    ap.add_argument("--out", default="deploy/pages/demo-snapshot.json")
    a = ap.parse_args()

    if not a.no_traffic:
        generate_traffic(a.url, a.alpha_admin)

    def admin(base, token, path, method="GET", body=None):
        status, data = http(base + path, method, body, {"X-Admin-Token": token})
        if status != 200:
            raise SystemExit(f"{method} {base}{path} returned HTTP {status}")
        return data

    router_base, router_token = (a.router_url, a.router_token) if a.router_url else (a.url, a.token)
    snap = {"captured_at": datetime.datetime.now(datetime.timezone.utc).isoformat().replace("+00:00", "Z"),
            "usage": admin(a.url, a.token, "/admin/usage"),
            "logs": admin(a.url, a.token, "/admin/logs?limit=200"),
            "cache": admin(a.url, a.token, "/admin/cache/stats"),
            "health": admin(a.url, a.token, "/admin/providers/health"),
            "classify": {p: admin(router_base, router_token, "/admin/routing/classify", "POST", {"prompt": p}) for p in SAMPLES},
            "eval": {}}
    for f in EVAL_FILES:
        for c in ["router", "heuristic", "length"]:
            base, token = (router_base, router_token) if c == "router" else (a.url, a.token)
            ev = admin(base, token, f"/admin/routing/eval?classifier={c}&file={f}", "POST")
            snap["eval"][f"{c}|{f}"] = ev
            print(f"eval {c:9} {f:28} {ev['correct']}/{ev['total']}")
    with open(a.out, "w", encoding="utf-8") as fh:
        json.dump(snap, fh, indent=1)
    print(f"wrote {a.out}: {len(snap['logs'].get('entries', []))} requests")


if __name__ == "__main__":
    main()
