#!/usr/bin/env bash
# One-time server setup for the IntentKey API on a server that already runs nginx with a
# Let's Encrypt certificate for DOMAIN (shared with other sites). Run as root:
#   bash setup-vps.sh srv2228875.hstgr.cloud
# It adds its own nginx site on port 8443 and never edits other sites or the firewall.
# Safe to run again: it keeps existing secrets and settings.
set -euo pipefail
DOMAIN="${1:?usage: setup-vps.sh <domain>}"
HERE="$(cd "$(dirname "$0")" && pwd)"
export DEBIAN_FRONTEND=noninteractive

# Node.js 22 or newer.
if ! command -v node >/dev/null || [ "$(node -p 'process.versions.node.split(".")[0]')" -lt 22 ]; then
  curl -fsSL https://deb.nodesource.com/setup_22.x | bash -
  apt-get install -y nodejs
fi
command -v nginx >/dev/null || { apt-get update -y; apt-get install -y nginx; }
[ -f "/etc/letsencrypt/live/$DOMAIN/fullchain.pem" ] || { echo "No certificate for $DOMAIN in /etc/letsencrypt/live."; exit 1; }

# A locked-down user that runs the API.
id intentkey >/dev/null 2>&1 || useradd --system --home /opt/intentkey --shell /usr/sbin/nologin intentkey
mkdir -p /opt/intentkey/backend/data /etc/intentkey
chown -R intentkey:intentkey /opt/intentkey/backend/data

# Settings and secrets. Created once; never overwritten.
if [ ! -f /etc/intentkey/intentkey.env ]; then
  cat > /etc/intentkey/intentkey.env <<EOF
NODE_ENV=production
HOST=127.0.0.1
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
sed "s/__DOMAIN__/$DOMAIN/g" "$HERE/nginx-intentkey.conf" > /etc/nginx/sites-available/intentkey
ln -sf /etc/nginx/sites-available/intentkey /etc/nginx/sites-enabled/intentkey

# Check the whole nginx config before reloading, so a mistake never takes other sites down.
if nginx -t; then
  systemctl reload nginx
else
  rm -f /etc/nginx/sites-enabled/intentkey
  echo "nginx config check failed; IntentKey site not enabled."
  exit 1
fi

# Reload nginx after certificate renewals so port 8443 picks up the new certificate.
mkdir -p /etc/letsencrypt/renewal-hooks/deploy
cat > /etc/letsencrypt/renewal-hooks/deploy/reload-nginx.sh <<'EOF'
#!/bin/sh
systemctl reload nginx
EOF
chmod 755 /etc/letsencrypt/renewal-hooks/deploy/reload-nginx.sh

systemctl daemon-reload
systemctl enable intentkey
echo "Server ready. Next: deploy the code, then run intentkey-set-gemini-key."
