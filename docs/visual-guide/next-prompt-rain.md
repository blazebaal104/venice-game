# Next improvement for GTACTV: rain that feels wet

Send this whole file to the agent. The prompt comes first and the guide entries it needs are attached under it.

## Prompt

Work on GTACTV (repo blazebaal104/venice-game). The job: make rain look wet.

Today rain only darkens the city by up to 22 per cent. Stone does not get
shinier, and no rings appear on the canals. I want to feel the rain.

READ FIRST
- AGENTS.md and docs/style-guide.md.
- Every note on the agents-board branch. Write there what you are doing and
  which files you hold before you start.
- The guide entries below. The full guide is in docs/visual-guide/.
- The current code. The guide describes commit 6b7c23d (27 Dec 2026). If
  something has changed since, tell me and follow the code.

DO THESE, IN THIS ORDER
1. Entry 4.6, wet stone shines. Rain changes how shiny things are, not only how
   dark. Flat stone most, walls about a third as much, dry under bridges and
   arches. Remove the general darkening where you replace it, so nothing is
   darkened twice.
2. Entry 6.9, rain rings on the water. Rings within 15 m of the boat, blurred
   reflections further away, tiny splashes in heavy rain, nothing under bridges.
3. Entry 8.6, dithering in every final image shader, so dark rainy skies and
   fog show no bands.

BOTH LOOKS
- Realistica: all of it.
- Semplice: one cheap highlight on flat wet ground, blurred reflections in rain,
  and dithering if it stays accurate in half precision on Mali. No rings.

LIMITS
- Never touch the water sounds.
- Keep the wave physics, the wake and the night lamp streaks as they are.
- No new full-screen pass. Reuse uWet and the textures already bound.
- At most 0.3 ms per effect on the S26. Each effect gets a switch, so the phone
  test (Prova prestazioni) can compare it on and off.
- In dry weather the picture must not change, apart from the dithering.

PROVE IT
- Before and after from the same camera: a quay near Rialto and one narrow side
  canal, at 15:00 and 22:00, dry, light rain, heavy rain and half dried.
- A short clip of the boat moving slowly in heavy rain at 22:00, and one passing
  under a bridge. Do not call it finished until you have seen it moving.
- The logic tests, plus the Mali shader count before and after.

FINISH
- Merge and release it by the rules in AGENTS.md.
- Tell me: which bugs you found, how you fixed them and what you added. Then the
  cost of each effect, which phones it was not measured on, and what still looks
  weak.

## Attached guide entries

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

### Roughness cheat sheet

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

### 6.9 Rain on the canal · GAP
**Look:** thousands of small rings, a dull surface, and blurred reflections.
**In Venice:** in heavy rain the canal loses its mirror and looks like hammered metal.
**Game now:** streaks fall in the air, but I found no rings on the water.
**Change:** three steps.
1. **Rings:** split the water into 25 cm squares. Each gets one ring at a random time and place, growing to 6 to 10 cm in 0.6 seconds and then fading. Use two layers so squares cannot be seen.
2. **Distance:** beyond 15 m, stop drawing rings. Make the surface rougher instead, so reflections blur.
3. **Heavy rain:** add tiny white dots of splash within 6 m.

**Cost:** low. Rings are calculated only within 15 m, and only when it rains.
**Check:** light rain shows separate rings. Heavy rain covers the surface and the palaces' reflections go soft.
**Avoid:** big slow ripples like a pond, and rings under bridges.
**Ask:** "Do entry 6.9: rain rings near the boat, rougher reflections far away, tiny splashes in heavy rain, nothing under bridges. Give Semplice step 2 only."

### 8.6 Dithering · GAP
**Look:** a smooth night sky and smooth fog.
**Why it happens:** the screen shows 256 steps per colour. In a dark, slow gradient those steps become visible rings.
**Game now:** I found no dithering in the final step. Night, fog, dusk and the dark corners are the risky places.
**Change:** add a tiny random value, about half a step up or down, at the very end, after the gamma step.

Sketch, not tested:

```glsl
float r = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715))));
o.rgb += (r - 0.5) / 255.0;
```

**Cost:** almost free. In Semplice's half-precision shader, check that this calculation keeps enough accuracy on Mali phones.
**Check:** night sky and thick fog at full screen brightness in a dark room.
**Avoid:** visible grain. If you can see it, it is too strong.
**Ask:** "Do entry 8.6 in every final image shader. Show the night sky with contrast boosted, before and after, so the bands are easy to see."
