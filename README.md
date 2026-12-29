# RailwayLink

Multi-operator railway management and live train control for Minecraft Transit Railway.

Minecraft 1.20.1 / Forge 47.4.28 / Java 17 / MTR 4.0.5 (needed at runtime). BorderLink and PassengerLink are optional integrations. MTR stays authoritative for movement, signalling, timetables and doors; RailwayLink manages it and never runs a second simulation.

## What works now
- **Operators**: railway operators with roles (admin, dispatcher; see docs/permissions.md) that own depots, routes, stations and track. Server admins (permission 2) override. `/railwaylink operator ...`
- **Live service control** on real MTR departures: cancel/reinstate, hold/release (late departure), depot generate/clear/deploy, station dwell time, live train list. Same checks, audit trail and events everywhere.
- **Station authority**: a station operator can be given hold/release power over a visiting service (`agreement grant`) and decides which operators' routes may stop at its platforms (`agreement access`).
- **Native edit guard**: MTR's own dashboard edits are refused server-side when they touch another operator's depots, routes, stations, platforms or rails; new assets are claimed by their builder's operator.
- **Track is shared**: no company owns track; rails never restrict who may edit them or whether a service runs (see [track authority](docs/track-authority.md)).
- **Railway Administration block**: live map deck, and right-click opens the dashboard (scoped to what the viewer may see and do). **Control Room Workstation**: the same dashboard bound to one operator (`workstation bind`), staff only.
- **Station Departure Board**: a wall panel showing a station's real MTR predictions (`board bind`).
- **Rolling Stock Studio**: a full-screen 3D showroom for installed trains, outside and inside, opened from a siding's **Edit** button; search, change the number of cars and save (needs Create or Ponder; see [studio](docs/rolling-stock-studio.md)).
- **Event stream** (`RailwayServiceEvent`, `docs/api.md`) for other mods; hold and operator state persist across restarts.
- **Station announcements** from real service data only: confirmed cancellations, holds and late departures (with the measured delay), and "arriving" calls from MTR's own predictions, for players near a bound station board; signed with the owning company. A server administrator can switch public announcements on or off in the dashboard.
- **Interchanges**: walking links between stations and the onward connections they allow are managed in the dashboard (station inspector); connections come from MTR's predictions.

Docs: [architecture](docs/architecture.md), [operations](docs/operations.md), [station authority](docs/station-authority.md), [track authority](docs/track-authority.md), [native edit authorization](docs/native-edit-authorization.md), [dashboard](docs/dashboard.md), [station board](docs/station-board.md), [interchanges](docs/interchanges.md), [API](docs/api.md).

## Rolling Stock Studio
![A two-car Class 378 on a model-railway base, with buttons to change train and number of cars](docs/images/studio/formation.png)
*A complete formation on its siding, ready to save (RailwayLink 0.1.3).*

![A six-car Class 350 with the track past the end of the siding painted red](docs/images/studio/car-count.png)
*Six cars chosen for a 40 m siding. The Studio says it is 80 m too long and won't save it (0.1.3).*

![The inside of a Class 378 car, looking down the aisle](docs/images/studio/inside.png)
*Inside one car (0.1.3).*

![MTR's siding settings screen with an Edit button beside Selected Vehicle](docs/images/studio/siding-screen.png)
*MTR's own siding screen. **Edit** opens the Studio (0.1.3).*

Taken from the real client by [studio-pictures.yml](.github/workflows/studio-pictures.yml). The Class 378 and Class 350 are third-party packs and don't come with RailwayLink.

## Try it
`./gradlew build` produces `build/libs/railwaylink-*.jar`; put it in `mods/` next to MTR 4.0.5 on Forge 1.20.1. `./gradlew runClient`, then `/give @s railwaylink:railway_admin`, place it and right-click. Create an operator with `/railwaylink operator create`, add members, assign depots and stations.

## Tests
`./gradlew build` (unit tests) and `./gradlew runGameTestServer` (in-world GameTests on real MTR data; CI runs both). The admin screen's rendering in a real client and a real dedicated-server restart are checked by hand, not by CI.

## Not built yet
Web portal, ticketing. See the [issues](https://github.com/alexpitcher/railwaylink/issues) (#22 is the roadmap). Upstream: [TransitManager](https://github.com/DistrictOfJoban/TransitManager). Related: [BorderLink](https://github.com/alexpitcher/borderlink). Licence: All Rights Reserved for now (owner decision), see LICENSE and NOTICE. Agent rules: [AGENTS.md](AGENTS.md).
