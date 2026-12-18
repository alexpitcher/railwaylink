# RailwayLink

Multi-operator railway management and live train control for Minecraft Transit Railway.

**Status: bootstrap, not a playable release.** Minecraft 1.20.1 / Forge 47.4.28 / Java 17 / MTR 4.0.5. BorderLink and PassengerLink are optional integrations.

First milestone: physical administration terminal, persistent operators and staff, asset ownership, live services, real departure cancellation and hold/release. MTR remains authoritative for simulation. Display-only cancellation is not operational success.

See [architecture](docs/architecture.md), [agent agreement](AGENTS.md), and [issues](https://github.com/alexpitcher/railwaylink/issues). Upstream: [TransitManager](https://github.com/DistrictOfJoban/TransitManager). Related: [BorderLink](https://github.com/alexpitcher/borderlink).

Build: Java 17 (toolchain fetched automatically), `./gradlew build`; in-world tests: `./gradlew runGameTestServer`. Runtime controls are not implemented yet. Licence: All Rights Reserved for now (owner decision), see LICENSE and NOTICE.
