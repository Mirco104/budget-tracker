# Mitmachen

Danke für dein Interesse! Hier steht, wie Fehler, Wünsche und Ideen erfasst werden und wie aus ihnen Arbeit wird.

## Ein Issue anlegen

Unter [*Issues › New issue*](https://github.com/Mirco104/budget-tracker/issues/new/choose) gibt es drei Formulare:

| Formular | Wofür |
|---|---|
| **Fehler melden** | Etwas funktioniert nicht wie erwartet. |
| **Funktion vorschlagen** | Etwas Neues oder eine Verbesserung an etwas Bestehendem. |
| **Idee festhalten** | Ein Gedanke, der erst geprüft werden muss. |

Bitte **keine echten Kontodaten, IBANs, Namen oder Beträge** in Issues schreiben oder als Screenshot anhängen. Das Repository ist öffentlich. Sicherheitslücken bitte [privat melden](https://github.com/Mirco104/budget-tracker/security/advisories/new), nicht als Issue.

## Wie ein Issue aussieht

- **Sprache:** Deutsch.
- **Titel:** das Ergebnis in einem kurzen Satz, ohne Präfix wie „Feat:“. Beispiel: „Passwort bei der Eingabe anzeigen“.
- **Text:** Problem aus Nutzersicht, Abnahmekriterien als Checkliste, bei Bedarf „Braucht #…“ und offene Fragen. Der Bezug zur [Spezifikation](docs/spezifikation.md) (US, R, P) ist optional.

## Labels

Jedes Issue hat genau ein **Typ**-Label und mindestens ein **Bereich**-Label.

| Typ | Bedeutung |
|---|---|
| `typ: fehler` | Etwas funktioniert nicht wie erwartet |
| `typ: funktion` | Neue Funktion |
| `typ: verbesserung` | Bestehende Funktion verbessern oder erweitern |
| `typ: idee` | Noch zu prüfende Idee |
| `typ: technik` | Skripte, CI, Betrieb, Werkzeuge |
| `typ: doku` | Dokumentation |

Bereiche: `bereich: import`, `bereich: planung`, `bereich: übersicht`, `bereich: kategorien`, `bereich: konto & login`, `bereich: betrieb`, `bereich: sicherheit`.

Die übrigen Labels (`dependencies`, `java`, `javascript`, `docker`, `docker_compose`) setzt Dependabot an seine Pull Requests.

## Board, Priorität und Version

Alle Issues stehen auf dem Board [Budget-Tracker Kanban](https://github.com/users/Mirco104/projects/3). Neue Issues aus den Formularen landen dort automatisch.

| Status | Bedeutung |
|---|---|
| **Backlog** | Noch zu klären: offene Fragen oder fehlende Abnahmekriterien |
| **Ready** | Abnahmekriterien stehen, kann umgesetzt werden |
| **In progress** | Wird gerade umgesetzt |
| **In review** | Pull Request ist offen |
| **Done** | Gemergt |

**Priority:** P0 = als Nächstes, P1 = bald, P2 = irgendwann. **Size:** grober Aufwand von XS bis XL.

**Milestone** ist die Version, mit der ein Issue erscheinen soll (wie im [CHANGELOG](CHANGELOG.md)). Was noch keinen Termin hat, steht unter `Später`.

## Vom Issue zum Pull Request

Der Ablauf steht ausführlich in [CLAUDE.md](CLAUDE.md). Kurz:

1. Ein Branch je Issue: `feat/<kurzer-name>` bzw. `fix/…`, `docs/…`, `chore/…`.
2. Erst planen, dann umsetzen; für die Rechenklassen kommen die Tests zuerst.
3. Commits und PR-Titel auf Englisch im Stil von Conventional Commits.
4. Die PR-Beschreibung nennt Ziel, Bezug zur Spezifikation und das, was von Hand geändert wurde, und enthält `Closes #<Nummer>`.
5. Sichtbare Änderungen bekommen eine deutsche Zeile im [CHANGELOG](CHANGELOG.md).
6. Gemergt wird nur mit grüner CI.
