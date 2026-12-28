## 1.4.3-beta · Traffic DE

In den Verkehrseinstellungen kannst du beide aktiven Benachrichtigungskanäle lokal testen. Eine geplante Prüfung ist noch keine Entwarnung. Die App warnt bei passenden Störungen oder Wettergefahren. Nach Freigabe eines gesperrten Kanals öffne die App erneut, um betroffene bevorstehende Fahrten neu zu prüfen.

Wetterwarnungen und Verkehrsmeldungen lassen sich unabhängig schalten. Bei der ersten Planung zählt die prognostizierte Fahrtdauer einschließlich Verkehr einmal. Für statische Dienste Zusatzprognose und passende Quelle aktivieren. Regionale Baustellen in Baden-Württemberg sind optional. [Umfang, Quellen und künftige Mobilithek-Anbindung](docs/WEATHER_AND_TRAFFIC_SCOPE.md)

**Entwicklungsstand vom 28.12.2026, noch keine vollständige Live-Beta.** Unter Einstellungen → Verkehrsdaten → Quellen lassen sich Dienste sortieren und einzeln prüfen. Prognose und Live-Prüfung sind unabhängig. TomTom, HERE und Google verwenden die Schlüssel und Limits aus den Routing-Einstellungen. Nur bei passendem Tarif aktivieren. Auch Tests und Neuberechnungen können Kosten auslösen. Bei Neuberechnungen gehen Start und Ziel an die Adresssuche. Der eigene HTTPS-Server lässt sich offline speichern. Für die automatische Nutzung seine Produkte testen. [Prüfstand und Einschränkungen](docs/TRAFFIC_HANDOVER.md)

[API](docs/TRAFFIC_SERVER_API.md) · [Provider](docs/TRAFFIC_PROVIDERS.md) · [QA](docs/TRAFFIC_QUALITY.md)

<p align="center">

## Entwicklung: 1.4.3-beta

Optionale Autobahn-Stauprüfung mit Glockenübersicht und zusätzlicher Ladepunktquelle. [Bedienung, Datenfluss und Grenzen](docs/AUTOBAHN_ALERTS.md). Die öffentliche Version bleibt 1.4.0; 1.5 folgt erst nach Abnahme.

  <img src="branding/Applogo.png" alt="Drive Time Notifier" width="180">
</p>

# Drive Time Notifier

[English documentation](README_EN.md)

Drive Time Notifier ist eine native Android-App zur manuellen und automatischen Planung von Autofahrten zu Kalenderterminen. Die App berechnet eine passende Abfahrtszeit, berücksichtigt Puffer und vorherige Termine und kann die Fahrt direkt in einen Android-Kalender eintragen oder als ICS-Datei exportieren.

## Download

Aktuelle öffentliche Version: **1.4.0** (`versionCode 23`).

- Release-Paket: `de.drivetime.notifier`
- Mindestversion: Android 8.0
- Download, Prüfsumme und Signaturprüfung: [GitHub Release v1.4.0](https://github.com/3115a083/drive-time-notifier/releases/tag/v1.4.0)

## Apple Kurzbefehle

Für iPhone und iPad steht eine [Bauanleitung für Apple Kurzbefehle](docs/apple-shortcuts/README.md) mit [Beispielkonfiguration](docs/apple-shortcuts/config.example.json) zur Verfügung. Sie beschreibt OSRM, Google, TomTom und HERE, feste und dynamische Puffer sowie Kalendertermine mit Erinnerung. Ein signierter, auf Apple-Geräten geprüfter Shortcut-Download ist noch nicht verfügbar.

## Screenshots

<p align="center">
  <img src="fastlane/metadata/android/de-DE/images/phoneScreenshots/1.png" alt="Hauptansicht" width="30%">
  <img src="fastlane/metadata/android/de-DE/images/phoneScreenshots/2.png" alt="Adressplanung" width="30%">
  <img src="fastlane/metadata/android/de-DE/images/phoneScreenshots/3.png" alt="Fahrtergebnis" width="30%">
</p>
<p align="center">
  <img src="fastlane/metadata/android/de-DE/images/phoneScreenshots/4.png" alt="Standorteinstellungen" width="30%">
  <img src="fastlane/metadata/android/de-DE/images/phoneScreenshots/5.png" alt="Routing-Einstellungen" width="30%">
</p>

## Funktionsumfang

- manuelle Fahrtplanung
- Android-Kalender als Quelle und Ziel
- Kalendertermin als Start- oder Zielpunkt
- Karten- und Adressziele aus anderen Apps direkt an die Planung teilen
- aktueller Standort für Start oder Ziel nur auf ausdrückliche Anforderung
- Aktualisieren-Schaltfläche im Termin-Picker für neu angelegte oder synchronisierte Termine
- benannter Standard-Startort
- zusätzliche gespeicherte Startorte
- kalenderabhängige Startorte für automatische Verarbeitung
- frei konfigurierbarer Ankunftspuffer, dynamischer Zusatzpuffer und Erinnerung
- Konfliktprüfung mit vorherigen Terminen und kontrolliertes Speichern trotz Duplikatwarnung
- TomTom, Valhalla, openrouteservice, OSRM, GraphHopper, Google Routes und HERE Routing v8
- geordnete Fallback-Routinganbieter
- lokale tägliche, wöchentliche und monatliche Request-Caps
- einzelne API-/Endpoint-Selbsttests mit Statusanzeige
- Verkehrsdaten, soweit vom Provider unterstützt
- Photon für Adresssuche und Geocoding
- progressive Kartenanreicherung nach der eigentlichen Routenberechnung
- konfigurierbare Parkplätze und öffentliche Ladesäulen aus OpenStreetMap/Overpass
- optionale Anreicherung von Ladesäulen mit dem Bundesnetzagentur-Register
- Detailansichten für Parkplätze und Ladesäulen mit kopierbaren Adressen
- mehrere geordnete Overpass-Endpunkte und verteilbare POI-Abfragen
- direkte Kalenderausgabe oder ICS speichern/teilen
- automatische Verarbeitung des nächsten Tages
- Retry- und Fehlerbenachrichtigungen
- Ausschlussregeln inklusive regulärer Ausdrücke
- Tasker-, MacroDroid- und externe Broadcast-Trigger
- App-Shortcuts
- verschlüsselter, passwortgeschützter Gerätewechsel-Export/-Import
- integrierte Update-Prüfung über GitHub Releases
- kopierbare Netzwerkdiagnose für Support und Fehlersuche
- Deutsch und Englisch
- Light, Dark und System
- Material You und mehrere Farbpaletten

## Datenschutz

Die App betreibt keinen eigenen Backend-Server.

Kalendername, Kalenderkonto, Termintitel und Terminbeschreibung werden nicht an Routingserver übertragen. Für externe Berechnungen werden nur die für die jeweilige Funktion benötigten Orts-, Zeit- und Routendaten verwendet.

Je nach aktivierter Funktion können übertragen werden:

- Start- und Zieladresse an Photon zur Geocodierung
- Koordinaten und benötigte Zeitinformationen an den gewählten Routinganbieter
- ein geografischer Routenausschnitt an Overpass für optionale POI-Abfragen

API-Selbsttests verwenden ausschließlich feste Testkoordinaten und keine Kalender- oder gespeicherten Adressdaten.

API-Keys werden lokal mit Android-Keystore-gestützter Verschlüsselung gespeichert. Das Repository enthält keine eingebetteten Provider-Schlüssel oder persönliche Konfigurationsdaten.

## Standorte und Kalender

Der Standard-Startort besteht aus einem Friendly Name und einer Adresse und erscheint als Schnellwahl in der Planung. Bei automatischer Verarbeitung starten alle ausgewählten Quellkalender, die keinem anderen Startort zugeordnet wurden, an diesem Standard-Startort.

Zusätzliche gespeicherte Startorte können einzelnen Quellkalendern zugeordnet werden. Ziel- und Quellkalender werden über Android `CalendarContract` ausgewählt. Die Zielkalender-Auswahl ist für lange Kalenderlisten scrollbar.

Standardtitel für erzeugte Fahrt-Termine:

- Deutsch: `Deine Fahrt beginnt`
- Englisch: `Your drive starts`

Ein eigener Titel kann in den Einstellungen gesetzt werden.

## Teilen aus Karten-Apps und aktueller Standort

Android kann geteilte Adressen, `geo:`-Ziele, unterstützte Google-Maps-Links und OpenStreetMap-Marker an Drive Time Notifier übergeben. Das Ziel wird geprüft und anschließend in die Planung übernommen.

Das optionale Planungs-Popup über anderen Apps ist standardmäßig deaktiviert. Wird es aktiviert, fordert Android die notwendige Overlay-Berechtigung ausdrücklich an. Ohne Popup öffnet sich die normale Planungsansicht mit vorausgefülltem Ziel.

Der aktuelle Standort kann bei Start oder Ziel gezielt angefordert werden. Die App verwendet dafür keine dauerhafte Hintergrundortung.

## Ausschlussregeln

Die automatische Verarbeitung kann Termine vor jeder Routinganfrage anhand des Terminorts überspringen.

Unterstützt werden:

- exakter Text
- Text ohne Beachtung der Groß-/Kleinschreibung
- beliebiger Web-Link
- beliebige Telefonnummer
- regulärer Ausdruck

Regex-Regeln werden vor dem Speichern validiert.

## Automatische Verarbeitung

Die Automatik ist standardmäßig deaktiviert. Nur wenn sie aktiviert wurde, plant die App periodische Hintergrundarbeit.

Wenn sie deaktiviert ist, läuft die Verarbeitung nur:

- manuell in der App
- über App-Shortcuts
- über autorisierte externe Trigger

Automatische Routinganfragen verwenden längere Timeouts. Nach einem Fehler erfolgt ein zweiter Versuch. Schlägt auch dieser fehl, bietet eine Benachrichtigung **Fahrt öffnen** und **Wiederholen** an.

## App-Shortcuts ohne Bestätigung

Die registrierten App-Aktionen **Nächste Fahrt** und **Morgige Fahrten** starten die Hintergrundverarbeitung direkt. Sie öffnen weder die Hauptansicht noch einen Bestätigungsdialog. Kalenderzugriff, Startort und Ausgabe müssen vorher eingerichtet sein. Fehler erscheinen als Benachrichtigung; eine fehlende Berechtigung kann nicht still erteilt werden.

Die unsichtbare Shortcut-Activity ist nicht exportiert und verwendet einen eigenen Task. Android führt registrierte Shortcuts im Namen der App aus. Fremde Apps können diese Komponente nicht durch einen direkten Activity-Intent auslösen. Tasker und MacroDroid verwenden entweder den registrierten Android-Shortcut oder die unten beschriebenen Broadcasts mit Token und `mode=process`. `mode=open` öffnet weiterhin bewusst die Planung.

Dieser Fix entfernt die Bestätigung beim Start. Die Behandlung bereits vorhandener Fahrten und die Korrekturen der täglichen Zeitplanung sind separat in [PR #26](https://github.com/3115a083/drive-time-notifier/pull/26) enthalten und noch nicht Bestandteil dieses Fixes.

## Routinganbieter und Zugangsdaten

| Anbieter | Verkehr | Zugangsdaten |
| --- | --- | --- |
| TomTom | Live- und historische Verkehrsdaten | API-Key |
| Valhalla | OSM-Routing | kein Key am voreingestellten öffentlichen Endpoint |
| openrouteservice | OSM-Routing | API-Key |
| OSRM | OSM-Routing | kein Key am voreingestellten öffentlichen Endpoint |
| GraphHopper | OSM-Routing | API-Key |
| Google Routes | verkehrsbewusst | API-Key mit aktivierter Routes API |
| HERE Routing v8 | verkehrsbewusst | API-Key, keine App ID erforderlich |

HERE Routing v8 verwendet ausschließlich `apiKey`. Eine HERE App ID wird von dieser App weder benötigt noch übertragen.

## API- und Endpoint-Selbsttests

Jeder Provider kann einzeln direkt beim API-Key- oder Endpoint-Feld geprüft werden. Eine manuelle Fahrt ist dafür nicht erforderlich.

Status:

- graues Fragezeichen: ungeprüft
- rotes Ausrufezeichen: Prüfung fehlgeschlagen
- grüner Haken: Endpoint erreichbar und Zugangsdaten akzeptiert

Bei einem bereits grünen Status fragt die App vor einer erneuten Prüfung nach Bestätigung. Photon und Overpass werden direkt im gemeinsamen Netzwerk-Einstellungsdialog geprüft.

Jeder Test, der tatsächlich eine Provider-Anfrage sendet, erhöht den lokalen Request-Counter um eine Anfrage und kann zusätzlich beim Online-Kontingent des Providers zählen. Fehlender API-Key oder bereits erreichtes lokales Cap erzeugen keine externe Anfrage.

Photon wird separat geprüft und zählt nicht gegen die Routing-Caps.

## Request-Caps

Voreinstellungen:

- Valhalla: konservatives lokales Fair-Use-Limit
- openrouteservice: 2.000/Tag
- OSRM: konservatives lokales Fair-Use-Limit
- GraphHopper: 500/Tag
- Google Routes: 5.000/Monat
- HERE: 1.000/Tag
- TomTom: 2.500/Tag

Alle Werte und Zeiträume bleiben editierbar. Lokale Caps sind ein Schutzmechanismus, kein Provider-Abrechnungszähler und keine Garantie gegen Kosten.

## Fallback-Routing

Unter dem primären Provider kann eine geordnete Fallback-Liste konfiguriert werden. Provider ohne erforderlichen API-Key werden übersprungen. Der primäre Provider wird nicht zusätzlich in der Fallback-Liste geführt.

Die Übersicht verwendet kompakte monochrome Provider-Marken, soweit ein passendes Asset vorliegt. Sonst wird das allgemeine Routing-Symbol verwendet.

## Dynamischer Puffer

Zusätzlich zum festen Ankunftspuffer kann die App abhängig von der berechneten Fahrtdauer einen dynamischen Zusatzpuffer anwenden. Das Ergebnis zeigt den enthaltenen Puffer direkt an. Im Kalendereintrag steht er neben der Fahrtdauer in Klammern.

## Parkplätze und Ladesäulen

Die berechnete Route und Karte erscheinen zuerst. Gewählte Zusatzdaten werden danach unabhängig geladen. Die Ergebnisansicht zeigt den Status jeder Abfrage, erlaubt einen gezielten neuen Versuch und lässt sich auch ohne Zusatzdaten speichern.

Die Parkplatzsuche unterstützt eine einstellbare Trefferzahl, standardmäßig 10, einen Zielradius und einen Filter für kostenlose Parkplätze. Marker unterscheiden bekannte kostenlose, kostenpflichtige und nicht eindeutig ausgezeichnete Parkplätze. Die Suche berücksichtigt Knoten, Flächen und Relationen aus OpenStreetMap.

Die Ladesäulensuche unterstützt eine einstellbare Trefferzahl, standardmäßig 5, Zielradius, Mindestladeleistung, Betreiberfilter und mehrere gewünschte Steckertypen. Optional ergänzt die App öffentliche Registerdaten der Bundesnetzagentur. Eine gefundene Säule kann als Zwischenziel in die Route übernommen werden. Die verbleibende Strecke zum Ziel wird als Fußweg verlinkt.

Detailansichten zeigen verfügbare OpenStreetMap- und Registerangaben, darunter Adresse, Betreiber, Netzwerk, Steckertypen, Ladeleistung, Öffnungszeiten, Gebühren, Kapazität, Zugang, Quelle und Entfernung. Adressen und weitere Werte können markiert werden. Adressen besitzen zusätzlich eine Kopieraktion. Die App zeigt keine garantierte Echtzeitbelegung an.

## Photon und Overpass

Photon- und Overpass-Einstellungen liegen in einem gemeinsamen Dialog. Photon unterstützt einen frei konfigurierbaren HTTPS-Endpunkt. Für Overpass können mehrere HTTPS-Endpunkte eingetragen, sortiert, aktiviert und einzeln getestet werden. Die Voreinstellungen enthalten frei zugängliche globale Instanzen sowie klar gekennzeichnete Angebote, die eigene Zugangsdaten oder einen Vertrag voraussetzen können.

POI-Abfragen können auf verschiedene aktive Overpass-Instanzen verteilt oder nacheinander über dieselbe Fallback-Reihenfolge gesendet werden. Die App behandelt Überlastung, Zeitüberschreitungen und HTTP 429 mit begrenzten Versuchen, Endpunktwechsel und einer Abkühlzeit. Suchradius, Trefferzahl, Laufzeit und Antwortgröße sind begrenzt. Geladene Daten werden nur als strukturierte POI-Daten verarbeitet und nicht als Code ausgeführt.

## Diagnose und Updates

Fünf Berührungen auf `Vibecoded with ❤️` öffnen die Netzwerkdiagnose unter den Automatisierungs-Schnittstellen. Der Zustand bleibt beim Wechseln der Einstellungsseite erhalten. Die scrollbare und kopierbare Ausgabe enthält nur diagnosebezogene Einstellungen, Dienste, Laufzeiten, Ergebnisse und gekürzte Fehlerantworten. Der Bereich kann wieder geschlossen werden.

Die integrierte Update-Prüfung vergleicht die installierte Version mit öffentlichen GitHub-Releases. Updates werden nicht ohne Zustimmung installiert.

## Gerätewechsel und Backup

Die App kann Einstellungen und gespeicherte Provider-API-Keys in eine passwortgeschützte Datei exportieren und auf einem anderen Gerät wieder importieren.

Technisch verwendet das Backup AES-GCM mit PBKDF2-HMAC-SHA256. Das Passwort muss mindestens 8 Zeichen lang sein.

Bewusst nicht übertragen werden:

- Automatisierungs-Token
- lokale Request-Zähler
- API-/Endpoint-Teststatus

Kalender-IDs können zwischen Geräten abweichen. Nach einem Import sollten Quell- und Zielkalender deshalb geprüft werden.

## Automatisierungs-Schnittstellen

Externe Broadcasts benötigen ein pro Installation erzeugtes kryptografisch zufälliges 256-Bit-Token. Der Token kann kopiert und nach Bestätigung rotiert werden. Beim Rotieren wird der alte Token sofort ungültig.

### Morgige Fahrten verarbeiten

```text
Action: de.drivetime.notifier.ACTION_PROCESS_NEXT_DAY
Package: de.drivetime.notifier
token=<TOKEN>
```

### Nächste anstehende Fahrt ohne Rückfrage

```text
Action: de.drivetime.notifier.ACTION_NEXT_DRIVE
Package: de.drivetime.notifier
token=<TOKEN>
```

Der Broadcast sucht den nächsten passenden Termin in den ausgewählten Quellkalendern und verarbeitet ihn im Hintergrund. Kein Activity-Start und keine Bestätigung sind erforderlich.

### Einzelne Fahrt verarbeiten

```text
Action: de.drivetime.notifier.ACTION_PROCESS_EVENT
Package: de.drivetime.notifier

token=<TOKEN>
mode=process
origin=<STARTADRESSE>
destination=<ZIELADRESSE>
arrival_millis=<UNIXZEIT_MILLISEKUNDEN>
previous_end_millis=<OPTIONAL>
```

## Build

Voraussetzungen:

- JDK 17
- Android SDK 37
- Gradle 9.6.0

Vollständige Prüfung:

```text
gradle clean test lint assembleDebug assembleRelease
```

## Lizenz

MIT, siehe [LICENSE](LICENSE).

Drittanbieter-Hinweise: [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)

## Haftungsausschluss

Die App wird **AS IS** bereitgestellt. Es gibt keine Garantie für Routen, Fahrzeiten, Verkehrsdaten, Parkplätze, Ladesäulen, Kalenderdaten oder die dauerhafte Verfügbarkeit externer APIs. Nutzer bleiben für Provider-Verträge, API-Nutzung und entstehende Kosten verantwortlich.


## Nächste große Version

Fuß- und Radwege mit eigenen Zeitpuffern und optionaler entfernungsabhängiger Automatik sind vorbereitet, aber in 1.4.0 noch nicht implementiert. [Anforderungen, Architektur und Abnahmetests](docs/WALKING_CYCLING_PLAN.md).
