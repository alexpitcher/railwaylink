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
