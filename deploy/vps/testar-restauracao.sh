#!/usr/bin/env bash
# Prova que um backup volta: restaura em um banco TEMPORARIO, confere a integridade, compara as contagens e apaga so ele.
# Nao toca no banco da aplicacao. Uso: bash deploy/vps/testar-restauracao.sh [arquivo.bak]  (padrao: o mais recente)
set -euo pipefail
cd "$(dirname "$0")/../.."
DESTINO="${DESTINO:-/var/backups/parkingpro}"
CONTAINER="${CONTAINER:-parkingpro-db-1}"
set -a; . ./.env; set +a
ARQUIVO="${1:-$(ls -1t "$DESTINO/$DB_NAME"-*.bak 2>/dev/null | head -n1)}"
[ -f "$ARQUIVO" ] || { echo "nenhum .bak encontrado (arquivo .cms precisa ser decifrado antes, veja o README)" >&2; exit 1; }
TESTE="${DB_NAME}_teste_restauracao"
NO_CONTAINER="/var/opt/mssql/backup/$TESTE.bak"
sql() { docker exec -e SQLCMDPASSWORD="$DB_PASSWORD" "$CONTAINER" /opt/mssql-tools18/bin/sqlcmd -C -b -S localhost -U sa -h -1 -W -s '|' -Q "SET NOCOUNT ON; $1" | tr -d '\r'; }
limpar() {
  sql "IF DB_ID(N'$TESTE') IS NOT NULL DROP DATABASE [$TESTE]" >/dev/null || true
  docker exec -u 0 "$CONTAINER" rm -f "$NO_CONTAINER" || true
}
trap limpar EXIT
limpar
docker exec "$CONTAINER" mkdir -p /var/opt/mssql/backup
docker cp "$ARQUIVO" "$CONTAINER:$NO_CONTAINER"
docker exec -u 0 "$CONTAINER" chmod 644 "$NO_CONTAINER"
MOVER=""
while IFS='|' read -r logico _ tipo _; do
  [ -n "$logico" ] || continue
  MOVER="$MOVER, MOVE N'$logico' TO N'/var/opt/mssql/data/$TESTE-$logico.$([ "$tipo" = L ] && echo ldf || echo mdf)'"
done < <(sql "RESTORE FILELISTONLY FROM DISK = N'$NO_CONTAINER'")
sql "RESTORE DATABASE [$TESTE] FROM DISK = N'$NO_CONTAINER' WITH CHECKSUM, RECOVERY$MOVER" >/dev/null
sql "DBCC CHECKDB([$TESTE]) WITH NO_INFOMSGS, ALL_ERRORMSGS"
echo "tabela|no backup|agora"
for t in usuario cliente mensalidade pagamento evento_auditoria schema_version; do
  sql "SELECT '$t', (SELECT COUNT(*) FROM [$TESTE].dbo.[$t]), (SELECT COUNT(*) FROM [$DB_NAME].dbo.[$t])"
done
echo "restauracao comprovada: $ARQUIVO"
