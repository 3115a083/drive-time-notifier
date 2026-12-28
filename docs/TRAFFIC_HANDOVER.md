# Traffic beta · 2026-12-17

PR 44, af7f80f. Development snapshot, no APK approval or public release.

## Deutsch

Bei deaktivierten Zusatzdiensten bleiben die bisherigen Einstellungen erhalten. Die Reihenfolge speichert stabile IDs. Server und Autobahn übernehmen ihre bisherige relative Position. Neue kommerzielle Dienste sind opt-in. Beim Server genügt zum Speichern eine gültige HTTPS-Basisadresse ohne /v1 mit vollständigen optionalen Headern. Header gehören zur jeweiligen Basisadresse. Der separate Test sendet zwei bis vier Anfragen mit Berliner Testpunkten. Eigene Betriebskosten sind möglich.

Ein Produkttest prüft nur den konkreten Zugriff. Vertrag, Hintergrundnutzung, Preise, Speicherung und Attribution sind pro Konto zu prüfen. Routing- und Produktanfragen verbrauchen das gemeinsame lokale Limit. TomTom verwendet mehrere Rechtecke, HERE gegebenenfalls mehrere Korridore. Google liefert Fahrtdauer und Verkehrsintensität. Die App erzeugt keine Traffic-Stats-Aufträge. Nur berechtigte Berichte für vollständige Fahrten öffnen. Die Anzeige verknüpft keine fremde Statistik automatisch mit einer geplanten Fahrt.

Die vorläufigen Werte bewerten Straßenklassen, Ereignis- oder Verteilungsumfang, Geometrie, Zeitbezug und quantitative Angaben mit je 0 bis 2 Punkten. Sie messen weder Verfügbarkeit noch Genauigkeit. Der Server bleibt unbewertet. Die amtliche Angabe bezieht sich auf die Quellenklasse.

## English

Order persists by ID. The legacy motorway and server priority is retained. Newly added paid products require manual activation. Credentials and usage limits are shared with routing. Test the HTTPS server separately after saving. Each test sends health and capabilities requests plus one functional call per advertised product using public Berlin coordinates. Credentials are scoped to the endpoint.

TomTom uses bounding boxes and HERE uses corridors. Large routes can require several requests. Recalculation may require address lookup and routing. Google provides ETA and speed classes. Traffic Stats reads existing job status and displays full-traversal travel time percentiles from approved JSON or gzip files in memory. It never submits jobs. Access rights, tariffs and attribution depend on the account. Scores estimate road classes, event or distribution breadth, geometry, time resolution and quantitative detail, each worth 0–2 points.

| Source | Roads | Scope | Geometry | Time | Values |
|---|---:|---:|---:|---:|---:|
| TomTom | 2 | 2 | 2 | 2 | 1 |
| HERE | 2 | 2 | 2 | 2 | 1 |
| Google | 2 | 1 | 1 | 1 | 1 |
| Autobahn | 1 | 2 | 1 | 1 | 1 |
| Official class only | 2 | 2 | 1 | 1 | 1 |
| Traffic Stats | 2 | 2 | 1 | 2 | 2 |

## Update · 17.12.2026

[Wetter, Verkehrsprognose und künftige Mobilithek-Anbindung](WEATHER_AND_TRAFFIC_SCOPE.md). Die Mobilithek ist als künftige Quelle eingeplant. Ein freigegebenes Abo ist für diese Entwicklungsstufe nicht erforderlich. Der automatische Abgleich historischer Berichte mit Fahrten sowie die Gerätemessung und die Tests mit eigenen kommerziellen Zugangsdaten stehen weiterhin aus.
