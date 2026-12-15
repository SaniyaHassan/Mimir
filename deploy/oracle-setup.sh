#!/bin/bash
# First-boot setup for the Mimir backend on a fresh Ubuntu 22.04 VM (made for Oracle Cloud's free tier).
# Paste it into the "cloud-init script" box when creating the VM, after filling in the values below.
# It installs Docker, builds the backend from the repo (public, or private with a read-only token), starts it, and puts Caddy in front for free HTTPS.
# When it finishes, the last line of /var/log/mimir-setup.log is: MIMIR READY: https://<address>
#
# Do not commit a copy with real values filled in.

REPO_URL="__REPO_URL__"            # Git URL of this project, https form
GITHUB_TOKEN="__GITHUB_TOKEN__"    # read-only token if the repo is private, or leave empty for a public repo
API_KEY="__API_KEY__"              # shared secret: the same value goes into the Worker secret BACKEND_KEY
WEBHOOK_URL="__WEBHOOK_URL__"      # n8n webhook address, or leave empty to use the rules only
WEBHOOK_TOKEN="__WEBHOOK_TOKEN__"  # token the n8n webhook expects, or leave empty

set -eu
exec > >(tee -a /var/log/mimir-setup.log) 2>&1

# Stop early, with a clear message, if a value above was never filled in.
for v in "$REPO_URL" "$GITHUB_TOKEN" "$API_KEY" "$WEBHOOK_URL" "$WEBHOOK_TOKEN"; do
  case "$v" in
    __*__) echo "SETUP STOPPED: a placeholder such as $v was not replaced at the top of the script"; exit 1;;
  esac
done
export DEBIAN_FRONTEND=noninteractive

# 1 GB of memory is tight for compiling Java, so add swap first.
if ! swapon --show | grep -q /swapfile; then
  fallocate -l 2G /swapfile
  chmod 600 /swapfile
  mkswap /swapfile
  swapon /swapfile
  echo '/swapfile none swap sw 0 0' >> /etc/fstab
fi

apt-get update -y
apt-get install -y docker.io git curl iptables-persistent
systemctl enable --now docker

# Oracle's Ubuntu image rejects inbound traffic with its own firewall rules, so open the web ports there too.
iptables -I INPUT 1 -p tcp --dport 80 -j ACCEPT
iptables -I INPUT 1 -p tcp --dport 443 -j ACCEPT
netfilter-persistent save

# The token goes in a request header, never in the URL, so it is not stored in /opt/mimir/.git/config or the log.
rm -rf /opt/mimir
if [ -n "$GITHUB_TOKEN" ]; then
  AUTH=$(printf 'x-access-token:%s' "$GITHUB_TOKEN" | base64 -w0)
  git -c http.extraHeader="Authorization: Basic $AUTH" clone --depth 1 "$REPO_URL" /opt/mimir
else
  git clone --depth 1 "$REPO_URL" /opt/mimir
fi
docker build -t mimir-backend /opt/mimir

docker network create mimir 2>/dev/null || true
docker rm -f mimir-backend caddy 2>/dev/null || true

ENVS="-e MIMIR_API_KEY=$API_KEY"
if [ -n "$WEBHOOK_URL" ]; then
  ENVS="$ENVS -e MIMIR_WEBHOOK_URL=$WEBHOOK_URL -e MIMIR_WEBHOOK_TOKEN=$WEBHOOK_TOKEN"
fi
# shellcheck disable=SC2086
docker run -d --restart unless-stopped --name mimir-backend --network mimir --memory 450m $ENVS mimir-backend

# The Worker needs a name with HTTPS, not a bare address, so use <ip-with-dashes>.sslip.io.
IP=$(curl -fsS https://api.ipify.org || curl -fsS https://ifconfig.me)
HOST="$(echo "$IP" | tr . -).sslip.io"
mkdir -p /opt/caddy
cat > /opt/caddy/Caddyfile <<CADDY
$HOST {
  reverse_proxy mimir-backend:8080
}
CADDY
docker run -d --restart unless-stopped --name caddy --network mimir -p 80:80 -p 443:443 \
  -v /opt/caddy/Caddyfile:/etc/caddy/Caddyfile -v caddy_data:/data caddy:2

echo "MIMIR READY: https://$HOST"
