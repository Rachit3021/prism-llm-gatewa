---
title: Prism LLM Gateway
emoji: 🔷
colorFrom: blue
colorTo: indigo
sdk: docker
app_port: 7860
pinned: false
short_description: OpenAI-compatible LLM gateway with semantic cache
---

# Prism: LLM Gateway and Semantic Cache

A live demo of [Prism](https://github.com/Rachit3021/prism-llm-gatewa): an OpenAI-compatible gateway with
virtual keys, rate limits, budgets, fallback chains, smart routing, a semantic cache and an ops console.
This Space runs everything in one container (gateway, PostgreSQL with pgvector, two mock providers),
so no API keys are needed and nothing costs money.

- **Ops console:** open this Space; the admin token is given separately by the author.
- **API:** `POST https://<this-space>.hf.space/v1/chat/completions` with a demo key, e.g.
  `Authorization: Bearer prism-sk-search-1a2b3c`.
- **Walkthrough:** [docs/TRY_IT.md](https://github.com/Rachit3021/prism-llm-gatewa/blob/main/docs/TRY_IT.md).

Data resets when the Space restarts or wakes from sleep; the demo keys are re-created automatically.
