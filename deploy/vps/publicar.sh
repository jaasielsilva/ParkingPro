#!/usr/bin/env bash
# Recebe uma versao do GitHub Actions: o pacote (git archive) entra pela entrada padrao e o commit vem como
# comando do SSH. Instalado em /usr/local/sbin/parkingpro-publicar e amarrado a chave de deploy no authorized_keys.
# Atencao: quem publica roda o codigo do pacote como root; a chave vale tanto quanto acesso ao servidor.
set -euo pipefail
APP=/opt/parkingpro
versao="${SSH_ORIGINAL_COMMAND:-}"
[[ "$versao" =~ ^[0-9a-f]{40}$ ]] || { echo "versao invalida"; exit 1; }
exec 9>/run/parkingpro-publicar.lock
flock -n 9 || { echo "ja existe uma publicacao em andamento"; exit 1; }
pacote=$(mktemp)
trap 'rm -f "$pacote"' EXIT
cat > "$pacote"
# Pacote truncado ou incompleto nao chega a tocar na aplicacao.
lista=$(tar -tf "$pacote")
grep -qx 'deploy/vps/install.sh' <<<"$lista" || { echo "pacote invalido"; exit 1; }
mkdir -p "$APP"
cd "$APP"
# Antes de trocar os arquivos (e rodar scripts de banco novos), backup. Na primeira instalacao ainda nao ha banco.
if [ -f .env ] && docker inspect parkingpro-db-1 >/dev/null 2>&1; then BACKUP_SO_LOCAL=1 bash deploy/vps/backup.sh; fi
# Remove o codigo antigo para arquivo apagado no repositorio nao sobrar no build. O .env fica.
rm -rf backend frontend database deploy
tar -xf "$pacote" -C "$APP"
echo "$versao" > VERSAO
bash deploy/vps/install.sh
echo "publicada $versao"
