#!/usr/bin/env bash
# Prepara o servidor para receber publicacoes do GitHub Actions. Rodar uma vez, como root, na pasta do projeto.
# Uso: bash preparar-deploy.sh "ssh-ed25519 AAAA... comentario"   (chave PUBLICA)
set -euo pipefail
publica="${1:-}"
[[ "$publica" =~ ^ssh-ed25519\ [A-Za-z0-9+/=]+(\ [A-Za-z0-9._@-]+)?$ ]] || { echo "informe a chave publica ed25519"; exit 1; }
install -m 755 "$(dirname "$0")/publicar.sh" /usr/local/sbin/parkingpro-publicar
install -m 700 -d /root/.ssh
touch /root/.ssh/authorized_keys && chmod 600 /root/.ssh/authorized_keys
# "restrict" nega terminal e tuneis; "command" faz a chave so conseguir publicar.
grep -qF "$publica" /root/.ssh/authorized_keys ||
  printf 'restrict,command="/usr/local/sbin/parkingpro-publicar" %s\n' "$publica" >> /root/.ssh/authorized_keys
echo "pronto"
