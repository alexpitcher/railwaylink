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

## The block
Right-clicking the Railway Administration block opens the screen (`DashboardScreen`). Transport is one JSON message type over a Forge
channel (`DashboardNet`): the client sends `refresh` or an action; the server checks the player is within reach of a placed block,
builds the viewer from the connection (never from client data), answers with the snapshot plus the action result, and the screen
refreshes every 2 s. The screen decides nothing: lists, states and which depots show come from the server, and each button is
re-checked there. Visiting services (held under an agreement) show only Hold/Go; own depots add Cancel/Undo and
Regenerate/Clear/Deploy; each station shows dwell time with -5/+5.

Verified: `DashboardGameTests.dashboardRepliesOnlyToPlayersAtTheBlock` (real block, fake player: snapshot only at the block,
malformed JSON refused, unaffiliated player cannot operate a depot, out of reach gets nothing). **Not verified:** the screen's drawing
and clicking in a real client (needs `gradlew runClient`, `/give @s railwaylink:railway_admin`, right-click).

Also: **withdraw** one running train (own depots only; button beside each running train in the screen).

## Control Room Workstation (#9)
A second block, **Control Room Workstation** (`railwaylink:railway_workstation`), for an operator's physical control room. An operator administrator
(or a server admin) looks at it and runs `/railwaylink workstation bind <operator>` (`unbind` to release). Bound, it is that operator's:
- Only its staff (or a server admin) can open it; anyone else is told whose it is. Unbound, it opens for nobody.
- It shows and acts for **only that operator**: a player who is staff of two operators sees and controls just the bound one from it
  (hold/release under that operator's agreements still works; Beta's depot cannot be touched from Alpha's workstation). The same player
  keeps full access from an unscoped Railway Administration block or the commands.
- The binding is saved with the block; binds and unbinds are audited. The model reuses the administration block's placeholder look.

Evidence: GameTest `workstationIsScopedToItsOperator`: unbound shows nothing; bound shows only its operator for a two-operator player;
non-member refused; cross-operator action refused through the workstation but allowed from an unscoped console; binding saves and loads.
Not verified: placing and using it in a real client, and the `workstation bind` command's look-at targeting (needs a real player).

## Agreements from the administration block

A company's inspector lists its agreements (hold/release, platform use, track access) with state and time left (amber inside the last day), a **Revoke** button for the granting company's administrators, and **+ Agreement** to grant one (right, company, station, duration: until revoked / 1 / 3 / 7 / 30 days). Actions `agreement_grant` and `agreement_revoke` run on the server with the same checks as the `/railwaylink agreement` commands (granting company's administrators or a server administrator; station ownership rules; refused on a bound workstation). Evidence: GameTest `agreementsAreGrantedShownAndRevokedFromTheDashboard` (guest, grantee and wrong-station refusals, server-reported time left, revoke ends platform access). Not yet checked in a real client: the form layout (the Screenshots workflow does not cover it yet).

## Control Room Console (#9)
`railwaylink:railway_console` is BorderLink's seated, three-monitor Operations Console (same coordinate frame, surfaces, seat, camera focus and
pointer code, adapted from BorderLink `io.github.alexpitcher.console` at `0ade85ad`; package renamed so both mods can load together, intended to move
into a shared consolecore library) with railway screens. Place it (3 wide, 2 deep, headroom), **sneak + right-click with an empty hand** to choose the
company and what the left, centre and right screens show, then right-click to sit. Look freely; right-click a monitor to zoom in and click the glass;
scroll to page; Esc or right-click leaves focus.

Screens: **Departures** (next services of the company's depots; select one), **Movements** (running trains; Withdraw needs a second press),
**Dispatch** (Hold, Release, Cancel, Reinstate the selected departure; Regenerate/Deploy its depot; latest events), **Network** (stations with platforms, depots).

The console owns no data and decides nothing: its view is `DashboardService.snapshot` scoped to the desk's company, and every button is
`DashboardService.act` for the seated player, so ownership, agreements, audit and stale-click protection (occurrence `due`, vehicle id) are those of the
dashboard. Only staff of the company (or a server admin) can sit; access is re-checked every second; the desk remembers the company's never-reused id, so a
deleted and re-created id is not silently inherited. Only the seated player receives the private snapshot.

Evidence: GameTest (console view is only its company's data; staff/admin/uid access rules); Screenshots workflow scenes `10*`.
Not verified: multiplayer seating with two clients; large networks; the focus click path on a real mouse (the showcase starts focus directly).

## Founding and claiming a railway
No server admin is needed to start a railway. **Found a company** is offered to anyone when BorderLink is absent (unclaimed space is open), and, with BorderLink,
to an administrator of a country, who founds it in that country. The founder then **claims** what the company runs by clicking a grey (unclaimed) route, station
or depot and pressing Claim (a route brings its depots and stations), or Claim everything unclaimed. With BorderLink the asset must lie in a country the
claimer administers; space outside every territory is open. Anything built later in MTR is automatically the builder's company's.

A player can belong to several companies: the list shows **My companies** first and claims go to the company being acted as. A server admin sees only their own
companies by default; **Admin view** (remembered per client in `config/railwaylink-client.txt`) shows every company, and actions on someone else's company are logged
"as server admin".

## Access (replaces grants)
Another company's station or track is **requested**, never granted at you. On a station owned by someone else, a company manager presses **Request access**
(30 days); under a company's **Access** tab, **Request track access** asks a track owner. The owner sees it under *Asking you* and **Approves** (an agreement for the
requested time) or **Declines**; the asker can **Withdraw**. Own assets never need access and unowned stations are open. Pending requests are saved with the registry.

## Map and inspector controls
Top bar of the map, left to right: **Layers** (Terrain, Tracks, Grid, Names, Borders when BorderLink is present; active layers are yellow), **Unassigned**, **Fit**, and at the right **Me** and zoom +/-.
The grid carries axis labels, the bottom right shows a scale bar, the top centre the world position under the cursor, and hovering an asset outlines it and names its owner.
Stations are drawn with a cross marker, depots with a square one; routes are real MTR geometry with a dark casing. In the right pane, a single action fills the column; counts sit right-aligned.
The route inspector lists the stations the route calls at, in running order, from live MTR data.
With nothing selected the right pane is a **Network** overview (companies, stations, routes, depots, services running now, what is unclaimed, access requests waiting for you); before anything is claimed it is the first-run checklist instead, which starts with "Build stations, a depot and a route in MTR" when MTR has nothing yet. Company rows in the list carry a second line (counts and country).
