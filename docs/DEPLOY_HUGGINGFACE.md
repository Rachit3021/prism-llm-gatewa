# Deploying Prism on Hugging Face Spaces (free, no payment method)

A free Docker Space runs the whole demo in one container: gateway + ops console, PostgreSQL with
pgvector, and both mock providers. No credit card, no API keys, nothing that can cost money.
Time: about 10 minutes.

**How it works:** GitHub Actions builds the all-in-one image `ghcr.io/rachit3021/prism-llm-gatewa:space`
on every push (`deploy/huggingface/Dockerfile`). The Space contains just two small files that point at
that image, so you never upload code to Hugging Face.

## 1. Create a Hugging Face account

[huggingface.co/join](https://huggingface.co/join): sign up with your email and confirm it.

## 2. Create the Space

1. Go to [huggingface.co/new-space](https://huggingface.co/new-space).
2. **Space name:** `prism-llm-gateway`.
3. **Select the Space SDK:** **Docker** → template **Blank**.
4. **Space hardware:** **CPU basic · 2 vCPU · 16 GB · FREE**.
5. **Visibility:** **Public** (so reviewers can open it).
6. Click **Create Space**.

## 3. Set the admin token (the console's password)

1. In the Space: **Settings** → scroll to **Variables and secrets** → **New secret**.
2. **Name:** `PRISM_ADMIN_TOKEN`. **Value:** a long random string, e.g. from a password generator
   (`prism-` followed by 24 random letters and numbers). **Save** it somewhere: reviewers need it.

Without this secret, the console uses the public default `prism-admin-dev`.

## 4. Add the two files

In the Space, open the **Files** tab:

1. **+ Add file → Create a new file**. Name: `Dockerfile`. Content: copy
   [deploy/huggingface/space/Dockerfile](../deploy/huggingface/space/Dockerfile) (it's one `FROM` line).
   Click **Commit new file to main**.
2. Click **README.md** → **edit** (pencil icon). Replace everything with the content of
   [deploy/huggingface/space/README.md](../deploy/huggingface/space/README.md), keeping the block between
   the `---` lines at the top: it tells Hugging Face to use Docker on port 7860. **Commit**.

The Space starts building (status **Building**, then **Running**, about 2–4 minutes). The **Logs** button
shows progress. Look for `[prism] starting gateway` and then `Started PrismApplication`.

## 5. Open it

- In the Space's **App** tab, or full-screen at **`https://<your-username>-prism-llm-gateway.hf.space`**.
- Enter the admin token from step 3 when the console asks for it.
- API check from your computer:

  ```bash
  curl -i https://<your-username>-prism-llm-gateway.hf.space/v1/chat/completions \
    -H "Authorization: Bearer prism-sk-search-1a2b3c" -H "Content-Type: application/json" \
    -d '{"model":"fast","messages":[{"role":"user","content":"hi"}]}'
  ```

Share with reviewers: the Space URL, the admin token, and [TRY_IT.md](TRY_IT.md) (with the `.hf.space`
URL as `BASE`).

## Good to know

- **Sleeping:** free Spaces go to sleep after a period without visitors. The next visit wakes the Space;
  it takes a minute or two to start.
- **Data resets** on every restart or wake-up (free Spaces have no persistent disk). The four demo keys
  are re-created automatically, so the demo always starts clean.
- **Live failover** (switching a mock provider off) isn't possible from outside the Space, because the
  mocks' control port is internal. Show it with Codespaces or local Docker, or in the demo video.
- **No paid APIs:** the Space runs on the mock providers, with the offline router and cache embeddings.
  Don't add an `OPENROUTER_API_KEY` secret to a public Space: anyone with a demo key could spend it.
- **Updating after a push to GitHub:** wait for the **Actions** build (green tick), then in the Space go to
  **Settings** → **Factory rebuild**.

## Troubleshooting

| Symptom | Fix |
|---|---|
| Build error mentioning `ghcr.io ... denied` | The image must be public: `github.com/Rachit3021?tab=packages` → **prism-llm-gatewa** → **Package settings** → **Change visibility → Public**. |
| Stuck on *Starting* / app doesn't load | Check README.md still has `sdk: docker` and `app_port: 7860` between the `---` lines. |
| Console says the token was rejected | The value must match the `PRISM_ADMIN_TOKEN` secret exactly; after changing a secret, **Restart** the Space. |
| *Runtime error* | Open **Logs** and send the last lines. The `[prism]` lines show which step failed. |
