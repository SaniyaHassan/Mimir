#!/bin/bash
# Sets up the live Mímir site on an Ubuntu 24.04 VPS that runs Contabo's n8n image
# (Docker, with n8n and Caddy in /opt/n8n). Run as root:
#
#   ssh root@<ip> 'SITE_PASSWORD_HASH=<bcrypt hash> bash -s' < deploy/contabo-setup.sh
#
# Before running, put the settings in /root/mimir.env (chmod 600). Names only here, never values:
#   MIMIR_API_KEY=<long random string>      required; Caddy adds it to every /api call
#   MIMIR_BIND=0.0.0.0
#   PORT=8080
#   MIMIR_WEBHOOK_URL=http://n8n:5678/webhook/mimir-farmer   optional, for Gemini
#   MIMIR_WEBHOOK_TOKEN=<token the n8n workflow checks>       optional
#   MIMIR_WEBHOOK_TIMEOUT_MS=30000                            optional
# SITE_PASSWORD_HASH is the bcrypt hash of the site password for user "mimir"
# (make one with: htpasswd -nB mimir). Leave it out to publish the site without a login.
#
# Ends with: MIMIR READY: https://<ip-with-dashes>.sslip.io
set -euo pipefail
export DEBIAN_FRONTEND=noninteractive
REPO_URL="https://github.com/SaniyaHassan/Mimir.git"
BRANCH="main"
ENV_FILE=/root/mimir.env

[ -f "$ENV_FILE" ] || { echo "SETUP STOPPED: $ENV_FILE is missing"; exit 1; }
chmod 600 "$ENV_FILE"
API_KEY=$(grep '^MIMIR_API_KEY=' "$ENV_FILE" | cut -d= -f2-)
[ -n "$API_KEY" ] || { echo "SETUP STOPPED: MIMIR_API_KEY is not set in $ENV_FILE"; exit 1; }

echo "== 1. updates"
apt-get update -y
apt-get -y -o Dpkg::Options::=--force-confold upgrade
apt-get install -y unattended-upgrades fail2ban ufw git curl   # Docker comes with the n8n image
dpkg-reconfigure -f noninteractive unattended-upgrades

echo "== 2. ssh: keys only"
cat > /etc/ssh/sshd_config.d/00-lockdown.conf <<'C'
PasswordAuthentication no
KbdInteractiveAuthentication no
PermitRootLogin prohibit-password
AuthorizedKeysFile .ssh/authorized_keys
MaxAuthTries 3
C
sshd -t && systemctl reload ssh

echo "== 3. firewall: 22, 80, 443 only"
ufw default deny incoming
ufw default allow outgoing
ufw allow 22/tcp
ufw allow 80/tcp
ufw allow 443/tcp
ufw --force enable
systemctl enable --now fail2ban

echo "== 4. build Mímir from $BRANCH"
systemctl enable --now docker
rm -rf /opt/mimir
git clone --depth 1 --branch "$BRANCH" "$REPO_URL" /opt/mimir
docker build -t mimir-backend /opt/mimir

echo "== 5. run the backend on n8n's network; its port is not published"
docker rm -f mimir-backend 2>/dev/null || true
docker run -d --restart unless-stopped --name mimir-backend --network n8n_default --memory 1g \
  --env-file "$ENV_FILE" mimir-backend

echo "== 6. add the site to n8n's Caddy"
IP=$(curl -fsS https://api.ipify.org || curl -fsS https://ifconfig.me)
HOST="$(echo "$IP" | tr . -).sslip.io"
CF=/opt/n8n/Caddyfile
cp -n "$CF" "$CF.before-mimir"
chmod 600 "$CF"
if ! grep -q "$HOST" "$CF"; then
  LOGIN=""
  if [ -n "${SITE_PASSWORD_HASH:-}" ]; then
    LOGIN="  basic_auth {
    mimir $SITE_PASSWORD_HASH
  }"
  fi
  cat >> "$CF" <<CADDY

$HOST {
  encode zstd gzip
$LOGIN
  @foreign {
    header Origin *
    not header Origin https://$HOST
  }
  respond @foreign "requests from other sites are refused" 403
  reverse_proxy mimir-backend:8080 {
    header_up -Origin
    header_up X-Mimir-Key "$API_KEY"
  }
}
CADDY
fi
docker exec n8n-caddy-1 caddy validate --config /etc/caddy/Caddyfile --adapter caddyfile
docker exec n8n-caddy-1 caddy reload --config /etc/caddy/Caddyfile --adapter caddyfile

echo "MIMIR READY: https://$HOST"
