#!/usr/bin/env bash
# Backup do banco (conferido) e do .env.
#
# Sem configuracao extra: fica no proprio servidor (14 dias), legivel so pelo root.
# Para cifrar e levar para fora do servidor, no .env:
#   BACKUP_CERTIFICADO=/etc/parkingpro/backup.pem   certificado publico (a chave privada fica FORA do servidor)
#   BACKUP_DESTINO_REMOTO=remoto:pasta              destino do rclone; exige BACKUP_CERTIFICADO
# Como criar o certificado e provar a restauracao: deploy/vps/README.md, secao Backup.
set -euo pipefail
cd "$(dirname "$0")/../.."
DESTINO="${DESTINO:-/var/backups/parkingpro}"
CONTAINER="${CONTAINER:-parkingpro-db-1}"
set -a; . ./.env; set +a
umask 077
mkdir -p "$DESTINO"
CERT="${BACKUP_CERTIFICADO:-}"
REMOTO="${BACKUP_DESTINO_REMOTO:-}"
# A publicacao so precisa da copia local: o provedor externo fora do ar nao pode impedir uma correcao urgente.
if [ -n "${BACKUP_SO_LOCAL:-}" ]; then REMOTO=""; fi
if [ -n "$REMOTO" ] && [ -z "$CERT" ]; then
  echo "BACKUP_DESTINO_REMOTO exige BACKUP_CERTIFICADO: nada sai do servidor sem cifra" >&2; exit 1
fi
if [ -n "$CERT" ] && [ ! -r "$CERT" ]; then echo "certificado nao encontrado: $CERT" >&2; exit 1; fi

NOME="$DB_NAME-$(date +%Y%m%d-%H%M%S).bak"
sql() { docker exec -e SQLCMDPASSWORD="$DB_PASSWORD" "$CONTAINER" /opt/mssql-tools18/bin/sqlcmd -C -b -S localhost -U sa -Q "SET NOCOUNT ON; $1"; }
docker exec "$CONTAINER" mkdir -p /var/opt/mssql/backup
sql "BACKUP DATABASE [$DB_NAME] TO DISK = N'/var/opt/mssql/backup/$NOME' WITH INIT, CHECKSUM"
sql "RESTORE VERIFYONLY FROM DISK = N'/var/opt/mssql/backup/$NOME' WITH CHECKSUM"
docker cp "$CONTAINER:/var/opt/mssql/backup/$NOME" "$DESTINO/$NOME"
docker exec "$CONTAINER" rm -f "/var/opt/mssql/backup/$NOME"
cp .env "$DESTINO/env.ultimo"

if [ -n "$CERT" ]; then
  cifrar() { openssl cms -encrypt -binary -stream -aes-256-cbc -outform DER -in "$1" -out "$1.cms" "$CERT" && rm -f "$1"; }
  cifrar "$DESTINO/$NOME"
  cifrar "$DESTINO/env.ultimo"
  NOME="$NOME.cms"
fi
find "$DESTINO" -maxdepth 1 \( -name "$DB_NAME-*.bak" -o -name "$DB_NAME-*.bak.cms" \) -mtime +14 -delete
if [ -n "$REMOTO" ]; then
  rclone copy "$DESTINO/$NOME" "$REMOTO"
  rclone copy "$DESTINO/env.ultimo.cms" "$REMOTO"
  echo "copia remota ok"
fi
echo "backup ok: $DESTINO/$NOME"
