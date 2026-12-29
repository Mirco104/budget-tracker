# Budget-Tracker

Eine Web-App für das eigene Budget: einen normalen Monat planen, Einnahmen und Ausgaben erfassen oder aus Kontoauszügen importieren und Monat für Monat Plan und Ist vergleichen. Das Projekt begann im Oktober 2026 als kleines MVP und ist heute eine Alpha, die mehrere Personen im Bekanntenkreis nutzen.

Java 21 · Spring Boot 4 · PostgreSQL · React · TypeScript · Docker · GitHub Actions

| Übersicht | Planung | Auswertung |
|---|---|---|
| [![Übersicht eines abgeschlossenen Monats](docs/images/uebersicht.png)](docs/images/uebersicht.png) | [![Planung eines normalen Monats](docs/images/planung.png)](docs/images/planung.png) | [![Auswertung der letzten 12 Monate](docs/images/auswertung.png)](docs/images/auswertung.png) |

Die Screenshots zeigen die erfundenen Beispieldaten aus dem Profil `sample`.

## Was die App kann

- **Planen:** Einkommen, Fixkosten (auch seltene, z. B. jährliche Zahlungen mit ihrem Monatsanteil), Budgets für variable Kosten und Sparraten. Die App zeigt, was noch nicht verplant ist, und legt für seltene Zahlungen Rücklagen an.
- **Erfassen:** Buchungen von Hand oder per CSV-Import von C24, N26, Trade Republic, Sparkasse, VR-Bank, Deutscher Bank und PayPal. Der Import erkennt Duplikate, Umbuchungen zwischen eigenen Konten und wiederkehrende Zahlungen und schlägt Kategorien aus der eigenen Historie vor.
- **Vergleichen:** Die Monatsübersicht zeigt Einnahmen, fixe und variable Ausgaben und Sparen gegen den Plan. Ein Monat wird mit dem Kontostand abgeschlossen.
- **Auswerten:** je Tracking-Stufe mehr: der Plan aufs Jahr und die nächsten 12 Monate, ab Stufe 2 der Rückblick mit Plan und Ist, ab Stufe 3 die Ausgaben, in Stufe 4 jede Kategorie im Detail.
- **Mehrere Nutzer:** Anmeldung, Einladung durch einen Admin, getrennte Daten je Nutzer, Datenexport und Kontolöschung.

Die genauen Regeln stehen in der [Spezifikation](docs/spezifikation.md), die Änderungen je Version im [CHANGELOG](CHANGELOG.md).

## Technik und Architektur

- **Backend** (`/backend`): Java 21, Spring Boot 4 (Web, Data JPA, Security), Flyway, PostgreSQL im Betrieb und H2 für Tests und lokale Entwicklung, Bean Validation, springdoc-openapi.
  - Schichten Controller → Service → Repository; Controller enthalten keine Geschäftslogik.
  - Alle Berechnungen liegen in reinen Java-Klassen ohne Spring (z. B. `PlanCalculator`, `TermSchedule`, `Fulfillment`, `DashboardCalculator`, `ReserveCalculator`, `MonthClosing`) und sind direkt mit JUnit getestet.
  - Geld ist immer `BigDecimal` mit Skala 2; das Vorzeichen trennt Einnahmen und Ausgaben.
  - Jede Entität gehört einem Nutzer, jede Abfrage ist auf den angemeldeten Nutzer beschränkt. Die API gibt nur DTOs (Records) heraus, Fehler kommen als RFC 7807 `ProblemDetail`.
  - Das Schema entsteht nur aus Flyway-Migrationen; die CI prüft jedes Update mit echten Daten (siehe [CI](#ci)).
- **Frontend** (`/frontend`): Vite, React, TypeScript (strict), TanStack Query, Recharts, Vitest und Testing Library. Keine UI-Bibliothek: eigene Bausteine, helles und dunkles Design über CSS-Variablen, bedienbar ab 360 px Breite.
- **Betrieb:** ein Docker-Image mit Backend und Frontend, `docker-compose.yml` mit PostgreSQL und optional Caddy für HTTPS, Skripte für Update, Backup und Wiederherstellung ([docs/betrieb.md](docs/betrieb.md)).

## Vorgehen

Das Projekt entsteht mit [Claude Code](https://claude.com/claude-code) als Coding-Agent. Ich lege fest, was gebaut wird, entscheide über Fachlichkeit und Design und prüfe jedes Ergebnis; der Agent schreibt den größten Teil des Codes. Damit das nachvollziehbar und wartbar bleibt, gilt ein fester Ablauf:

1. **Spezifikation zuerst:** [docs/spezifikation.md](docs/spezifikation.md) ist die Quelle der Wahrheit, mit nummerierten Regeln, User Stories, Arbeitspaketen und einem Entscheidungslog. Größere Änderungen am Design entstehen vorher als klickbarer Mockup.
2. **Feste Arbeitsregeln:** [CLAUDE.md](CLAUDE.md) hält Stack, Architekturregeln und die Definition of Done fest, an die sich der Agent in jeder Sitzung hält.
3. **Plan, dann Umsetzung:** Jede Aufgabe beginnt mit einem Plan; für die Rechenklassen kommen die Tests zuerst.
4. **Kleine Pull Requests:** ein Branch je Feature, Conventional Commits, PR-Beschreibung mit Ziel, Bezug zur Spezifikation und dem, was von Hand geändert wurde.
5. **CI als Schranke:** Ohne grüne Tests, Lint, Docker-Build und Update-Test wird nichts gemergt.

## Mitmachen und Fehler melden

Fehler, Wünsche und Ideen kommen als [Issue](https://github.com/Mirco104/budget-tracker/issues/new/choose) über eines von drei Formularen. Was gerade geplant ist und umgesetzt wird, zeigt das Board [Budget-Tracker Kanban](https://github.com/users/Mirco104/projects/3). Wie Issues aufgebaut sind und was Labels, Status und Milestones bedeuten, steht in [CONTRIBUTING.md](CONTRIBUTING.md).

## Voraussetzungen

- JDK 21 oder neuer
- Node.js 22.12 oder neuer (empfohlen: aktuelle LTS)

Maven muss nicht installiert sein, das Backend bringt den Maven Wrapper mit.

## Schnellstart

Ein Skript startet Backend und Frontend und öffnet die App im Browser (http://localhost:5173). Beim ersten Start installiert es die Frontend-Abhängigkeiten.

- Windows: `start.cmd` doppelklicken. Backend und Frontend laufen in eigenen Fenstern; zum Beenden beide Fenster schließen.
- macOS/Linux: `./start.sh` ausführen. Beenden mit Strg+C.

Welches Skript wofür da ist (Entwicklung, Betrieb, Testumgebung, CI), steht in [scripts/README.md](scripts/README.md).

## Backend starten

```bash
cd backend
./mvnw spring-boot:run
```

Das Backend läuft auf http://localhost:8080. API-Doku: http://localhost:8080/swagger-ui.html.

### Lokale Datenbanken `dev` und `sample`

Lokal gibt es zwei H2-Datenbanken mit festen, erfundenen Logins (Entscheidung 35). Sie liegen unter `backend/data/` und werden nicht eingecheckt.

| Profil | Datei | Inhalt |
|---|---|---|
| `dev` (Standard ohne Profil) | `backend/data/dev.mv.db` | nur der Systemadmin *Admin*, keine Buchungen |
| `sample` | `backend/data/sample.mv.db` | *Admin* und Person A bis D mit erfundenen Daten von Januar 2025 bis Oktober 2026 |

```bash
cd backend
./mvnw spring-boot:run
./mvnw spring-boot:run -Dspring-boot.run.profiles=sample
```

Logins (Passwörter in `application-dev.properties` bzw. `application-sample.properties`):

- `admin@example.test`: Systemadmin, in beiden Datenbanken
- `person-a@example.test`: Admin, viele Daten über alle Monate, Soll-Werte, Serien und Rücklagen
- `person-b@example.test`: wenige Daten, schwankende Einnahmen aus Selbstständigkeit
- `person-c@example.test`: erst ab Juli 2025, Prozent-Soll, Kredit bis Juni 2026
- `person-d@example.test`: fast keine Daten

Die Dateien bleiben zwischen zwei Starts erhalten, eigene Änderungen also auch; neue Migrationen laufen wie im Betrieb auf die vorhandenen Daten. Die Beispieldaten entstehen nur, wenn die Datenbank `sample` leer ist. Zurücksetzen (Backend vorher beenden, löscht nur die genannte Datenbank):

```bash
scripts/reset-db.sh sample
```

### Anmeldung und erster Admin

Die App ist nur angemeldet nutzbar (US14). Der Systemadmin ist immer das Konto mit der E-Mail aus `ADMIN_EMAIL` (US25); in den lokalen Profilen `dev` und `sample` ist das fest `admin@example.test`. Das Backend prüft das bei jedem Start: Fehlt das Konto, legt es dieses mit `ADMIN_PASSWORD` und den Standard-Kategorien an; gibt es das Konto schon, wird es Systemadmin und behält sein Passwort; ein bisheriger Systemadmin mit anderer E-Mail wird Admin. Für den Betrieb (Profil `postgres`) stehen die Werte nie im Repo, sondern in `.env` bzw. in Umgebungsvariablen (siehe `docs/betrieb.md`). Fehlt `ADMIN_EMAIL`, ändert sich nichts; gibt es dann keinen Systemadmin, meldet das Log eine Warnung. Die E-Mail des Systemadmins lässt sich in der App nicht ändern, nur über `ADMIN_EMAIL` und einen Neustart. Nach 5 falschen Passwörtern in 15 Minuten ist die Anmeldung für diese E-Mail 15 Minuten gesperrt; ein Neustart hebt die Sperre auf.

Die Migration `V2` löscht beim ersten Start alle Daten von vor dem Benutzersystem, weil sie keinem Nutzer gehören.

Zum Testen im Heimnetz, etwa am Handy über `http://<IP-des-PCs>:5173`, ist das Session-Cookie in der lokalen Entwicklung ohne `Secure`-Flag, sonst verwirft der Browser es über HTTP. Im Betrieb (Profil `postgres`, Docker) ist es an. Lokal nur Testdaten verwenden.

Weitere Nutzer kommen nur über Einladungen (US15): Ein Admin erzeugt unter *Einstellungen › Einladungen* einen Link und schickt ihn selbst weiter, die App versendet keine E-Mails. Der Link ist einmal nutzbar und 7 Tage gültig. Unter *Einstellungen › Konto* ändert jeder Nutzer Passwort und E-Mail-Adresse, exportiert seine Daten als JSON und löscht sein Konto samt aller Daten (US16). Admins sehen unter *Einstellungen › Nutzer* alle Konten mit letzter Anmeldung (ohne Finanzdaten) und machen andere zu Admins oder Usern (US25). Den Systemadmin kann niemand herabstufen, und er kann sein Konto nicht löschen.

### Datenbank und Migrationen

Das Schema entsteht nur aus den Flyway-Migrationen in `backend/src/main/resources/db/migration` (US11). Sie laufen beim Start automatisch; Hibernate prüft das Schema nur (`ddl-auto=validate`). Eine Migration, die schon in `main` ist, wird nie geändert; jede Änderung am Schema ist eine neue Datei `V<n>__<beschreibung>.sql`.

Mit PostgreSQL statt H2 (Profil `postgres`, Verbindung und Admin nur über Umgebungsvariablen):

```bash
cd backend
SPRING_PROFILES_ACTIVE=postgres ADMIN_EMAIL=<e-mail> ADMIN_PASSWORD=<mindestens-12-zeichen> DB_URL=jdbc:postgresql://localhost:5432/budget DB_USERNAME=budget DB_PASSWORD=<passwort> ./mvnw spring-boot:run
```

Build und Tests:

```bash
cd backend
./mvnw -B verify
```

## Frontend starten

```bash
cd frontend
npm ci
npm run dev
```

Das Frontend läuft auf http://localhost:5173 und leitet `/api` an das Backend weiter.

Lint, Tests und Build:

```bash
cd frontend
npm run lint
npm test
npm run build
```

## Betrieb mit Docker

Für den Betrieb gibt es ein Docker-Image mit Backend und Frontend und eine `docker-compose.yml` mit PostgreSQL und optional Caddy für HTTPS. Einrichten, Update, Backup und Wiederherstellung: [docs/betrieb.md](docs/betrieb.md).

```bash
cp .env.example .env
docker compose --profile https up -d --build
```

## CI

GitHub Actions (`.github/workflows/ci.yml`) baut und testet Backend und Frontend bei jedem Push auf `main` und bei jedem Pull Request. Die Backend-Tests laufen zweimal: mit H2 und mit PostgreSQL; zusätzlich baut die CI das Docker-Image. Bei jedem Pull Request spielt der Job `update-test` ein Update durch: Er startet `main` mit erfundenen Testdaten, aktualisiert mit demselben Datenbank-Volume auf den Stand des PRs und prüft, dass alle Daten noch stimmen. Lokal geht das genauso mit `node scripts/update-test.mjs seed|check <datei>` gegen eine laufende App.

Dependabot hält Maven, npm, GitHub Actions und die Docker-Images aktuell. Kleine Updates kommen gebündelt als ein PR je Ökosystem; Major-Versionen von Java, Node und PostgreSQL schlägt er nicht vor, weil sie bewusst umgestellt werden.
