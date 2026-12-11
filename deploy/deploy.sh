#!/usr/bin/env bash
# Copies the backend to the server, builds it and restarts the API.
#   bash deploy/deploy.sh                # code only
#   bash deploy/deploy.sh --setup        # first time: also installs Node, Caddy, the service
# Needs SSH key access as root (see deploy/README.md).
set -euo pipefail
HOST="${INTENTKEY_HOST:-root@srv2228875.hstgr.cloud}"
DOMAIN="${HOST#*@}"
SSH_OPTS=(-o BatchMode=yes -o StrictHostKeyChecking=accept-new)
[ -n "${INTENTKEY_SSH_KEY:-}" ] && SSH_OPTS+=(-i "$INTENTKEY_SSH_KEY")
ROOT="$(cd "$(dirname "$0")/.." && pwd)"

if [ "${1:-}" = "--setup" ]; then
  tar -C "$ROOT/deploy" -czf - setup-vps.sh intentkey.service nginx-intentkey.conf intentkey-set-gemini-key \
    | ssh "${SSH_OPTS[@]}" "$HOST" "rm -rf /root/intentkey-deploy && mkdir -p /root/intentkey-deploy && tar -xzf - -C /root/intentkey-deploy && bash /root/intentkey-deploy/setup-vps.sh '$DOMAIN'"
fi

tar -C "$ROOT/backend" --exclude=node_modules --exclude=.env --exclude=data --exclude=dist -czf - . \
  | ssh "${SSH_OPTS[@]}" "$HOST" '
    set -e
    mkdir -p /opt/intentkey/backend
    tar -xzf - -C /opt/intentkey/backend
    cd /opt/intentkey/backend
    npm ci --no-audit --no-fund
    npm run build
    npm prune --omit=dev --no-audit --no-fund
    mkdir -p data && chown -R intentkey:intentkey data
    if grep -q "^GEMINI_API_KEY=." /etc/intentkey/intentkey.env; then
      systemctl restart intentkey
      sleep 2
      systemctl is-active intentkey
    else
      echo "Code deployed. Set the Gemini key: intentkey-set-gemini-key"
    fi'
