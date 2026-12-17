# Putting the showcase on Cloudflare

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
