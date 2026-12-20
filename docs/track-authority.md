# Track is nobody's

**Decision (owner, Dec 2026): no company owns track.** Rails are shared infrastructure that every service travels over to reach stations, so
RailwayLink has no rail ownership, no per-rail edit veto, no track-access agreements or requests, and no check that stops a service from
starting because of the rails under it. Stations, depots and routes keep their owners; hold and platform-access agreements are unchanged.

What this replaced (removed in this change, for anyone looking for it): `AssetRef.Kind.RAIL`, `Agreement.Kind.TRACK_ACCESS`, the
`TrackGate`/`TrackAccess`/`DeployGuard` dispatch and deploy gates, the instant-deploy mixin, `operator claimtrack`, `agreement track`, the
dashboard's "Track sections" rows and "Request track access" button, and the rail parsing in `NativeEditGuard`.

**Old saves.** A world saved by an earlier build still loads: owned rails, track agreements and track requests in `operators.json` are
dropped when it is read, and everything else is kept (unit test `aWorldSavedWithTrackOwnershipStillLoadsWithoutIt`).

## Claims are settled after MTR acts
Ownership of something a player creates is no longer taken when the packet is allowed. MTR applies the request afterwards, so the claim is
queued and checked against what MTR really has (every second, three times): an asset that did not exist before and now does is claimed for
the player's only operator (none or several operators: it stays unassigned); one MTR refused is never claimed. The same pass **forgets**
owned assets MTR no longer has, whether deleted directly or by a cascade, so something rebuilt later never inherits a ghost owner. Unassigned legacy assets stay unassigned.

## Platform access follows the route's operator
A route stopping at another operator's station needs that station operator's platform-access agreement **for the route's operator**: the
owner of an existing route, or, for a new route, the player's only operator (what a claim would assign). Being a member of some other
operator that has access does not help, and a player with several operators gets no access for a new route (it would stay unassigned).
