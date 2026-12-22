# Canals a boat could not get into

Audit of 2026-12-22: the city on a 0.5 m grid, flooded from the lagoon with the middle of a 2.8 m wide boat; first with the land only, then adding the bridges' blocks, the piers, the poles and the moored boats. What each step cuts off is that step's fault. The land was then compared with OpenStreetMap's water (standard map tiles, (c) OpenStreetMap contributors, ODbL).

| Cause | Before | After |
|---|---|---|
| Passages closed by something | 57 | 7 (inside marinas and behind pontoons) |
| Canals sealed by land | 10 | 2 (the Arsenale's dry docks, really closed) |

- Land: `MapFixes.canals`, one centre line with its widths per canal. The lines run in the middle of the gap between the houses.
- Bridges: `BridgeBlocks`, no abutments in canals narrower than 7.5 m, at least 4.4 m of way elsewhere.
- Moored boats: `Moorings.shutsPassage`. Boats moored in the audited area: 4196 before, about 4110 after.

Three LogicTests keep it so ("canals: ...", "canals cut open: ..." and "Accademia bridge: ...").
