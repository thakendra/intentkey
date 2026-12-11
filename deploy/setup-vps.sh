#!/usr/bin/env bash
# One-time server setup for the IntentKey API on Ubuntu/Debian. Run as root:
#   bash setup-vps.sh srv2228875.hstgr.cloud
# Safe to run again: it keeps existing secrets and settings.
set -euo pipefail
DOMAIN="${1:?usage: setup-vps.sh <domain>}"
HERE="$(cd "$(dirname "$0")" && pwd)"
export DEBIAN_FRONTEND=noninteractive

apt-get update -y
apt-get install -y curl ca-certificates gnupg ufw openssl debian-keyring debian-archive-keyring apt-transport-https

# Node.js 22 (the API needs 22 or newer).
if ! command -v node >/dev/null || [ "$(node -p 'process.versions.node.split(".")[0]')" -lt 22 ]; then
  curl -fsSL https://deb.nodesource.com/setup_22.x | bash -
  apt-get install -y nodejs
fi

# Caddy: HTTPS with an automatic Let's Encrypt certificate.
if ! command -v caddy >/dev/null; then
  curl -1sLf 'https://dl.cloudsmith.io/public/caddy/stable/gpg.key' | gpg --dearmor --yes -o /usr/share/keyrings/caddy-stable-archive-keyring.gpg
  curl -1sLf 'https://dl.cloudsmith.io/public/caddy/stable/debian.deb.txt' > /etc/apt/sources.list.d/caddy-stable.list
  apt-get update -y
  apt-get install -y caddy
fi

# A locked-down user that runs the API.
id intentkey >/dev/null 2>&1 || useradd --system --home /opt/intentkey --shell /usr/sbin/nologin intentkey
mkdir -p /opt/intentkey/backend/data /etc/intentkey
chown -R intentkey:intentkey /opt/intentkey/backend/data

# Settings and secrets. Created once; never overwritten.
if [ ! -f /etc/intentkey/intentkey.env ]; then
  cat > /etc/intentkey/intentkey.env <<EOF
NODE_ENV=production
PORT=8787
MODEL_PROVIDER=gemini
TRUST_PROXY=true
METRICS_FILE=/opt/intentkey/backend/data/metrics.json
INSTALL_TOKEN_SECRET=$(openssl rand -hex 32)
METRICS_ADMIN_KEY=$(openssl rand -hex 24)
FREE_DAILY_ACTIONS=30
PLUS_DAILY_ACTIONS=500
EOF
fi
chown root:root /etc/intentkey/intentkey.env
chmod 600 /etc/intentkey/intentkey.env

install -m 644 "$HERE/intentkey.service" /etc/systemd/system/intentkey.service
install -m 755 "$HERE/intentkey-set-gemini-key" /usr/local/bin/intentkey-set-gemini-key
sed "s/__DOMAIN__/$DOMAIN/" "$HERE/Caddyfile" > /etc/caddy/Caddyfile

# Firewall: only SSH and web traffic reach the server.
ufw allow OpenSSH
ufw allow 80/tcp
ufw allow 443/tcp
ufw --force enable

systemctl daemon-reload
systemctl enable intentkey
systemctl enable caddy
systemctl restart caddy
echo "Server ready. Next: deploy the code, then run intentkey-set-gemini-key."
