#!/usr/bin/env bash
# Configura o envio real de e-mail. Rode no proprio servidor; a senha e digitada sem aparecer na tela.
# Exemplo (e-mail da Hostinger): servidor smtp.hostinger.com, porta 587, usuario = a caixa completa.
set -euo pipefail
cd "$(dirname "$0")/../.."
read -rp "Servidor SMTP [smtp.hostinger.com]: " SERVIDOR; SERVIDOR=${SERVIDOR:-smtp.hostinger.com}
read -rp "E-mail que vai enviar: " USUARIO
read -rsp "Senha da caixa (nao aparece): " SENHA; echo
[[ "$SERVIDOR" =~ ^[A-Za-z0-9.-]+$ && "$USUARIO" =~ ^[A-Za-z0-9._+-]+@[A-Za-z0-9.-]+$ ]] || { echo "servidor ou e-mail invalido"; exit 1; }
[[ "$SENHA" != *"'"* && -n "$SENHA" ]] || { echo "senha vazia ou com aspas simples"; exit 1; }

echo "Enviando um e-mail de teste para $USUARIO..."
# A senha vai por um descritor temporario (-K), nunca na linha de comando.
printf 'From: %s\nTo: %s\nSubject: ParkingPro - e-mail configurado\n\nO envio de e-mails do sistema esta funcionando.\n' "$USUARIO" "$USUARIO" \
  | curl -sS --fail --url "smtp://$SERVIDOR:587" --ssl-reqd --mail-from "$USUARIO" --mail-rcpt "$USUARIO" \
      -K <(printf 'user = "%s:%s"\n' "$USUARIO" "${SENHA//\"/\\\"}") -T - \
  || { echo "O servidor de e-mail recusou. Nada foi alterado."; exit 1; }

umask 077
sed -i '/^SMTP_/d;/^MAIL_FROM=/d' .env
printf "SMTP_HOST=%s\nSMTP_PORT=587\nSMTP_AUTH=true\nSMTP_USER=%s\nSMTP_PASSWORD='%s'\nMAIL_FROM=%s\n" "$SERVIDOR" "$USUARIO" "$SENHA" "$USUARIO" >> .env
docker compose -p parkingpro --project-directory . -f docker-compose.yml -f deploy/vps/docker-compose.vps.yml up -d --no-deps backend
echo "Pronto. Confira a caixa de entrada de $USUARIO."
