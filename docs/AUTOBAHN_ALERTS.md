# Autobahn traffic monitoring, beta 1.4.1

Public 1.5 is a later release. This branch is a debug beta; 1.4.0 remains public.

## Bedienung

Unter Einstellungen → Autobahn-Stauprüfung einschalten. Standardmäßig aus. Neue Routenberechnungen speichern die Fahrt unabhängig von der optionalen Suchhistorie. Standard: einmal 60 Minuten vor der geplanten Abfahrt prüfen. Vorlauf 1–1440 Minuten, Warnschwelle 1–180 Minuten, Vorgabe 10 Minuten über vorhandenen Verkehr und Ankunftspuffer hinaus.

Die Glocke neben der Suchhistorie erscheint bei aktivierter Funktion. Sie zeigt die gespeicherten Fahrten, Abfahrt, Prüfzeit, erkannte Autobahnen und Prüfstatus. Jeder Schalter stoppt Abfrage und Benachrichtigung dieser Fahrt. Löschen entfernt deren Route und storniert die Arbeit; ein anonymer Fahrt-Schlüssel verhindert ein Wiederanlegen durch verspätete Ergebnisse. Kalender und Suchhistorie bleiben unabhängig. Globales Ausschalten stoppt alle Prüfungen. Alte Suchergebnisse werden nicht automatisch nachträglich überwacht.

Benachrichtigungen müssen in Android erlaubt sein. Nach einer bereits verstrichenen Prüfzeit wird bei noch zukünftiger Abfahrt baldmöglichst geprüft. Nach Abfahrt keine verspätete Warnung mehr. Die Planung verwendet persistente einmalige WorkManager-Aufgaben mit Netzwerkbedingung. Android kann Aufgaben wegen Energiesparen oder fehlendem Internet verzögern. Keine minutengenaue Garantie, kein Dauerbetrieb, kein Hintergrund-GPS und keine neue Standortberechtigung.

## Daten und Aussagekraft

- Routengeometrie wird an die konfigurierten Overpass-Endpunkte geschickt, um Autobahnnummern und gerichtete OSM-Abschnitte zu erkennen. Keine Kalendertexte, Konten oder Titel.
- Danach werden nur die betroffenen Autobahnnummern bei `https://verkehr.autobahn.de/o/autobahn/{road}/services/warning` abgefragt.
- Ortsverlauf, Fahrtrichtung und Überlappung entscheiden über Relevanz. Ein Straßenname allein reicht nicht. Entgegenkommende Fahrtrichtungen und bloße Kreuzungen werden ausgeschlossen.
- `delayTimeValue` wird als Minuten verarbeitet, entsprechend der zugleich gelieferten Beschreibung. Nur weitgehend vollständig befahrene Störungsabschnitte ergeben eine Minutenangabe. Überlappende Berichte werden nicht aufsummiert.
- Bereits eingeplante Verkehrszeit und Puffer werden abgezogen. Sperrungen und Staus ohne belastbare Dauer ergeben eine ausdrücklich unbezifferte Risikowarnung.
- Das sind aktuelle Meldungen, keine Vorhersage für eine Stunde später und keine neue Gesamt-Routenberechnung. Keine Meldung garantiert keine freie Strecke. Ohne nutzbare Geometrie keine behauptete Streckenzuordnung. Bei Netzwerkfehlern Status „Prüfung fehlgeschlagen“, begrenzte Wiederholungen statt „freie Fahrt“.
- Speicherung lokal im nicht gesicherten App-Speicher (Android-Backup bleibt aus), maximal 100 Überwachungen; beim Hinzufügen werden seit mehr als einem Tag beendete Fahrten entfernt. HTTP-Timeouts, Antwortgrößen- und Geometrielimits begrenzen Ressourcen. Keine API-Schlüssel erforderlich.
- Betreiber-/Datenquellenangabe Autobahn GmbH; der Feed kann zusätzliche Herkunftsangaben wie INRIX enthalten. Öffentliche technische Erreichbarkeit ist keine eigene Zusicherung einer pauschalen offenen Datenlizenz. Für eine öffentliche 1.5 die Betreiberbedingungen dokumentieren.

## Ladepunkte

Separat unter den Ladepunkteinstellungen zuschaltbar. Autobahn-Ladepunkte im vorhandenen Zielradius ergänzen OSM und optional Bundesnetzagentur. Die Autobahnnummern werden über Overpass im Zielumfeld ermittelt; nur diese APIs werden abgefragt. Stecker-/Betreiberfilter und bisherige Auswahl bleiben erhalten. Quelle wird angezeigt und im Kalendertext genannt. Keine Live-Belegung; unklare Leistungswerte wie „200+kW“ werden nicht als exakte Maximalleistung behandelt. Gegenüberliegende Rastanlagen können Umwege erfordern. Ausfall der Zusatzquelle darf OSM-Ergebnisse nicht löschen.

## Nächste Fahrt

Leere Photon-Ergebnisse beendeten bisher den Fallback vor weiteren konfigurierten Servern. Jetzt werden diese versucht. Mehrzeilige Kalenderadressen werden für die Suche normalisiert, nicht im Kalender verändert. Die Fehlerbenachrichtigung unterscheidet Startadressauflösung, Zieladressauflösung und Routendienste sowie sichere Fehlerkategorien. Private Serverantworten und Zugangsdaten erscheinen nicht in Meldungen. Die konkrete Ursache eines früheren Nutzerfehlers ist ohne dessen Diagnose nicht bewiesen.

## English summary

Optional motorway monitoring defaults off. New future routes are saved locally, matched to directed motorway sections and checked once by Android, normally 60 minutes before departure. The bell manages per-trip enable/delete actions. Warnings describe possible delays from current reports, not a forecast or guaranteed clear-road assessment. Android may defer background checks. Optional Autobahn charging locations supplement existing destination searches. Version 1.4.1 is beta only; public 1.5 requires separate completion and release.

## Aktion aus der Warnung

Die Benachrichtigung nennt die passenden Abschnitte, deren gemeldete Zeitverluste und eine kombinierte Einschätzung. Räumlich überlappende Berichte werden nur einmal gezählt. Unbekannte bzw. nur teilweise befahrene Störungsdauern werden nicht als erfundene Minuten addiert.

„Strecke neu berechnen“ öffnet bei einer aktuell ausgewählten verkehrsabhängigen Quelle die App mit gespeichertem Start, Ziel und Ankunftszeit und startet die Berechnung. Für diese Aktion sind ausschließlich konfigurierte verkehrsabhängige Routendienste zugelassen; ein stiller Fallback auf statische Fahrzeiten wird verhindert. Der Einstieg ist nicht exportiert; ein einmaliges internes Token verhindert, dass fremde Intents automatische API-Abfragen über die öffentliche Hauptaktivität auslösen.

Bei statischer Quelle wird Google Maps angeboten. Die dokumentierte Maps-URL unterstützt Start/Ziel und Autofahrt, aber keinen Parameter für eine verlässliche Ankunftszeitübergabe. Deshalb zeigt die Übergabe Datum/Zeit mit Kopierknopf; in Maps muss „Ankunft bis“ manuell eingestellt werden. Kein erfundener oder undokumentierter `arrival_time`-Parameter. Keine Google-API-Schlüssel für diesen externen Link. Ist Maps nicht installiert, wird der Browser versucht. Referenz: https://developers.google.com/maps/documentation/urls/get-started#directions-action

Im Netzwerk-Debug legt „Stau-Tester“ eine temporäre fiktive Fahrt an und sucht aktuelle Störungen auf A3, A1 und A7. Der Tester legt die Teststrecke auf einen gemeldeten Abschnitt und verwendet die normale Streckenprüfung und Benachrichtigung. Keine Kalendereinträge, dauerhafte Überwachung oder Änderung des globalen Schalters. Die Aktion „Strecke neu berechnen“ startet erst auf ausdrücklichen Klick. Ohne geeignete Meldung werden keine Minuten erfunden.

Bei der Standard-Photon-Konfiguration versucht die App für eine konkrete Fahrt nach erfolgloser Adressauflösung den Android-Geocoder. Dieser kann die Adresse an den Geocoding-Dienst des Geräts senden und ist nicht auf jedem Gerät verfügbar. Eigene Photon-Endpunkte bleiben exklusiv. Ausgewählte Vorschläge werden mit Koordinaten vorübergehend im Arbeitsspeicher behalten.

Die Abschnittssuche übernimmt von Valhalla gelieferte Autobahnnummern mit passendem Geometriebereich. Fehlende Bereiche fragt sie in überlappenden Teilstücken mit höchstens 256 Punkten ab. Abgeschlossene Teilstücke bleiben bei einer Unterbrechung gespeichert. In der Glockenübersicht kann eine erfolglose Abschnittssuche für eine zukünftige aktive Fahrt wiederholt werden. Die Suchhistorie hat nur bei eingeschalteter Speicherung einen eigenen Knopf.

Die Warnprüfung wertet jede Autobahn einzeln aus. Bereits bekannte, erhebliche Störungen werden auch bei unvollständiger Abdeckung angezeigt. Die Übersicht nennt noch ungeprüfte Autobahnen. Bei Wiederholungen gelten gespeicherte Ergebnisse höchstens fünf Minuten; danach werden die Daten erneut geholt. Nach ausgeschöpften automatischen Versuchen bleibt die manuelle Wiederholung möglich.

Die kompakte Glockenliste zeigt künftige Fahrten nach geplanter Prüfzeit. „Mehr anzeigen“ öffnet die lokal gespeicherte Route, farbige Autobahnabschnitte in Fahrtrichtung, Status und Vorlauf für diese einzelne Fahrt. Kilometer beziehen sich auf den Fahrtbeginn. Fehlende Abschnitte werden nicht als bestätigt dargestellt. Grün bedeutet erfolgreiche Abschnittserkennung bzw. Prüfung, nicht freie Fahrt. Gelbes Fragezeichen und rotes Kreuz erlauben eine Wiederholung. Löschen beendet die Überwachung. Nach Abfahrt werden obsolet gewordene Einträge aus der Übersicht entfernt. Ein Tipp auf eine reguläre Android-Stauwarnung führt direkt zur zugehörigen Fahrt.
