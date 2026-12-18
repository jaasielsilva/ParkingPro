#!/usr/bin/env bash
# Liga o WAHA (WhatsApp nao oficial) no servidor, so para piloto com numero descartavel.
# Rode no proprio servidor: bash deploy/vps/configurar-waha.sh   (desligar: ... desligar)
set -euo pipefail
cd "$(dirname "$0")/../.."
COMPOSE=(docker compose -p parkingpro --project-directory . -f docker-compose.yml -f deploy/vps/docker-compose.vps.yml)
[ -f .env ] || { echo "sem .env: rode install.sh antes"; exit 1; }

if [ "${1:-}" = "desligar" ]; then
  sed -i '/^WAHA_/d;/^COMPOSE_PROFILES=/d' .env
  "${COMPOSE[@]}" --profile waha stop waha || true
  "${COMPOSE[@]}" up -d --no-deps backend
  echo "WAHA desligado (a sessao do WhatsApp fica guardada no volume waha_sessions)."
  exit 0
fi

umask 077
if ! grep -q '^WAHA_API_KEY=' .env; then
  # Segredos novos so na primeira vez; rodar de novo nao desconecta a sessao.
  printf 'WAHA_API_KEY=%s\nWAHA_DASHBOARD_USER=admin\nWAHA_DASHBOARD_PASSWORD=%s\n' \
    "$(openssl rand -hex 24)" "$(openssl rand -hex 12)" >> .env
fi
sed -i '/^WAHA_ENABLED=/d;/^WAHA_BASE_URL=/d;/^COMPOSE_PROFILES=/d' .env
printf 'WAHA_ENABLED=true\nWAHA_BASE_URL=http://waha:3000\nCOMPOSE_PROFILES=waha\n' >> .env

"${COMPOSE[@]}" up -d waha
# O backend precisa reiniciar para ler WAHA_ENABLED/WAHA_API_KEY.
"${COMPOSE[@]}" up -d --no-deps backend

cat <<MSG

WAHA no ar. Proximos passos:
 1. Na tela Atendimento do ParkingPro (como ADMIN) > Canal do WhatsApp: canal WAHA, sessao "default",
    numero de teste, ligar o assistente e salvar.
 2. No cartao "Numero do WhatsApp": Conectar numero. O QR aparece na propria tela; escaneie com o numero
    descartavel (WhatsApp > Aparelhos conectados). O token do webhook e criado sozinho.
 Alternativa manual (so se a tela nao servir): bash deploy/vps/waha-sessao.sh e o painel do WAHA por tunel SSH:
    ssh -L 3040:127.0.0.1:3040 root@187.77.245.121  ->  http://localhost:3040/dashboard
    (usuario e senha: WAHA_DASHBOARD_USER e WAHA_DASHBOARD_PASSWORD no .env do servidor).
MSG
