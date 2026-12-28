# Änderungen

Was sich am Budget-Tracker geändert hat, das Neueste zuerst. Die App zeigt diese Liste beim Klick auf die Version in der Fußzeile.

## 0.11.0-alpha (19.12.2026)

### Neu

- **Budget und Vermögen:** Oben im Kopf wechselt der Umschalter *Budget | Vermögen* zwischen den beiden Bereichen; jeder hat seine eigenen Reiter. Das Vermögen hat die Reiter *Übersicht*, *Depots*, *Sparen*, *Prognose* und *Steuern*.
- **Meine Finanzen:** Nach der Anmeldung öffnet die Startseite mit einer Karte für das Budget des Monats und einer für das Vermögen, darunter, was du diesen Monat gespart hast. Ein Klick auf den Namen der App führt jederzeit dorthin.
- **Depots und Vermögen:** Anlagen mit Klasse und Risikoklasse (SRI 1 bis 7) anlegen; eine Anlage kann in mehreren Depots liegen und hat dabei einen Kursverlauf; ISIN, WKN oder Symbol sind bei Kursen von Hand optional und lassen sich später korrigieren. *+ Bestehende Vermögenswerte* trägt einen Bestand mit Stück und Ø Kaufkurs ein, einen Sachwert oder eine Schuld. *+ Depot anlegen* öffnet das neue Konto gleich mit der Kontoart Depot. *Depots* zeigt Wert, Eingesetzt und Wertentwicklung je Anlage und Depot; die *Übersicht* im Vermögen zeigt das Nettovermögen aus Konten, Depots, Sachwerten und Schulden. Sachwerte und Schulden haben Werte mit Datum.
- **Kauf und Verkauf:** Im Dialog *Kauf oder Verkauf* Stück, Kurs und Gebühr eintragen und wählen, woher das Geld kommt. Vom Girokonto zählt ein Kauf als Sparen, vom Guthaben im Depot ist er neutral, ein Verkauf aufs Girokonto ist Entsparen. Die Anlage wählst du aus einer Liste, das Depot daneben; beim Verkauf stehen nur Anlagen mit Bestand darin, je Depot eine Zeile. Eine neue Anlage legst du direkt darunter an (*+ Neue Anlage*), *Kauf eintragen* speichert sie mit. Steht die Buchung schon in den Transaktionen, schlägt die App sie vor. Ein Klick auf eine Buchung der Anlage öffnet *Buchung bearbeiten*: Art, Depot, Stück, Kurs, Gebühr, Datum und woher das Geld kommt lassen sich ändern. In einer Buchung ordnest du einen Wertpapierkauf oder eine Ausschüttung einer Anlage zu; *Depots* zeigt die Erträge.
- **Kurse automatisch:** Ist eine Kursquelle eingeschaltet (zuerst CoinGecko für Krypto), wählst du beim Anlegen *Kurse: Automatisch*, suchst die Anlage nach Name oder Symbol und wählst sie aus der Liste, die Name, Kürzel und Kurs von heute zeigt; gespeichert wird sie erst, wenn ein Kurs gefunden ist („✓ Kurs gefunden“). Bei eingeschalteter Quelle steht „Data provided by CoinGecko“ mit Link im Fuß der Seite, bei der Suche und in der Anlage. Die App holt die Kurse dann einmal am Tag; ein Kurs von Hand gilt bis zum nächsten automatischen. Ohne Quelle trägst du Kurse von Hand ein.
- **Frühere Kurse von Krypto:** Ist zusätzlich Kraken eingeschaltet, lädt die App für einen automatischen Coin im Hintergrund einmal die früheren Kurse bis zu 10 Jahre zurück. Kursverlauf, Verlauf des Vermögens und Rendite-Vorschlag der Prognose reichen damit auch vor das Anlegen zurück; unter dem Kursverlauf steht „Kurse bis <Datum>: Kraken“.
- **Aufteilung und Verlauf:** Die Übersicht *Vermögen* zeigt die Aufteilung nach Klasse, einzeln, Risiko oder Ort und den Verlauf mit Rendite für 1M bis Max, auch über Konten und Sachwerte der Auswahl; die Auswahl gilt für beide und bleibt gespeichert. Ein Konto im Minus kann kein Teil des Rings sein; es steht mit seinem Betrag darunter als „Nicht enthalten“. Konten ohne Guthaben und verkaufte Anlagen stehen in der Auswahl unter „Heute ohne Wert“, weil sie im Verlauf zählen; ist nichts ausgewählt, steht dort „Nichts ausgewählt“.
- **Sparen:** Die Seite *Sparen* zeigt, was du im Monat investierst und was du zur Seite legst, als Balken oder als Fluss bis zu jeder Anlage und jedem Spartopf. *+ Sparplan* macht aus einer Sparrate deines Plans einen Sparplan oder legt eine neue an; Betrag, Rhythmus, Konto, Depot und Aufteilung stehen in einem Dialog. *Nur zur Seite legen* macht das rückgängig, die Sparrate bleibt im Plan. War der Termin des Monats schon, gilt eine Änderung ab dem nächsten Monat; der Dialog zeigt dann „Gilt ab …“.
- **Käufe eines Sparplans bestätigen:** Unter *Noch offen* steht jede Ausführung einzeln, auch bei wöchentlichen Sparplänen. Du bestätigst den Kauf mit den Stück aus der Abrechnung oder wählst *Ausgesetzt* (mit *Rückgängig*). Löschst du den letzten Kauf einer Ausführung, ist sie wieder offen. Erledigt ist der Termin erst mit dem Kauf; ist das Geld nur umgebucht, steht er unter *Erwartet* als „im Depot“. Abhaken und automatischer Eintrag buchen das Geld auch im Depot ein. Reicht das Guthaben dort nicht, zeigt die App, wie viel fehlt.
- **Einmalanlage:** *Einmalanlage planen* verteilt einen Betrag auf Anlagen, auch auf neue, und zeigt die Verteilung beim Tippen als Ring nach Klasse, einzeln oder Risiko. *Weiter zum Kauf* trägt die Käufe mit ihren Stück ein, bezahlt aus dem Guthaben im Depot.
- **Wie genau du dein Vermögen verfolgst:** Unter *Einstellungen › Einrichtung* wählst du zwischen *Gesamtwert* (einmal im Monat ein Wert je Depot), *Bestand* (einmal im Monat Stück und Ø Kaufkurs) und *Käufe* (jeder Kauf und Verkauf). Die Seiten zeigen nur, was dazu passt; ein Wechsel löscht nichts. Von *Gesamtwert* aus trägst du beim Wechsel gleich deinen Bestand ein.
- **Vermögen einrichten:** Beim ersten Öffnen von *Vermögen* führt die App Schritt für Schritt durch Genauigkeit, Depots, Anlagen, Sachwerte und Schulden, Sparpläne und Freistellungsauftrag; was du schon eingetragen hast, steht darin. *Später einrichten* überspringt das, unter *Einstellungen › Einrichtung* startest du es neu.
- **Bestand und Gesamtwert eintragen:** Fehlt im Monat der Stand der Depots, steht er auf *Sparen* unter *Noch offen*. Ein Dialog fragt alle Depots zusammen ab, vorausgefüllt mit dem Stand am gewählten Tag: bei *Bestand* Guthaben, Stück, Ø Kaufkurs und Kurs, bei *Gesamtwert* einen Betrag je Depot.
- **Bestand abgleichen:** Bei *Käufe* vergleichst du Stück und Guthaben mit deinem Depot; die App zeigt die Abweichung und übernimmt den echten Stand.
- **Prognose:** Ein Rechenbeispiel vor Steuern bis 50 Jahre aus deinem Vermögen und deinen Sparplänen, mit der Rendite aus dem Kursverlauf (über 15 % gekappt) oder deiner eigenen Annahme, in heutiger Kaufkraft und mit den Zielen Wunschvermögen und Ertrag im Monat; je Anlage steht, was deine Sparpläne im Monat hineingeben. Deine Annahmen bleiben in diesem Browser gespeichert.
- **Freistellungsauftrag:** Unter *Steuern* trägst du den Pauschbetrag und je Bank deinen Auftrag ein; die App schätzt, was genutzt ist (Erträge und Verkaufsgewinne), ein Wert aus dem Broker ersetzt die Schätzung. Ein Konto hat dafür das neue Feld *Bank*: Du wählst die Bank beim Anlegen oder Bearbeiten aus deinen Banken oder legst mit *+ Neue Bank …* eine an; eine Bank heißt überall gleich und lässt sich auf *Steuern* umbenennen.
- **Name aus ISIN oder WKN:** Trägst du bei einer neuen Anlage mit Kursen von Hand eine ISIN oder WKN ein, füllt die App Name und Klasse vor, soweit du sie noch nicht gewählt hast.

### Änderungen

- **Vermögen wie im Entwurf:** Übersicht mit Kacheln (*Kacheln anpassen*), Ring und Auswahl in einer Karte und Listen mit Symbolen; *Depots* mit Ring und Tabelle je Depot; neue Dialoge für Anlage, *Kurs eintragen*, *Kauf oder Verkauf* und *Sparplan ändern*; *Prognose* (mit eingezahlt und Wertentwicklung) und *Steuern* (Balken je Bank, *Wert aus Broker*) neu aufgebaut; die Startseite zeigt einen kleinen Verlauf des Vermögens. Die Risikoklassen haben eigene Farben.
- **Bestand gilt als Stand des Tages:** Ein eingetragener Bestand ersetzt jetzt die Stück und den Einstand der Anlage in diesem Depot, statt sie zu erhöhen; spätere Käufe und Verkäufe rechnen darauf weiter. Schon eingetragene Bestände werden umgerechnet, Stück und Einstand bleiben gleich. Mit 0 Stück ist die Anlage nicht mehr im Depot.
- **Import und Umbuchungen:** Hast du eine Umbuchung zwischen zwei Konten schon in der App gebucht, fragt der Import bei ihrer Zeile nach und übernimmt sie nicht von selbst. Eine Umbuchung zu einem Sparposten ersetzt jetzt von selbst dessen automatischen Eintrag. Die Vorschau richtet sich nach den Konten, die du im ersten Schritt wählst.
- **Zinsen und Erträge auf Tagesgeld und Depot** zählen nicht mehr als Einnahme, auch in vergangenen Monaten: Das Geld bleibt zurückgelegt und zählt im Vermögen. Auf dem Girokonto bleibt ein Ertrag eine Einnahme.
- **Fehlermeldungen in Dialogen** stehen jetzt direkt über den Knöpfen und sind immer zu sehen; fehlt eine Angabe in einem Feld, scrollt der Dialog dorthin.
- **Neue Seiten beginnen oben:** Wechselst du die Seite, während du nach unten gescrollt hast, öffnet die nächste am Anfang; „Zurück“ führt an die alte Stelle.
- **Transaktionen ohne Kategorien:** Vor dem Konto einer Buchung steht kein loser Punkt mehr.
- **Minuszeichen** sehen in allen Beträgen mit € und in den Diagrammen gleich aus; ein kopierter Betrag wie „−120,50 €“ lässt sich wieder einfügen.

## 0.10.0-alpha (15.12.2026)

### Neu

- **Drei Buchungsarten:** Der Buchungsdialog hat oben in jeder Stufe die Arten Ausgabe, Einnahme und Umbuchung. Umbuchung und Sparen stehen nicht mehr im Feld Kategorie.
- **Sparen als Richtung:** Eine Umbuchung hat den Haken „Zählt als Sparen“. Die App setzt ihn selbst, wenn Geld vom Alltagskonto auf ein Spar- oder Depotkonto wandert oder zurück. Ist er gesetzt, wählst du darunter „Sparen“ oder „Entsparen“; die App wählt auch das vor (Geld zurück aufs Alltagskonto ist Entsparen und mindert das Gesparte des Monats). Sparen kann eine Kategorie haben, zählt aber trotzdem nicht als Ausgabe.
- **Spartöpfe:** Eine Umbuchung kann in eine Rücklage oder ein Sparziel buchen („In Spartopf“) oder aus einem („Aus Spartopf“), auch auf demselben Konto, dann ohne Kontobewegung.
- **Stand der Spartöpfe:** Umbuchungen in eine Rücklage oder ein Sparziel erhöhen ihren Stand, Umbuchungen aus ihnen senken ihn; das sieht man bei den Rücklagen, den Sparzielen und auf *Konten*.
- **Karte Sparen aufgeteilt:** Fließt im Monat Geld in einen Spartopf oder aus einem, zeigt die aufgeklappte Karte Sparen „Vermögensaufbau“ und „Rücklagen und Sparziele“ getrennt.
- **Jeden Monat zurücklegen:** Ein seltener Ausgabe-Posten (z. B. jährlich) fragt jetzt „Jeden Monat … zurücklegen?“: „Ja, das Geld bleibt auf dem Konto“ (Vorgabe), „Ja, ich überweise es aufs <Sparkonto>“ oder „Nein, ich zahle es auf einmal“. Bleibt das Geld auf dem Konto, bucht die App jeden Monatsersten automatisch eine Rate in die Rücklage (Umbuchung ohne Kontobewegung) und bei der Zahlung still eine Umbuchung aus ihr. Auch vergangene Monate seit „Gilt ab“ werden so nachgebucht; eine gelöschte Rate kommt nicht wieder.
- **Monatsabschluss ins Sparziel:** „Übrig einem Sparziel zuordnen“ bucht jetzt eine Umbuchung „Übrig <Monat>“ ohne Kontobewegung in das Sparziel, auf dessen Konto (ohne Konto wählst du es). „Rückgängig“ nimmt sie wieder heraus.
- **Import, Spalte „Art“:** Ob eine Zeile Ausgabe, Einnahme oder Umbuchung ist, wählst du in einer eigenen Spalte; bei einer Umbuchung steht dort der Haken „Zählt als Sparen“ mit der Auswahl Sparen oder Entsparen statt der Kategorie.
- **Sparziele und Rücklagen als Spartöpfe:** Der Stand eines Sparziels und einer Rücklage auf dem Sparkonto kommt jetzt nur noch aus Umbuchungen. Beim ersten Öffnen übernimmt die App den bisherigen Stand als Umbuchung „Anfangsstand …“; Sparraten eines Sparziels landen danach in seinem Topf, und eine Zahlung verbraucht die Rücklage still.
- **Ausgabe aus einem Sparziel:** Eine Ausgabe hat das Feld „Aus Sparziel“. Das Sparziel bezahlt still, was es hat (Umbuchung „Aus Sparziel …“); im Budget zählt nur der Rest, in den Ausgaben des Monats die ganze Zahlung.
- **Geplante Sparrate:** Eine Umbuchung, die als Sparen zählt, kann jetzt eine offene Sparrate aus der Planung erfüllen, auch wenn sie ein paar Tage zu spät kommt. Die Sparrate gilt dann als erledigt.
- **Geplante Ausgabe:** Statt des Hakens „aus Rücklage / Ersparnissen bezahlen“ wählt eine Ausgabe jetzt, welche geplante Ausgabe sie ist; die passende ist schon vorgewählt. Hat der Posten eine Rücklage, zahlt sie still mit; die Budgetzeile sagt dann „gedeckt aus Rücklage …“ und warnt nicht. Geld aus einem Sparziel nimmst du mit einer Umbuchung „Aus Spartopf“.
- **Umbuchung von außerhalb der App:** Bei einer neuen Umbuchung und bei Sparen kannst du jetzt auch bei „Von Konto“ „nicht in der App“ wählen, etwa wenn dir jemand von einem Konto Geld schickt, das du nicht in der App führst. Gebucht wird dann nur der Eingang auf deinem Konto. Beide Seiten außerhalb der App geht nicht: „Auf Konto“ bietet dann nur deine Konten an. Den Schalter Ausgabe / Einnahme zeigt eine neue Umbuchung nicht mehr, weil die Richtung aus den beiden Konten folgt; ein Satz unter „Auf Konto“ sagt, was gebucht wird.
- **Gegenbuchung ansehen:** Eine Umbuchung zeigt im Buchungsdialog ihre Gegenbuchung mit Konto, Datum und Betrag; ein Klick öffnet sie. Das gilt für Umbuchungen, die du mit beiden Konten eingetragen hast, und ab jetzt auch für importierte: Liegt die andere Seite schon in der App oder kommt sie mit derselben Datei, verweisen beide aufeinander, bleiben aber einzeln änderbar. Liegt die andere Seite nicht in der App, nennt der Dialog Name und IBAN des Gegenkontos, soweit die Bank sie liefert.

### Änderungen

- Wechselst du während eines offenen Imports die Stufe, beginnt der Import für dieselbe Datei neu bei Schritt 1 und sagt das; vorher standen alle Zeilen auf „Wird nicht übernommen“.
- **Auswertung bis zum laufenden Monat:** Ein eigener Zeitraum darf jetzt bis zum aktuellen Monat reichen; ein Hinweis sagt, dass seine Zahlen noch vorläufig sind. Vorher lud die Seite lange und zeigte dann nur einen Fehler. Lehnt die App eine Anfrage ab, zeigt sie den Grund jetzt sofort, statt es mehrmals erneut zu versuchen.
- **Sparquote in der Auswertung:** Rückblick sowie Plan und Ist zählen beim Sparen nur noch den Vermögensaufbau, nicht das Geld in Rücklagen und Sparzielen.
- **Import nennt deine Stufe:** In Stufe 1 und 2 sagt der erste Schritt des Imports jetzt, auf welcher Tracking-Stufe du bist und was das für den Import heißt. Hat die Datei in Stufe 1 keine regelmäßigen Buchungen, sagt die Zusammenfassung das, statt auf „Zurück“ zu verweisen.

## 0.9.1-alpha (14.12.2026)

### Änderungen

- **Backup wiederherstellen:** Ein Backup von vor einem Update lässt sich jetzt auch nach dem Update einspielen; vorher startete die App danach nicht, sobald das Update eine neue Tabelle mitbrachte. Scheitert das Einspielen, bleiben die bisherigen Daten erhalten, und die App startet wieder.
- **Schneller bei vielen Daten:** Die Datenbank findet Buchungen und Posten zu einem Konto, einer Kategorie oder einem Sparziel jetzt über einen Index.

## 0.9.0-alpha (07.12.2026)

### Neu

- **Auswertung je Stufe:** Die Auswertung gibt es jetzt in jeder Tracking-Stufe; jede Stufe schaltet eine Unterseite mehr frei. *Plan* (ab Stufe 1) zeigt deinen geplanten Monat mit Kacheln und Sankey, den Plan aufs Jahr gerechnet (jede Kategorie klappt zu ihren Posten auf), die nächsten 12 Monate und die Kosten, die nicht jeden Monat kommen, mit dem Stand der Rücklage, nach Fälligkeitsmonat geordnet (jeder Monat klappt zu seinen Posten auf). *Rückblick* (ab Stufe 2) zeigt deinen Durchschnittsmonat mit Vergleich zu den Monaten davor, Monat für Monat, Plan und Ist (verfehlt in Orange), das Geld auf deinen Konten und „Gut zu wissen“ mit der Rechnung hinter dem ⓘ. *Ausgaben* (ab Stufe 3) zeigt, wohin dein Geld geht, nach Wochentag, im Lauf des Monats mit wählbarem Vergleichsmonat und die größten Einzelausgaben. *Kategorien* (Stufe 4) klappt jede Kategorie zu Kennzahlen, Verlauf mit Budget und den neuesten Buchungen auf.

- **Von der Auswertung in die Transaktionen:** Unter den Buchungen einer Kategorie, bei Ausgaben wie bei Einnahmen, öffnet „In Transaktionen ansehen“ die Transaktionen schon gefiltert auf den Zeitraum, die Kategorie (auch „Ohne Kategorie“) und Einnahmen bzw. Ausgaben.

- **Geld auf den Konten genauer:** Die Karte im *Rückblick* rechnet vom nächsten eingetragenen Kontostand zurück, statt vor dem ersten Kontostand bei 0 zu beginnen; so läuft die Linie nach einem Import älterer Buchungen nicht mehr ins Minus. Wo die Buchungen zwischen zwei Kontoständen nicht aufgehen, zeigt die Linie eine orange Lücke mit dem Betrag, und die Tabelle prüft jedes Konto. Ein Konto ohne Kontostand zählt nicht mit. Umschalter *Summe / Je Konto*; ein Klick ins Diagramm öffnet das Konto (in der Summe nach Auswahl) mit dem Monatsende als Stichtag.

### Änderungen

- **Vorausschau:** Die Unterseite *Vorausschau* der Auswertung ist im *Plan* aufgegangen; alte Lesezeichen öffnen den Plan.
- **Lesbare Diagramme:** Der Kasten beim Überfahren eines Diagramms hatte einen weißen Hintergrund, der Monat war darauf kaum zu lesen, und im Sankey und bei den Kategorien stand dunkle Schrift auf dunklem Grund. Alle Diagramme nehmen jetzt für Kästen, Beschriftungen, Achsen und Hilfslinien die Farben des hellen bzw. dunklen Modus an. Ein Klick in den Sankey zeigt keinen weißen Rahmen mehr.

## 0.8.0-alpha (06.12.2026)

### Neu

- **Testumgebung:** Eine Testumgebung auf dem Server zeigt neben dem Namen der App das orangefarbene Abzeichen „Testumgebung (test)“ und im Browser-Tab `[test]`. So verwechselt niemand sie mit der echten App.

## 0.7.0-alpha (05.12.2026)

### Neu

- **Passwort anzeigen:** Jedes Passwortfeld hat rechts ein Auge. Ein Klick darauf zeigt das eingetippte Passwort, ein zweiter verbirgt es wieder; so fallen Tippfehler auf, besonders am Handy. Beim Absenden ist das Passwort wieder verborgen.

### Änderungen

- **Kopfzeile im lokalen Modus:** Bei einem Fenster um 1000 px Breite war die Kopfzeile mit dem Abzeichen „Beispieldaten (sample)“ zu breit; der Avatar wurde abgeschnitten und unten erschien eine Scrollleiste. Stehen die Reiter oben, zeigt das Abzeichen jetzt nur den kurzen Namen (z. B. „sample“), die Erklärung steht beim Darüberfahren.

## 0.6.1-alpha (05.12.2026)

### Änderungen

- **Datum kurz nach Mitternacht:** Beim Wechsel der Tracking-Stufe und beim Stichtag des Imports galt das heutige Datum kurz nach Mitternacht fälschlich als „in der Zukunft“. Die App rechnet jetzt auch hier mit deutscher Zeit.

## 0.6.0-alpha (04.12.2026)

Importieren in Schritten.

### Neu

- **Importieren in Schritten:** Der Import führt durch vier Schritte: *Konto*, *Regelmäßige Buchungen*, *Buchungen prüfen* und *Übernehmen*. Oben zeigt eine Leiste, wo du bist; unten stehen immer „Zurück“ und „Weiter“.
- **Zahlen der Datei auf einen Blick:** Der erste Schritt zeigt als Balken, wie viele Buchungen neu, schon importiert oder vorgemerkt sind, mit einem Satz dazu, was mit ihnen passiert. Ein Konto, das die App vom letzten Import kennt, ist als erkannt markiert.
- **Schon in deiner Planung:** Buchungen, die einen Termin aus deiner Planung erfüllen, stehen in einer einklappbaren Liste und sind zu Beginn alle abgehakt; sie bekommen die Kategorie des Postens. „Alle abhaken“ und „Keine“ gelten für die ganze Liste, aufgeklappt wählst du einzelne Posten ab.
- **Neue regelmäßige Buchungen speichern:** Eine Buchung, die jeden Monat kommt, speicherst du mit „Als Fixkosten speichern“ (Einkommen: „Als Einkommen speichern“), „Als Sparrate speichern“ oder „Nein“. Das geht jetzt auch in Stufe 1: Nur Plan; dort wird nur der Posten gespeichert, keine Buchung. Weiter geht es erst, wenn jede neue regelmäßige Buchung gespeichert oder abgelehnt ist.
- **Import je Tracking-Stufe:** In Stufe 1 liest der Import nur die regelmäßigen Buchungen; den Kontostand der Datei kannst du optional übernehmen. In Stufe 2 übernimmt er die regelmäßigen Buchungen und auf Wunsch den Kontostand, den du eintragen kannst, wenn die Datei keinen enthält; die einzelnen Buchungen siehst du nur mit „Buchungen ansehen“, die übrigen Ausgaben zählen als variable Ausgaben. In Stufe 3 gibt es weniger Filter; erkannte Umbuchungen und Sparen schlägt der Import dort wie in Stufe 4 vor.
- **Filter mit Mehrfachauswahl:** Beim Prüfen der Buchungen kannst du in jedem Filter mehrere Werte wählen, etwa zwei Kategorien zugleich. Eine Zeile oben zeigt, wie viele Buchungen noch ohne Kategorie sind und wie viele übernommen werden; ein Klick darauf filtert.
- **Zusammenfassung vor dem Speichern:** Der letzte Schritt sagt, was passiert: wie viele Buchungen in die App kommen, welche Termine abgehakt werden, welche Posten neu in die Planung kommen und was nicht übernommen wird.

### Änderungen

- **Buchungen ohne Kategorie:** Statt „Fertige übernehmen“ fragt die Zusammenfassung, ob Buchungen ohne Kategorie jetzt übernommen werden oder für später bleiben.
- **Doppelt gebucht?:** Bei einer Buchung, die du vielleicht schon von Hand eingetragen hast, fragt der Import „Ja, nicht übernehmen“ oder „Nein, beide behalten“.
- **Nicht importiert:** Buchungen, die nicht übernommen werden können, stehen nach Grund zusammengefasst (schon importiert, vorgemerkt) und lassen sich aufklappen.
- **Einheitliche Wörter:** Der Import spricht überall von Buchungen, Planung und Abhaken, wie der Rest der App.

## 0.5.1-alpha (29.11.2026)

Nachbesserung an der Anmeldeseite.

### Änderungen

- **Angemeldet bleiben:** Der Text „Auf diesem Gerät angemeldet bleiben“ steht wieder rechts neben dem Kästchen. Am PC stand er in der Zeile darunter, am Handy war er verschoben.

## 0.5.0-alpha (29.11.2026)

Anmeldung mit Passkey, angemeldet bleiben, Sparziele auf Konten und Verbesserungen am Import.

### Neu

- **Anmelden mit Passkey:** Unter Einstellungen › Konto fügst du im Abschnitt „Passkeys“ einen Passkey für dein Gerät hinzu. Danach meldest du dich mit „Mit Passkey anmelden“ per Fingerabdruck, Gesicht oder Geräte-PIN an, ohne E-Mail und Passwort einzutippen. Dein Passwort bleibt gültig. Passkeys lassen sich umbenennen und löschen.
- **Auf diesem Gerät angemeldet bleiben:** Kreuzt du es auf der Anmeldeseite an (mit Passwort oder Passkey), bleibst du auf diesem Gerät angemeldet, auch wenn du den Browser schließt oder die App neu startet. Das gilt bis zu 14 Tage ohne Nutzung und höchstens 30 Tage. Bitte nicht auf fremden oder geteilten Geräten.
- **Angemeldete Geräte:** Unter Einstellungen › Konto siehst du die Geräte, die angemeldet bleiben, und meldest einzelne oder alle anderen Geräte ab. Ein abgemeldetes Gerät ist sofort abgemeldet.
- **Sparziel auf einem Konto:** Ein Sparziel kann auf einem Konto liegen. *Konten* zeigt dann, ob das Konto genug für seine Rücklagen und Sparziele hat. Bezahlst du etwas aus dem Sparziel, schlägt der Buchungsdialog dieses Konto vor.
- **Alle auf- und zuklappen:** Über der Budget-Tabelle der Übersicht und über Fixkosten und Budgets in der Planung klappt „Alle aufklappen“ alle Kategorien auf einmal auf, „Alle zuklappen“ wieder zu.

### Änderungen

- **Neues Passwort meldet andere Geräte ab:** Änderst du dein Passwort, sind alle anderen Geräte und Sitzungen abgemeldet. Ein Link für ein neues Passwort meldet alle ab.
- **Noch einmal bestätigen:** Bist du über „angemeldet bleiben“ angemeldet, fragen der Datenexport und die Admin-Aktionen (Rolle ändern, Einladung, Link für ein neues Passwort) einmal nach deinem Passwort oder Passkey.
- **Konto mit Rücklage löschen:** Ein Konto ohne Buchungen, auf dem nur eine Rücklage lag, ließ sich nicht löschen (Fehlermeldung). Jetzt wird es gelöscht, und die Rücklage bleibt ohne Konto.
- **Import bleibt offen:** Wechselst du während eines Imports auf eine andere Seite, bleiben die Vorschau und alle Entscheidungen erhalten. *Transaktionen* zeigt dann „Ein Import ist noch offen“ mit einem Link zurück. Neu laden verwirft den Import wie bisher.
- **Budget-Vorschläge ausblenden:** In der Einrichtung lässt sich ein Vorschlag aus deinen Buchungen im Schritt *Variable Kosten* neben „Übernehmen“ auch „Ausblenden“.
- **Filter im Import:** Die Art heißt im Import wie auf *Transaktionen* „Fix“ und „Variabel“ statt „Wiederkehrend“ und „Einmalig“, ohne Wahl „Fix und variabel“ statt „Alle Arten“. Der Filter nach dem Schalter der Zeile heißt „Übernehmen: alle“ statt „Übernehmen und nicht“.

## 0.4.0-alpha (25.11.2026)

Import von PayPal.

### Neu

- **PayPal-Import:** Der Import liest den CSV-Export der PayPal-Aktivitäten. Gebucht wird der Nettobetrag, also was auf dem PayPal-Konto ankommt oder abgeht; ein Entgelt steht unter „Details“. Der Import bietet das Guthaben der Datei als Kontostand des PayPal-Kontos an. Einbehaltungen und Freigaben werden übersprungen.
- **PayPal-Aufladungen als Umbuchung:** Zahlst du mit PayPal per Lastschrift oder Karte, erkennt der Import die Aufladung („Aufladung für Händler“) und eine Auszahlung auf dein Bankkonto als Umbuchung. Die Lastschrift auf dem Girokonto wird ihre Gegenbuchung, auch wenn sie bis zu 10 Tage später gebucht ist; so zählt nur die Zahlung an den Händler.
- **Händler bei PayPal-Lastschriften:** Eine Lastschrift von PayPal auf dem Girokonto heißt im Import nach dem Händler („Prezi Inc · PayPal“), wenn die Bank ihn im Verwendungszweck nennt. Der Kategorie-Vorschlag richtet sich dann nach dem Händler statt nach „PayPal“, auch ohne PayPal-Import.
- **PayPal in anderer Währung:** Zahlungen in Dollar und anderen Währungen zählen mit dem Euro-Betrag der Umrechnung und dem Namen des Händlers.

## 0.3.1-alpha (23.11.2026)

Nachbesserungen nach der ersten Nutzung von 0.3.0.

### Änderungen

- **Einrichtung abschließen:** Am Handy führte „Einrichtung abschließen“ manchmal zurück an den Anfang der Einrichtung. Das ist behoben.
- **Dein Monat im Plan am Handy:** Statt des Diagramms, dessen Beschriftungen sich am schmalen Bildschirm überlagerten, zeigt die Seite „Fertig“ am Handy eine Liste: je Bereich die Summe, ein Balken und die Kategorien darunter.
- **Balken der Einrichtung:** Das Einkommen steht über dem Balken, die Beträge darunter stehen in einem geordneten Raster. Am Handy nimmt die Leiste unten weniger Platz ein.
- **Puffer rückgängig machen:** Nach „Als Puffer in „Sonstiges““ lässt sich der Schritt in der Einrichtung und in der Planung mit „Rückgängig“ zurücknehmen.
- **Kontostand mit Datum:** Im Fenster eines Kontos stehen Kontostand und Datum zusammen in einem Kasten, darunter der letzte Kontostand. Ein neues Konto kann gleich seinen ersten Kontostand bekommen.
- **Kontoarten erklärt:** Ein Satz unter der Kontoart und ein Info-Tipp auf der Seite *Konten* sagen, was Alltag, Sparen und Depot bewirken.
- **Zahltag eines Postens:** Das Feld „Am Tag“ liest sich jetzt als Satz: „Zahltag: am 1. des Monats“.
- **Plan selbst eintragen:** Die Einrichtung sagt dazu, dass Kontoauszüge später jederzeit importiert werden können.

## 0.3.0-alpha (22.11.2026)

Einrichtung für neue Nutzer und vier Stufen, wie genau man sein Ist verfolgt.

### Neu

- **Einrichtung:** Neue Nutzer werden Schritt für Schritt durch Konten, Einkommen, Fixkosten, variable Kosten, Sparen und Sparziele geführt, wahlweise mit Vorschlägen aus einem Kontoauszug. Jeder Schritt hat ein Icon und eine kurze Frage, unten füllt sich ein Balken mit dem Plan, häufige Posten stehen als Kacheln zum Antippen bereit. Wer schon Buchungen hat, kann sich den Plan auch aus ihnen vorschlagen lassen. Der Import kommt nach der Wahl der Stufe und speichert nur, was die Stufe braucht: in Stufe 1 keine Buchung, in Stufe 2 nur die regelmäßigen Buchungen. Liefert die Bank einen Kontostand (Deutsche Bank, VR-Bank), bietet der Import an, ihn zu übernehmen. Bestehende Nutzer sehen sie einmal mit ihren Daten; „Später einrichten“ schließt sie ohne Änderung, unter *Einstellungen › Einrichtung* lässt sie sich jederzeit neu starten.
- **Tracking-Stufe in vier Stufen:** Nur Plan, Kontostand, Buchungen oder Buchungen mit Kategorien, jeweils mit Bild, Häkchen, Aufwand und Genauigkeit. Zwei Fragen (was du wissen willst, wie viel Zeit du investierst) empfehlen eine Stufe. In Stufe 1 trägt die App nichts ein; beim Wechsel aus Stufe 1 fragt sie, ob und ab wann sie Einkommen und Fixkosten selbst eintragen soll.
- **Budget-Vorschläge:** Die Einrichtung schlägt Budgets aus dem Durchschnitt der letzten 6 Monate je Kategorie vor.
- **Dein Monat im Plan:** Am Ende der Einrichtung zeigt ein Diagramm, wohin das Einkommen im Plan fließt.
- **Übersicht je Stufe:** Stufe 1 zeigt nur den Plan des Monats, Stufe 2 nach einem Kontostand (an jedem Tag möglich), was seit dem Kontostand davor variabel ausgegeben wurde (oder „mehr als erwartet“), Stufe 3 alle Budgets zusammen, Stufe 4 wie bisher jedes Budget einzeln.
- **Glocke fragt nach dem Kontostand:** In Stufe 2 erinnert die Glocke an den Kontostand vom letzten Tag des Vormonats, sobald das Konto davor schon einen Kontostand hatte. Der erste Kontostand ist der Start; die Übersicht bittet dann um den nächsten am Monatsende und kennzeichnet einen angefangenen Monat als „Teilmonat“.
- **Buchungen ohne Kategorie:** Im Buchungsdialog und im Import ist die Kategorie keine Pflicht mehr. Ausgaben ohne Kategorie stehen auf der Übersicht und in der Auswertung je Kategorie in einer eigenen Zeile „Ohne Kategorie“ und zählen zu keinem Budget. In Transaktionen lassen sie sich mit dem Kategorie-Filter „Ohne Kategorie“ finden. Unter Stufe 4 fragen Import und Buchungsdialog statt nach der Kategorie nur, ob eine Buchung zählt, eine Umbuchung oder Sparen ist.

### Änderungen

- Während der Einrichtung sind Glocke und Profilmenü ausgeblendet. Auf der Seite „Fertig“ wächst das Sankey-Diagramm mit der Karte statt zu scrollen, und die Karten unter „Deine Einrichtung“ sind gleich hoch.
- **Nur die nötigen Seiten:** In Stufe 1 sind *Transaktionen* und *Auswertung* ausgeblendet, die Unterseite *Auswertung › Kategorien* gibt es nur in Stufe 4.
- **Kategorien der Bank nur als Vorschlag:** Die Karte „Kategorien der Bank“ im Import und die gespeicherten Zuordnungen entfallen; die Kategorie der Bank fließt nur noch in den Vorschlag ein, gleich nach der sicheren Zuordnung aus der Gegenseite.

## 0.2.0-alpha (21.11.2026)

Nachbesserungen nach dem ersten Test im Bekanntenkreis.

### Neu

- **Liste der Änderungen:** Ein Klick auf die Version in der Fußzeile zeigt diese Liste.
- **Auswertung je Kategorie:** Die neue Unterseite *Kategorien* zeigt für den Zeitraum des Rückblicks je Kategorie Summe und Durchschnitt pro Monat, für Ausgaben oder Einnahmen, und den Verlauf einer gewählten Kategorie als Diagramm.
- **Filter „Importiert“:** Auf *Transaktionen* lassen sich Buchungen danach filtern, ob sie aus einem Import stammen.
- **Mehr Filter im Import:** Einnahmen oder Ausgaben, übernommen oder nicht, und „Filter aktualisieren“, wenn eine bearbeitete Zeile nicht mehr zum Filter passt.
- **Gleiche Zeilen im Import:** Nach der Wahl einer Kategorie bietet der Import an, sie auch den weiteren Zeilen mit derselben Beschreibung (und IBAN) zu geben.

### Änderungen

- **Import als Tabelle:** Die Zeilen des Imports stehen in festen Spalten; ein Schalter am Ende jeder Zeile sagt, ob sie übernommen wird, getrennt vom Auswählen mehrerer Zeilen.
- **Bessere Erkennung geplanter Termine im Import:** Der Verwendungszweck zählt mit (z. B. „Lohn/Gehalt“), ein Gehalt darf bis zu 10 Tage vor dem Termin kommen und wird nicht mehr doppelt gebucht, und Fixkosten mit festem Betrag werden auch ohne passenden Namen erkannt.
- **Schon importierte Datei:** Bringt eine Datei nichts Neues, sagt der Import das deutlich, statt nur ausgegraute Zeilen zu zeigen.
- **Abhaken als Vorgabe:** Neue Posten werden standardmäßig abgehakt statt automatisch eingetragen; bestehende Posten bleiben, wie sie sind.
- **Verständliche Fehlermeldung:** Bei einem unerwarteten Fehler des Servers steht „Etwas ist schiefgelaufen. Bitte versuche es noch einmal.“ statt „Unbekannter Fehler“.
- **Kleinere Korrekturen:** Der Knopf „Monatlich sparen“ bleibt beim Darüberfahren lesbar; bei der lokalen Entwicklung braucht es nach einer neuen Datenbank-Version keinen Neustart mehr.

## 0.1.0-alpha (15.11.2026)

Die erste Version für den Test im Bekanntenkreis.

### Neu

- **Anmeldung und Konto:** Anmelden mit E-Mail und Passwort, Einladung per Link, Passwort vergessen über einen Link vom Admin, eigene Daten herunterladen oder löschen. Jede Person sieht nur ihre eigenen Daten.
- **Übersicht:** Der Monat auf einen Blick mit Einnahmen, Ausgaben und Plan gegen Ist je Kategorie; eine Glocke meldet Kontostände unter der Untergrenze, geänderte Preise und eine überplante Planung.
- **Buchen:** Einnahmen, Ausgaben, Sparen und Umbuchungen zwischen eigenen Konten, mit Kategorie-Vorschlag aus den eigenen Buchungen; mehrere Buchungen auf einmal einer Kategorie zuordnen.
- **Planung:** Ein normaler Monat aus einzelnen Posten (Einkommen, Fixkosten, Budgets, Sparen) mit Rhythmus wöchentlich bis jährlich, Rücklagen für seltene Ausgaben und Sparziele; Vorschläge aus den eigenen Buchungen.
- **Erwartet und Abhaken:** Geplante Termine erscheinen als erwartet und werden abgehakt, automatisch eingetragen oder von einer importierten Buchung erfüllt.
- **Konten:** Alltags-, Spar- und Depotkonten mit Kontostand, Verlauf der Kontostände und Untergrenze; zwei Konten lassen sich zusammenführen.
- **Import von Kontoauszügen:** CSV von C24, Trade Republic, N26, Sparkasse, VR-Bank und Deutscher Bank mit Vorschau, Erkennung von Duplikaten, Umbuchungen und Serien, Kategorien der Bank und Rückgängig je Import.
- **Kategorien:** Mit Icon und Unterkategorien, sortierbar, archivieren oder löschen.
- **Auswertung:** Rückblick über einen frei wählbaren Zeitraum und Vorausschau mit Rücklagen.
- **Am Handy:** Bedienbar ab 360 px Breite, Hell- und Dunkelmodus nach Einstellung des Geräts.
