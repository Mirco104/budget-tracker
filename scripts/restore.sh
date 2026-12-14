#!/usr/bin/env bash
# Restores a dump from scripts/backup.sh and replaces all current data (docs/betrieb.md).
# The dump may come from an older version: the schema is emptied first, so tables of later migrations do not stay
# behind, and the app migrates the restored data again when it starts. All in one transaction: if anything fails,
# the database keeps its data as before.
set -euo pipefail

file="${1:?Aufruf: scripts/restore.sh backups/budget-<Datum>.dump}"
[ -f "$file" ] || { echo "Datei nicht gefunden: $file"; exit 1; }
file=$(cd "$(dirname "$file")" && pwd)/$(basename "$file")
cd "$(dirname "$0")/.."

docker compose up -d --wait db
docker compose stop app
# Start the app again also after a failed restore: the transaction left the old data in place
trap 'docker compose start app' EXIT

# First the whole dump as SQL, so a broken dump fails before anything changes
docker compose exec -T db sh -c '
  set -e
  trap "rm -f /tmp/restore.sql" EXIT
  echo "set client_min_messages = warning; drop schema public cascade; create schema public;" > /tmp/restore.sql
  pg_restore --no-owner -f - >> /tmp/restore.sql
  psql -U budget -d budget -q -X -v ON_ERROR_STOP=1 --single-transaction -f /tmp/restore.sql > /dev/null
' < "$file"
echo "Wiederhergestellt aus $file."
