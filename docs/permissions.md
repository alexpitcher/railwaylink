# Permission matrix

Roles are exactly two, per operator: **ADMIN** and **DISPATCHER**. (An earlier README mentioned a third "member" role; it never existed.)
"Server admin" means vanilla permission level 2 (or the console).

| Action | Server admin | Operator ADMIN | Operator DISPATCHER | No operator |
|---|---|---|---|---|
| Create / delete operators | yes | no | no | no |
| Assign / unassign assets by name, claim / release track by area | yes | no | no | no |
| Add / remove / re-role staff of an operator | any operator | **own operator only** | no | no |
| `operator list` / `info` | all | own operators | own operators | none |
| Cancel / hold / release / generate / clear / deploy / withdraw / dwell on owned assets | yes | yes | yes | no |
| Hold / release visiting services under a HOLD agreement | yes | yes (grantee) | yes (grantee) | no |
| Grant, revoke agreements; link interchanges | any | own operator's | no | no |
| Bind workstations and boards | yes | owner's | no | only unbound equipment, to a station they run |
| Edit MTR natively (stations, routes, depots, rails) | guard bypassed | own assets (see below) | own assets (see below) | unowned assets only |
| See operational events and agreements | all (or one operator's through a bound workstation) | own operators', in the current dimension | same | nothing |

Notes
- Operator administrators manage their own staff through `/railwaylink operator member <id> add|remove ...` **without** vanilla OP; the
  last administrator of an operator cannot be removed or demoted, and every refusal is written to the audit log.
- Creating operators and assigning pre-existing assets stay server-wide because they decide who owns shared infrastructure.
- Native edits: the guard treats ADMIN and DISPATCHER alike (any member may edit what their operator owns). Separating "infrastructure
  editing" from "dispatching" would add role semantics that the maintainers have not decided; it is left as an open owner decision (issue #55).
- Operational events (including the acting player) and agreements are staff-only. What passengers are meant to see (boards, MTR's own map and
  arrival displays) does not come from these views.
