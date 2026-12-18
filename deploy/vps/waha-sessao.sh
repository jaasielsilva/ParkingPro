#!/usr/bin/env bash
# Cria (ou recria) a sessao "default" no WAHA apontando o webhook para o backend. Rode depois de
# configurar-waha.sh e de gerar o token na tela Atendimento. O token e digitado sem aparecer na tela.
set -euo pipefail
cd "$(dirname "$0")/../.."
KEY=$(grep '^WAHA_API_KEY=' .env | cut -d= -f2-)
[ -n "$KEY" ] || { echo "WAHA_API_KEY ausente: rode configurar-waha.sh antes"; exit 1; }
read -rsp "Token do webhook (da tela Atendimento): " TOKEN; echo
[[ "$TOKEN" =~ ^[A-Za-z0-9_-]{16,200}$ ]] || { echo "token invalido (so letras, numeros, - e _)"; exit 1; }
URL="http://backend:8080/api/v1/atendimento/webhook/waha"
API=http://127.0.0.1:3040

# Segredos vao por arquivo temporario/descritor, nunca na linha de comando.
corpo=$(printf '{"name":"default","start":true,"config":{"webhooks":[{"url":"%s","events":["message"],"customHeaders":[{"name":"X-Webhook-Token","value":"%s"}]}]}}' "$URL" "$TOKEN")
curl -sS -o /dev/null -X DELETE "$API/api/sessions/default" -K <(printf 'header = "X-Api-Key: %s"\n' "$KEY") || true
codigo=$(curl -sS -o /tmp/waha-sessao.out -w '%{http_code}' -X POST "$API/api/sessions" \
  -H 'Content-Type: application/json' -K <(printf 'header = "X-Api-Key: %s"\n' "$KEY") --data-binary @<(printf '%s' "$corpo"))
if [[ "$codigo" =~ ^2 ]]; then
  echo "Sessao criada. Abra o painel do WAHA (tunel SSH, veja configurar-waha.sh) e escaneie o QR."
else
  echo "WAHA recusou (HTTP $codigo):"; head -c 400 /tmp/waha-sessao.out; echo; exit 1
fi
rm -f /tmp/waha-sessao.out
