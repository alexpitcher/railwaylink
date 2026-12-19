# Interchanges and connections (#11, first slice)

An **interchange** is a walking link between two stations in one dimension with a walking time (15 s to 30 min).
`/railwaylink interchange add "<A>" "<B>" <seconds>`, `interchange remove "<A>" "<B>"`, `interchange list`. An administrator of an
operator that owns either station, or a server admin, may change it; others are refused and audited. Links are undirected, saved with the
operators file, and survive restarts.

`/railwaylink connections "<station>"` takes MTR's real predictions for trains arriving at the station and, for each linked station, the
earliest departure there that is still catchable after walking (`departure >= arrival + walk`). Output: which train, the walk, the onward
service, its destination and the wait. If nothing can be caught it says so. Nothing is invented: both ends are MTR predictions, so a
cancelled or held departure already missing from them is not offered. `core/interchange/Connections` is pure Java and unit-tested.

Not built: showing connections on the departure board, fares, and through-ticketing (deliberately deferred; no economy is assumed).
Evidence: `ConnectionsTest`, `InterchangeRegistryTest`, GameTest `interchangesAreOwnerGatedAndConnectionsUseRealPredictions`.

## Connection rules (after review)
- Times share one basis: one simulator pass reads every station involved. An inbound call is judged by its **arrival** time (not its departure,
  which includes the dwell); an outbound call by its **departure**. A call that has already arrived is not offered.
- A call that **terminates** at the linked station cannot be boarded and is never offered. A terminating inbound train is fine (they get off).
- The passenger's own train is recognised by MTR's identity of the call (route, platform, departure index, arrival time), never by name: a later
  train of the same route and platform is a valid connection. A link from a station to itself is a platform change and works the same way.
- `interchange delete <id>` removes a link by its durable id even when MTR no longer has one of its stations; `interchange list` shows ids and
  dimensions. When MTR confirms a station is gone (after a native delete) links to it are dropped automatically and audited.
- The dashboard network protocol is now version 2; a client and server of different builds are refused at connection.
