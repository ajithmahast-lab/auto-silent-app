# Sentinel Mobile App — Architecture Specification

**Status:** Architecture baseline  
**Target platform:** Android  
**Client framework:** Python Flet  
**Backend bridge:** FastAPI on the Windows host  
**Network:** Private Tailscale network  
**Authentication:** `X-App-Pin` request header

---

## 1. Purpose and scope

Sentinel Mobile is a secure Android remote dashboard and control surface for the Windows-based `nifty-sentinel-ai` trading engine. The Android app is built with Python Flet and communicates with a small FastAPI service hosted beside the engine.

The mobile app is an operator interface, not a second trading engine. Market analysis, strategy evaluation, risk decisions, order execution, broker integration, and authoritative engine state remain on the Windows host. The phone requests permitted actions and renders the bridge's reported state.

The initial product should provide a clear read-only overview and progressively expose carefully guarded control surfaces. It must remain useful when the engine is stopped, disconnected, or reporting an error.

### Goals

- Provide an at-a-glance view of engine health, market/session state, strategy status, positions, orders, and recent events.
- Support a modular, multi-level navigation model so overview, monitoring, and sensitive controls remain distinct.
- Expose only explicitly allow-listed bridge operations.
- Work over the private Tailscale network without exposing the bridge to the public internet.
- Authenticate every app API request with the configured `X-App-Pin` header.
- Make connection state, stale data, failures, and command outcomes visible to the operator.
- Keep the mobile client decoupled from the Windows engine's internal Python modules.

### Non-goals

- Running the trading engine, strategy logic, broker SDK, or order engine on Android.
- Direct database, filesystem, shell, or broker access from the mobile app.
- Bypassing the engine's existing authentication, risk guard, or order validation.
- Treating a successful HTTP response as proof that a trade was filled.
- Exposing arbitrary remote command execution or a generic RPC endpoint.

---

## 2. System context and high-level architecture

The system consists of three trust boundaries:

1. **Android / Flet client** — presentation, navigation, local input validation, connection management, and operator confirmation.
2. **FastAPI bridge (`mobile_bridge.py`)** — authenticated, allow-listed HTTP façade, request validation, response normalization, and controlled access to engine-owned interfaces.
3. **Windows trading engine (`nifty-sentinel-ai`)** — source of truth for engine state and the only component allowed to make trading and risk decisions.

All mobile-to-host traffic travels through the private Tailscale network. The bridge should bind to an address/interface reachable through Tailscale only, or be protected by host firewall rules that restrict inbound access to the Tailscale interface and trusted tailnet peers.

```text
+------------------------------+
| Android device               |
| Python Flet application      |
|                              |
| Screens / Navigation        |
| View models / State          |
| API client / PIN provider    |
+---------------+--------------+
                |
                | HTTPS preferred; private tailnet route
                | X-App-Pin: <configured PIN>
                v
+------------------------------+
| Windows host                 |
| Tailscale interface          |
|                              |
| +--------------------------+ |
| | FastAPI mobile_bridge.py | |
| | Authentication           | |
| | Request/schema validation| |
| | Allow-listed operations  | |
| | Response normalization  | |
| +-------------+------------+ |
|               |              |
|               v              |
| +--------------------------+ |
| | nifty-sentinel-ai        | |
| | Engine / risk / orders   | |
| | Authoritative state      | |
| +--------------------------+ |
+------------------------------+
```

### Architectural rules

- The bridge is the sole network API for the mobile app.
- The app must not import or duplicate engine internals.
- The bridge must call supported engine interfaces and read-only state providers; it must not mutate engine-owned state through ad hoc object access.
- Trading and safety policy remain enforced by the Windows engine. Mobile-side checks are usability safeguards, never the security boundary.
- API responses must be explicit, versionable, and free of secrets.
- A lost connection must never be interpreted as a successful command or as permission to retry a non-idempotent operation.

---

## 3. Repository and module layout

The implementation should evolve toward a small, feature-oriented structure. Names may be adjusted to match the chosen Flet packaging conventions, but responsibilities and dependency direction must remain intact.

```text
auto-silent-app/
├── SPEC.md
├── README.md
├── pyproject.toml                 # or requirements.txt, choose one dependency source
├── app.py                         # Flet entry point; composition only
├── src/
│   └── sentinel_mobile/
│       ├── __init__.py
│       ├── config/
│       │   ├── settings.py        # endpoint and non-secret app settings
│       │   └── secure_store.py    # PIN storage abstraction
│       ├── core/
│       │   ├── api_client.py      # HTTP transport and auth header
│       │   ├── connection.py      # reachability / heartbeat state
│       │   ├── errors.py          # typed client errors
│       │   ├── models.py          # shared response/domain models
│       │   └── state.py           # app/session state
│       ├── navigation/
│       │   ├── routes.py
│       │   └── shell.py
│       ├── features/
│       │   ├── dashboard/
│       │   │   ├── view.py
│       │   │   └── view_model.py
│       │   ├── engine/
│       │   │   ├── view.py
│       │   │   └── view_model.py
│       │   ├── market/
│       │   │   ├── view.py
│       │   │   └── view_model.py
│       │   ├── positions/
│       │   │   ├── view.py
│       │   │   └── view_model.py
│       │   ├── orders/
│       │   │   ├── view.py
│       │   │   └── view_model.py
│       │   ├── events/
│       │   │   ├── view.py
│       │   │   └── view_model.py
│       │   └── controls/
│       │       ├── view.py
│       │       └── view_model.py
│       ├── components/
│       │   ├── status_badge.py
│       │   ├── metric_card.py
│       │   ├── confirm_dialog.py
│       │   └── empty_state.py
│       └── theme/
│           └── theme.py
├── tests/
│   ├── unit/
│   └── integration/
└── assets/
    └── icons/
```

### Dependency direction

- `app.py` wires configuration, API client, state, and navigation.
- Feature views depend on their view models, not on HTTP details.
- View models depend on typed services/models, not on Flet controls.
- `core/api_client.py` owns HTTP transport and authentication-header injection.
- Feature modules must not call each other through circular imports. Shared behavior belongs in `core/` or `components/`.
- Secrets are accessed only through the secure-store abstraction; they must never be embedded in source, assets, logs, URLs, or ordinary configuration files.

---

## 4. Navigation and multi-level experience

Use a predictable navigation hierarchy. Keep frequently used monitoring views shallow and place potentially disruptive controls behind a separate route and explicit confirmation.

### Level 0 — Application shell

Persistent shell elements:

- Connection indicator: connected, connecting, disconnected, or authentication required.
- Engine indicator: running, stopped, starting, stopping, degraded, or unknown.
- Last successful refresh timestamp and stale-data indicator.
- Primary navigation and a visible emergency/stop-status area (status first; actions only when supported and guarded).

### Level 1 — Primary destinations

1. **Dashboard** — consolidated health and summary metrics.
2. **Engine** — lifecycle state, mode, uptime, and diagnostic status.
3. **Market** — market/session state and data freshness.
4. **Portfolio** — positions, exposure, and P&L as reported by the engine.
5. **Orders** — working, completed, rejected, and cancelled orders.
6. **Activity** — recent engine events and audit-friendly command outcomes.
7. **Controls** — restricted operational controls, separated from routine monitoring.
8. **Settings** — bridge endpoint, connection test, PIN setup/change, refresh preferences, and app information.

### Level 2 — Detail views

Each destination may open a detail page. Examples:

- Portfolio → position detail → associated orders/events.
- Orders → order detail → status transitions and engine/broker response.
- Activity → event detail → timestamp, severity, component, and correlation identifier.
- Engine → diagnostic detail → sanitized subsystem health.

### Level 3 — Sensitive action flow

Sensitive operations use a dedicated flow:

1. Select an explicitly supported action.
2. Display the target, current state, and consequences.
3. Require an explicit confirmation gesture; require an additional confirmation for high-impact actions.
4. Send the command once with a unique request/idempotency identifier.
5. Show the bridge's acknowledgement separately from the engine's eventual state transition.
6. Refresh authoritative state and display success, rejection, timeout/unknown, or failure.

No sensitive command should be triggered by a navigation tap, a swipe intended for navigation, or an unconfirmed toggle.

---

## 5. Feature requirements

### 5.1 Dashboard

Display a compact operational summary:

- Bridge connectivity and last successful response.
- Engine lifecycle state and operating mode.
- Current market/session state and market-data timestamp.
- Strategy/automation state when supplied by the bridge.
- Position count and aggregate exposure/P&L only when available and clearly timestamped.
- Recent warnings/errors and latest command outcome.

Every metric must support an unavailable state. Do not substitute zero for missing or unknown values.

### 5.2 Engine

Show lifecycle status, uptime, operating mode, and sanitized component health. Start/stop/restart controls are disabled by default until an explicit bridge operation and engine-side authorization policy are implemented. Never imply that a requested transition completed before the bridge/engine confirms it.

### 5.3 Market

Show market open/closed/session state and the freshness of the underlying data. Include source timestamps and an explicit stale/unknown state. The phone must not invent exchange calendar state or derive trading permission solely from a clock.

### 5.4 Portfolio and positions

Render only values returned by the bridge. Include symbol, quantity, side, average price, mark/last price, unrealized/realized P&L, and timestamp where supplied. Clearly distinguish unavailable fields from zero. This screen is informational; it does not provide a path to bypass risk or execution rules.

### 5.5 Orders

Show order identifiers, symbol, side, quantity, order type, price, lifecycle status, and timestamps when present. Distinguish submitted, acknowledged, open, partially filled, filled, cancelled, rejected, and unknown states. A network timeout after submission must be displayed as **outcome unknown** until reconciled from authoritative order state; never blindly resubmit.

### 5.6 Activity and diagnostics

Show a bounded, paginated or cursor-based event feed. Include timestamp, severity, component, concise message, and correlation/request ID. Do not display PINs, access tokens, broker credentials, account secrets, or sensitive raw exception traces.

### 5.7 Controls

Controls are capability-driven: the client may render only actions explicitly advertised by the bridge for the current authenticated user/session and engine state. Each action must have a documented request schema, authorization rule, risk implications, idempotency behavior, and outcome model.

The app must not expose arbitrary Python, shell, filesystem, database, or unrestricted HTTP actions. Engine-side risk guards and order validation remain mandatory for every trading-related operation.

### 5.8 Settings

Provide configuration for the Tailscale-reachable bridge base URL, connection test, PIN enrollment/update, refresh interval, and diagnostic export policy. Validate endpoint syntax and require a private tailnet-reachable host configuration. Do not place the PIN in the endpoint URL or persist it in plaintext preferences.

---

## 6. FastAPI bridge contract

The bridge entry point on the Windows engine host is `mobile_bridge.py`. It should be a separately understandable API layer with explicit dependencies on the engine's supported interfaces.

### 6.1 API principles

- Prefix endpoints with `/api/v1`.
- Use JSON request and response bodies.
- Use Pydantic models for all externally supplied request bodies and structured responses.
- Return consistent error envelopes with a stable error code and request ID.
- Set bounded request sizes, timeouts, and response pagination limits.
- Expose only an allow-list of routes and actions.
- Do not expose FastAPI's interactive documentation endpoints on an untrusted interface in production; disable or restrict them as part of deployment.
- Provide a health/readiness route that does not disclose secrets or sensitive host details.

### 6.2 Initial endpoint proposal

| Method | Endpoint | Purpose | Mutability |
|---|---|---|---|
| GET | `/api/v1/health` | Bridge liveness/version | Read-only |
| GET | `/api/v1/status` | Engine status and freshness | Read-only |
| GET | `/api/v1/dashboard` | Aggregated dashboard snapshot | Read-only |
| GET | `/api/v1/market` | Market/session snapshot | Read-only |
| GET | `/api/v1/positions` | Position list | Read-only |
| GET | `/api/v1/orders` | Order list with filters/cursor | Read-only |
| GET | `/api/v1/orders/{order_id}` | Order detail | Read-only |
| GET | `/api/v1/events` | Recent events with cursor | Read-only |
| GET | `/api/v1/capabilities` | Supported operations for this client/session | Read-only |
| POST | `/api/v1/commands/{command_name}` | Request a named, allow-listed operation | Guarded |

This table is a contract proposal, not a claim that the endpoints already exist. Implement only routes backed by verified engine interfaces. Do not create generic endpoints such as `/exec`, `/shell`, `/python`, or arbitrary object/method dispatch.

### 6.3 Response envelope

Use a consistent envelope where practical:

```json
{
  "ok": true,
  "request_id": "opaque-correlation-id",
  "server_time": "2026-01-01T09:30:00Z",
  "data": {}
}
```

Errors should use a stable shape:

```json
{
  "ok": false,
  "request_id": "opaque-correlation-id",
  "error": {
    "code": "AUTHENTICATION_FAILED",
    "message": "Request could not be authenticated."
  }
}
```

The example timestamps and identifiers are illustrative. The bridge must emit actual UTC timestamps and unique request identifiers. Error messages must not reveal whether a guessed PIN was close or expose internal secrets.

### 6.4 Command lifecycle

A command response should represent **accepted**, **rejected**, or **completed** accurately. For asynchronous engine operations, return a command/request ID and a pending/accepted state; provide a way to reconcile the final result. Acknowledgement is not execution completion, and execution completion is not necessarily a broker fill.

For every command:

- Validate command name against a fixed allow-list.
- Validate the request with a command-specific Pydantic schema.
- Verify authentication and any additional authorization requirements.
- Enforce engine state preconditions and rate limits.
- Require an idempotency key for non-idempotent operations.
- Record a sanitized audit event and correlation ID.
- Delegate the operation to the engine's supported public interface.
- Preserve the engine's risk checks and report their rejection clearly.
- Return a normalized result without leaking internal objects or credentials.

---

## 7. Authentication and security

### 7.1 Required PIN header

Every mobile API request, including health/status calls, must include:

```http
X-App-Pin: <configured-app-pin>
```

The bridge must reject missing or invalid PINs before performing any protected operation. Do not transmit the PIN in a query parameter, URL path, or request body.

### 7.2 PIN handling

- Configure the PIN independently on the Windows host and Android client; never commit it.
- Store the Android PIN using an OS-backed secure storage mechanism where supported by the Flet packaging/runtime. If secure storage is unavailable, fail closed or clearly require re-entry; do not silently fall back to plaintext storage.
- Store only a salted, appropriately slow password hash on the host, using a well-maintained password-hashing implementation. Compare securely and avoid logging submitted values.
- Use a sufficiently long, high-entropy PIN/passphrase; a short numeric PIN is vulnerable to online guessing and must be protected by strict throttling.
- Rate-limit failed authentication attempts, apply increasing delays/temporary lockout, and log sanitized security events.
- Rotate the PIN if it may have been exposed. Support revocation/reconfiguration without rebuilding the Android package.
- Never include the PIN in exception text, telemetry, analytics, crash reports, or screenshots intended for support.

### 7.3 Transport and network

- Prefer HTTPS even over Tailscale, with certificate validation enabled. Never disable TLS verification to work around certificate issues.
- Restrict bridge access to the tailnet and intended devices using Tailscale ACL/grants and host firewall rules.
- Do not port-forward the bridge from the public internet.
- Bind the service to a Tailscale-reachable interface or otherwise verify that non-tailnet interfaces cannot reach it.
- Use explicit connection and read timeouts.
- Treat tailnet membership as network access control, not a replacement for `X-App-Pin` authentication.

### 7.4 Least privilege and operational hardening

- Run the bridge under a dedicated, least-privileged Windows account where practical.
- Keep broker secrets and engine configuration out of bridge responses.
- Restrict CORS to the minimum necessary; native app requests should not require permissive wildcard CORS.
- Disable debug mode and public interactive API docs in production.
- Validate every input, cap payload sizes, and avoid unsafe deserialization.
- Keep dependencies patched and pin/review dependency versions.
- Maintain sanitized access logs and audit records for sensitive commands.
- Do not provide arbitrary remote code execution, command-line execution, file browsing, or database administration through the bridge.

---

## 8. Client state, refresh, and failure behavior

### 8.1 Connection states

Represent at least:

- `DISCONNECTED`
- `CONNECTING`
- `CONNECTED`
- `AUTH_REQUIRED`
- `AUTH_FAILED`
- `DEGRADED`

Connection and engine lifecycle are separate dimensions. A connected bridge may report a stopped or degraded engine.

### 8.2 Refresh policy

- Use a configurable, conservative polling interval for dashboard snapshots.
- Refresh on app resume and on explicit user request.
- Avoid overlapping refreshes; cancel or ignore obsolete requests.
- Use server timestamps to display data age.
- Use backoff for repeated failures; do not create rapid retry loops.
- Pause or reduce polling when the app is backgrounded.
- Do not poll high-volume history endpoints as part of every dashboard refresh.

### 8.3 Failure semantics

| Condition | Required client behavior |
|---|---|
| No route / Tailscale unavailable | Show disconnected; preserve last snapshot with stale label |
| Connect/read timeout | Show temporary failure; retain last known data as stale |
| HTTP 401/403 | Show authentication/authorization state; do not retry continuously |
| HTTP 429 | Respect retry guidance and back off |
| HTTP 5xx | Show bridge/engine unavailable or degraded; preserve request ID |
| Invalid response/schema | Show protocol error; do not interpret malformed values |
| Command timeout | Show outcome unknown; reconcile before any retry |
| Engine reports stopped | Show stopped distinctly from bridge disconnected |

Never present stale values as live. Never convert a failed request, absent field, or null value to a plausible zero.

---

## 9. Data models and compatibility

The client and bridge should share a documented, versioned contract, not Python object layouts. Prefer explicit typed models for:

- `HealthResponse`
- `EngineStatus`
- `DashboardSnapshot`
- `MarketSnapshot`
- `Position` / `PositionsResponse`
- `Order` / `OrdersResponse`
- `EngineEvent` / `EventsResponse`
- `CapabilitiesResponse`
- `CommandRequest` / `CommandResult`
- `ApiError`

Common metadata should include schema/API version, server timestamp, request ID, and data/source timestamp where relevant. Use decimal-safe representations for financial values (for example, decimal strings) rather than binary floating-point values where precision matters. Preserve exchange/broker identifiers as strings.

Breaking API changes require a new versioned route or an explicit migration plan. Unknown additive fields should be safely ignored by the client; missing required fields should produce a visible protocol error rather than fabricated data.

---

## 10. Observability and auditability

The bridge should log:

- Request ID, route, method, response code, elapsed time, and authenticated outcome.
- Sanitized command name, caller/device identity when available, idempotency key, and command outcome.
- Engine/bridge errors using bounded, redacted diagnostic details.

The app should surface request IDs to help correlate support reports. Logs must not contain PINs, authorization headers, broker credentials, or complete sensitive request bodies. Keep a bounded event history and define retention/rotation for host logs.

For sensitive operations, the audit record should capture who/what initiated the request, when it was accepted/rejected, the correlation ID, and the final engine-reported outcome.

---

## 11. Testing strategy

### Mobile unit tests

- API client injects `X-App-Pin` on every protected request.
- PIN is never emitted in URLs or logs.
- Model parsing handles missing, null, unknown, and stale data safely.
- View models map connection/auth/engine states correctly.
- Sensitive controls require confirmation and cannot double-submit.
- Command timeout produces an unknown outcome, not a success or automatic resubmission.

### Bridge unit and integration tests

- Missing, incorrect, and correct PIN behavior.
- Authentication throttling and lockout behavior.
- Allow-list rejects unknown command names and arbitrary dispatch attempts.
- Pydantic validation rejects invalid payloads and oversized requests.
- Engine unavailable/error states produce normalized errors.
- Engine risk rejection is propagated without bypass.
- Idempotency prevents duplicate non-idempotent command execution.
- Read endpoints return sanitized, versioned response models.
- Tailnet/interface and deployment restrictions are verified operationally.

### End-to-end tests

- Android client can reach the bridge through Tailscale from an authorized device.
- A non-tailnet client cannot reach the bridge.
- Valid PIN succeeds; invalid PIN is rejected.
- Dashboard values match the bridge's authoritative snapshot.
- Stale and disconnected states are visibly distinct.
- Command acceptance, rejection, timeout, and final reconciliation are rendered accurately.

Use mocks/fakes for engine interfaces in automated tests. Do not execute live trades as part of routine CI. Any manual end-to-end command testing must use a safe non-trading operation or a dedicated paper/test environment.

---

## 12. Build, packaging, and configuration

- Use a single declared dependency source (`pyproject.toml` preferred, or `requirements.txt`; avoid conflicting manifests).
- Keep development, test, and production dependencies explicit.
- Package the Flet app for Android using a documented, reproducible build process.
- Store environment-specific endpoint settings outside source control.
- Provision the app PIN separately; never bake it into the APK or build arguments that are retained in logs.
- Document Android permissions and request only those required for network connectivity and secure storage.
- Provide a development mode using a mock bridge so UI work does not require a live trading engine.
- Record supported Android/Python/Flet versions and test the produced APK on a physical device.

---

## 13. Implementation phases

### Phase 1 — Foundation and read-only dashboard

- Create the Flet app shell, theme, navigation, typed models, and API client.
- Implement secure PIN input/storage abstraction and mandatory `X-App-Pin` injection.
- Implement bridge health, engine status, and dashboard read-only routes.
- Add connection/staleness states and mock-backed tests.

**Exit criteria:** An Android build can authenticate over Tailscale and display a trustworthy read-only engine dashboard, including disconnected and stale states.

### Phase 2 — Monitoring modules

- Add market, portfolio/positions, orders, and activity screens.
- Add pagination/filtering where needed and source timestamps.
- Expand bridge adapters and integration tests without exposing engine internals.

**Exit criteria:** Supported monitoring views reflect bridge snapshots and handle partial/unavailable data safely.

### Phase 3 — Guarded operational controls

- Publish the explicit capability list and command schemas.
- Implement command allow-list, per-command validation, authorization, throttling, idempotency, audit logging, and final-state reconciliation.
- Add confirmation flows and clearly separated accepted/completed/rejected/unknown states.

**Exit criteria:** Only reviewed operations can be requested, and all engine-side risk and validation policies remain authoritative.

### Phase 4 — Hardening and release

- Verify TLS, Tailscale ACL/firewall restrictions, PIN rotation, log redaction, dependency review, and production configuration.
- Complete device testing, failure-mode tests, packaging, and operator documentation.

**Exit criteria:** A reproducible Android release and secured Windows bridge deployment are documented and tested.

---

## 14. Definition of done

The architecture is considered implemented when:

- The Android app is built with Python Flet and has a modular feature structure.
- The app reaches the Windows host only through `mobile_bridge.py` over the private Tailscale network.
- Every API request includes `X-App-Pin`; secrets are not committed, embedded in the APK, or logged.
- The bridge exposes only versioned, validated, allow-listed APIs.
- Trading logic, order execution, and risk enforcement remain on the Windows engine.
- Navigation separates overview, monitoring, detail, and sensitive control flows.
- Connection, authentication, stale-data, engine, and command outcomes are unambiguous.
- Non-idempotent operations cannot be blindly duplicated after a timeout.
- Tests cover authentication, authorization, validation, failure handling, and command safety.
- Deployment and operator instructions explain secure network setup, PIN provisioning/rotation, and recovery.

---

## 15. Decisions and open implementation questions

The following must be resolved against the actual Windows engine and deployment before implementation; this specification does not assume they already exist:

1. Which stable engine interfaces expose status, positions, orders, events, and supported commands?
2. Which exact lifecycle/control operations are approved for remote use, and what additional authorization/confirmation do they require?
3. Which Tailscale device identity and ACL/grant policy should be permitted to reach the bridge?
4. Which certificate strategy will provide HTTPS with correct certificate validation on Android?
5. Which Flet Android packaging/runtime version provides the required OS-backed secure storage integration?
6. What polling intervals and retention bounds are appropriate for the host's workload?
7. What are the exact engine and broker status enums that must be normalized by the bridge?

Until each question is answered, prefer read-only behavior and fail closed for unsupported or ambiguous operations.
