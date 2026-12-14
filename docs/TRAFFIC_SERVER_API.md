# Route traffic v1

The [OpenAPI document](traffic-server/openapi.yaml) is JSON-compatible YAML. [Examples](traffic-server/examples) are synthetic and use a frozen clock (2026-12-14T06:55:30Z). Never use demonstration warnings to plan a real trip.

1. Install n8n in an isolated test environment. Import health, capabilities, forecast and incidents from [n8n](traffic-server/n8n) as four separate workflows. Leave the collector off. Configure identical Header Auth credentials for all webhooks before activating them. No keys are included.
2. Use a valid TLS certificate, restrict access, expose only /webhook/v1/{health,capabilities,forecast,incidents}, disable proxy body/access logs and n8n execution retention, reject requests over 1 MiB, rate limit, validate schema and enforce authentication at the reverse proxy. Do not expose the editor. Do not forward routing credentials. Use the production webhook URL, not webhook-test.
3. Example with fictional input from the repository root (omit the header only on an isolated unauthenticated mock):
```sh
curl -fsS -H "X-Test: $TEST_HEADER" "$BASE/v1/capabilities"
curl -fsS -H "X-Test: $TEST_HEADER" -H 'Content-Type: application/json' --data-binary @docs/traffic-server/examples/request.json "$BASE/v1/forecast"
```
4. In Traffic data select the server and enter the HTTPS base ending in /webhook, configure the same header, test, then enable explicitly. The mock returns DEMO, 3000 s expected, P90 3360 s and a fictional 1200 s incident. Remove the source after testing. No server is included in the app.

POST only route geometry (WGS84 longitude first, 2–12000 points), opaque random ID and timing/reference metadata. Departure is primary, arrival is a constraint. Times are UTC; compare independent samples in Europe/Berlin by weekday, half-hour, applicable UTC offset on repeated DST hours and holiday context. Missing spring slots are not zero observations. Durations are integer seconds. Report sorted non-overlapping edge ranges [fromIndex,toIndex), measured by distance. Return only incidents confirmed along those edges. Live expiry is the earliest of validUntil, declared age and five minutes. Cap 500 incidents, 2 MiB response, 15 s per call (30 s worker). A live response may also supply expectedDurationSeconds with windowStart/windowEnd for the same full route. Unknown values are optional/null. Invalid input: 400/413/422; authorization: 401/403; temporary: 429/503 with Retry-After. Do not echo credentials. Errors and stale answers are not empty reports.

## Optional ingestion

[Schema](traffic-server/schema.sql) is a PostgreSQL example, not a deployed service. Use restricted database credentials. Configure a new source ID per licensed version, attribution, modification notice and retention. Leave archive_allowed false until explicitly permitted. Run retention statements daily. For each authorized HTTPS feed duplicate collector.json, set DTN_LICENSED_FEED, DTN_SOURCE, DTN_DIRECTION, DTN_VERSION in an isolated instance or replace expressions with controlled configuration. Select the HTTP credential and both PostgreSQL credentials in n8n. Use manual runs before scheduling within feed cadence. Restrict outbound hosts. The example accepts one numeric speed per unprefixed DATEX measurementSiteReference with measurementTimeDefault and measuredValue. Adapt namespaces, units, direction and segment mapping to each verified schema. Not a generic parser for situation reports. No data if fields are missing. Never convert event counts or hourly volume to speeds.

For segment estimates join directed, contiguous segment samples in traversal order, advancing time by length/speed. Reject missing, stale or zero-speed intervals and incomplete paths. Label segment_estimate. Only populate journey_sample with authorized, independent complete trips and matching reference, never with proprietary responses. Never sum segment percentiles. Use distribution with a comparable corridor and date range; externally calibrate before setting calibrated=true. Publish data licence and attribution via capabilities. Replace all DEMO handlers and metadata before real operation; collector does not turn the mock into production.

Validation: static workflow inspection and Node execution of mock Code nodes, schema checks and Android parser fixtures. No n8n import, SQL runtime or public deployment verified.
