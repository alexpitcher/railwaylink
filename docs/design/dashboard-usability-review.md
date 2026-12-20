# Railway Administration: usability review

Revised after the owner's independent review on #161, which found three claims in the first version that were wrong or incomplete; each correction below was checked against the code before being adopted (see "Corrections from review").

A walk through the dashboard as a first-time player, from an empty world to running services, using the real-client screenshots from CI (run on `main` after #142, GUI scales 2, 3 and 4) and the code. It replaces fixing whatever the last screenshot happened to show. Items marked **[code]** were confirmed in the source, the rest are from the screenshots. Nothing here has been tested with real players.

## What the player is trying to do

1. Get a railway of their own: found a company, put the MTR stations, routes and depots they built under it.
2. Run it: see what is running, hold or cancel a departure, deal with a problem.
3. Share it: add staff, agree track and platform access with other companies.

The dashboard serves all three from one screen with three panes (tree, map, inspector). The panes are fine. What fails is how they relate.

## Findings that cut across the whole interface

### 1. "Who am I acting as" is a hidden mode
- A line "Acting as Red Express" appears in the tree only when the player belongs to more than one company **[code: line 397]**. It silently decides what Claim, Assign and Unassign do. It changes as a side effect of clicking a company row.
- The **Claim** button on an unassigned asset does not say who it claims for. The company is only in the tooltip **[code: line 693]**. "Claim with depots and stations" is the same.
- Founding hint text says "Pick a company, then claim a grey item": two steps, with the first being invisible state.
- **Direction:** an action that changes ownership names its target in the button (`Claim for Red Express`), and when more than one company could be the target the player chooses it right there. "Acting as" stops being a mode the player has to remember.

### 2. Controls offer actions that cannot apply
- Every scheduled departure shows **Hold, Release, Cancel**. Release means nothing for a departure that is not held **[code: ~line 802]**. Held and cancelled departures are in a different list above with different buttons. The same departure is controlled from two places with two vocabularies.
- The depot inspector lists every departure (dozens) as two lines each with three buttons, so the list is a wall.
- **Direction:** one operational list showing what a dispatcher needs (route or service, next departure, real state, where), with raw siding and index as secondary detail, and only the actions the server will accept. This is a server-side question as much as a UI one: `DashboardService.service` requires the occurrence's `due` time for **Hold and Cancel** (so the click means the occurrence the player saw), and the `controls` rows of the snapshot carry no `due`. A held occurrence may also have left the upcoming window. So "held: Release, Cancel" cannot be done by adding a button; the correct transition for a held or out-of-window occurrence has to be worked out on the server and exercised in a test. Release and Reinstate do not need `due`. Station authority held through a visiting company may only hold and release, not deploy, clear or cancel, so the per-action permissions must come from the server. Requested and confirmed MTR operations are different states and must stay different on screen. Selection and scroll survive the periodic refresh, and a click is never retargeted silently after the timetable regenerates.

### 3. Feedback is not tied to anything
- The result line at the bottom left ("Claimed for Red Express.") is only ever overwritten, never cleared **[code]**, so it stays through unrelated navigation (visible in the staff and access screenshots, long after the claim).
- Errors and successes share the one line, far from the control the player just used.
- **Direction:** a result is anchored to the request that produced it (its own target), not to whatever is selected when the reply arrives; it clears when that target is no longer in view or after a few seconds, and errors stay until dismissed or retried. "Requested" and "confirmed" are not the same message.

### 4. Destructive actions are inconsistent
- Deleting a company asks for confirmation **[code: ConfirmScreen]**. Unassign (takes an asset away from a company), removing a staff member and revoking access do not.
- **Direction:** one rule: anything that removes something another person relies on confirms, and the sentence states the real consequence. For Unassign that is "Alpha Depot stops belonging to Blue Line Rail and becomes unclaimed", **not** that its departures stop: `OperatorRegistry.unassign` removes ownership only and touches no MTR service (my first draft said otherwise; that was wrong). Operations that really do change service (Clear removes every train from the line, Regenerate can invalidate pending holds and cancellations) are consequential too and confirm, unlike routine single-departure dispatch. If stopping service on unassign is wanted, it is a separate, explicitly agreed action.

### 5. First run says everything three times
- The Get Started checklist, the "Start your railway" card over the map and a hint line in the inspector all say the same thing. The card covers the map, and on the "unassigned network" step the card sits on top of the very assets it is talking about, so the player has to close it to see them.
- "Found a company" is a button at the bottom of the tree, a checklist item and the card text.
- **Direction:** the checklist is the one place. It is a list of states (done / next), and the next item has its action in it. The card and the hint go.

### 6. The same kind of thing is drawn differently
- Map toolbar: `Layers` is a menu, `Unassigned` is an on/off toggle that does not show whether it is on, `Fit` and `Me` are one-shot actions, `+` and `-` are steppers; all look alike.
- Tabs (Info / Assets / Access / Staff) mark the current tab by making it look disabled; dwell time (10/20/30/60 s) does the same; neither is obviously a choice.
- Country and other choices were buttons that cycled on each click (being replaced by dropdowns in #157).
- **Direction:** three control kinds, each drawn one way: action (button), choice (dropdown or segmented control with the current value filled), toggle (checkbox-style with its state). Apply to toolbar, tabs, dwell and forms.

### 7. Names carry noise
- Every asset is shown as "Alpha Depot #0" (the MTR hex id), in the tree, on the map labels and in the inspector. The id is useful for support, not for reading.
- The company header shows the raw id ("blue-line") before the country.
- **Direction:** show names only; the id lives in a tooltip and the copyable detail line. Show the id suffix only when two assets in view have the same name.

### 8. Identity is joined by display name
Hiding ids (finding 7) is cosmetic. Underneath, the client joins things by name: a station's access agreements are matched with `agreement.station == asset.name`, and "Trains run by" matches platform routes to route records by name. Two stations or routes that share a name, or a rename, show the wrong access or operators. **Direction:** the snapshot carries stable asset ids on every relationship and the client joins on those; a visible suffix appears only when two things in view would otherwise look identical. Tested with duplicate names and with a rename.

### 9. Some action targets are chosen invisibly, and bulk results are silent
- Requesting station access sends a fixed 720-hour request on behalf of whichever company is current (`assetInspector`), with no target or duration shown. The same chooser as finding 1 applies to station access, to "Claim everything" and to "Claim with depots and stations".
- Bulk claims (`asset_adopt*`) silently skip what the territorial rules refuse and report only a count. **Direction:** preview the target and which assets are eligible, already owned or blocked, and say plainly what was skipped, so partial success is visible. A company already chosen in the visible country context can be a default, never hidden global state. The server stays the authority.
- Related and tracked separately, not part of this plan: #124 (territorial claiming treating missing border data as unclaimed land).

### 10. Text instead of structure
- Access tab: a five-line paragraph explains how to request access instead of showing the request control next to the thing it requests.
- Station inspector: "Unclaimed routes / No other company has access to this station." in the same style as headings.
- **Direction:** empty states are one short line plus the action that fills them.

## Layout problems that follow from the above

- Truncated labels carry meaning: "Build stations, a depot and…" (checklist), "1 station, 1 route,…" (tree summaries), "schedul…" (departure state). Truncation should only ever cut a name.
- The scale bar runs under the coordinate readout and clips its first character.
- The tree summary line under every company repeats the counts the inspector shows.
- The search placeholder was cut off at GUI scale 2 (fix in #153).

## Plan: coherent workstreams, in this order

Each is one branch and one PR. Each PR says which findings it addresses and carries its real-client acceptance journey (below). Visuals and copy follow a common control and layout system; they do not come first.

0. **Shared context, input and layout contract (first, or inside 1).** The tree, map, inspector, toolbar and action targets all describe the same country, company and asset.
   - The ordinary view has an obvious country selector listing only the countries the player administers, with their own companies as staff kept reachable, and a separate explicit global-admin override that is never the default.
   - On country, authority or snapshot change the selection and filter are reconciled against the new data; "All" is never shown while a stale hidden country filter still hides rows.
   - The country filter, the Unassigned filter, Fit, hover, selection and click hit-testing all use the same visible set.
   - Input contract: nothing passes clicks or scroll through to what is behind it. This includes the narrow layout where the hidden map still takes inspector input (#160), open menus and dropdowns, and overlapping toolbar bounds (#126); route lines also ignore the country scope today (#93).
1. **Action targets and eligibility (findings 1, 9).** Inline company choice for Claim, Claim with depots and stations, Claim everything and station access, naming the company, duration and what will be affected; bulk previews and an honest result for partial success.
2. **One operational list with correct eligibility (2).** As described under finding 2, including the server-side transition for held and out-of-window occurrences, per-action permissions from the server, and stable selection across refresh.
3. **Truthful feedback and confirmations (3, 4).** Anchored to the request, requested vs confirmed, the consequence stated accurately, confirmation for consequential operations only.
4. **First run (5).** One checklist, no card, no duplicate hints; the map is never covered on a first-run step.
5. **Controls, names and identity (6, 7, 8, 10).** The three control kinds, stable-id joins with duplicate-name and rename tests, names without ids, short empty states, and no truncated word in any scene at GUI scales 2, 3, 4 (measured by the harness, not by eye).

#160 and #124 stay tracked as the concrete defects they are and are not absorbed into a cosmetic umbrella; #160 is fixed under workstream 0.

## Acceptance: real journeys, not method calls

The existing harness mostly calls the dashboard's own methods (`showcaseClickAsset` and friends). Each workstream adds a small set of journeys driven by actual mouse and keyboard events through the screen, checked at GUI scales 2, 3 and 4 for control bounds and hit targets, scrolling and visible state, in addition to screenshots:

- Clean singleplayer world, found a company, claim one asset, then run, hold and release a service.
- Two countries and two companies: switch country, then claim and request access with an explicit target.
- An ordinary dispatcher versus a server administrator with the override on.
- Narrow layout: inspector scrolling and filtering with no input reaching the hidden map.
- Change the selection while an action reply is in flight: the reply is shown against its own target.

The existing GameTests and #158's large fixture stay. No OS matrix and no exhaustive manual pass are proposed.

## Corrections from review

- "Alpha Depot becomes unassigned. Its departures stop." was false; see finding 4.
- "Held: Release, Cancel" cannot be a UI-only change; see finding 2.
- Hiding raw ids was treated as the identity fix; the real defect is joining by display name; see finding 8.
- Access requests choosing the company and the duration invisibly was missed; see finding 9.
- The plan had no shared-context step; workstream 0 is that step.

Open PRs that are real defects with proof (#152 `Train -1`, #153 selector overlap, #154 chat floods) stay. #157 (dropdowns) is part of workstream 5 and stays. The small copy and label fixes I was making are folded into these workstreams instead of landing on their own.

## What this review does not cover

Real play with real players, the physical console (#9), and BorderLink-side behaviour. The screenshots are of the CI fixture (two companies, two stations), so behaviour with dozens of companies is covered only by the synthetic scene in #158.
