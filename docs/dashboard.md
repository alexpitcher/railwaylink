# Railway Administration dashboard

`DashboardService` is everything the block's screen shows and does, with no Minecraft UI types.

**Snapshot** (JSON, `schema: 1`), scoped to the viewer: their operators (a server admin sees all), each operator's depots in this
dimension with live vehicles, MTR's generation status, the next 8 departures and their state (scheduled, cancelled, hold-pending,
hold-held, hold-released) and the live trains (parked, running, stopped, route, where, next); the operator's stations with their
platform dwell time; **visiting services** a station operator may hold or release under an agreement; the agreements the viewer is party
to; and the last events. Everything is read from MTR at the moment of the call.

**Actions** go through the same path as the commands (`ServiceActions`, `OperationControls`): cancel, reinstate, hold, release a
departure; depot generate, clear, deploy; station dwell time. Same ownership and agreement checks, audit trail and service events;
unknown or malformed requests are refused.

Evidence: `DashboardGameTests` drives it on real MTR data as a train operator, a station operator holding an agreement, and a server
admin.

## The block
Right-clicking the Railway Administration block opens the screen (`DashboardScreen`). Transport is one JSON message type over a Forge
channel (`DashboardNet`): the client sends `refresh` or an action; the server checks the player is within reach of a placed block,
builds the viewer from the connection (never from client data), answers with the snapshot plus the action result, and the screen
refreshes every 2 s. The screen decides nothing: lists, states and which depots show come from the server, and each button is
re-checked there. Visiting services (held under an agreement) show only Hold/Go; own depots add Cancel/Undo and
Regenerate/Clear/Deploy; each station shows dwell time with -5/+5.

Verified: `DashboardGameTests.dashboardRepliesOnlyToPlayersAtTheBlock` (real block, fake player: snapshot only at the block,
malformed JSON refused, unaffiliated player cannot operate a depot, out of reach gets nothing). **Not verified:** the screen's drawing
and clicking in a real client (needs `gradlew runClient`, `/give @s railwaylink:railway_admin`, right-click).

Also: **withdraw** one running train (own depots only; button beside each running train in the screen).
