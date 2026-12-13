# Deploying Prism on DigitalOcean (live demo for reviewers)

One small Droplet runs the whole stack (`docker-compose.demo.yml`): gateway + ops console, PostgreSQL
with pgvector, and the two mock providers. Time: about 20 minutes.

**Cost:** a **1 GB / 1 vCPU** Droplet (about $6/month, billed hourly; check current pricing). $5 of
credit covers roughly 3–4 weeks. Destroy the Droplet after grading to stop billing.

**How it fits in 1 GB:** the server never compiles Java. GitHub Actions builds the gateway image on every
push (`.github/workflows/docker-image.yml`) and publishes it to GitHub Container Registry; the Droplet
only downloads and runs it. Measured memory under load with the settings below: gateway ~400 MB,
PostgreSQL ~85 MB, both mocks ~35 MB, about 520 MB in total. A swap file adds a safety margin.

## 0. One-time: make the image public (on GitHub)

After the first push, GitHub Actions publishes the image (repo → **Actions** tab, wait for the green tick).
New packages are private, so make it downloadable without a login:

1. Open `https://github.com/Rachit3021?tab=packages` → click **prism-llm-gatewa**.
2. **Package settings** (right side) → **Danger Zone** → **Change visibility** → **Public** → confirm.

## 1. Create the Droplet

1. DigitalOcean → **Create → Droplets**.
2. **Region:** closest to you or your reviewers (e.g. Bangalore, BLR1).
3. **Image:** **OS** tab → **Ubuntu** → **24.04 (LTS) x64**.
4. **Size:** Basic → Regular → **1 GB RAM / 1 vCPU**.
5. **Authentication:** **Password** (set a strong one and keep it safe), or an SSH key.
6. **Hostname:** `prism-demo` → **Create Droplet**, then copy its IP address (e.g. `203.0.113.10`).

## 2. Connect and prepare the server

From PowerShell on your computer:

```bash
ssh root@203.0.113.10
```

Then, on the server:

```bash
# Docker (official installer, ~1 minute)
curl -fsSL https://get.docker.com | sh

# 2 GB swap file: safety margin for a 1 GB server
fallocate -l 2G /swapfile && chmod 600 /swapfile && mkswap /swapfile && swapon /swapfile
echo '/swapfile none swap sw 0 0' >> /etc/fstab
```

## 3. Get the project and set the secrets

```bash
git clone https://github.com/Rachit3021/prism-llm-gatewa.git prism
cd prism

cat > .env <<EOF
PRISM_ADMIN_TOKEN=$(openssl rand -hex 16)
PRISM_JAVA_OPTS=-Xmx300m -Xss512k -XX:MaxMetaspaceSize=128m -XX:+UseSerialGC -XX:ReservedCodeCacheSize=64m
EOF
chmod 600 .env
grep PRISM_ADMIN_TOKEN .env      # note this token: it unlocks the ops console
```

> Leave `OPENROUTER_API_KEY` out for a public demo: the demo keys are published in the README, so
> anyone with the URL can send requests. Without the key, everything runs on the free mock providers
> with the offline router and cache embeddings, and nothing can spend your money.

## 4. Start Prism

```bash
docker compose -f docker-compose.demo.yml pull
docker compose -f docker-compose.demo.yml up -d --no-build
docker compose -f docker-compose.demo.yml logs gateway | grep "Started PrismApplication"
```

If the last command prints nothing, wait 20 seconds and run it again. The containers restart
automatically after a crash or a reboot.

> `pull` fails with "denied" or "unauthorized"? The image is still private: do step 0.

## 5. Open the firewall

DigitalOcean → **Networking → Firewalls → Create Firewall**:

- Inbound rules: keep **SSH (22)**, add **Custom → TCP → 8080** (All IPv4, All IPv6).
- **Apply to Droplets** → select `prism-demo` → **Create Firewall**.

The mock providers' failure-injection ports (9001/9002) and the database are bound to the server itself
and are **not** reachable from the internet.

## 6. Check it and share it

- Console: `http://203.0.113.10:8080/`, then enter the admin token from step 3.
- API check from your own computer:
  `curl -i http://203.0.113.10:8080/v1/chat/completions -H "Authorization: Bearer prism-sk-search-1a2b3c" -H "Content-Type: application/json" -d '{"model":"fast","messages":[{"role":"user","content":"hi"}]}'`

Send reviewers the URL, the admin token and [TRY_IT.md](TRY_IT.md) (with the live URL as `BASE`).

**Live failover demo:** on the server, run
`curl -s -X POST http://localhost:9001/admin/config -d '{"mode":"down"}'`. Watch the console's
Providers page, then restore it with `'{"mode":"ok"}'`.

## 7. Updating after a push to GitHub

Wait for the Actions build to finish (green tick), then on the server:

```bash
cd prism && git pull
docker compose -f docker-compose.demo.yml pull && docker compose -f docker-compose.demo.yml up -d --no-build
```

## Troubleshooting

| Symptom | Fix |
|---|---|
| `pull` says denied/unauthorized | Make the package public (step 0). |
| Console says "Cannot reach the gateway" | `docker compose -f docker-compose.demo.yml ps`: all four services should be *Up*. Check `logs gateway`. |
| Page doesn't load at all | Firewall rule for TCP 8080 is missing (step 5), or you used `https://` instead of `http://`. |
| Gateway restarts repeatedly | `free -h`: swap should show 2.0G (step 2). Check `logs gateway` for the error. |

## Optional: HTTPS with a domain

Plain HTTP sends the admin token unencrypted, which is acceptable for a short demo. For HTTPS, point a
domain's A record at the Droplet, allow ports 80 and 443 in the firewall, and run Caddy (it obtains a
certificate automatically):

```bash
docker run -d --name caddy --restart unless-stopped --network host \
  -v caddy_data:/data caddy:2 caddy reverse-proxy --from prism.example.com --to localhost:8080
```

## Cleanup

DigitalOcean → Droplet → **Destroy**. This stops all billing for it.
