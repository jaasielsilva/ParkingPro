#!/usr/bin/env bash
# Instala ou atualiza o ParkingPro no VPS. Rodar como root. Pode ser repetido.
set -euo pipefail
cd "$(dirname "$0")/../.."
HOST=parkingpro.erpcorporativo.cloud
COMPOSE=(docker compose -p parkingpro --project-directory . -f docker-compose.yml -f deploy/vps/docker-compose.vps.yml)

if [ ! -f .env ]; then
  echo "Gerando .env com segredos novos (guarde uma copia: sem MFA_ENCRYPTION_KEY o MFA e perdido)."
  (
    umask 077
    cat > .env <<EOF
DB_NAME=parkingpro
DB_PASSWORD=Db!$(openssl rand -hex 16)
APP_DB_USER=app_runtime
APP_DB_PASSWORD=App$(openssl rand -hex 16)
DB_TRUST_SERVER_CERT=true
JWT_SECRET=$(openssl rand -hex 48)
MFA_ENCRYPTION_KEY=$(openssl rand -base64 32)
APP_BASE_URL=https://$HOST
CORS_ALLOWED_ORIGINS=https://$HOST
REGISTRATION_ENABLED=false
COOKIE_SECURE=true
SWAGGER_ENABLED=false
APP_DEMO_ENABLED=false
MAIL_FROM=no-reply@erpcorporativo.cloud
EOF
  )
fi

# Chave que cifra a chave de API do Asaas (ADR 0011). Entra tambem num .env que ja existia. Guarde uma copia: sem ela,
# cada conta precisa colar a chave do Asaas de novo.
if ! grep -q '^ASAAS_ENCRYPTION_KEY=' .env; then
  printf '\nASAAS_ENCRYPTION_KEY=%s\n' "$(openssl rand -base64 32)" >> .env
fi

"${COMPOSE[@]}" up -d --build --remove-orphans

# Site do nginx do servidor. Se a configuracao nao passar no teste, desfaz: o nginx atende outros sistemas.
if [ ! -f /etc/nginx/sites-available/parkingpro ]; then
  cp deploy/vps/nginx-host.conf /etc/nginx/sites-available/parkingpro
  ln -sf /etc/nginx/sites-available/parkingpro /etc/nginx/sites-enabled/parkingpro
  if ! nginx -t; then
    rm -f /etc/nginx/sites-enabled/parkingpro /etc/nginx/sites-available/parkingpro
    exit 1
  fi
  systemctl reload nginx
fi
# So pede o certificado se ainda nao houver (usa a conta do certbot ja existente no servidor).
[ -d "/etc/letsencrypt/live/$HOST" ] || certbot --nginx -d "$HOST" --redirect --non-interactive

# Backup diario as 03:30.
cp deploy/vps/parkingpro-backup.service deploy/vps/parkingpro-backup.timer /etc/systemd/system/
systemctl daemon-reload
systemctl enable --now parkingpro-backup.timer

# Espera o backend responder (401 sem login = no ar).
for i in $(seq 1 60); do
  [ "$(curl -s -o /dev/null -w '%{http_code}' http://127.0.0.1:3030/api/v1/clientes)" = 401 ] && break
  [ "$i" = 60 ] && { echo "o backend nao subiu"; "${COMPOSE[@]}" logs --tail 80 backend db-scripts; exit 1; }
  sleep 3
done
"${COMPOSE[@]}" ps
