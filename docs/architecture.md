# Architecture

RailwayLink owns operators, roles, asset ownership, operational intents and audit. MTR/TSC owns trains, topology, timetables, movement, signalling and predictions. BorderLink owns countries and immigration; PassengerLink owns citizen demand. Optional integrations through narrow versioned service/event contracts.

Use dimension plus native MTR IDs for assets; distinguish journey occurrence, vehicle and station call. Never identify an entire journey solely by platform and arrival time. Multiple operators per country; country affiliation optional. Station authority independent of service ownership. Unassigned assets remain usable; explicit assignment. Validate actor, scope, role and state per command. Investigate native MTR mutation interception early; until proven, describe ownership as RailwayLink-only enforcement.

Adapt relevant TransitManager hooks from revision de2b0b785c9ff662c48c03e875831b0138dd688d, preserve notices, verify signatures and simulator thread. No second scheduler. Commands have requested/pending/applied/rejected/unknown outcomes, idempotency, audit and restart reconciliation. Cancellation suppresses one actual future departure without affecting adjacent services; hold/release respects signalling and passengers. If no safe hook exists, investigate targeted upstream patch; never substitute PIDS-only cancellation.

Bootstrap -> parallel control spike, registry and terminal design -> integrated playable slice -> station agreements -> seated dispatch console -> web and interchanges. Keep existing BorderLink display functionality until optional adapter proven. Test two operators, actual predictions, unauthorized rejection, restart and standalone operation. See BorderLink #130–134 and docs/research/transitmanager-audit-130.md.
