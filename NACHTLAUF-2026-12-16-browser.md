# Nachtlauf 2026-12-16 (2): Vermögensteil im Browser gegen das Mockup

Auftrag: die Vermögens-Erweiterung im Browser vollständig prüfen, mit dem Mockup „Vermögen im Budget-Tracker“ als Ziel. Ergebnis: Die Oberfläche war auf `feat/wealth-tax` noch weit vom Mockup entfernt. Ich habe alle fünf Reiter, die Startseite und die Dialoge nach dem Mockup neu aufgebaut, jeden Schritt im Browser mit Screenshots geprüft (1280 × 900 und Handy 375 × 812) und die Zahlen nachgerechnet.

Alles liegt auf dem Branch `feat/wealth-ui`, gestapelt auf `feat/wealth-tax` (#264); der PR geht nach `feat/wealth-tax`. Nichts ist gemergt, nichts liegt auf `main`.

| Commit | Inhalt |
|---|---|
| fix (auf `feat/wealth-tax`, 6e80682) | Kopfzeile bis 1320 px, fehlende Abstands-Variablen, Dialoge der Sparpläne, Zahlenformat und Tabelle bei Steuern, Schulden eines abgewählten Sachwerts im Verlauf |
| Übersicht und Depots | Kacheln mit *Kacheln anpassen*, Karte Aufteilung \| Verlauf mit Ring und gruppierter Auswahl, Listen mit Symbolen; *Depots* mit Karte *Alle Depots*, Ring und Tabelle je Depot, Handy-Liste, Fußzeile mit Guthaben |
| Dialoge | Anlage mit drei Kacheln, Kursverlauf, eigenem Dialog *Kurs eintragen* und Buchungen; *Anlage bearbeiten* mit farbiger SRI-Auswahl; *Kauf oder Verkauf* mit Anlage als Zeile („ändern“), Betrag und farbigem Wirkungs-Kasten |
| Sparpläne | Karte *Sparpläne im Plan*, Bestätigen-Karte je offener Ausführung, Karte je Plan mit Balken und Tabelle, *Sparplan ändern* mit Zeilen und „+ Anlage hinzufügen“, Bestätigen als Tabelle mit *Käufe anlegen*, *+ Sparplan*, Einmalanlage rechnet beim Tippen (€ oder % je Zeile) |
| Prognose | Kacheln „In N Jahren“, „davon eingezahlt“, „davon Wertentwicklung“; Diagramm gestapelt aus eingezahlt und Wertentwicklung; zwei Ziel-Karten mit Jahr; Annahmen mit Schieberegler und Tabelle. Das Backend liefert dafür neu `paid` je Jahr (Test zuerst) |
| Steuern | Sparerpauschbetrag im Kopf mit eigenem Dialog, Balken der Aufträge, Zeile je Bank mit Fortschritt, Rest und *Wert aus Broker*, Karte *Bank fehlt?* |
| Feinschliff | Mini-Verlauf auf der Startseite, Handy-Layouts, Einzahl („1 Position“), SRI-Farben aus dem Mockup (hell und dunkel, auch bei fest gewähltem Design) |

Geprüft und grün: Frontend Lint, Typen, 433 Tests, Build; Backend `verify`.

## Fachlich nachgerechnet (Testdaten, fiktiv)

- Kauf 2 × 110 € + 1 € Gebühr vom Girokonto: Wirkung „Zählt als Sparen: 221,00 €“ (R58), Bestand 16,273 Stück, Wert 1.790,03 €, Einstand 1.691 €, Girokonto −221 €, Nettovermögen nur −1 € (die Gebühr).
- Einmalanlage 1.000 € mit 600 € in Welt-ETF: ca. 5,455 Stück, „Noch zu verteilen: 400,00 €“.
- Prognose: Ertrag 300 € im Monat bei 5 % braucht 72.000 € (300 × 12 ÷ 5 %); Wunschvermögen 100.000 € erreicht 2053.
- Steuern: Auftrag 801 €, laut Broker 120 € genutzt, Rest 681 €; „Verteilt 801 € von 1.000 € · noch 199 € frei“.

## Bitte entscheiden

1. **Sparplan bestätigen und Depot-Guthaben:** Nach R69 bezahlen die Käufe einer Ausführung aus dem Guthaben im Depot; das Geld kommt mit der Umbuchung des Budgets dorthin. Fehlt diese Umbuchung, wird das Guthaben negativ (im Testbestand −250 €). Ich hatte das kurz auf „vom Konto des Sparpostens“ umgestellt und wieder zurückgenommen, weil es mit der Umbuchung doppelt als Sparen zählen würde. Soll die Bestätigung warnen, wenn das Guthaben nicht reicht?
2. **Konten in der Aufteilung:** Wie im Mockup stehen Konten bei *Risiko* in „SRI 1“ und bei *Einzeln* und *Ort* einzeln. F7 sagt „nur als Gruppe“. Ich bin dem Mockup gefolgt.
3. **Sankey und Spartöpfe auf *Sparpläne*:** Der Fluss „Sparrate → Pläne, Spartöpfe, noch frei“ und die Karte *Spartöpfe* fehlen; das Backend liefert die Spartöpfe dort noch nicht. Stattdessen zeigt ein Balken alle Sparpläne. Soll ich das nachbauen?

## Abweichungen vom Mockup

- *Kacheln anpassen* bietet Depots, Konten, Sachwerte, Schulden, Wertentwicklung, Erträge und Freibetrag übrig; Kacheln ohne Daten im Backend (etwa Sparquote) fehlen.
- Prognose: Die Spalte „Sparplan im Monat“ je Anlage fehlt (die Prognose rechnet den Sparplan als Ganzes).
- *+ Sparplan* öffnet den Dialog der Planung mit „Sparen“ vorgewählt, kein eigener Dialog.
- Startseite: Der Mini-Verlauf zeigt die Auswahl der Aufteilung seit Jahresbeginn, mit abgezogenen Schulden.

## Technisch aufgefallen

- `WealthProjection` rechnet intern mit `double` (für die Potenz) und rundet erst am Ende auf `BigDecimal`. Das ist schon so seit 39g und widerspricht der Regel „nie double für Geld“; für ein Rechenbeispiel vertretbar, aber bitte entscheiden.
- Das Mockup-Artifact braucht im eingebauten Browser eine Anmeldung bei claude.ai; ich habe mich nicht angemeldet und mit dem Quelltext des Artifacts gearbeitet.
- Ein alter Backend-Prozess hielt Port 8080 nach einem Neustart fest; danach liefen die Backend-Änderungen erst nach dem Beenden dieses Prozesses. Für Tests ohne Bedeutung.

## Nicht geprüft

- Hell-Modus nur über die Farbvariablen, nicht Seite für Seite per Screenshot.
- Mehr als 10 Positionen („Alle N Positionen zeigen“) und mehrere Depots (*Alle Depots*) nur im Code, der Testbestand hat ein Depot mit einer Anlage.
- Keine echten Daten; die Testdaten liegen nur in der lokalen Sample-Datenbank (nicht committet).
