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

## Hold, release, cancel and track access: one decision
When MTR's scheduler asks which departure to start, RailwayLink answers once, in this order: cancellation, hold, then track access for whatever
would start (the due departure, or a released one). A released departure that lacks track access when it would start **keeps its release** and
nothing starts (no event); it starts when access returns. **Cancellation wins**: cancelling a hold that has not fallen due drops the hold
and cancels the occurrence; cancelling a departure that is already held or released drops the hold, leaves the vehicle parked and queues nothing
for the next day. Holding a released departure again returns it to held (same occurrence, not the next cycle).

Passenger predictions: a held or released-not-started departure, and any departure of a depot that cannot run for lack of track access, is
removed from MTR's arrival predictions rather than shown with a time it will not keep. There is no "service disrupted" text on the board yet.

## What a hold agreement covers
An active HOLD agreement lets the **station operator's** staff hold/release a visiting depot's departures only if: it is in the same dimension
as the station and depot, the depot is still owned by the grantor, the station is still owned by the grantee, and **every** route of the
depot calls at the station. MTR does not say which route a departure index belongs to, so a depot that also runs services that never call at
the station is not covered (conservative; a per-departure right needs the in-station hold work in #8). The dashboard's "visiting" list and the
action check use the same function (`ServiceActions.covers`).

## Scheduled operations: lifecycle (after review)
`PENDING` -> `ATTEMPTED` -> `APPLIED` | `FAILED`, plus `MISSED` (server was down past the grace), `SKIPPED` (the depot changed operator, or its
creator, acting as staff, has since left the company) and `CANCELLED`. The `ATTEMPTED` mark is **saved before MTR is asked**; an
operation still `ATTEMPTED` after a restart becomes `UNKNOWN`, is reported, and is never repeated. Success is read back from MTR: a clear must leave
no vehicle, a deploy must put some on the line, a missing depot or simulator is `FAILED`; CONFIRMED events are published only for verified effects.
`schedule list` shows the history, the last 30 finished. Deleting an operator removes its queued operations and every agreement naming it, and
operators carry a never-reused identity, so a recreated operator with the same id inherits none of it (workstations bound to the old one
refuse to open until rebound).

## Pending cancels and holds are pinned to an occurrence
MTR repeats a siding's departure list every game day, and a regenerated timetable can put a different journey at the same index. A cancel or
hold requested through any control path is therefore **pinned** when it is accepted: the absolute MTR time of the occurrence it was for and that
departure's time of day (`pins.json`, saved with the other state). Every second the server checks pending controls against the live timetable.
If the departure at that index now has a different time, or the occurrence passed without MTR picking it up, the control is **dropped**: the
cancel/hold is removed, a `CONTROL_EXPIRED` event is published, and `control-expired` is written to the audit log. Controls already applied (a held
vehicle, a vehicle in progress) are not touched. A control with no pin (made before this version, or while MTR was unavailable) behaves as before.

`services <depot>` and the dashboard now also list **every control in force** for the depot (`in force:` lines / `controls`), including ones beyond
the next departures window and ones left over from an old timetable ("no longer in the timetable"), so a stale control can be found and reinstated.

## Server lifecycle
Static state (cancellations, holds, pins, the event journal, agreement notices, track gate cache, deferred native-edit claims, map cache, MTR
simulator references) is wiped when a server starts and when it stops; only what the new world loads from its own `railwaylink/` folder is put
back. The registry is replaced at stop. Not verified here: a real singleplayer world switch; covered by a GameTest that proves the wipe, and a unit
test that proves the books reset completely.

## Boards say when service is disrupted
MTR's predictions have held, cancelled and track-blocked departures removed (no time is invented for them). A bound station board therefore
shows a first line while anything at that station is affected: `! Services suspended` (a depot running there is blocked for lack of track
access), `! Trains held`, or `! Cancellations`; it clears by itself when service is restored. It says that service is affected, not by how much.

## Dashboard layout
The screen is two scrollable panes (mouse wheel over a pane): depots and stations on the left, the selected depot's controls in force,
departures (next 24) and trains on the right. Every depot, station, train and active control is reachable at any GUI scale; text is clipped
to the room left of a row's buttons; the selected operator and depot are kept by id across refreshes. Not verified: no real client was available
to capture screenshots at GUI scales 2-4 (see the PR for the manual check to do).

## Station announcements
Players within 32 blocks of a bound station board are told, in chat and on the action bar, about **confirmed** holds, releases, cancellations
and blocked departures of services that call at that board's station. Wording never contains a time, delay length or platform (MTR data does
not give a revised time for a held service, so none is invented), the same announcement is not repeated at a station within 20 s, and an unconfirmed request
announces nothing. No board, no announcement. Staff notices (`NoticeDelivery`) are separate and unchanged.
