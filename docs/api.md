# Service events and the RailwayLink API (version 1)

One stream of service events for everything that reacts to the railway (station PA, PIDS adapters, passenger simulation,
BorderLink, the web portal). Nothing downstream should invent its own cancellation or hold state.

## Statuses: REQUESTED vs CONFIRMED
- `REQUESTED`: an operator asked for it (the command or, later, the dashboard accepted it).
- `CONFIRMED`: MTR's own simulation has done it. **Show passengers only CONFIRMED events.**

| Type | CONFIRMED when |
|---|---|
| `DEPARTURE_CANCELLED` | MTR's scheduler tick for that departure was suppressed |
| `DEPARTURE_HELD` | the due tick passed and the vehicle was kept parked |
| `DEPARTURE_RELEASED` | the held vehicle started late (or the hold was withdrawn before it fell due) |
| `TRAIN_WITHDRAWN` | one running vehicle was removed from service by its operator (CONFIRMED) |
| `AGREEMENT_EXPIRING`, `AGREEMENT_EXPIRED` | an agreement has under a day left / has lapsed (subject `agreement:<id>`, CONFIRMED) |
| `DEPARTURE_BLOCKED` | reserved; nothing publishes it now that track is not restricted |
| `DEPARTURE_REINSTATED` | the pending cancellation was removed |
| `DEPOT_CLEARED`, `DEPOT_DEPLOYED` | MTR's operation ran (detail has the vehicle count after) |
| `STATION_DWELL_CHANGED` | MTR accepted the new platform dwell times |
| `DEPOT_GENERATED` | only REQUESTED: MTR generates in the background; read its status from `depots` |

Each event: `sequence`, `time`, `type`, `status`, `dimension`, `subject` (`depot:<hex id>` / `station:<hex id>`), optional `sidingId`,
`departureIndex`, `operator` (owner at the time), `actor`, `detail`, and, for a CONFIRMED `DEPARTURE_RELEASED`, `delayMillis`: how long after its
scheduled time the vehicle actually started, measured on MTR's own clock (absent when it cannot be told; never estimated). `delayMillis` is an
additive field: `ServiceEvent.toJson()` is the stable JSON form and stays `schema: 1`; consumers that do not know the field ignore it.
Station announcements use it ("about 3 minutes late") only when present, and are signed with the owning company's name when the station has one.

## Using it from another mod
- Subscribe on `MinecraftForge.EVENT_BUS` to `io.github.alexpitcher.railwaylink.api.RailwayServiceEvent` (server thread, once per event).
- Or poll `RailwayLinkApi.recentEvents(n)` (`RailwayLinkApi.VERSION == 1`).
- In game: `/railwaylink events [count]`.
The journal keeps the last 256 events in memory; it is not persisted.

## PIDS and passenger displays (JCM and others)
There is no separate PIDS adapter and no second store of cancellations. RailwayLink applies holds and cancellations *inside* MTR's own arrival
iteration (`SidingHooks.iterateArrivals` replaces MTR's call), so anything that asks MTR for predictions (MTR's own boards, a station board of
this mod, or a PIDS mod reading MTR's arrivals) already gets a held or cancelled departure left out, with no invented time. Held or cancelled
departures at a station also raise a one-line notice on RailwayLink's own boards (`Disruption`). A PIDS that wants to say *why* or *how late* can
subscribe to `RailwayServiceEvent` (above).
Verified: the hold and cancel GameTests assert MTR's real predictions omit the affected departure. Not verified: any specific third-party PIDS
(no JCM build is available here); the claim for those is by construction, not by test.

## Evidence
`EventLogTest` (ordering, delivery once, bound, JSON shape) and the existing cancel and hold GameTests, which now also assert that real
MTR produces exactly one CONFIRMED cancelled / held / started-late event for the right departure and none for its neighbours.

## Chat notices (built-in subscriber)
`NoticeDelivery` is itself a subscriber: for CONFIRMED `DEPARTURE_CANCELLED`, `DEPARTURE_HELD`, `DEPARTURE_RELEASED` and
`DEPARTURE_BLOCKED` it tells the owning operator's staff in chat (operational wording, with the reason) and, if enabled, passengers near
the board of a station the service calls at (plain wording). REQUESTED events are never announced. `/railwaylink announce on|off` (server admin) or the server config
`publicAnnouncements` (default off). Wording and recipients are pure and unit-tested (`NoticesTest`); chat delivery itself is not
exercised in-world.
