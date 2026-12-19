# Operational controls (Phase 2)

MTR stays authoritative; each control calls MTR's own operation, scoped to who owns the asset, audited, and verified against
live MTR data.

| Command | Authority | What MTR does |
|---|---|---|
| `/railwaylink cancel / reinstate / hold / release "<depot>" <siding#> <index>` | depot's operator (hold/release also via a station [agreement](station-authority.md)) | skips or delays one scheduled departure |
| `/railwaylink depot generate "<depot>"` | depot's operator | `DepotOperationByIds.generate`: rebuilds paths and timetable; status via `depots` |
| `/railwaylink depot clear "<depot>"` | depot's operator | `DepotOperationByIds.clear`: removes all vehicles |
| `/railwaylink depot deploy "<depot>"` | depot's operator | `DepotOperationByIds.instantDeploy`: places vehicles on route as if running |
| `/railwaylink dwell "<station>" <seconds 1-600>` | **station's** operator | sets every platform's dwell via `UpdateDataRequest` (same path as the dashboard, so MTR persists and syncs it) |
| `/railwaylink trains "<depot>"` | anyone | lists live vehicles (route, where, where next) |

Server admins override; unowned assets are server-admin only. Every attempt, accepted or refused, is in the audit trail.
Dwell time is deliberately a *station* operation, not a train operator's: a visiting operator does not control the platform.

## Evidence
`OperationControlsTest` (5 unit tests) and `OperationsGameTests` on real MTR data: the trains listing matches MTR's live vehicles;
a station operator cannot clear another operator's depot and a train operator cannot change a station it does not own; the
station operator's dwell change shows up on MTR's platform (41 000 ms); clear removes every vehicle that existed (checked by
vehicle id, since MTR can spawn a fresh one at once); deploy brings vehicles back; MTR reports generation `SUCCESSFUL`. Disabling
the clear call makes the test fail.

## Not done
Clearing or withdrawing a single running train, scheduled (not just instant) deployment, route regeneration per route, the dashboard
UI, restart reconciliation of holds. Fake players only; no real client.

## Withdrawing one train
`/railwaylink train withdraw "<depot>" <siding> <index>` (the depot's operator, or a server admin) removes a single **running** train, named
as `/railwaylink trains` lists it (siding number and departure index), from MTR's siding on the simulator thread. The departure is not
re-run; the next scheduled one starts normally. Passengers aboard are not carried. Refused for others (audited as `denied`), and for a
train that is parked or no longer running. A CONFIRMED `TRAIN_WITHDRAWN` event is published. Evidence: GameTest
`aSingleRunningTrainCanBeWithdrawnByItsOperator` (deploy, refused for another operator and train still running, accepted for the owner, gone from MTR,
event published, repeat refused).

## Scheduled depot operations
`/railwaylink schedule depot <generate|clear|deploy> <minutes> "<depot>"` queues an operation for later (1 minute to 7 days), by the
depot's operator or a server admin (refusals audited). `schedule list` shows what you may see; `schedule cancel <id>`. A queued item is
saved with the operators file. When due it runs through the same path and events as doing it by hand, audited as `scheduler`. It does
**not** run if the depot has changed operator since (audited as `skipped`), and one that fell due more than 10 minutes ago, while the
server was down, is dropped and audited as `missed` rather than run late. Evidence: `ScheduledOpTest` (due once, late dropped,
permissions, ownership change, restart round trip) and the GameTest `scheduledDepotOperationsRunWhenDueAndRespectOwnership` (refusal,
not-yet-due, cancel, real MTR clear when due).
