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
