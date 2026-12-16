# Entwurf: Vermögen (Investment-Teil)

Stand: 14.12.2026 · Status: **Entwurf zur Abstimmung, nicht umgesetzt** · baut auf 0.10.0-alpha auf (Abschnitt 27, R47–R54, PR #245)
Klickbarer Entwurf: Artifact „Vermögen im Budget-Tracker“ (Reiter App, Fachlich, Technik, Offene Fragen).

Ersetzt nach Abstimmung R19–R22, US20–US23 und die Arbeitspakete 21–25 (Entscheidung 24). Vorher wird das Projekt aufgeräumt (AP 39·0); dann wird dieser Entwurf Abschnitt 28 der Spezifikation.

## 28.0 Abgestimmt (14.12.2026)

- Umfang: das ganze Vermögen (Konten, Wertpapiere, Krypto, Sachwerte, Schulden).
- Navigation: Umschalter **Budget | Vermögen** im Kopf, jeder Bereich mit eigenen Reitern; Startseite **Meine Finanzen** mit zwei Karten.
- Geld in Anlagen ist Sparen im Sinne von 0.10.0; ein Kursgewinn ändert die Sparquote nie.
- Erträge, die im Depot bleiben, zählen nur im Vermögen.
- Kontostand und Depotwert bleiben getrennt.
- Erfassen per „Bestand übernehmen“ oder mit allen Käufen, beides möglich.
- Kursquelle, wenn möglich; abgefragt wird nur die ISIN. Nur Euro.
- Risiko: SRI 1–7 aus dem Basisinformationsblatt.
- Rendite je Zeitraum; Verlauf als Liniendiagramm.
- Ein echter Kauf ist eine Buchung; die Aufteilung eines Sparplans kann sich ändern.
- Prognose aus der Vergangenheit der Anlage oder mit eigener Annahme.
- Freistellungsauftrag: Die App schätzt; ein Wert aus dem Broker ersetzt die Schätzung.
- Aufteilung: jede Anlage und jede Gruppe abwählbar.

## 28.1 Regeln

| # | Regel |
|---|---|
| R55 | **Nettovermögen** zum Stichtag = Konten (Saldo P11) + Depots (Wert der Positionen, R60) + Sachwerte − Schulden (R68). Begriff: „Depots“ für Wertpapiere und Krypto, nicht „Anlagen“, weil auch eine Immobilie eine Geldanlage sein kann. Der Kontostand eines Depotkontos ist nur sein Guthaben; der Wert der Anlagen steht daneben. |
| R56 | **Anlage und Position:** Eine Anlage hat Name, ISIN oder Symbol, Klasse (ETF, Aktie, Fonds, Anleihe, Krypto, Rohstoff) und optional eine Risikoklasse SRI 1–7 aus dem Basisinformationsblatt; ohne Blatt (z. B. Krypto) wählt der Nutzer sie, markiert als „selbst gewählt“. Eine Position ist eine Anlage in einem Depot (Konto der Rolle Depot). |
| R57 | **Wertpapierbuchung:** Kauf und Verkauf (Dialog „Kauf oder Verkauf“). „Bestand übernehmen“ (Stück und Ø Einstand zu einem Datum, ohne Geld) gehört zum Anlegen einer Anlage. Eine Dividende ist keine Wertpapierbuchung, sondern eine normale Kontobuchung (R59). Kauf und Verkauf haben eine **Geldseite**: eine Buchung auf einem eigenen Konto oder „nicht in der App“. Gebühren erhöhen den Einstand eines Kaufs bzw. mindern den Erlös eines Verkaufs. Eine schon importierte Buchung kann die Geldseite werden („Aus Kontoauszug übernehmen“), dann entsteht keine zweite. |
| R58 | **Sparen:** Ein Kauf ist eine Umbuchung vom Konto **in die Anlage**, ein Verkauf eine Umbuchung **aus der Anlage** aufs Konto. Eine Anlage ist zurückgelegt (R49). Also: Kauf vom Alltagskonto = Sparen; vom Depot-Guthaben = neutral; Verkauf aufs Alltagskonto = Entsparen. Bestand übernehmen und Wertänderungen zählen nie als Sparen. |
| R59 | **Erträge:** Ein Ertrag auf einem Konto der Rolle Sparen oder Depot bleibt zurückgelegt; er ist weder Einnahme noch Sparen und zählt nur im Vermögen. Auf einem Alltagskonto ist er eine Einnahme (R1, Kategorie frei). Gilt auch für Zinsen auf dem Tagesgeld (offene Frage F1). Ein Ertrag ist immer eine normale Kontobuchung mit optionalem Feld „gehört zu Anlage“ (Vorschlag aus dem Verwendungszweck); die Zuordnung zählt für Rendite (R62), Freistellungsauftrag (R67) und die Summe der Erträge. |
| R60 | **Wert und Einstand:** Bestand = Summe der Stück (bis 8 Nachkommastellen). Wert = Bestand × letzter Kurs am oder vor dem Stichtag. Einstand nach Durchschnittskosten; ein Verkauf mindert ihn im Verhältnis der verkauften Stück. **Wertentwicklung** seit Kauf = Wert − Einstand, **Rendite** = Wertentwicklung ÷ Einstand; beides nicht realisiert. Erst ein Verkauf ergibt einen realisierten Gewinn oder Verlust. Begriffe überall einheitlich: Euro-Betrag = Wertentwicklung, Prozent = Rendite. |
| R61 | **Kurse:** je Anlage automatisch (Schlusskurs der Kursquelle, einmal täglich) oder von Hand. Jeder Kurs hat ein Datum und gilt bis zum nächsten; die Oberfläche zeigt „Stand <Datum>“. Ein Kurs von Hand gilt auch bei automatischen Kursen bis zum nächsten automatischen. |
| R62 | **Rendite je Zeitraum** (1M, 6M, YTD, 1J, 3J, Max, frei): Wertentwicklung = Wert Ende − Wert Anfang − Käufe + Verkäufe + ausgezahlte Erträge. Rendite = Wertentwicklung ÷ (Wert Anfang + Σ Zahlungen × Anteil der Restlaufzeit) (Modified Dietz). Ab einem Jahr zusätzlich pro Jahr: (1 + %)^(12/Monate) − 1. |
| R63 | **Verlauf:** je Monatsende und heute nachgerechnet aus Buchungen, Kursen und den Werten der Sachwerte und Schulden (stufig). Zeigt immer die **Auswahl** der Aufteilung (R64) mit „eingezahlt“ und Wertentwicklung (Sachwerte: erster Wert im Zeitraum gilt als eingezahlt). Häkchen „Schulden abziehen“ (nur mit Schulden) zieht die Restschuld von Wert und eingezahlt ab; Alles + Schulden abziehen = Nettovermögen. Es werden keine Momentaufnahmen gespeichert. |
| R64 | **Aufteilung** nach Klasse, einzeln, Risiko oder Ort (Depot, Konto, Sachwerte). Jede Anlage und jede Gruppe ist abwählbar; die Prozente gelten für die Auswahl. Vorlagen: Alles, Ohne Sachwerte (Vorgabe). Eine Immobilie kann Anlage sein oder nicht; deshalb keine Vorlage „Nur Anlagen“. Die Auswahl wird je Nutzer gespeichert. Schulden stehen nicht in der Aufteilung. |
| R65 | **Sparplan:** ein Sparposten (Umbuchung im Plan) von einem Konto auf ein Depot, dazu eine Aufteilung je Anlage, „gilt ab Monat“. Summe < Rate: Rest „offen“ (bleibt Guthaben); Summe > Rate: Fehler. Ein Kauf erfüllt den Termin (P5). Nach dem Termin fragt die Glocke „ausgeführt?“: Bestätigen legt je Anlage einen Kauf an (Betrag aus der Aufteilung, Gebühr aus dem letzten Kauf). Die Stück trägt der Nutzer aus der Abrechnung ein; die App zeigt nur „ca. … im Tagesschnitt“ als Hinweis und speichert ihn nie als Wert. |
| R66 | **Prognose:** Startwert = Wert der gewählten Anlagen (Sachwerte und Konten nicht). Monatlich V = V × (1 + r)^(1/12) + Rate; Rate vorgegeben aus den Sparplänen. r: „wie bisher“ = gewichteter Ø pro Jahr je Anlage aus bis zu 10 Jahren Kursverlauf, gekappt bei 15 %, unter 3 Jahren die eigene Annahme; oder eine eigene Annahme für alle. Schalter „in heutiger Kaufkraft“ (geteilt durch (1 + Inflation)^Jahre). Zielrechner: Jahr, in dem ein Wunschvermögen erreicht ist; Vermögen für einen Wunsch-Ertrag im Monat = Ertrag × 12 ÷ r. Keine Empfehlung, keine vorgegebenen Renditen. |
| R67 | **Freistellungsauftrag:** Pauschbetrag je Jahr (Einstellung), Auftrag je Bank und Jahr. Genutzt = Wert aus dem Broker (mit Datum), sonst Schätzung = Erträge + Verkaufsgewinne (Ø-Kosten) des Jahres auf Konten und Depots dieser Bank, ohne Teilfreistellung und Vorabpauschale. Hinweise: Summe der Aufträge > Pauschbetrag; genutzt > Auftrag. Keine Steuerberechnung. |
| R68 | **Sachwerte und Schulden:** Name, Art (Immobilie, Fahrzeug, Sonstiges), Werte mit Datum (jede Änderung ein neuer Wert). Eine Schuld ist eine Restschuld und kann zu einem Sachwert gehören. Beide zählen im Nettovermögen. Ein Sachwert zählt in Verlauf, Rendite und Prognose, wenn er ausgewählt ist (Prognose mit eigener Annahme); Schulden stehen nicht in der Aufteilung. |
| R69 | **Zwei Ebenen, Budget und Depot:** Im Budget geht Geld vom Konto ins Depot: Plan = Sparposten mit optionalem Feld „in Depot“, Ist = Umbuchung aufs Depotkonto; sie erfüllt den Termin (P5) und zählt als Sparen (R49). Auf dieser Ebene gibt es keine Anlagen. Im Depot geht Geld auf die Anlagen: Plan = Aufteilung des Sparplans (R65), Ist = Käufe. Mit Import des Depotkontos bekommt eine importierte Buchung optional Anlage und Stück (Vorschlag aus Verwendungszweck und Aufteilung); ohne Import legt „ausgeführt?“ die Käufe an, mit Geldseite direkt vom Konto. Ausschüttungen bekommen nur „gehört zu Anlage“ (R59). |

## 28.2 Kritische Punkte

- **K1 Doppelt erfasst:** Importierte Käufe auf dem Verrechnungskonto werden zugeordnet (R57), nicht neu gebucht.
- **K2 Zinsen:** R59 ändert die Bedeutung von Tagesgeldzinsen auch rückwirkend (F1).
- **K3 Ø-Kosten ≠ FIFO:** Die Steuer rechnet FIFO; die Schätzung in R67 ist ungefähr und heißt so.
- **K4 Vergangenheit:** Ohne Kappung zeigt die Prognose für Krypto absurde Werte; daher 15 % und der Hinweis.
- **K5 Tilgung:** Sie ist Vermögensaufbau, zählt im Budget aber als Ausgabe; vorerst Restschuld von Hand.
- **K6 Kursquelle:** Für Xetra nach ISIN gibt es kaum eine freie, erlaubte Quelle; alles funktioniert auch mit Kursen von Hand.

## 28.3 Datenmodell (ab V34, nach 0.10.0)

```
assets              id, owner_id, name, isin, symbol, asset_class, sri, sri_own, price_mode (AUTO|MANUAL), source_key, archived
quotes              source_key, date, price            -- gemeinsamer Kurs-Cache, keine Nutzerdaten, PK (source_key, date)
asset_prices        id, owner_id, asset_id, date, price -- Kurse von Hand
security_trades     id, owner_id, asset_id, depot_account_id, date, kind (OPENING|BUY|SELL|INCOME),
                    units numeric(19,8), price numeric(19,6), amount, fee, tax, transaction_id (Geldseite, nullable)
wealth_items        id, owner_id, kind (REAL|DEBT), name, item_class, linked_item_id, archived
wealth_values       id, item_id, date, value
savings_plan_splits id, owner_id, item_key, valid_from, asset_id, amount
tax_allowances      owner_id, year, amount
exemption_orders    id, owner_id, year, bank, amount, broker_used, broker_date
transactions        + to_asset_id, from_asset_id   -- Anlage als Seite einer Umbuchung (wie Spartopf, R51)
accounts            + bank                           -- für R67
user_settings       + allocation_excluded (json)
```

Geld ist `numeric(19,2)`, Stück `numeric(19,8)`, Kurse `numeric(19,6)`; im Code `BigDecimal`, Ergebnisse Skala 2, `HALF_UP`.

## 28.4 Rechenklassen (ohne Spring, Tests zuerst)

| Klasse | Regel | Kern-Testfälle |
|---|---|---|
| `Holdings` | R60 | Kauf 10 × 100 + 1 Gebühr, Kauf 10 × 120 → Einstand 2.201,00, Ø 110,05; Verkauf 5 → Einstand 1.650,75; Bestand übernehmen ohne Geld |
| `Valuation` | R55, R60, R61 | letzter Kurs ≤ Stichtag; Kurs von Hand zwischen zwei automatischen; ohne Kurs → Einstand mit Hinweis |
| `PeriodReturn` | R62 | 10.000 → 11.000 mit 500 Einzahlung zur Hälfte → Wertentwicklung 500, Rendite 500 ÷ 10.250 = 4,88 %; pro Jahr für 36 Monate |
| `WealthHistory` | R63 | Monatsenden; Sachwert stufig; Schuld sinkt; Monat vor dem ersten Eintrag fehlt |
| `Allocation` | R64 | Gruppen je Art; Abwahl einer Anlage und einer Gruppe; Summe 100 % über die Auswahl |
| `WealthProjection` | R66 | Rendite 0 → Start + Raten; Inflation 2 % über 1 Jahr; Zieljahr; ersetzt `InvestmentProjection` |
| `HistoricReturn` | R66 | Ø pro Jahr über 10 Jahre; Kappung 61 % → 15 %; unter 3 Jahren → eigene Annahme |
| `Distribution` | Einmalanlage planen | 1.000 auf 3 × 33,33 % → 333,33/333,33/333,34; € und % gemischt; zu viel → Fehler |
| `AllowanceEstimate` | R67 | Erträge 120 + Verkaufsgewinn 80 → 200; Broker-Wert ersetzt; über Auftrag → Hinweis |
| `SavingFlow` (erweitert) | R58, R59 | Kauf vom Girokonto 400 → +400; vom Depot-Guthaben → 0; Verkauf aufs Girokonto → −; Ertrag auf Depotkonto → weder Einnahme noch Sparen |

## 28.5 Kursquelle

- Schnittstelle `QuoteSource` (`latest(Set<String>)`, `history(String, LocalDate)`), Adapter `EodhdSource` (Aktien, ETFs), `CoinGeckoSource` (Krypto); ISIN → Symbol einmalig beim Anlegen über OpenFIGI, gespeichert als `source_key`.
- `QuoteJob` täglich 22:30 und beim Anlegen einer Anlage; abgefragt wird die Menge der `source_key` aller Nutzer, ohne Stück und ohne Nutzer. Ergebnisse in `quotes`.
- Schlüssel in `.env` (`QUOTES_EODHD_KEY`, `QUOTES_COINGECKO_KEY`), Vorlage in `.env.example`. Ohne Schlüssel: nur Kurse von Hand, die Oberfläche sagt das.
- Zu prüfen vor 39d: Enthält der Freitarif von EODHD Xetra? Wie viel Verlauf (R63, R66)?

## 28.6 REST (Skizze)

| Methode | Pfad | Zweck |
|---|---|---|
| GET | `/api/wealth?date=` | Nettovermögen mit Gruppen (R55) |
| GET | `/api/wealth/history?from=&to=&view=NET\|INVESTED` | Verlauf (R63) |
| GET | `/api/wealth/returns?period=1Y` | Wertentwicklung, Rendite, pro Jahr, Einzahlungen (R62) |
| GET | `/api/wealth/allocation?by=CLASS\|ASSET\|RISK\|PLACE` | Aufteilung (R64) |
| PUT | `/api/settings/allocation` | abgewählte Anlagen und Gruppen |
| CRUD | `/api/assets`, GET `/api/assets/lookup?q=` | Anlagen, Suche nach ISIN oder Name |
| POST | `/api/assets/{id}/prices` | Kurs von Hand (R61) |
| CRUD | `/api/security-trades` | Wertpapierbuchungen mit Geldseite oder Zuordnung (R57, R58) |
| CRUD | `/api/wealth-items`, POST `/api/wealth-items/{id}/values` | Sachwerte, Schulden (R68) |
| GET/PUT | `/api/savings-plans/{itemKey}/split` | Aufteilung ab Monat (R65) |
| POST | `/api/savings-plans/{itemKey}/executions` | Ausführung bestätigen (R65) |
| POST | `/api/distribution` | Einmalanlage planen |
| GET | `/api/projection?years=&mode=&rate=&ownReturn=&real=&include=` | Prognose, Zielrechner (R66) |
| GET/PUT | `/api/tax/{year}` | Pauschbetrag, Aufträge, Schätzung, Broker-Wert (R67) |

Wie überall: Antworten als Records, Fehler als `ProblemDetail`, fremde Ressource in der URL 404, im Body 400 (R15).

## 28.7 Arbeitspakete

| AP | Inhalt | Abnahme |
|---|---|---|
| 39·0 | Projekt aufräumen; diesen Entwurf als Abschnitt 28 übernehmen, R19–R22 und AP 21–25 als ersetzt markieren | Spec-PR |
| 39a | Bereiche Budget \| Vermögen, Startseite „Meine Finanzen“ (Frontend) | Tests grün |
| 39b | Anlagen, Bestand übernehmen, Kurse von Hand, Sachwerte, Schulden, Nettovermögen (R55–R57, R60, R61 von Hand, R68) | Tests grün |
| 39c | Kauf, Verkauf, Ertrag mit Geldseite, `SavingFlow`, „Aus Kontoauszug übernehmen“ (R58, R59, K1) | Tests grün |
| 39d | Kursquelle mit Cache und Job (R61) | mit echtem Schlüssel geprüft |
| 39e | Verlauf, Rendite je Zeitraum, Aufteilung mit Abwahl (R62–R64) | Tests grün |
| 39f | Sparpläne mit Aufteilung, Ausführung bestätigen, Einmalanlage planen (R65) | Tests grün |
| 39g | Prognose und Zielrechner (R66) | Tests grün |
| 39h | Freistellungsauftrag (R67) | Tests grün |
| später | Broker-Import, Tilgung als Vermögensaufbau, Fremdwährung, gemeinsames Depot | eigene Runde |

## 28.8 Offene Fragen

| # | Frage | Vorschlag |
|---|---|---|
| F1 | Tagesgeldzinsen nur im Vermögen, auch rückwirkend? | Ja, sonst gilt für Zinsen anderes als für Dividenden. |
| F2 | Kursquelle frei oder bezahlt? | Freitarif mit echten ISINs testen; für langen Verlauf vermutlich bezahlt. |
| F3 | SRI für Krypto? | Nutzer wählt, Vorschlag 7, markiert. |
| F4 | Aufteilung beim ersten Öffnen? | Ohne Sachwerte; Wahl gemerkt. |
| F5 | Sparplan-Käufe automatisch oder bestätigen? | Bestätigen per Klick (Glocke). |
| F6 | Tilgung als Vermögensaufbau? | Später. |
| F7 | Konten im Bereich Vermögen? | Bleiben im Budget, Vermögen zeigt sie als Gruppe. |
| F8 | Kappung 15 % für „wie bisher“? | Ja, sichtbar an der Anlage. |
