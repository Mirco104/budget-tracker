#!/usr/bin/env bash
# Daily database backup (section 15), e.g. by cron: 30 3 * * * /opt/budget-tracker/scripts/backup.sh
# Keeps 7 days in backups/. With the argument "vor-update" (scripts/update.sh) the dump keeps 90 days, for the way back
# to the old version (docs/betrieb.md). BACKUP_COPY_CMD copies each dump off this server, e.g.
#   BACKUP_COPY_CMD='rclone copy "$1" remote:budget-backups'
set -euo pipefail
cd "$(dirname "$0")/.."

# Not in the test environment (#227): its data is a copy, and it has no backups and no git branch to pull
if [ -f .env ] && tr -d '\r' < .env | grep -qE "^APP_MODE=[\"']?test[\"']?$"; then
  echo "Abbruch: In dieser .env steht APP_MODE=test. In der Testumgebung gelten scripts/test-update.sh und scripts/test-copy.sh." >&2
  exit 1
fi

name="${1:-budget}"
case "$name" in
  budget|vor-update) ;;
  *) echo "Unbekannte Option: $name (erlaubt: vor-update)" >&2; exit 2 ;;
esac

mkdir -p backups
file="backups/$name-$(date +%Y-%m-%d-%H%M%S).dump"
docker compose exec -T db pg_dump -U budget -d budget -Fc > "$file"
echo "Backup erstellt: $file"

find backups -name 'budget-*.dump' -mtime +7 -delete
find backups -name 'vor-update-*.dump' -mtime +90 -delete

if [ -n "${BACKUP_COPY_CMD:-}" ]; then
  bash -c "$BACKUP_COPY_CMD" _ "$file"
  echo "Backup kopiert."
fi
