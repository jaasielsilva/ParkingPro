#!/usr/bin/env bash
# Abre ou fecha o cadastro de contas em producao. Uso: bash deploy/vps/cadastro.sh abrir|fechar
set -euo pipefail
cd "$(dirname "$0")/../.."
case "${1:-}" in
  abrir) valor=true ;;
  fechar) valor=false ;;
  *) echo "uso: $0 abrir|fechar"; exit 1 ;;
esac
sed -i "s/^REGISTRATION_ENABLED=.*/REGISTRATION_ENABLED=$valor/" .env
docker compose -p parkingpro --project-directory . -f docker-compose.yml -f deploy/vps/docker-compose.vps.yml up -d --no-deps backend
echo "cadastro: $1 (o backend leva alguns segundos para voltar)"
