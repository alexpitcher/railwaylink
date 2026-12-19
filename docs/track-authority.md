# Track authority (infrastructure owner)

Track is owned separately from services: an operator can own rails without running a train, and a train operator can run over track it does
not own. This slice makes **ownership and edit sovereignty** real; it does not (yet) gate which trains may path over owned track.

- Ownership is per rail (`AssetRef.Kind.RAIL`), keyed by a stable 64-bit hash of MTR's rail id (MTR's id is a string of two position hashes).
- **New track is claimed** by its builder's operator when the builder belongs to exactly one (the same rule as depots, routes, stations).
- **Native edits are vetoed** (same guard as the rest of MTR's dashboard): updating or deleting a rail by id, by its two end positions, or by
  deleting a node (which removes every rail on it) is refused when any affected rail belongs to an operator the player is not in. Unowned
  (legacy) rail stays editable; server admins override. Refusals are audited and tell the player who owns it.
- `/railwaylink operator claimtrack <operator> <radius>` (server admin) assigns every unowned rail with a node within the radius of the
  caller to an operator; `claimtrack release <radius>` takes ownership off the rails in range. `operator info` shows a rail count.
- Persisted with the other assets.

Evidence: `NativeEditGuardTest` (parsing of rails in update/delete/node shapes, per-rail decision), and the GameTest
`trackBelongsToItsBuilderAndOthersCannotRemoveIt` on real MTR rails: a builder's new rail is created and claimed; another operator's delete
by id and by node are refused; the owner's delete works.

## Track access over services
- `/railwaylink agreement track <trackOperator> <trainOperator> [hours]` (administrator of the track operator, or a server admin) lets the
  train operator's services run over **all** of the track operator's rails in the current dimension, until revoked or expired
  (`agreement revoke`, `agreement list`).
- Enforced where MTR starts a vehicle: when a departure falls due, if the depot's generated main-route path crosses rails owned by an
  operator that is neither the depot's own operator nor granted access, the departure does not start. A `DEPARTURE_BLOCKED` event
  (CONFIRMED, once per departure, detail names the track owners) is published. Unowned rails never block; unowned depots are not restricted.
- The answer is cached per depot for 5 s and nothing is computed while no rail is owned.
- Covered rails: the depot's main route **and** each siding's own legs (to the main route and back). A blocked service is skipped, not
  rerouted. Granting access applies within 5 s.
- Every way of starting a service is gated: the scheduled departure, MTR's own instant-deploy (including its packet), and RailwayLink's
  deploy from the dashboard, command or a scheduled operation. A refused deploy places nothing and is reported (`DEPARTURE_BLOCKED`, detail
  "instant deploy refused").
- Failure is never a permit: track state is computed only on MTR's simulator thread and no monitor is held while MTR is asked anything. The
  server thread (boards) reads the last verdict and never waits on the simulator; if a verdict cannot be established (no simulator, error) dispatch
  is refused and the event says "track access could not be verified". Depots and sidings MTR no longer has, and unowned legacy depots, stay
  unrestricted.

Evidence: `TrackAccessTest` (ownership, agreement, expiry, revoke, dimension) and the GameTest `servicesNeedAccessToOtherOperatorsTrack`:
real generated depot path, owned by another operator, run through MTR's real departure hook: runs with no owned track, blocked with
exactly one event, runs under an agreement, blocked again after revocation.

## Claims are settled after MTR acts
Ownership of something a player creates is no longer taken when the packet is allowed. MTR applies the request afterwards, so the claim is
queued and checked against what MTR really has (every second, three times): an asset that did not exist before and now does is claimed for
the player's only operator (none or several operators: it stays unassigned); one MTR refused is never claimed. The same pass **forgets**
owned assets MTR no longer has, whether deleted directly or by a cascade, so a rail rebuilt between the same two points (its id comes from
its end points) starts unowned or belongs to its new builder instead of inheriting a ghost. Unassigned legacy assets stay unassigned.

## Platform access follows the route's operator
A route stopping at another operator's station needs that station operator's platform-access agreement **for the route's operator**: the
owner of an existing route, or, for a new route, the player's only operator (what a claim would assign). Being a member of some other
operator that has access does not help, and a player with several operators gets no access for a new route (it would stay unassigned).
