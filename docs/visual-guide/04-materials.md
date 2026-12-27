# 4. Materials

**The question:** could you tell what it is made of with your eyes half closed?

## What the game has today

- 34 real photo textures, 512 pixels each: plasters, peeling plaster, brick, Istrian stone, roof tiles, paving, planks, lead and rust.
- For each: colour, a roughness value and a normal map (fake small bumps).
- Plaster is tinted per house from a Venetian palette.
- Algae, a tide band, damp and salt at the foot of walls.
- Boat paint, varnish and damage marks calculated per pixel.
- In rain, everything above the water gets up to 22 per cent darker.

## Roughness cheat sheet

0 is a mirror and 1 is chalk. These are good starting values.

| Material | Dry | Wet |
|---|---|---|
| Plaster | 0.85 to 0.95 | 0.55 to 0.70 |
| Old brick | 0.85 to 0.95 | 0.55 to 0.70 |
| Istrian stone, worn | 0.40 to 0.60 | 0.15 to 0.25 |
| Paving (*masegni*) | 0.60 to 0.80 | 0.12 to 0.25 |
| Roof tiles | 0.80 to 0.90 | 0.40 to 0.55 |
| Varnished wood | 0.10 to 0.20 | 0.08 |
| Boat gelcoat | 0.12 to 0.25 | 0.08 |
| Gondola black | 0.15 to 0.30 | 0.10 |
| Bare weathered wood | 0.80 to 0.90 | 0.45 to 0.60 |
| Chrome | 0.05 to 0.10 | 0.05 |
| Rubber | 0.80 to 0.90 | 0.40 |

---

### 4.1 Plaster (*intonaco*) · TUNE
**Look:** soft, uneven colour, with patches, repairs and faded areas.
**In Venice:** damp climbs from the canal, so the bottom metre or two fails first and shows brick. The top is bleached by the sun.
**Game now:** several plasters, peeling versions, a palette and damp marks.
**Change:** make damage follow causes. More peeling below 2.5 m on canal walls, under broken gutters and at corners. Less under eaves. Add one or two large repair patches, 1 to 3 m wide, in a slightly different shade on about one house in three.
**Cost:** low.
**Check:** pick any patch of missing plaster and explain why it is there.
**Avoid:** even dirt over the whole wall.
**Ask:** "Make plaster damage follow causes: more below 2.5 m by canals, under gutters and at corners. Add repair patches on one house in three."

### 4.2 Istrian stone · TUNE
**Look:** cool white blocks, smooth on edges that people touch, grey streaks below ledges.
**In Venice:** it frames nearly every window, door and quay. Rain washes exposed parts white and leaves sheltered parts black.
**Game now:** two stone textures, used on quays, frames and cornices.
**Change:** add that contrast. Upper faces lighter, sheltered undersides darker, with thin vertical streaks below sills.
**Cost:** low, based on which way the surface faces.
**Check:** look at one window frame. The sill should be lighter on top and dark underneath.
**Avoid:** clean white marble.
**Ask:** "Weather the Istrian stone: rain-washed and pale on top, dark in sheltered parts, with thin streaks below sills."

### 4.3 Brick · TUNE
**Look:** small, dull red-brown bricks with soft edges and pale joints.
**In Venice:** Venetian bricks are thin, and much of the brick you see was meant to be covered.
**Game now:** four brick textures.
**Change:** check the size first. A course of brick plus joint should be about 6 to 8 cm high.
**Cost:** free.
**Check:** count courses beside a 2 m door. There should be roughly 25 to 33.
**Avoid:** big orange bricks.
**Ask:** "Measure the brick size in every brick texture. Correct any where a course is not 6 to 8 cm high."

### 4.4 Roof tiles (*coppi*) · KEEP
**Look:** half-round tiles in rows, with mixed terracotta shades.
**In Venice:** repairs leave brighter patches. Moss grows on slopes facing north.
**Game now:** four tile types, in courses, aged.
**Change:** add moss to north-facing slopes, over 10 to 20 per cent of them.
**Cost:** free.
**Check:** view the city from the bell-tower camera. Roofs should look mixed but belong together.
**Avoid:** one identical orange everywhere.
**Ask:** "Add light moss to north-facing roof slopes only, on 10 to 20 per cent of the area."

### 4.5 Paving (*masegni*) · TUNE
**Look:** large grey slabs, slightly uneven, smoother where people walk.
**In Venice:** dark trachyte slabs with white Istrian stone along quay edges and steps.
**Game now:** four paving types, a white stone course on quay walls, and damp near the edge.
**Change:** polish the walking line. Lower roughness by 0.1 to 0.15 down the middle of narrow streets and on step edges.
**Cost:** low.
**Check:** at low sun, the walking line should shine a little more than the sides.
**Avoid:** a checkerboard. The code notes show this went wrong before with alternating dark and light slabs.
**Ask:** "Polish the paving where people walk most. Keep neighbouring slabs close in tone, never a checkerboard."

### 4.6 Wet stone shines · GAP
**Look:** in rain, paving becomes dark and glossy. The sky and lamps appear in it as long soft smears.
**In Venice:** a wet Piazza San Marco at night is one of the city's great sights.
**Game now:** rain darkens surfaces, but they stay just as rough, so they look dark rather than wet.
**Change:** lower the roughness as well, using the wetness value the game already tracks.
- Surfaces facing up: move to the "Wet" column above.
- Walls: about one third of that effect, strongest near the ground.
- Under arches and bridges: stay dry.
- Pooled water: in 10 to 20 per cent of flat paving, use roughness 0.05 and flatten the bumps.

The game already wets the city slowly and dries it even more slowly. Let flat parts dry first and joints last.

Sketch, not tested, to go just before the light is calculated:

```glsl
float up   = smoothstep(0.5, 0.9, n.z);
float wall = (1.0 - up) * 0.33;
float w    = uWet * (up + wall);
rough = mix(rough, max(0.12, rough * 0.30), w);
alb  *= mix(1.0, 0.70, w * rough0);   // rough0: roughness before rain
```

If you darken here, remove the general 22 per cent darkening, or surfaces are darkened twice.

**Cost:** low. For Semplice, add a single cheap highlight on flat ground.
**Check:** stand on a quay at 22:00 in rain, camera low. Each lamp should draw a soft streak on the stone.
**Avoid:** making everything a mirror. Wet plaster is dark, not shiny.
**Ask:** "Do entry 4.6. Rain must change how shiny things are, not only how dark. Remove the double darkening. Show a quay dry, wet and half dried, at noon and at 22:00."

### 4.7 Waterline on walls · KEEP
**Look:** black-green algae at the water, a stained band above, then white salt.
**In Venice:** the algae line shows roughly where normal high water reaches.
**Game now:** all three bands exist, with uneven edges.
**Change:** link it to the tide if 6.10 is built. Otherwise leave it.
**Check:** the band is level along a canal, with an irregular edge.
**Avoid:** bright green.
**Ask:** "Leave the waterline bands as they are. Check only that they stay level across neighbouring buildings."

### 4.8 Varnished wood · TUNE
**Look:** deep warm wood under a clear, sharp shine.
**In Venice:** taxi cabins and decks are the polished jewels of the canals.
**Game now:** glossy paint and wood, with better varnish as a workshop upgrade.
**Change:** treat it as two layers: wood grain at roughness 0.4, and a clear coat above at 0.08 reflecting about 4 per cent straight on. The highlight then stays sharp while the grain stays soft.
**Cost:** low, on boats near the camera only.
**Check:** move round the cabin. The shine should slide over grain that stays still.
**Avoid:** raising brightness to fake gloss.
**Ask:** "Give varnished wood a separate clear coat on top of the grain, for the player's boat and boats within 25 m."

### 4.9 Gondola black · TUNE
**Look:** black that is full of reflections: sky on top, water below.
**In Venice:** gondolas are lacquered, so their shape is described by highlights.
**Game now:** deep black with a soft sheen is the style target.
**Change:** use a colour of about 0.02 to 0.03, never 0, with roughness near 0.2. Shape comes from reflected sky.
**Cost:** free.
**Check:** the curve of the hull is readable even in shade.
**Avoid:** dark grey paint to "make it visible".
**Ask:** "Keep gondolas truly dark, and make their shape readable through reflected sky along the curves."

### 4.10 Bumps up close · TUNE
**Look:** texture that catches side light and stays quiet from the front.
**Game now:** normal maps at 0.8 to 0.9 strength, with textures repeating every 1.5 to 3 m.
**Change:** within 6 m, blend in a second, finer layer that repeats every 0.4 to 0.6 m at 30 per cent strength. Fade it out by 8 m.
**Cost:** medium, more texture reads, only near walls. Qualità and Ultra.
**Check:** put the camera 1 m from a wall in low sun.
**Avoid:** stronger bumps overall. The wall starts to look like foil.
**Ask:** "Add a fine detail layer to walls within 6 m, fading out by 8 m, for Qualità and Ultra."

### 4.11 Repeating patterns · TUNE
**Look:** no crack or stain that you notice twice.
**Game now:** several textures per material, plus variation from noise.
**Change:** where a feature stands out, mix two shifted copies using a slow noise 5 to 10 m wide.
**Cost:** low to medium.
**Check:** look along a 60 m wall and try to find a repeated stain.
**Avoid:** hiding repetition under more dirt.
**Ask:** "Find the most obvious repeated stain on the long quay walls and break it up. Send the picture where you spotted it."

## Two complete prompts

**Rain that feels wet**
> Do entry 4.6 together with 6.9. Place: a quay near Rialto, 15:00 and 22:00, heavy rain. Realistica fully, Semplice with one cheap highlight on flat ground. Show dry, wet and drying, and measure the cost on the ground and façade passes.

**One perfect palace**
> Do entries 4.1 and 4.2 on one palace on the Grand Canal first. Show me the front from 25 m, one window from 5 m and the foot of the wall from 4 m. Wait for my yes before you apply it to the city.
