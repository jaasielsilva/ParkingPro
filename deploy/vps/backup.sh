#!/usr/bin/env bash
# Backup do banco (conferido) e do .env. Fica NO MESMO servidor: copie para fora periodicamente.
set -euo pipefail
cd "$(dirname "$0")/../.."
DESTINO=/var/backups/parkingpro
set -a; . ./.env; set +a
umask 077
mkdir -p "$DESTINO"
NOME="$DB_NAME-$(date +%Y%m%d-%H%M%S).bak"
sql() { docker exec -e SQLCMDPASSWORD="$DB_PASSWORD" parkingpro-db-1 /opt/mssql-tools18/bin/sqlcmd -C -b -S localhost -U sa -Q "SET NOCOUNT ON; $1"; }
docker exec parkingpro-db-1 mkdir -p /var/opt/mssql/backup
sql "BACKUP DATABASE [$DB_NAME] TO DISK = N'/var/opt/mssql/backup/$NOME' WITH INIT, CHECKSUM"
sql "RESTORE VERIFYONLY FROM DISK = N'/var/opt/mssql/backup/$NOME' WITH CHECKSUM"
docker cp "parkingpro-db-1:/var/opt/mssql/backup/$NOME" "$DESTINO/$NOME"
docker exec parkingpro-db-1 rm -f "/var/opt/mssql/backup/$NOME"
cp .env "$DESTINO/env.ultimo"
find "$DESTINO" -maxdepth 1 -name "$DB_NAME-*.bak" -mtime +14 -delete
echo "backup ok: $DESTINO/$NOME"
