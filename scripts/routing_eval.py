#!/usr/bin/env python3
"""One-command routing eval for Prism's `auto` router. Zero dependencies (Python 3.9+ stdlib).

Sends every labeled prompt through the gateway's classifier (classification only, no upstream
completion) via POST /admin/routing/eval, prints per-case results with the routing reason, and
compares against the length-only baseline.

Usage:
    python scripts/routing_eval.py                       # live router, data/routing_eval.jsonl
    python scripts/routing_eval.py --classifier heuristic
    python scripts/routing_eval.py --file routing_eval_holdout.jsonl --json report.json

Classifiers: router (whatever `auto` uses live: llm with heuristic fallback, or heuristic),
llm, heuristic, length.
"""

import argparse
import json
import sys
import urllib.error
import urllib.parse
import urllib.request


def run(base, token, classifier, file):
    query = urllib.parse.urlencode({"classifier": classifier, "file": file})
    req = urllib.request.Request(f"{base.rstrip('/')}/admin/routing/eval?{query}", method="POST",
                                 headers={"X-Admin-Token": token})
    try:
        with urllib.request.urlopen(req, timeout=300) as resp:
            return json.loads(resp.read().decode())
    except urllib.error.HTTPError as e:
        sys.exit(f"HTTP {e.code}: {e.read().decode(errors='replace')}")
    except urllib.error.URLError as e:
        sys.exit(f"Cannot reach gateway at {base}: {e.reason}")


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--url", default="http://localhost:8080")
    p.add_argument("--admin-token", default="prism-admin-dev")
    p.add_argument("--classifier", default="router", choices=["router", "llm", "heuristic", "length"])
    p.add_argument("--file", default="routing_eval.jsonl")
    p.add_argument("--json", help="also write the full report to this file")
    p.add_argument("--no-baseline", action="store_true")
    args = p.parse_args()

    report = run(args.url, args.admin_token, args.classifier, args.file)
    print(f"\nRouting eval: {args.file}   classifier: {report['classifier']}\n")
    print(f"  {'id':<10} {'expected':<8} {'actual':<8} {'ok':<3} reason")
    for c in report["cases"]:
        mark = "✓" if c["correct"] else "✗"
        print(f"  {c['id']:<10} {c['expected']:<8} {c['actual']:<8} {mark:<3} {c['reason'][:110]}")
    print(f"\n  accuracy: {report['correct']}/{report['total']} = {report['accuracy']:.0%}"
          f"   avg latency {report['avg_latency_ms']} ms   classifier cost ${report['classifier_cost_usd']}")

    misses = [c for c in report["cases"] if not c["correct"]]
    if misses:
        print("  misses: " + ", ".join(f"{c['id']} ({c['note']})" for c in misses))

    if not args.no_baseline and args.classifier != "length":
        base = run(args.url, args.admin_token, "length", args.file)
        print(f"  length-only baseline: {base['correct']}/{base['total']} = {base['accuracy']:.0%}")

    if args.json:
        with open(args.json, "w", encoding="utf-8") as f:
            json.dump(report, f, indent=2)
        print(f"\n  full report written to {args.json}")


if __name__ == "__main__":
    main()
