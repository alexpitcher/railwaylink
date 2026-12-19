# Station Departure Board (#7, #23)

A wall panel (`railwaylink:station_board`) bound to one station that shows the next calls there, from **MTR's own arrival predictions**
(the data its PIDS uses), not from anything RailwayLink invents. So it already reflects what RailwayLink does to the timetable: a cancelled
departure is hidden from MTR's predictions by the same filter that stops it running.

- `/railwaylink board bind "<station>"` while looking at it (administrator of the station's operator, or a server admin);
  `board unbind`. Binding is saved with the block and audited.
- The server asks MTR every 2 s and sends clients only the resulting text lines (route, destination, platform, "Due"/"N min", `~` before
  a scheduled-only time). Up to 6 lines, soonest first, calls already past dropped, terminating services say so.
- Unbound it shows nothing.

Evidence: `BoardTest` (ordering, wording, clipping, limit, terminating, encoding) and the GameTest `boardShowsMtrsPredictionsForItsStation`
(real fixture station, real predictions through the block entity, client sync text, persistence, unbind). The GameTest waits (bounded) for
MTR to produce predictions. **Not verified:** the text rendering on the panel in a real client (`StationBoardRenderer`), the placement
look (placeholder concrete texture), and the look-at targeting of `board bind`.
