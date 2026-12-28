## 1.4.3-beta · Traffic DE

Separate local notification tests, recoverable blocked alerts, accurate check states and revised trip cards. Version code 26.

Added independent DWD weather warnings, regional MobiData BW roadworks, service categories and first-plan traffic ETA reuse. Google intensity and pessimistic scenarios are optional additional calls. Mobilithek moved to the roadmap.

Unreleased development snapshot. Added ordered traffic cards, offline HTTPS configuration, functional server probes, authenticated incident and congestion requests, report status lookup and local Traffic Stats import. [Open items](docs/TRAFFIC_HANDOVER.md).

[API](docs/TRAFFIC_SERVER_API.md) · [Provider](docs/TRAFFIC_PROVIDERS.md) · [QA](docs/TRAFFIC_QUALITY.md)

# Changelog

## 1.4.3-beta beta (2026-12-08)

- Optional Autobahn traffic monitoring, default check 60 minutes before departure, with per-trip switches and deletion in the bell overview.
- Directed motorway matching, buffer-aware risk warnings, bounded background work and explicit missing-data states.
- Optional Autobahn charging locations supplement destination searches without live-occupancy claims.
- Geocoder fallback continues after empty responses; next-drive failure notifications identify the failing stage.
- Public 1.4.0 remains current. Public 1.5 is planned after beta acceptance.


## 1.4.0

Public release of the complete tested development line, including the planner map fix.

- Add optional local route history with retention settings, planned journey times, map details and direct calendar saving without recalculation.
- Improve hands-off shortcuts, calendar automation, duplicate handling and daily scheduling.
- Preserve user-entered drafts across delayed saves, settings updates and asynchronous location results.
- Add ordered routing, Photon and Overpass service lists with endpoint tests, persistent health indicators and request limits.
- Support multiple encrypted authentication headers scoped to the configured endpoint.
- Autosave endpoint fields while preserving explicit saving of the default location.
- Bound and deduplicate Overpass requests, cache recent successful results and preserve partial parking/charging results.
- Improve routing/geocoding timeout diagnostics while redacting private request information.
- Fix planner map fitting before layout, retain direct tile delivery and use the original OpenStreetMap source policy.
- Keep all existing routing, parking, charging, sharing, overlay, backup and calendar features.
- Preserve the official package identity and existing release signing key.

Walking and cycling are planned for the next major feature release and are not enabled in 1.4.0. See docs/WALKING_CYCLING_PLAN.md.

## 1.4.2, development

- Batch parking and charging Overpass selectors when split mode is off, retaining category limits.
- Share identical in-flight requests and cancel HTTP work when its final consumer leaves.
- Bound successful raw response caching to 16 entries, 8 MiB including keys and five minutes using atomic LRU operations.
- Preserve endpoint order, skip temporarily failing endpoints and bound enrichment to two sequential HTTP attempts within 60 seconds.


## 1.4.3-beta, development

- Display service order outside cards, bundled service images, persistent health and last response time.
- Add optional encrypted, endpoint-scoped header authentication for Photon, Overpass, OSRM and Valhalla.
- Keep default-location drafts separate from the saved location until explicit Save.
- Pin release Actions to immutable commits and avoid persisted checkout credentials.


## 1.4.0, development

- Ordered routing service list with drag handles, per-provider credentials, endpoint tests and limits.
- Keyless routing services are preconfigured; add other providers explicitly.
- Visible Photon and Overpass endpoint lists with ordering, addition and individual tests.
- Move history settings before backup and match the settings style.
- Clip offline history maps and keep captions in separate list items.
- Save recorded history plans directly to the selected calendar without recalculation.
- Increase Overpass budgets to include server queueing, validate runtime errors, support GET transport and cache recent results.

## 1.3.3, development

- Preserve numeric and text drafts during pauses, delayed saves and settings updates.
- Keep blank and invalid intermediate input visible; save only validated numeric values.
- Preserve edited history limits and endpoint lists during background updates.
- Prevent delayed location/calendar responses from replacing newer edits.
- Add editor ownership rules and Compose regression coverage.

## 1.3.1

Planning popup styling and timeout reliability fixes.

- Replaces the legacy white system-overlay form with the app’s Compose Material theme, configured colors, rounded surfaces and light/dark appearance.
- Adds themed address autocomplete, saved-place chips, arrival date/time controls and buffer input to the actual system overlay.
- Shows location progress and recoverable errors inside the popup and ignores results from an obsolete popup session.
- Requests all permitted enabled location providers instead of waiting only for GPS, and reuses sufficiently accurate positions no older than two minutes.
- Keeps approximate-location support and bounded, user-initiated location lookup without background tracking.
- Cancels abandoned Photon autocomplete and shared-link HTTP calls when their coroutine is cancelled.
- Avoids an extra global Photon query when a local address search already found matches.
- Gives supported map shortlinks a bounded 15-second overall resolution budget instead of repeated five-second failures.
- Preserves the disabled-by-default overlay option and explicit Android permission requirement.

## 1.3.0

Map sharing, on-demand location and cross-platform automation release.

- Adds Android share targets for street addresses, `geo:` targets, OpenStreetMap markers and supported Google Maps links so destinations can be handed directly to Drive Time Notifier.
- Adds on-demand current-location actions for start and destination. Location is requested only after an explicit user action and is not collected in the background.
- Adds an optional planning popup over other apps for shared destinations. It remains disabled by default and requires explicit Android overlay permission before it can be enabled.
- Adds a refresh action in the appointment picker so newly created or newly synchronized calendar events can be loaded without closing the picker.
- Hardens shared-link resolution with allowlisted HTTPS hosts, bounded redirects, validated coordinate ranges and bounded input sizes.
- Hardens custom network endpoints, redirect handling and diagnostic redaction so credentials and sensitive URL components are not leaked into debug output.
- Requires confirmation for exported launcher automation actions that can schedule calendar-writing work. Token-authenticated broadcast automation remains available for unattended integrations.
- Updates the Android build stack and runtime dependencies while keeping the existing Android 8.0 minimum and public package identity.
- Adds a German and English Apple Shortcuts construction guide with example configuration for OSRM, Google, TomTom and HERE, fixed and dynamic buffers, and calendar alerts.
- Keeps the public Android release functionally aligned with the tested 1.3.1 debug feature line, except for the public version name, package identity and signing.

## 1.2.0

Parking, EV charging and network reliability release.

- Shows the calculated route and map immediately, then enriches the result with parking and charging data in independent background steps.
- Shows loading, success and failure states for supplementary requests, supports individual retries and permits saving a drive when optional POI data is unavailable.
- Removes speed-camera lookup and its request load from the app.
- Adds configurable parking search with a default of 10 results, destination radius, free-only filtering, OpenStreetMap relation support and fee-aware marker colors.
- Adds configurable public charging search with a default of 5 results, destination radius, minimum power, operator and multi-connector filters.
- Adds optional charging-station enrichment and deduplication with the German Federal Network Agency register.
- Supports routing through a selected charger and links the remaining distance to the destination as a walking route.
- Expands parking and charging details with available address, operator, network, connector, power, opening-hours, fee, access, capacity, source and distance data.
- Makes POI detail values selectable and adds a dedicated address copy action.
- Moves Photon and Overpass configuration into one compact dialog with tests placed below their respective endpoint fields.
- Supports multiple ordered Overpass HTTPS endpoints, visible presets, individual enablement and tests, split-server mode or a shared fallback chain.
- Handles HTTP 429, HTTP 5xx, timeouts and short-lived DNS failures with bounded failover, cooldowns and diagnostic reporting.
- Moves parking, charging and fallback-routing options into focused settings dialogs.
- Adds a persistent, closable and copyable network-debug panel unlocked by five taps on `Vibecoded with ❤️`.
- Displays the applied dynamic buffer in the route result and in generated calendar entries.
- Fixes stale duplicate detection after deleting an existing drive entry and keeps an explicit Save anyway action when a conflict remains.
- Adds a GitHub release update check styled consistently with the repository link.
- Extends encrypted backup and restore to the new routing, Photon, Overpass, parking and charging settings.
- Keeps network input HTTPS-only, bounds remote response processing and treats downloaded POI data strictly as data.

## 1.1.0

Feature and reliability release.

- Background next-day processing now runs through WorkManager with foreground-service support and a cancellable progress notification.
- Launcher shortcuts run without opening the main app UI. The next-drive shortcut resolves the next calendar event in the background.
- Automatic processing detects existing Drive Time Notifier entries before making new routing requests to reduce duplicate calendar entries and unnecessary API usage.
- Duplicate handling offers explicit Save anyway and Cancel actions.
- Added stable local identity markers for automatically created drive entries plus compatibility detection for older entries.
- Routing fallbacks now use provider-specific timeouts, so a slow primary provider does not consume the entire fallback window.
- Provider request limits and timeout values are editable in an Advanced section for each routing provider.
- Start and destination geocoding are reused across a fallback chain instead of being repeated for every provider.
- Photon address lookup was optimized to avoid unnecessary global lookup after a local result.
- Encrypted backups now include provider timeout settings.
- Backup import validates the Drive Time Notifier file header before requesting the password.
- Device-specific calendar IDs and calendar start-location assignments are not imported. Source and target calendars must be selected again on the destination device.
- Calendar reselection after import refreshes the current device calendar list before opening the picker.
- Import calendar dialogs can be canceled from the prompt, source picker or target picker without leaving the app stuck in the import flow.
- Imported API keys are only applied after calendar reselection completes successfully, so canceling an import leaves the current installation unchanged.
- Failed provider connectivity states can be long-pressed to re-run the connectivity test without changing the selected provider.
- Debug builds use a separate application ID and app label so they can be installed alongside the official release build.
- Added and extended unit coverage for automatic drive identity and provider defaults.

## 1.0.0

First public release.

- Manual and calendar-based drive planning
- Android source and target calendar selection
- Default and additional saved start locations
- Per-calendar start locations for automatic processing
- Configurable arrival buffers and reminders
- TomTom, Valhalla, openrouteservice, OSRM, GraphHopper, Google Routes and HERE Routing v8
- Ordered fallback routing providers
- Daily, weekly and monthly local request caps
- Individual API and endpoint self-tests with status indicators
- Photon address autocomplete/geocoding
- Optional OpenStreetMap parking and speed-camera enrichment
- Automatic next-day processing with retry and error notifications
- Exclusion rules including regular expressions
- ICS save/share and direct calendar output
- Tasker, MacroDroid and external broadcast integrations
- Per-installation automation token with rotation
- Launcher shortcuts
- Password-protected encrypted settings/API-key backup and import for device migration
- Material You, multiple color palettes and light/dark/system appearance
- German and English UI
- Adaptive, round and legacy launcher icons
- Privacy-oriented routing that does not send calendar titles or descriptions to routing providers
