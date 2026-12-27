# 3. Reflections

**The question:** what should this surface show, and how broken up should it be?

Reflections decide whether Venice looks like Venice. They are also one of the first places where a phone struggles.

## What the game has today

The water uses a **planar reflection**: the city is drawn a second time, upside down, into a smaller picture. The water shader then reads that picture and distorts it with the ripples.

| Preset | Mirror size | City drawn up to | Mirror reused while moving |
|---|---|---|---|
| Prestazioni | 33 % | 140 m | up to 2 frames |
| Bilanciata | 40 % | 180 m | 1 frame |
| Qualità | 46 % | 220 m | 1 frame |
| Ultra | 50 % | 260 m | refreshed as soon as you move |

- Far ripples blur the mirror instead of making it flicker.
- Night lamps stretch into long vertical streaks. This is physically right and looks very good.
- Balconies, shutters and other close detail are left out of the mirror.
- Shiny materials such as paint and chrome reflect a simple sky-and-ground gradient, not the real city.

## How strong a water reflection should be

This is the Fresnel effect: water is a better mirror at shallow angles.

| Looking down at the water at | Light reflected |
|---|---|
| 60° or steeper | 2 % |
| 30° | 5 % |
| 10° | about 41 % |
| 5° | about 64 % |

So the far canal is a mirror, and the water right beside the boat is mostly green.

---

### 3.1 Mirror strength by angle · KEEP
**Look:** strong reflections far away, murky green close by.
**In Venice:** from a boat you sit low, so most of the canal is a mirror. From a bridge you see much more green.
**Game now:** Realistica uses the correct formula. Semplice adds a small minimum on purpose, to hide the line where reflections begin.
**Change:** none.
**Check:** raise the camera from the seat to a bridge. The water should turn from mirror to green.
**Avoid:** "make reflections stronger". It turns the water into metal.
**Ask:** "Leave the Fresnel formula alone. If reflections look weak, check the wave size and the mirror picture first."

### 3.2 Reflections broken by ripples · TUNE
**Look:** palaces reflected as wobbling vertical bands, with straight lines cut into pieces.
**In Venice:** a perfect mirror happens only at dawn with no wind and no boats.
**Game now:** ripples push the mirror mostly up and down, and less sideways, which is correct.
**Change:** tie calmness to three things: wind, how closed-in the canal is, and boat traffic in the last minute. A side canal at 5:00 can be nearly a mirror, while the Giudecca canal at noon should be mostly broken light.
**Cost:** free, as it only changes numbers the shader already uses.
**Check:** compare three places at the same hour: a side canal, the Grand Canal and the open lagoon.
**Avoid:** the same ripples everywhere.
**Ask:** "Vary how broken the reflection is by wind, canal width and recent boat traffic. Show a side canal at dawn, the Grand Canal at noon and the lagoon in wind."

### 3.3 Night streaks · KEEP
**Look:** each lamp becomes a long, shimmering vertical ribbon.
**In Venice:** this is the signature of the city at night.
**Game now:** done, including for navigation lights.
**Change:** protect it. Check it after any change to waves or mirror size.
**Check:** at 22:00, ribbons should reach towards the viewer and break as a wake crosses.
**Avoid:** blurring sideways as much as vertically, which turns ribbons into round blobs.
**Ask:** "Before and after this change, compare the lamp streaks on the Grand Canal at 22:00. They must look the same."

### 3.4 Sun path · KEEP
**Look:** a glittering road of light towards the sun, wider when the water is rough.
**In Venice:** strongest over the San Marco basin late in the day.
**Game now:** done, with protection against single-pixel sparkle.
**Change:** if it looks like a solid white stripe, spread it wider and dimmer. Do not lower the sun.
**Check:** drive towards the sunset at San Marco. You should see many separate glints near you and a smooth glow far away.
**Avoid:** brighter glints to add "sparkle". They flicker.
**Ask:** "Make the sun path wider and more broken near the boat, smooth in the distance. No single flashing pixels."

### 3.5 Balconies in the mirror · GAP
**Look:** the reflection has the same shape as the building above it.
**In Venice:** balconies and window arches give the palace reflections their rhythm.
**Game now:** close detail is skipped in the mirror to save time. Windows are there, but balconies and shutters are not.
**Change:** draw only balconies in the mirror, only within 50 m and only in Qualità and Ultra. If that is too slow, paint a darker band into the mirrored wall where a balcony would be.
**Cost:** medium.
**Check:** stop 15 m from a palace with balconies and compare the building with its reflection.
**Avoid:** adding all the detail. Shutters and sills cannot be seen in broken water.
**Ask:** "Add balconies, and only balconies, to the reflection within 50 m, for Qualità and Ultra. Measure the reflection pass before and after."

### 3.6 Edges of the mirror · TUNE
**Look:** no gaps, bright lines or jumps where the wall meets its reflection.
**Game now:** the mirror picture ends at the edge of the screen, so strong ripples can ask for something outside it.
**Change:** draw the mirror with a view 5 to 8 per cent wider than the screen. That gives ripples room at the borders.
**Cost:** low, about 10 to 15 per cent more mirror pixels at the same sharpness.
**Check:** follow one palace as it leaves the side of the screen. Its reflection should not smear.
**Avoid:** fading reflections out at the border. The fade can be seen when turning.
**Ask:** "Render the reflection slightly wider than the screen so ripples never sample past its edge. Test by turning slowly beside a palace."

### 3.7 Mirror that lags · TUNE
**Look:** the reflection stays attached to its building in fast turns.
**Game now:** the mirror is reused for a frame or two and corrected for camera movement. Large changes force a new one.
**Change:** if it slides in fast turns, lower the turning limit that forces a refresh before you touch the size.
**Cost:** low, more redraws while turning.
**Check:** turn hard at full speed and record at 60 fps. Step through the frames at the waterline.
**Avoid:** redrawing every frame on every phone.
**Ask:** "Record a hard turn at full speed and step through it. If the reflection slides, refresh it sooner when turning, only as much as needed."

### 3.8 Real surroundings on shiny things · GAP
**Look:** a windscreen or varnished deck picks up the bright sky, the dark side of the canal and the lit side.
**In Venice:** water taxis are polished wood and chrome. Their shine is part of the character.
**Game now:** shiny materials see a smooth gradient with no buildings in it.
**Change:** keep one small cube picture (64 or 128 pixels a side) of the surroundings, centred on the player. Update one of its six faces every few frames with the far city model and the sky. Use it only for the player's boat, windscreens and nearby taxis.
**Cost:** medium. For Qualità and Ultra.
**Check:** drive from open water into a narrow canal. The chrome should darken at the sides and keep a bright strip above.
**Avoid:** using it on walls and stone.
**Ask:** "Add one small environment cube around the player, one face updated at a time, used only by boat paint, chrome and glass. Report the cost on its own."

### 3.9 Windows of the palaces · TUNE
**Look:** some panes bright with sky, others dark, slightly different angles in each.
**In Venice:** old glass is uneven, so neighbouring panes never match.
**Game now:** glass is reflective with a dark interior, and rooms light up at night.
**Change:** tilt each pane by a random 0.5 to 2°, fixed per window. A façade then glitters instead of flashing as one sheet.
**Cost:** nearly free.
**Check:** drive past a sunny palace. Panes should catch the light one after another.
**Avoid:** mirror-like windows. You should still sense curtains and rooms.
**Ask:** "Give each window pane a tiny fixed random tilt so they catch the sun at different moments."

### 3.10 Wet paving · GAP
See entry 4.6. Damp stone at a shallow angle works like a rough mirror for the sky and lamps.

## Do not add these

- **Ray-traced reflections.** Too heavy here, and flat water does not need them.
- **Screen-space reflections for the canals.** They lose anything off the screen. The current method does not have that problem.

## Two complete prompts

**Better palace reflections**
> Do entries 3.5 and 3.6, for Qualità and Ultra only. Place: in front of Ca' d'Oro, noon and 22:00. Compare the building and its reflection side by side. Measure the reflection pass before and after. Lamp streaks must not change.

**A calm dawn**
> Do entry 3.2. Place: one side canal, the Grand Canal and the lagoon, all at sunrise with no wind. The side canal should be close to a mirror until a boat passes, then take about a minute to settle.
