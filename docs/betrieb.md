# Betrieb

Die App läuft als ein Docker-Image, in dem Spring Boot das gebaute Frontend ausliefert, zusammen mit PostgreSQL und optional Caddy für HTTPS (Entscheidung 21, Spezifikation Abschnitt 15). Voraussetzung auf dem Server: Docker mit Compose und Git. Alle Skripte im Überblick: [scripts/README.md](../scripts/README.md).

## Einrichten

```bash
git clone https://github.com/Mirco104/budget-tracker.git
cd budget-tracker
cp .env.example .env
```

In `.env` jeden Platzhalter ersetzen: ein langes Datenbank-Passwort, E-Mail, Passwort (mindestens 12 Zeichen) und Anzeigename des Systemadmins (US25) und die Domain. `.env` nie einchecken.

Die Domain muss per DNS auf den Server zeigen, Ports 80 und 443 müssen offen sein. Dann:

```bash
scripts/update.sh
```

Das Skript startet die App mit `docker compose --profile https up -d --build` (Details unter *Update*).

Caddy holt das Zertifikat von Let's Encrypt automatisch und leitet HTTP auf HTTPS um. Die App selbst lauscht nur auf `127.0.0.1:8080`, von außen ist sie nur über Caddy erreichbar. Beim ersten Start legt sie den Systemadmin aus `.env` an; danach kommen weitere Nutzer nur über Einladungen (US15). Systemadmin ist bei jedem Start das Konto mit der E-Mail aus `ADMIN_EMAIL` (US25), deshalb bleibt `ADMIN_EMAIL` in `.env` stehen. `ADMIN_PASSWORD` wirkt nur, wenn das Konto neu angelegt wird; danach kann es aus `.env` entfernt werden. Das Passwort ändert der Systemadmin in der App unter *Einstellungen › Konto*.

Status prüfen:

```bash
docker compose ps
curl -s http://localhost:8080/actuator/health
```

Die Antwort ist nur `{"status":"UP"}`, ohne Details.

## Passkeys

Passkeys (US44, Entscheidung 96) funktionieren nur unter der Domain aus `DOMAIN` über HTTPS; `docker-compose.yml` setzt daraus `PASSKEY_RP_ID` (die Domain) und `PASSKEY_ORIGINS` (`https://<DOMAIN>`). Läuft die App unter einer anderen Adresse, etwa hinter einem eigenen Proxy, beide in `.env` setzen. Ein Passkey gehört zu genau dieser Domain: Wechselt sie, gelten alle Passkeys nicht mehr, und alle melden sich wieder mit dem Passwort an und legen ihre Passkeys neu an. Lokal (`npm run dev` oder `./mvnw spring-boot:run`) gehen Passkeys unter `http://localhost:5173` und `http://localhost:8080`, nicht unter `127.0.0.1`; mit Docker ohne `DOMAIN` unter `http://localhost:8080`.

## Test im Heimnetz ohne HTTPS

Ohne Domain, etwa auf einem PC im Heimnetz, in `.env` setzen:

```
SESSION_COOKIE_SECURE=false
APP_BIND=0.0.0.0
```

und ohne Caddy starten: `scripts/update.sh --no-https`. Die App ist dann unter `http://<IP>:8080` erreichbar. Das Session-Cookie geht so unverschlüsselt über das Netz, deshalb nur mit Testdaten. Passkeys gibt es so nicht, der Browser erlaubt sie nur über HTTPS oder auf `localhost`. Das Cookie für „angemeldet bleiben“ heißt dann `remember` statt `__Host-remember` und ist ebenfalls unverschlüsselt.

## Update

```bash
scripts/update.sh             # mit Caddy und HTTPS
scripts/update.sh --no-https  # Test im Heimnetz ohne Caddy
```

Das Skript macht nacheinander:

1. die Datenbank starten, falls sie nicht läuft (`docker compose up -d --wait db`; läuft sie schon, passiert nichts), und immer ein Backup mit `scripts/backup.sh vor-update` (`backups/vor-update-<Datum>.dump`, 90 Tage aufbewahrt; beim ersten Start von der leeren Datenbank),
2. `git pull --ff-only`,
3. `APP_COMMIT=$(git rev-parse --short HEAD) docker compose --profile https up -d --build`.

Bricht ein Schritt ab, laufen die folgenden nicht. Die Flyway-Migrationen laufen beim Start der App automatisch. `APP_COMMIT` sorgt dafür, dass die Fußzeile neben der Version auch den Commit kennt (das Image selbst hat kein `.git`); wer `docker compose` von Hand startet, sieht nur die Version.

## Kursquellen (Vermögen)

Kurse kommen nur aus **sicher kostenlosen** Quellen (Spezifikation 28.5, F2); jede ist ab Werk aus. Ohne Quelle funktioniert alles mit Kursen von Hand. Abgefragt werden nur die Schlüssel der Anlagen (z. B. `COINGECKO:bitcoin`), nie Stück oder Nutzer; die Kurse liegen in der Tabelle `quotes`. Der Job läuft täglich um 22:30 Uhr und beim Anlegen einer automatischen Anlage.

- **CoinGecko** (Krypto): `QUOTES_COINGECKO_ENABLED=true` in `.env`, dazu `QUOTES_COINGECKO_KEY` mit dem Demo-Schlüssel aus dem eigenen CoinGecko-Konto (kostenlos, 100 Abfragen pro Minute, 10.000 im Monat; ohne Schlüssel nur etwa 5 pro Minute und nicht für den Betrieb gedacht). Der Schlüssel gehört nur in `.env`, nie ins Repository; lokal liest die Startkonfiguration `backend/.env`.
  - Quellenangabe: Die App zeigt „Data provided by CoinGecko“ mit Link im Fuß jeder Seite, bei der Suche und in einer automatischen Anlage (Nutzungsbedingungen 4.1.3).
  - Abfragen: täglich ein Abruf für alle Coins, beim Anlegen die Suche (nach einer Tipp-Pause) und ein Kurs für den gewählten Treffer.
  - Nutzen andere die App, brauchen sie Nutzungsbedingungen und Datenschutz, die CoinGecko als Eigentümer der Daten nennen und seine Haftung ausschließen (Bedingungen 7.1); die Datenschutzseite enthält einen ersten Absatz dazu. Der kostenlose Tarif ist nur für private, nicht gewerbliche Nutzung erlaubt; deshalb ist der Adapter ab Werk aus. Vor einem öffentlichen oder gewerblichen Betrieb bei CoinGecko klären.
  - Endet die Nutzung, verlangt CoinGecko das Löschen der Daten: Schalter aus und `delete from quotes where source_key like 'COINGECKO:%';` (automatische Anlagen danach auf *Von Hand* stellen).
- **Kraken** (Vergangenheit von Krypto, Entscheidung 128): `QUOTES_KRAKEN_ENABLED=true` in `.env`, ohne Schlüssel; nur zusammen mit CoinGecko sinnvoll, denn Kraken füllt nur die Tage vor dem ersten Kurs von CoinGecko.
  - Abfragen: einmal je Coin für alle Nutzer, im Hintergrund jede Minute höchstens 5 Coins; je Coin die Liste der Paare (höchstens einmal am Tag), Tages- und Wochenkerzen, mindestens 2 Sekunden zwischen zwei Abfragen. Was geladen ist, steht in `quote_histories` (`LOADED`, `NONE` ohne passendes Paar, `FAILED` wird am nächsten Tag wiederholt).
  - Quellenangabe: „Kurse bis <Datum>: Kraken“ unter dem Kursverlauf einer Anlage und „Kurse: Kraken“ im Fuß der Seite.
  - Erlaubnis: Die ältere API-Dokumentation von Kraken verlangt für nicht-persönliche kommerzielle Nutzung der öffentlichen Marktdaten vorher eine Erlaubnis (marketdata@kraken.com). Vor einer öffentlichen oder kommerziellen Nutzung der App klären.
  - Endet die Nutzung von Kraken: Schalter aus und `delete from quotes where origin = 'KRAKEN'; delete from quote_histories;` (die Kurse von CoinGecko bleiben).
- Für ETFs und Aktien nach ISIN ist noch keine kostenlose, erlaubte Quelle eingebaut (K6).

**Anlage finden** (Entscheidung 131, R108): OpenFIGI (Bloomberg) liefert zu ISIN, WKN, Symbol oder Name die passenden Wertpapiere mit Name und Art, keine Kurse. Ab Werk an, ohne Schlüssel; ausschalten mit `IDENTIFIERS_OPENFIGI_ENABLED=false`. Gesendet wird nur der eingetippte Text (nach einer Tipp-Pause); jede Antwort gilt einen Tag für alle Nutzer. Ohne Schlüssel erlaubt OpenFIGI je IP und Minute 25 Abfragen nach ISIN, WKN oder Symbol und 5 nach einem Namen (beide zählen zusammen); die App bleibt darunter. Darüber oder bei einem Fehler steht am Feld „Suche gerade nicht möglich“, die Eingabe von Hand geht weiter. Die Kennungen stehen laut Bedingungen (Public Domain Dedication) für jeden Zweck frei, auch kommerziell; eine Quellenangabe ist nicht verlangt, die App darf nur nicht so tun, als empfehle Bloomberg sie. Die Datenschutzseite nennt OpenFIGI.

## Version

Die App hat eine Version nach SemVer mit Vorabkennung (Ticket #129, Entscheidung 69): `0.1.0-alpha` ist die erste. Solange nur der Bekanntenkreis testet, bleibt die Null vorne und die Kennung `-alpha`, später `-beta`; `1.0.0` erst für eine öffentliche Nutzung. Die Stufe steht neben dem Namen der App auf jeder Seite (Alpha, Beta), die Version in der Fußzeile (der Commit beim Darüberfahren); angemeldet liefert `/actuator/info` sie auch.

Eine neue Version:

1. In `CHANGELOG.md` einen neuen Abschnitt `## <Version> (unveröffentlicht)` oben anlegen (Ticket #159); die App zeigt ihn beim Klick auf die Version. Bis zum Release kommt jede für Nutzer sichtbare Änderung in diesen Abschnitt. Jeder Abschnitt teilt seine Punkte in `### Neu` (neue Funktionen) und `### Änderungen` (Änderungen und Korrekturen an Bestehendem), in dieser Reihenfolge; eine Gruppe ohne Punkte entfällt. **Kurz halten:** Ein Punkt ist `**Name:**` und ein kurzer Satz, höchstens 120 Zeichen; höchstens 8 Punkte je Gruppe, kleine Korrekturen zusammen in einem Punkt (`version.test.ts` prüft Länge und Anzahl). Die App zeigt die beiden Gruppen mit eigener Überschrift.
2. Die Version in `frontend/package.json` (dazu `npm install --package-lock-only` für `package-lock.json`) und in `backend/pom.xml` gleich setzen; die CI prüft das (`node scripts/check-version.mjs`).
3. **Vor dem Merge auf `main`** „(unveröffentlicht)“ durch das Datum ersetzen: `## <Version> (TT.MM.JJJJ)`. Der Merge ist das Release. Solange der Abschnitt „(unveröffentlicht)“ heißt, schlägt die CI bei einem Pull Request auf `main` fehl (letzter Schritt im Job `frontend`, den `main` verlangt) und GitHub sperrt den Merge; bei einem Pull Request auf einen anderen Branch warnt sie nur. Liegt der Pull Request länger, das Datum vor dem Merge anpassen, das prüft die CI nicht. Auch die Vorlage für Pull Requests (`.github/pull_request_template.md`) erinnert in der Liste „Vor dem Merge“ an das Datum.
4. Nach dem Merge setzt die GitHub Action *Release tag* (`.github/workflows/release-tag.yml`) das Tag `v<Version>` auf den Merge-Commit, wenn es noch nicht existiert **und der Abschnitt ein Datum hat** (`check-version.mjs --released`). Fehlt das Datum, schlägt die Action fehl und setzt kein Tag; ein Commit auf `main`, der das Datum nachträgt, startet sie erneut (sie läuft bei Änderungen an `frontend/package.json`, `CHANGELOG.md` oder an sich selbst) und setzt das Tag dann auf diesen Commit. Von Hand startet man sie unter *Actions*.

5. Danach legt dieselbe Action das **GitHub Release** `v<Version>` an, wenn es noch keins gibt: Titel ist die Überschrift des Abschnitts ohne `## `, z. B. „0.9.0-alpha (08.12.2026)“, Text der Abschnitt (`scripts/changelog-section.mjs`). Es ist kein Vorabrelease, damit die neueste Version auf der Startseite des Repositorys „Latest“ heißt; die Stufe steht im Namen. Für eine ältere Version ohne Release startet man die Action unter *Actions* von Hand mit dem Feld *version* (z. B. `0.7.0-alpha`); dann legt sie nur das Release dieses vorhandenen Tags an, ohne es zu „Latest“ zu machen.

Mehrere Pull Requests vor einem Release teilen sich die unveröffentlichte Version auf einem Sammel-Branch; nur der Pull Request, der ihn auf `main` bringt und damit veröffentlicht, trägt das Datum ein. Ein Tag wird nie verschoben oder gelöscht: Ist eine Version mit Fehler getaggt, folgt eine neue Version (letzte Zahl + 1).

Neue Funktionen erhöhen die mittlere Zahl, reine Fehlerbehebungen die letzte.

## Backup

`scripts/backup.sh` schreibt einen Dump (`pg_dump`, Custom-Format) nach `backups/` und löscht Dumps, die älter als 7 Tage sind (die von `scripts/update.sh` nach 90 Tagen). Täglich per Cron, z. B.:

```
30 3 * * * /opt/budget-tracker/scripts/backup.sh >> /var/log/budget-backup.log 2>&1
```

Ein Backup nur auf demselben Server reicht nicht. `BACKUP_COPY_CMD` kopiert jeden Dump woandershin, der Pfad des Dumps ist `$1`, z. B. mit rclone:

```
30 3 * * * BACKUP_COPY_CMD='rclone copy "$1" remote:budget-backups' /opt/budget-tracker/scripts/backup.sh
```

Das Ziel muss in der EU liegen (Abschnitt 15) und die Kopien dort ebenfalls aufräumen.

## Wiederherstellen

```bash
scripts/restore.sh backups/budget-<Datum>.dump
```

Das Skript stoppt die App, ersetzt alle Daten in der Datenbank durch den Stand des Dumps und startet die App wieder. Es leert dazu erst das ganze Schema; so darf der Dump auch von einer älteren Version stammen, etwa das Backup von `scripts/update.sh` nach einem missglückten Update: Beim Start spielt die App die fehlenden Migrationen auf die wiederhergestellten Daten. Alles läuft in einer Transaktion; scheitert etwas, bleiben die bisherigen Daten, und die App startet wieder mit ihnen. Weil die App neu startet, müssen sich alle Nutzer neu anmelden, außer auf Geräten mit „Auf diesem Gerät angemeldet bleiben“ (US45); deren Geräte-Token liegt in der Datenbank und gilt nach der Wiederherstellung so, wie es im Dump stand.

Getestet am 02.11.2026 mit Docker Desktop und Testdaten: Backup erstellt und kopiert, eine Transaktion gelöscht, wiederhergestellt; die Transaktion war wieder da. Dumps älter als 7 Tage wurden gelöscht, jüngere blieben. Seit dem 14.12.2026 prüft die CI das bei jedem PR im Update-Test: Backup mit dem Skript des Ziel-Branches, Update auf den PR, eine Buchung dazu, Wiederherstellen mit dem Skript des PRs; danach müssen die Daten wieder dem Stand vor dem Update entsprechen. Lokal getestet am 14.12.2026: Backup aus 0.1.0-alpha (V24) auf 0.9.1-alpha eingespielt (die App spielt V25 bis V31.1 nach); zufällige, halbe, leere und gekürzte Dumps, eine fehlende Datei und ein Dump, der erst beim letzten Befehl scheitert, ändern nichts an den Daten, und die App läuft weiter; relativer Pfad, gestoppte App oder Datenbank und zweimal hintereinander funktionieren; neue Buchungen danach gehen.

## Zurück zur alten Version

Nur die alte Version starten reicht nicht: Sie startet nicht auf der Datenbank, die das Update umgebaut hat. Zurück geht es nur mit dem Backup von vor dem Update; **was danach eingetragen wurde, ist weg.**

**Vor einem großen Update** den Dump von `scripts/update.sh` sichern. Beim Update auf 0.11.0-alpha läuft noch das alte Skript: Sein Dump heißt `budget-<Datum>.dump` und wird nach 7 Tagen gelöscht. Deshalb gleich nach dem Update kopieren (danach heißt er `vor-update-<Datum>.dump` und bleibt 90 Tage):

```bash
ls -t backups/                                                        # der Dump von eben
cp backups/budget-<Datum>.dump backups/vor-0.11.0-alpha.dump           # diesen Namen löscht kein Skript
```

**Zurück**, hier auf 0.10.2-alpha, im Ordner der App (ohne Caddy `--profile https` weglassen). Diese Anleitung vorher öffnen: Nach `git checkout` liegt hier die alte Fassung ohne sie.

```bash
docker compose stop app
scripts/backup.sh                                                     # Stand von jetzt, falls doch noch etwas fehlt
git fetch --tags
git checkout v0.10.2-alpha
APP_COMMIT=$(git rev-parse --short HEAD) docker compose build app
docker compose create app                                             # Container der alten Version, noch nicht gestartet
scripts/restore.sh backups/vor-0.11.0-alpha.dump                      # spielt den Dump ein und startet die alte Version
docker compose --profile https up -d
```

Die Reihenfolge ist wichtig: `restore.sh` startet am Ende den vorhandenen Container. Ohne `build` und `create` davor wäre das noch die neue Version, und sie würde die alten Daten sofort wieder umbauen. Schlägt `build` oder `create` fehl, erst das lösen und `restore.sh` nicht starten.

Die Tags reichen als Ziel ab 0.9.1-alpha zurück; das `restore.sh` davor leert das Schema nicht. Vor dem nächsten Update zurück auf den Branch: `git checkout main`, dann `scripts/update.sh`.

Die CI spielt diesen Weg bei jedem PR im Update-Test durch (zurück auf den Ziel-Branch, gleiche Befehle), danach müssen die Daten dem Stand vor dem Update entsprechen.

## Testumgebung

Für Tests mit einem beliebigen Branch und echten Daten läuft auf demselben Server bei Bedarf eine zweite Installation (Ticket #227, Entscheidung 114). Sie hat einen eigenen Ordner, ein eigenes Compose-Projekt `budget-tracker-test` und damit eine eigene Datenbank, ein eigenes Volume und ein eigenes Netz. Die Test-App kennt weder Adresse noch Passwort der Produktionsdatenbank. Nur `scripts/test-copy.sh` liest die Produktion, und zwar ausschließlich mit `pg_dump`.

### Einrichten

```bash
git clone https://github.com/Mirco104/budget-tracker.git /opt/budget-tracker-test
cd /opt/budget-tracker-test
cp .env.test.example .env
```

In `.env` jeden Platzhalter ersetzen:
- `DB_PASSWORD`: ein eigenes Passwort, nicht das der Produktion.
- `ADMIN_EMAIL`: am besten deine eigene E-Mail, die auch in `TEST_COPY_ACCOUNTS` steht. Das Konto aus `ADMIN_EMAIL` ist in der Testumgebung Systemadmin, jeder andere kopierte Systemadmin wird dort Admin.
- `PROD_DIR`: der Ordner der Produktion, z. B. `/opt/budget-tracker`.
- `TEST_COPY_ACCOUNTS`: die E-Mails der Konten, die kopiert werden, durch Komma getrennt.

`COMPOSE_PROJECT_NAME=budget-tracker-test`, `APP_MODE=test` und `APP_PORT=8081` bleiben stehen. Ohne `APP_MODE=test` brechen beide Skripte ab, ebenso wenn `PROD_DIR` auf denselben Ordner oder dasselbe Compose-Projekt zeigt.

### Starten und Branch wechseln

```bash
scripts/test-update.sh feat/mein-branch
```

Das Skript holt den Branch (`git fetch`, `git checkout --detach origin/<branch>`) und startet ihn mit `docker compose up -d --build`. Es macht kein Backup und startet kein Caddy. Ein Branch, der älter ist als die Testumgebung, wird abgelehnt (er würde auf Port 8080 starten); dort erst `main` hineinmergen. Die Migrationen des Branches laufen beim Start auf der Test-Datenbank.

### Konten aus der Produktion kopieren

```bash
scripts/test-copy.sh
```

Das Skript ersetzt alle Daten der Testumgebung:

1. Es liest die Produktion mit `pg_dump`, während diese weiterläuft.
2. Es spielt den Dump in eine Wegwerf-Datenbank ohne Netzwerk ein und löscht dort alle Konten, die nicht in `TEST_COPY_ACCOUNTS` stehen, mit ihren Daten. Passkeys, Geräte für „angemeldet bleiben“, Einladungen und Links zum Zurücksetzen löscht es für alle Konten. Danach prüft es, dass keine Zeile auf gelöschte Daten zeigt.
3. Es leert die Test-Datenbank, spielt das Ergebnis ein und startet die Test-App neu.

Die Daten der übrigen Konten erreichen die Testumgebung so nie. Die kopierten Konten melden sich mit ihrem echten Passwort an. Passkeys gelten nur für die Domain der Produktion; in der Testumgebung legt man sie bei Bedarf neu an.

Bricht das Skript mit „Tabelle … ist im Filter nicht berücksichtigt“ ab, hat eine neue Migration eine Tabelle ohne `owner_id` angelegt. Dann muss `scripts/test-env/filter-accounts.sql` sie behandeln, bevor wieder kopiert werden kann.

### Zugriff per SSH-Tunnel

Die Testumgebung lauscht nur auf `127.0.0.1:8081` und ist von außen nicht erreichbar. Vom eigenen Rechner aus:

```bash
ssh -L 8081:localhost:8081 <nutzer>@<server>
```

Solange die Verbindung offen ist, ist die Testumgebung unter `http://localhost:8081` erreichbar. Am Handy geht das mit einer SSH-App, die Ports weiterleiten kann (z. B. Termius); unter iOS bricht der Tunnel oft ab, sobald die App im Hintergrund ist. Neben dem Namen der App steht das Abzeichen „Testumgebung (test)“, im Browser-Tab `[test]`. Das Session-Cookie ist hier nicht `Secure` (`SESSION_COOKIE_SECURE=false`), weil der Tunnel die Verbindung verschlüsselt.

### Stoppen

```bash
docker compose stop        # anhalten, Daten bleiben
docker compose down        # Container entfernen, Daten bleiben im Volume
docker compose down -v     # auch die kopierten Daten löschen
```

Alle Befehle im Ordner der Testumgebung ausführen; dort gilt das Projekt `budget-tracker-test` aus der `.env`. Die Testumgebung belegt Arbeitsspeicher, deshalb läuft sie nur, solange sie gebraucht wird. Für sie gibt es kein Backup und keinen Cron: `scripts/backup.sh` und `scripts/update.sh` gehören nur in den Ordner der Produktion und brechen bei `APP_MODE=test` ab. `APP_BIND` bleibt `127.0.0.1`; mit einem anderen Wert brechen die Testskripte ab, denn die Testumgebung läuft über HTTP und Docker gibt Ports an der Firewall vorbei frei.

## HTTPS lokal ausprobieren

Mit `DOMAIN=localhost` nutzt Caddy eine eigene lokale Zertifizierungsstelle statt Let's Encrypt (der Browser warnt, `curl -k` geht):

```bash
DOMAIN=localhost docker compose --profile https up -d
curl -k https://localhost/actuator/health
```

So geprüft am 02.11.2026: HTTP leitet auf HTTPS um, das Session-Cookie ist `Secure; HttpOnly; SameSite=Lax`, Einladungslinks beginnen mit `https://`.

## Lokale H2-Datenbank nach einer neuen Migration

Mit H2 2.4.240 (Profile `dev` und `sample`) scheiterte direkt nach einer Migration jedes Speichern in einer Tabelle mit `check`-Bedingung mit „Check constraint invalid“, bis das Backend neu gestartet wurde (Ticket #147). Seitdem ist H2 in `backend/pom.xml` auf 2.3.232 festgelegt, die Version, mit der Flyway geprüft ist; ein Neustart nach einer Migration ist nicht mehr nötig. Der Test `H2MigrationTest` schlägt fehl, wenn eine spätere H2-Version (z. B. ein Update von Dependabot) den Fehler zurückbringt. PostgreSQL war nie betroffen.

## Logs

`docker compose logs app`. Die App schreibt keine Beträge, Beschreibungen, Passwörter oder Tokens ins Log; neuer Code muss das beibehalten.
