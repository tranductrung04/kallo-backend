#!/usr/bin/env bash
set -euo pipefail

# Idempotent VM bootstrap script for kallo-backend on Ubuntu 24.04.
# Reads DEPLOY_USER, APP_DIR, API_DOMAIN, STORAGE_DOMAIN, CERTBOT_EMAIL from ENV_FILE (default: .env)
# or from environment variables.
# Usage:
#   sudo bash scripts/setup-vm.sh
#   sudo ENV_FILE=/path/to/.env bash scripts/setup-vm.sh

if [ "${EUID:-$(id -u)}" -ne 0 ]; then
  echo "Please run as root (e.g. sudo bash $0)"
  exit 1
fi

ENV_FILE="${ENV_FILE:-.env}"
read_env_var() {
  local key="$1"
  [ -f "$ENV_FILE" ] || return 0
  grep -E "^${key}=" "$ENV_FILE" | head -n1 | cut -d'=' -f2- | tr -d '\r"' || true
}

DEPLOY_USER="${DEPLOY_USER:-$(read_env_var DEPLOY_USER)}"
APP_DIR="${APP_DIR:-$(read_env_var APP_DIR)}"
API_DOMAIN="${API_DOMAIN:-$(read_env_var API_DOMAIN)}"
STORAGE_DOMAIN="${STORAGE_DOMAIN:-$(read_env_var STORAGE_DOMAIN)}"
CERTBOT_EMAIL="${CERTBOT_EMAIL:-$(read_env_var CERTBOT_EMAIL)}"

: "${DEPLOY_USER:?DEPLOY_USER must be set in environment or $ENV_FILE}"
: "${APP_DIR:?APP_DIR must be set in environment or $ENV_FILE}"
: "${API_DOMAIN:?API_DOMAIN must be set in environment or $ENV_FILE}"
: "${STORAGE_DOMAIN:?STORAGE_DOMAIN must be set in environment or $ENV_FILE}"
CERTBOT_EMAIL="${CERTBOT_EMAIL:-}"
SKIP_SSL="${SKIP_SSL:-false}"

UPSTREAM_FILE="/etc/nginx/conf.d/kallo-upstream.inc"

echo "==> 1. Installing Nginx, Certbot, and utilities..."
apt-get update -y
apt-get install -y nginx certbot python3-certbot-nginx curl

if ! command -v docker >/dev/null 2>&1; then
  echo "WARNING: Docker is not installed yet. Install Docker + Compose plugin before deploying."
fi

echo "==> 2. Preparing app directory: ${APP_DIR}..."
mkdir -p "$APP_DIR"
chown -R "${DEPLOY_USER}:${DEPLOY_USER}" "$APP_DIR"

echo "==> 3. Configuring Nginx upstream (${UPSTREAM_FILE})..."
if [ ! -f "$UPSTREAM_FILE" ]; then
  echo "server 127.0.0.1:8081;" > "$UPSTREAM_FILE"
fi

echo "==> 4. Configuring Nginx virtual hosts..."
cat > "/etc/nginx/sites-available/${API_DOMAIN}" <<EOF
upstream kallo_backend {
    include ${UPSTREAM_FILE};
}

server {
    listen 80;
    server_name ${API_DOMAIN};

    client_max_body_size 5M;

    location / {
        proxy_pass http://kallo_backend;
        proxy_set_header Host \$host;
        proxy_set_header X-Real-IP \$remote_addr;
        proxy_set_header X-Forwarded-For \$proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto \$scheme;

        proxy_http_version 1.1;
        proxy_set_header Upgrade \$http_upgrade;
        proxy_set_header Connection "upgrade";
        proxy_buffering off;
        proxy_read_timeout 120s;
    }
}
EOF

cat > "/etc/nginx/sites-available/${STORAGE_DOMAIN}" <<EOF
server {
    listen 80;
    server_name ${STORAGE_DOMAIN};

    client_max_body_size 10M;

    location / {
        proxy_pass http://127.0.0.1:9000;
        proxy_set_header Host \$http_host;
        proxy_set_header X-Real-IP \$remote_addr;
        proxy_set_header X-Forwarded-For \$proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto \$scheme;
        proxy_buffering off;
    }
}
EOF

ln -sf "/etc/nginx/sites-available/${API_DOMAIN}" "/etc/nginx/sites-enabled/${API_DOMAIN}"
ln -sf "/etc/nginx/sites-available/${STORAGE_DOMAIN}" "/etc/nginx/sites-enabled/${STORAGE_DOMAIN}"

nginx -t
systemctl enable nginx
systemctl reload nginx

echo "==> 5. Configuring passwordless sudo for Blue-Green Nginx reload..."
cat > /etc/sudoers.d/kallo-deploy <<EOF
${DEPLOY_USER} ALL=(ALL) NOPASSWD: /usr/bin/tee ${UPSTREAM_FILE}, /usr/sbin/nginx -t, /bin/systemctl reload nginx
EOF
chmod 440 /etc/sudoers.d/kallo-deploy

if [ "$SKIP_SSL" != "true" ]; then
  if [ -n "$CERTBOT_EMAIL" ]; then
    echo "==> 6. Issuing SSL certificates via Certbot..."
    certbot --nginx --non-interactive --agree-tos -m "$CERTBOT_EMAIL" \
      -d "$API_DOMAIN" -d "$STORAGE_DOMAIN" --redirect
  else
    echo "==> 6. Skipping Certbot (CERTBOT_EMAIL not set). Run manually after DNS propagation:"
    echo "    sudo certbot --nginx -d ${API_DOMAIN} -d ${STORAGE_DOMAIN}"
  fi
fi

echo "==> Done! Next steps:"
echo "  1. Copy .env, docker-compose-prod.yml, and firebase-service-account.json into ${APP_DIR}"
echo "  2. Run: chmod 644 ${APP_DIR}/firebase-service-account.json"
echo "  3. Trigger GitHub Actions deploy"
