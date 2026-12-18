# Native MTR edit authorization (issue #6)

Findings on MTR 4.0.5 / Forge 47.4.28 and what RailwayLink enforces. **Ownership is enforced for the paths listed under
"Enforced" and nowhere else.** Do not read this as full enforcement.

## How MTR mutates its network

A player's edits in MTR's dashboard reach the server as packets. Eleven packet classes extend
`org.mtr.mod.packet.PacketRequestResponseBase`; the ones that change railway data are:

| Packet | JSON the server receives | Touches |
|---|---|---|
| `PacketUpdateData` | `depots/routes/sidings/stations/platforms/lifts/rails/signalModifications: [{id,...}]` | create or update anything |
| `PacketDeleteData` | `depotIds/routeIds/sidingIds/stationIds/platformIds/railIds/...` | delete anything |
| `PacketDepotGenerate`, `PacketDepotClear`, `PacketDepotInstantDeploy` | `{depotIds:[..]}` | rebuild paths, clear and deploy vehicles of a depot |
| `PacketBlockRails` | rails | block/unblock rail sections |

All of them enter the server through one public, final method, `PacketRequestResponseBase.runServer(MinecraftServer,
ServerPlayerEntity)`. Server-originated sends (e.g. MTR calling its own `sendDirectlyToServer*`) use
`runServerOutbound` with a null player and do not pass through it.

## Enforced (tested)

`PacketGuardMixin` cancels `runServer` before anything is applied when `NativeEditGuard` refuses it:

- a **server administrator** (permission 2) may do anything;
- a **member** of the operator that owns a depot/route may edit it;
- an asset **nobody owns** stays editable by anyone who could already edit it (legacy data is preserved);
- a depot or route **owned by another operator** is refused for update, delete and generate/clear/deploy; a siding is
  checked against the depot that owns it; a depot update that lists another operator's route in `routeIds` is refused.
- a **station** owned by another operator is refused for update and delete, and a **platform** is checked against its station (owner: that station's operator); unowned stations stay editable.
  The player is told, and the refusal is written to the audit log.

Evidence: `NativeEditGuardTest` (10 unit tests on the real JSON shapes) and `NativeEditGuardGameTests`, which sends real
`PacketUpdateData` / `PacketDeleteData` packets through MTR's own `runServer` as three different players against the
real two-operator fixture: another operator's rename and delete are vetoed, the owner's rename is applied, an
unassigned depot stays editable, and exactly two refusals are audited. Disabling the veto makes that test fail.

## NOT enforced / not covered

- **Depot driver key (`ItemDepotDriverKey`, `PacketDriveTrain`)**: lets a player take manual control of vehicles; not checked.
- **Rail, signal, tunnel and other tool items** change rails and signals, which are not operator-owned in this model
  (station and infrastructure authority is issue #8).
- **Rails, lifts and signal modifications** are never refused by the guard (not operator-owned in this model).
- **Creating** a depot, route or station in the dashboard assigns it to the creator's operator when they belong to exactly one; with none or several it stays unassigned for an administrator.
- **Other mods** that call MTR's data classes directly, and anything with server access.
- **MTR's HTTP server (default port 8888)** mounts only `/` (static map site), `/mtr/api/map/*` and `/oba/api/where/*`.
  By code inspection these are read-only and the mutation operations (`update_data`, `delete_data`,
  `generate_by_depot_name`, ...) are not mounted on HTTP in 4.0.5. Not tested against a live HTTP client. The map endpoints
  do expose network data to anyone who can reach the port.
- **Name-based depot operations** (`generate_by_depot_name`, `clear_by_depot_name`) exist in MTR's operation processor but
  have no player packet in 4.0.5; the guard only reads ids. If a future MTR adds one, the guard will not see it.
- Tested with Forge fake players only, not a real client. Not tested on a dedicated server.
- The guard targets MTR 4.0.5's exact method and JSON shape; the mixin fails at load on another build and the GameTest
  suite would catch it.
