# Station operators and hold agreements (Phase 3, first slice, issue #8)

Authorities are independent. A **railway operator** owns trains, depots and routes. A **station operator** owns stations. Owning a
station does not give any control over other operators' trains; the only way to get some is an explicit, revocable agreement.

## What exists
- Stations can be assigned to an operator: `/railwaylink operator assign <operator> station "<name>"`.
- **Agreement** (`/railwaylink agreement grant <grantor> <grantee> "<station>" [hours]`): the grantor lets the grantee's staff
  **hold and release** the grantor's departures **that serve that station**. Only a grantor administrator (or a server admin)
  can grant. The grantee must own the station, so nobody can grant themselves rights over somebody else's station.
- `agreement list`, `agreement revoke <id>` (either side's administrator, or a server admin). Optional expiry in hours.
- Authority is checked on every hold/release against live data: the agreement is active, the player belongs to the grantee, the
  grantee still owns the station, and a route of the depot really has a platform of that station in its stopping pattern.
- Nothing else is delegated: cancel/reinstate stay with the owner. Every use is audited with the agreement id.
- Agreements persist in the operator file (older files without them still load; ids are never reused).

## Evidence
`AgreementTest` (7 unit tests including restart persistence and old-file loading) and the GameTest
`StationAuthorityGameTests`, which uses the real commands, a real MTR depot/route/station, and two operators: no agreement means
refused; a non-admin cannot grant; a grantee that does not own the station is refused; under the agreement the hold is accepted
and audited, cancel is still refused; after revocation the hold is refused again. Turning off revocation makes the test fail.

## Not done
- Holds act on **departures from the depot's siding**, the only hold MTR exposes. Holding a train that is already running
  between stations (the full scenario "hold an SNCF train at your platform") needs a different mechanism and is not built.
- No platform allocation, track-access rights, timetable slots, disruption notifications or negotiation flow (design is open).
- Infrastructure owner is not a separate authority yet. Stations are never refused by the native-edit guard.
- Tested with fake players via commands, not in-world with a real client.

## Platform access (station sovereignty)
A **station operator controls which operators' services stop at its platforms.**
- `/railwaylink agreement access <stationOperator> <trainOperator> "<station>" [hours]` (administrator of the station operator, or a server admin).
- Enforced server-side on MTR's own dashboard: a route update whose stopping pattern uses a platform of a station owned by another
  operator is refused unless that operator granted `PLATFORM_ACCESS` to the route's operator (or one of the player's operators, for a new
  route). Owners always may; unowned stations stay open (legacy); server admins override. Revoking or expiring the agreement closes it
  again for new edits (existing routes keep running: this governs edits, not the live simulation).
- Persisted with the other agreements; the two agreement kinds (hold, platform access) never imply each other.
- Evidence: `AgreementTest` (kinds, expiry, revocation, persistence) and the GameTest `routesMayStopAtAnotherOperatorsStationOnlyWithAccess` sending real route updates through MTR's packet as a train operator: vetoed without access, applied with it, vetoed again after revocation.

## Agreement expiry notices
Agreements with an expiry are watched once a minute: when one enters its last 24 hours, and when it lapses (only if it lapsed within the last
10 minutes, so a restart does not replay old news), a CONFIRMED `AGREEMENT_EXPIRING` / `AGREEMENT_EXPIRED` event is published (subject
`agreement:<id>`) and the staff of both operators are told in chat. Revoked and never-ending agreements are silent. State is in memory: a
restart re-warns once for agreements still inside their last day. Evidence: `AgreementWatchTest`; the chat delivery is not exercised in-world.
