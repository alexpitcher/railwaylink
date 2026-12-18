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
