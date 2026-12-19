# Deployment

The live site is https://45-81-5-253.sslip.io, on a Contabo VPS (Ubuntu 24.04) that also runs n8n.

```mermaid
flowchart LR
    U[Browser] -->|HTTPS, login| C[Caddy]
    C -->|adds the API key| M[Mímir backend<br/>Docker, port 8080]
    M -->|Bearer token, private network| N[n8n]
    N --> G[Gemini]
    C --> N2[n8n editor<br/>its own name]
```

- **Caddy** gets the HTTPS certificate on its own, asks for the site login, refuses `/api` calls sent from other websites, and adds the backend's API key to every request it passes on. The browser never sees the key.
- **The Mímir backend** is the same Java app as `run.sh app serve`, built from `main` by the `Dockerfile`. Its port is not published: only Caddy can reach it, over Docker's private network.
- **n8n** runs the `n8n/mimir-farmer.workflow.json` workflow, which asks Gemini. The backend calls it at `http://n8n:5678/webhook/mimir-farmer` with a Bearer token, so that traffic never leaves the server.
- The address comes from **sslip.io**, a free service where `45-81-5-253.sslip.io` simply points at 45.81.5.253. A certificate needs a name, and this one costs nothing.

## Setting it up

`deploy/contabo-setup.sh` does everything on a fresh server: system updates, SSH by key only, a firewall that allows only 22, 80 and 443, fail2ban, the Docker build, and the Caddy site. The settings and secrets go in `/root/mimir.env` first; the script lists their names at the top and never holds their values.

```bash
ssh root@<ip> 'SITE_PASSWORD_HASH=<bcrypt hash> bash -s' < deploy/contabo-setup.sh
```

Then import the workflow into n8n, add the Gemini key there, and publish the workflow.

## Updating it after a merge

```bash
ssh root@<ip> 'cd /opt/mimir && git fetch -q --depth 1 origin main && git reset -q --hard origin/main \
  && docker build -q -t mimir-backend . && docker rm -f mimir-backend \
  && docker run -d --restart unless-stopped --name mimir-backend --network n8n_default --memory 1g \
     --env-file /root/mimir.env mimir-backend'
```

## Settings

| Variable | Meaning |
| --- | --- |
| `MIMIR_API_KEY` | Shared secret between Caddy and the backend. Required when `MIMIR_BIND` is not loopback. |
| `MIMIR_BIND` | Address to listen on: `0.0.0.0` inside a container, `127.0.0.1` by default. |
| `PORT` | Port to listen on, `8080`. |
| `MIMIR_WEBHOOK_URL`, `MIMIR_WEBHOOK_TOKEN`, `MIMIR_WEBHOOK_TIMEOUT_MS` | The n8n webhook (see `docs/WEBHOOK.md`). Without them the page's Gemini option falls back to the rules. |

## Checking it

| Check | Expected |
| --- | --- |
| Open the site without the login | 401 |
| `/api` call with `Origin: https://another.site` | 403 |
| Port 8080 or 5678 from outside | no answer |
| A 2-day, 2-zone season with "Ask Gemini instead" | every decision says `webhook` |

<details>
<summary><b>Earlier options: a Cloudflare Worker, and an Oracle Cloud VM</b></summary>

Before the Contabo server, the page ran as a Cloudflare Worker in front of a separately hosted backend. The `worker/` folder and `deploy/oracle-setup.sh` are kept, with their tests, in case the site moves. The original guide follows.

The page runs as a Cloudflare Worker. The Java simulation cannot run on a Worker, so it runs as a separate backend that the Worker calls.

```
browser  ->  Cloudflare Worker  ->  Java backend  ->  n8n webhook (optional)
             serves the page        runs the seasons   asks Gemini
             forwards /api/*
```

The browser only talks to the Worker. The Worker adds a secret key that the backend requires, limits request size and rate, and only passes on the settings the backend understands. Without the key the backend answers 401 to every `/api` call, and it refuses to listen beyond localhost unless a key is set.

## 1. Run the backend somewhere the Worker can reach

The backend is the same Java app as `.\run.ps1 app serve`, with two environment variables:

| Variable | Meaning |
| --- | --- |
| `MIMIR_API_KEY` | The shared secret. Make it long and random. Required when `MIMIR_BIND` is not loopback. |
| `MIMIR_BIND` | Address to listen on. `0.0.0.0` inside a container. Default `127.0.0.1`. |

With Docker (`Dockerfile` in this folder):

```powershell
docker build -t mimir-backend .
docker run -p 8080:8080 -e MIMIR_API_KEY=<the key> mimir-backend
```

To make a backend on your own computer reachable by the Worker without opening a port, use a Cloudflare Tunnel: `cloudflared tunnel --url http://localhost:8080` prints an `https://...trycloudflare.com` address. That address changes every time the tunnel restarts, so it suits a demo, not a permanent site. For a permanent site, host the container on any service that runs Docker and put its address in `BACKEND_URL`.

### Oracle Cloud free VM

`deploy/oracle-setup.sh` does all of step 1 on a fresh Ubuntu 22.04 VM. Fill in the four values at the top, paste it into the "cloud-init script" box under the VM's Advanced options, and create the VM. It installs Docker, builds the backend from your public repo, starts it with the key, and puts Caddy in front for free HTTPS at `https://<ip-with-dashes>.sslip.io`. The last line of `/var/log/mimir-setup.log` on the VM is `MIMIR READY: https://...`.

Two things the script cannot do for you, in the Oracle console: add ingress rules for TCP 80 and 443 to the VM's subnet security list, and read the VM's public IP. Use the VM shape `VM.Standard.E2.1.Micro` (Always Free).

## 2. Deploy the Worker

```powershell
cd worker
npm install
npx wrangler login
npx wrangler deploy
npx wrangler secret put BACKEND_URL    # e.g. https://mimir-api.example.com  (no trailing path)
npx wrangler secret put BACKEND_KEY    # the same value as MIMIR_API_KEY
```

`wrangler deploy` prints the site address (`https://mimir-showcase.<your-subdomain>.workers.dev`). Until both secrets are set, `/api` answers 503 and the page shows a server error.

Local test of the whole chain: copy `worker/.dev.vars.example` to `worker/.dev.vars`, fill it in, start the backend with the same key, then `npx wrangler dev`.

## 3. Letting the site use n8n (optional)

Run the backend with `MIMIR_WEBHOOK_URL` and `MIMIR_WEBHOOK_TOKEN` (see `docs/WEBHOOK.md`), then set `ALLOW_WEBHOOK` to `"1"` in `worker/wrangler.jsonc` and redeploy. The page's webhook box then works, limited to 120 zone-days per run. Leave it at `"0"` if you do not want visitors to trigger Gemini calls.

## Limits to know about

- Anyone with the link can run simulations, limited to 30 calls a minute per visitor address. Put the site behind Cloudflare Access if it should be private.
- The Worker allows 28 seconds per backend call. The default 60-day, 4-zone season takes about a second.

</details>
