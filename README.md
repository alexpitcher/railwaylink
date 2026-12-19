# RailwayLink

Multi-operator railway management and live train control for Minecraft Transit Railway.

Minecraft 1.20.1 / Forge 47.4.28 / Java 17 / MTR 4.0.5 (needed at runtime). BorderLink and PassengerLink are optional integrations. MTR stays authoritative for movement, signalling, timetables and doors; RailwayLink manages it and never runs a second simulation.

## What works now
- **Operators**: railway operators with roles (admin, dispatcher; see docs/permissions.md) that own depots, routes, stations and track. Server admins (permission 2) override. `/railwaylink operator ...`
- **Live service control** on real MTR departures: cancel/reinstate, hold/release (late departure), depot generate/clear/deploy, station dwell time, live train list. Same checks, audit trail and events everywhere.
- **Station authority**: a station operator can be given hold/release power over a visiting service (`agreement grant`) and decides which operators' routes may stop at its platforms (`agreement access`).
- **Native edit guard**: MTR's own dashboard edits are refused server-side when they touch another operator's depots, routes, stations, platforms or rails; new assets are claimed by their builder's operator.
- **Track ownership and access**: rails are owned, claimed by their builder, `operator claimtrack` for existing track; services whose path crosses another operator's track do not start unless `agreement track` allows it.
- **Railway Administration block**: live map deck, and right-click opens the dashboard (scoped to what the viewer may see and do). **Control Room Workstation**: the same dashboard bound to one operator (`workstation bind`), staff only.
- **Station Departure Board**: a wall panel showing a station's real MTR predictions (`board bind`).
- **Event stream** (`RailwayServiceEvent`, `docs/api.md`) for other mods; hold and operator state persist across restarts.

Docs: [architecture](docs/architecture.md), [operations](docs/operations.md), [station authority](docs/station-authority.md), [track authority](docs/track-authority.md), [native edit authorization](docs/native-edit-authorization.md), [dashboard](docs/dashboard.md), [station board](docs/station-board.md), [interchanges](docs/interchanges.md), [API](docs/api.md).

## Try it
`./gradlew build` produces `build/libs/railwaylink-*.jar`; put it in `mods/` next to MTR 4.0.5 on Forge 1.20.1. `./gradlew runClient`, then `/give @s railwaylink:railway_admin`, place it and right-click. Create an operator with `/railwaylink operator create`, add members, assign depots and stations.

## Tests
`./gradlew build` (unit tests) and `./gradlew runGameTestServer` (in-world GameTests on real MTR data; CI runs both). The admin screen's rendering in a real client and a real dedicated-server restart are checked by hand, not by CI.

## Not built yet
Web portal, ticketing. See the [issues](https://github.com/alexpitcher/railwaylink/issues) (#22 is the roadmap). Upstream: [TransitManager](https://github.com/DistrictOfJoban/TransitManager). Related: [BorderLink](https://github.com/alexpitcher/borderlink). Licence: All Rights Reserved for now (owner decision), see LICENSE and NOTICE. Agent rules: [AGENTS.md](AGENTS.md).
