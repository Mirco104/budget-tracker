# Nachtlauf 2026-12-16: Vermögensteil

Neun PRs, jeder auf den vorigen gestapelt, keiner gemergt. Lokal liefen Backend-Verify, Lint, Tests und Build bei jedem Paket grün. In der CI lief jeder PR grün, nur #264 war bei Abschluss noch nicht fertig.

| PR | Paket | Inhalt |
|---|---|---|
| #256 | 39·0 | Spezifikation Abschnitt 28 (R55–R70), ersetzt R19–R22 |
| #257 | 39a | Bereiche Budget \| Vermögen, Startseite *Meine Finanzen* |
| #258 | 39b | Anlagen, Bestand übernehmen, Kurse von Hand, Sachwerte, Schulden, Nettovermögen, *Depots* |
| #259 | 39c | Kauf und Verkauf mit Geldseite, passende Buchung (R70), Erträge einer Anlage |
| #260 | 39d | Kursquelle: Kurs-Speicher, Tagesjob, CoinGecko-Adapter (ab Werk aus) |
| #261 | 39e | Aufteilung und Verlauf mit gespeicherter Auswahl, Rendite je Zeitraum |
| #262 | 39f | Sparpläne mit Aufteilung, Ausführung bestätigen oder aussetzen, Einmalanlage |
| #263 | 39g | Prognose und Ziele |
| #264 | 39h | Freistellungsauftrag, Feld *Bank* am Konto |

Merge-Reihenfolge: #256 → #264. Nach jedem Merge den nächsten PR auf `main` umstellen, bevor du den Branch löschst (siehe Memory „Merging stacked PRs“). Die Version ist 0.11.0-alpha, der CHANGELOG-Abschnitt ist noch undatiert.

## Bitte entscheiden

1. **Kursquelle (F2):** Eingebaut ist nur CoinGecko für Krypto. Kostenlos sind der Demo-Tarif und der Zugang ohne Schlüssel, die Quellenangabe ist Pflicht; die App zeigt „Kurse: CoinGecko“ auf *Depots*. Nach den Bedingungen scheint gewerbliche Nutzung einen bezahlten Tarif zu brauchen. Deshalb ist der Adapter **ab Werk aus** (`QUOTES_COINGECKO_ENABLED=true` in `.env`). Bitte prüfe die Bedingungen, bevor du ihn einschaltest: https://www.coingecko.com/en/api/pricing, https://coingecko.com/en/api_terms. Für ETFs und Aktien nach ISIN habe ich keine sicher kostenlose, erlaubte Quelle gefunden (K6); dort gibt es nur Kurse von Hand. In Spezifikation 28.8 steht das als Vorschlag „39d“, der deine Bestätigung braucht.
2. **R59 wirkt rückwirkend:** Zinsen und Erträge auf Spar- und Depotkonten zählen nicht mehr als Einnahme, auch nicht in alten Monaten (F1). Übersicht, Auswertung und Sparquote früherer Monate können sich dadurch ändern.
3. **Sparplan ohne Feld „in Depot“ (R69):** Jeder Sparposten steht auf *Sparpläne*. Zum Sparplan wird er, sobald er eine Aufteilung hat; das Depot ergibt sich aus den Anlagen. Ein eigenes Feld am Sparposten fehlt noch. Die Spartöpfe (R51) stehen noch nicht auf dieser Seite.
4. **Pauschbetrag 1.000 €** ist die Vorgabe (eine Person). Paare tragen 2.000 € ein.
5. **Bank als freier Text am Konto:** Zwei Schreibweisen ergeben zwei Zeilen. Das Feld gibt es nur beim Bearbeiten, nicht beim Anlegen.

## Abweichungen und eigene Entscheidungen

- **Anpassbare Kacheln** der Übersicht (aus dem Mockup) sind nicht gebaut; die Kacheln sind fest.
- **Rendite im Verlauf (R62)** gilt nur für die gewählten Anlagen. Konten und Sachwerte stehen in der Linie, aber nicht in der Rendite.
- **Prognose:** Sachwerte sind am Anfang nicht angehakt, wie bei der Aufteilung (F4); die Spezifikation sagt dazu nichts.
- **Hinweis „ca. … Stück“:** Ohne Kurs nimmt die App den Ø-Kaufkurs.
- **Einmalanlage:** Prozente, die bis auf ihre Rundung 100 ergeben (3 × 33,33 %), teilen den ganzen Betrag auf. Euro-Anteile kommen zuerst, die Prozente gelten für den Rest.
- **Kauf aus „Ausgeführt“:** Kurs = Betrag ÷ Stück, keine Gebühr, die Geldseite ist das Guthaben im Depot.
- **Datenmodell:** `kid_sri` ist zusätzlich gespeichert (SRI aus dem Basisinformationsblatt neben dem eigenen); bei den Schulden gibt es die Arten Kredit und Sonstiges.
- Eine Ausgabe, die als Geldseite eines Kaufs genommen wird, bleibt eine Ausgabe (keine Umbuchung).
- `InvestmentProjection` gab es im Code nie; ersetzt werden musste nichts.

## Nicht geprüft

- **Nichts davon habe ich im Browser angesehen.** Geprüft haben nur Unit-, Controller- und Komponententests. Bitte klick dich durch die fünf Reiter und vergleiche mit dem Mockup, vor allem Aufteilung | Verlauf, *Sparpläne* und *Prognose* (Layout und mobile Ansicht).
- Nicht mit echten Dateien oder Daten getestet. Die Migrationen V34–V39 liefen nur gegen H2 und die CI-Datenbank; ein Wiederherstellungstest mit einer Kopie (`scripts/test-copy.sh`) steht noch aus.
- CoinGecko wurde nie live abgefragt; die Tests nutzen eine erfundene Quelle.

## Sonstiges

- Der Ordner `mockups/` liegt lokal und ist nicht committet; das Mockup bleibt das Artifact.
- Die größere Aufräumaktion im Projekt (aus der Konzeptrunde) ist nicht Teil dieses Laufs.
