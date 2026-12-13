# Deploying Prism on DigitalOcean (live demo for reviewers)

One Droplet runs the whole stack (`docker-compose.demo.yml`): gateway + ops console, PostgreSQL with
pgvector, and the two mock providers. Time: about 15 minutes. Cost: about $12/month for a 2 GB Droplet
(check current DigitalOcean pricing). Destroy it after grading to stop billing.

## 1. Create the Droplet

1. DigitalOcean → **Create → Droplets**.
2. **Image:** *Marketplace* tab → **Docker on Ubuntu** (Docker and Compose preinstalled).
3. **Size:** Basic, Regular, **2 GB RAM / 1 vCPU**. Java needs the memory; 1 GB is too small to build.
4. **Region:** closest to your reviewers.
5. **Authentication:** SSH key (recommended) or a strong root password.
6. **Create Droplet** and copy its public IP address (e.g. `203.0.113.10`).

## 2. Get the code onto the server

```bash
ssh root@203.0.113.10
git clone https://github.com/Rachit3021/prism-llm-gatewa.git prism
cd prism
```

## 3. Set the secrets (on the server only, never in git)

```bash
cat > .env <<EOF
PRISM_ADMIN_TOKEN=$(openssl rand -hex 16)
# Optional: enables the LLM routing judge + real embeddings. Set a low credit limit on OpenRouter first.
# OPENROUTER_API_KEY=sk-or-...
EOF
chmod 600 .env
grep PRISM_ADMIN_TOKEN .env      # note this token: reviewers need it for the console
```

> **Spending:** the demo keys are public (they are in the README), so anyone with the URL can send
> requests. Against the mock providers this costs nothing. If you add an OpenRouter key, only the
> `auto` routing judge and cache embeddings use it. Still, set a small credit limit on your OpenRouter
> account, or leave the key out: the demo is complete without it.

## 4. Start it

```bash
docker compose -f docker-compose.demo.yml up -d --build      # first build ~3-5 minutes
docker compose -f docker-compose.demo.yml logs -f gateway    # wait for "Started PrismApplication", then Ctrl+C
```

The containers restart automatically after a crash or a Droplet reboot.

## 5. Open the firewall

DigitalOcean → **Networking → Firewalls → Create Firewall**:

- Inbound: **SSH (22)** from your IP, and **Custom TCP 8080** from all IPv4/IPv6.
- Apply it to the Droplet.

The mock providers' failure-injection ports (9001/9002) and the database are bound to the server
itself and are **not** reachable from the internet.

## 6. Check it and share it

- Console: `http://203.0.113.10:8080/`, then enter the admin token from step 3.
- API: `curl http://203.0.113.10:8080/v1/chat/completions -H "Authorization: Bearer prism-sk-search-1a2b3c" -H "Content-Type: application/json" -d '{"model":"fast","messages":[{"role":"user","content":"hi"}]}' -i`

Send reviewers the URL, the admin token and [TRY_IT.md](TRY_IT.md) (use the live URL as `BASE`).

**Live failover demo:** SSH into the Droplet and run
`curl -s -X POST http://localhost:9001/admin/config -d '{"mode":"down"}'`. Watch the console's
Providers page, then restore it with `{"mode":"ok"}`.

## 7. Updating after a push to GitHub

```bash
ssh root@203.0.113.10
cd prism && git pull && docker compose -f docker-compose.demo.yml up -d --build
```

## Optional: HTTPS with a domain

Plain HTTP sends the admin token unencrypted, which is acceptable for a short demo. For HTTPS, point a
domain's A record at the Droplet, open ports 80 and 443 in the firewall, and run Caddy in front of the
gateway (it obtains a certificate automatically):

```bash
docker run -d --name caddy --restart unless-stopped --network host \
  -v caddy_data:/data caddy:2 caddy reverse-proxy --from prism.example.com --to localhost:8080
```

Then share `https://prism.example.com`, and remove 8080 from the firewall so only HTTPS is public.

## Cleanup

DigitalOcean → Droplet → **Destroy**. This stops all billing for it.
