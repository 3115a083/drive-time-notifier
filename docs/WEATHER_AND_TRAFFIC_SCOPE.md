# Verkehr und Wetter · Geltungsbereich vom 17.12.2026

## Erste Planung

Die App übernimmt die prognostizierte Gesamtdauer einschließlich des erwarteten Zeitverlusts direkt in die Abfahrtsrechnung. Hat der Routingdienst bereits Verkehr berücksichtigt, kauft die App keine zweite gleichartige Prognose. Beispiel: 40 Minuten ohne Verkehr und 48 Minuten mit Verkehr ergeben 48 Minuten Fahrtzeit. Ein persönlicher Puffer von 10 Minuten führt zu einer Abfahrt 58 Minuten vor dem Termin. Ein gesondert aktivierter dynamischer Puffer bleibt separat.

Für statische Routen kann die Zusatzprognose eine neue Route zwischen den bereits aufgelösten Endpunkten liefern. Die App übernimmt Zeit, Entfernung und Geometrie gemeinsam. Vor der ersten Fahrt die Zusatzprognose und mindestens eine geeignete Quelle aktivieren. Wenn alle Prognosen ausfallen, bleibt die normale Route erhalten. Die Anzeige weist auf eine fehlende Prognose hin.

## Anbieter und Kontingente

| Bedarf | Auswahl | Begründung |
|---|---|---|
| Erwartete Fahrtdauer | Vorliegende verkehrsabhängige Route, sonst aktivierte Prognosen in Listenreihenfolge | TomTom liefert in einer Routingantwort Basiszeit sowie optional historische und aktuelle Vergleichswerte. HERE liefert abschnittsweise Zeiten. Google Routes liefert Verkehrszeiten, aber keine Unfallursachen. |
| Live-Ereignisse | TomTom Incident Details, HERE Incidents, Server und Autobahn nach Priorität und Abdeckung | Vollständige erfolgreiche Abfragen beenden die Suche. HERE nutzt Korridore, TomTom Rechtecke. Lange Routen können mehrere Anfragen erfordern. |
| Verkehrsintensität | Google Routes als Ersatz oder ausdrücklich zusätzlich | Keine automatische Abfrage neben einer erfolgreichen vollständigen Ereignisprüfung. Das pessimistische Szenario ist optional und ersetzt keinen Erwartungswert. |
| Baustellen und Sperrungen | [MobiData BW](https://mobidata-bw.de/dataset/baustelleninformationen-baden-wurttemberg) | Optionale Ergänzung bei Strecken im geografischen Suchrechteck von Baden-Württemberg. Regionale Daten werden lokal nach Richtung, Route und Zeitfenster gefiltert. Sperrungen können warnen. Baustellen ohne Zeitangabe erzeugen keinen erfundenen Zeitverlust. |
| Historie | TomTom Traffic Stats | Berechtigte Berichte und Statusabfragen. Keine automatische Auftragserstellung. |
| Wetter | [DWD CAP](https://opendata.dwd.de/weather/alerts/cap/COMMUNEUNION_EVENT_STAT/) | Eigener Schalter und eigener Android-Kanal. Wetterdaten verbrauchen kein Routingkontingent. |

Die Reihenfolge gilt innerhalb der jeweiligen Fähigkeit. Ein gültiges leeres Ergebnis ist kein technischer Fehler. Eine verfügbare Prognose ist keine Garantie für pünktliche Ankunft. Die Unterschiede der Dienste sind funktional bewertet. Eine empirische Rangliste der Genauigkeit liegt nicht vor.

## Wetterwarnungen

Die Wetterprüfung funktioniert auch ohne Live-Verkehr. Die App merkt sich Fahrten lokal und plant je Fahrt eine Android-Hintergrundprüfung zum eingestellten Vorlauf, standardmäßig 60 Minuten. Keine Hintergrundortung. Bei Energiesparmodus, fehlendem Netz oder fehlender Benachrichtigungsberechtigung kann die Warnung verspätet eintreffen oder ausbleiben.

Die App lädt die deutschen CAP-Warnflächen und prüft lokal Frost, Glätte, Schnee und starken oder anhaltenden Regen. Zeitpunkte entlang der Strecke werden proportional zur Weglänge geschätzt. Stützstellen liegen höchstens 100 Projektionsmeter auseinander. Warnflächen mit Ausschlüssen werden berücksichtigt. Sehr schmale Gebiete können zwischen Stützstellen liegen. Eine Höhenprüfung findet nicht statt. Wetterwarnungen empfehlen mehr Zeit, ohne die Prognose um eine unbelegte Minutenzahl zu erhöhen.

DWD-Warnungen bleiben bis zu fünf Minuten, regionale Baustellendaten bis zu zehn Minuten im Arbeitsspeicher. Datenquellen: Deutscher Wetterdienst, © GeoBasis-DE / BKG 2021 (Daten modifiziert). Baustellen: MobiData BW, [Datenlizenz Deutschland Namensnennung 2.0](https://www.govdata.de/dl-de/by-2-0), [GeoJSON](https://api.mobidata-bw.de/datasets/traffic/roadworks/roadworks_geojson.json). Die App filtert und kürzt die Daten für die Streckenansicht.

## Künftige Erweiterung

Die [Mobilithek, Angebot 648516815296524288](https://mobilithek.info/offers/648516815296524288) ist für bundesweite amtliche Meldungen vorgemerkt. Die Daten der Nationalen Meldestelle betreffen Straßenverkehr. Der Bezug erfordert ein genehmigtes Organisationsabonnement. Das Zertifikat soll auf dem eigenen Server bleiben.

Bei späterer Aufnahme des öffentlichen Verkehrs gesonderte Mobilithek-Angebote für Fahrpläne, Echtzeitabweichungen, Ausfälle, Umleitungen und Anschlüsse prüfen. Abdeckung, Lizenz und Zugangsbedingungen je Angebot kontrollieren. Diese Erweiterung umfasst aktuell weder ÖPNV-Routing noch automatische Abonnements.
