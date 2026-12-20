# Railway Administration: usability review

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
- **Direction:** show only the actions that apply to the current state (scheduled: Hold, Cancel; held: Release, Cancel; cancelled: Reinstate), one row per departure, one list, with the exceptions (held, cancelled) first.

### 3. Feedback is not tied to anything
- The result line at the bottom left ("Claimed for Red Express.") is only ever overwritten, never cleared **[code]**, so it stays through unrelated navigation (visible in the staff and access screenshots, long after the claim).
- Errors and successes share the one line, far from the control the player just used.
- **Direction:** a result belongs to the selection it was about and clears when that selection changes or after a few seconds; errors stay until dismissed or retried.

### 4. Destructive actions are inconsistent
- Deleting a company asks for confirmation **[code: ConfirmScreen]**. Unassign (takes an asset away from a company), removing a staff member and revoking access do not.
- **Direction:** one rule: anything that removes something another person relies on confirms, with the consequence in the sentence ("Alpha Depot becomes unassigned. Its departures stop.").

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

### 8. Text instead of structure
- Access tab: a five-line paragraph explains how to request access instead of showing the request control next to the thing it requests.
- Station inspector: "Unclaimed routes / No other company has access to this station." in the same style as headings.
- **Direction:** empty states are one short line plus the action that fills them.

## Layout problems that follow from the above

- Truncated labels carry meaning: "Build stations, a depot and…" (checklist), "1 station, 1 route,…" (tree summaries), "schedul…" (departure state). Truncation should only ever cut a name.
- The scale bar runs under the coordinate readout and clips its first character.
- The tree summary line under every company repeats the counts the inspector shows.
- The search placeholder was cut off at GUI scale 2 (fix in #153).

## Plan: coherent workstreams, in this order

Each is one branch and one PR, tested in the real client with a scripted check, and each PR must say which of these findings it addresses.

1. **Ownership clarity (finding 1).** Targeted button labels, the in-place company choice, removal of the hidden mode. Check: with two companies, claiming an asset never needs a prior click on a company, and the button names the company.
2. **Applicable actions and one departure list (2).** Replace the three always-on buttons and the split lists. Check: a held departure shows Release and Cancel and no Hold.
3. **Feedback lifecycle and confirmations (3, 4).** Per-selection result line; one confirm rule. Check: result clears on selection change; unassign asks first.
4. **First run (5).** One checklist, no card, no duplicate hints. Check: the map is never covered on the first-run steps.
5. **Controls and names (6, 7, 8).** The three control kinds; names without ids; shorter empty states; fix the scale bar overlap and truncation rules. Check: no truncated word in any scene at GUI scales 2, 3, 4 (a scripted measure, not eyeballing).

Open PRs that are real defects with proof (#152 `Train -1`, #153 selector overlap, #154 chat floods) stay. #157 (dropdowns) is part of workstream 5 and stays. The small copy and label fixes I was making are folded into these workstreams instead of landing on their own.

## What this review does not cover

Real play with real players, the physical console (#9), and BorderLink-side behaviour. The screenshots are of the CI fixture (two companies, two stations), so behaviour with dozens of companies is covered only by the synthetic scene in #158.
