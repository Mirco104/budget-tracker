# Skripte

Welches Skript wofür da ist. Die Pfade bleiben fest: Server, Cron und CI rufen sie direkt auf. Alle Befehle laufen aus dem Hauptordner des Repositorys.

## Lokale Entwicklung (ohne Docker)

| Skript | Zweck |
|---|---|
| `start.sh` (Hauptordner) | Backend und Frontend starten, App im Browser öffnen; unter Windows in Git Bash |
| `scripts/reset-db.sh dev\|sample` | eine lokale H2-Datenbank löschen; sie entsteht beim nächsten Start neu |

Mehr dazu im [README](../README.md#schnellstart).

## Betrieb auf dem Server (Docker)

| Skript | Zweck |
|---|---|
| `scripts/update.sh [--no-https]` | App starten oder aktualisieren, vorher immer ein Backup |
| `scripts/backup.sh` | Backup der Datenbank nach `backups/`, auch für Cron; mit `vor-update` 90 statt 7 Tage aufbewahrt |
| `scripts/restore.sh <dump>` | ein Backup einspielen; ersetzt alle Daten |

Mehr dazu in [docs/betrieb.md](../docs/betrieb.md).

## Testumgebung auf dem Server (Docker, eigener Ordner)

| Skript | Zweck |
|---|---|
| `scripts/test-update.sh <branch>` | die Testumgebung mit einem beliebigen Branch starten |
| `scripts/test-copy.sh` | ausgewählte Konten aus der Produktion in die Testumgebung kopieren |
| `scripts/test-env/` | Teile, die beide Skripte nutzen; nicht direkt aufrufen |

Mehr dazu in [docs/betrieb.md](../docs/betrieb.md#testumgebung).

## CI (GitHub Actions)

| Skript | Zweck |
|---|---|
| `scripts/check-version.mjs` | prüft, dass Frontend, Backend und `CHANGELOG.md` dieselbe Version nennen |
| `scripts/changelog-section.mjs` | Text einer Version für das GitHub Release |
| `scripts/update-test.mjs` | Update-Test: Daten anlegen und nach dem Update prüfen |
| `scripts/retry.sh` | einen Befehl bei Netzfehlern bis zu dreimal ausführen |
