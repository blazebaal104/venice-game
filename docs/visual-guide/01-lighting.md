# 1. Lighting

**The question:** where does the light come from, and what does it do when it gets there?

## What the game has today

- The sun's real position over Venice, from the date and the clock (`render/DayCycle.kt`).
- One main light: the sun by day, the moon at night.
- Sky light from above and ground light from below, mixed by which way a surface faces.
- Physically based shading in Realistica, and plain sun plus sky in Semplice (`render/Shaders.kt`).
- Lit windows with their own bedtimes, and shops with opening hours.
- Boat headlights, a coloured glow round the boat and underwater LEDs.
- A colour grade by hour and weather (`core/Grade.kt`).

This is a strong base. Most of this chapter refines it.

## Real numbers for Venice

| Moment | Sun height | Shadow of a 15 m house |
|---|---|---|
| Midsummer noon | about 68° | 6 m |
| Spring or autumn noon | about 45° | 15 m |
| Midwinter noon | about 21° | 39 m |
| Golden hour | 10° | 85 m |
| Just before sunset | 5° | 171 m |

In winter many narrow canals get no direct sun at all, even at noon. That is correct and should stay.

---

### 1.1 Key light: the sun · KEEP
**Look:** one clear direction. Every shadow in view agrees.
**In Venice:** on the Grand Canal one bank is lit and the other is in shade, and they swap during the day.
**Game now:** correct sun position. Colour goes from neutral to orange as the sun drops.
**Change:** none to the position. If noon looks flat, first widen the gap between sun and sky brightness by 10 to 15 per cent. Do not raise the overall exposure.
**Cost:** free.
**Check:** stand at Rialto at 9:00, 13:00 and 18:00. You should be able to guess the hour from the light alone.
**Avoid:** moving the sun to flatter one screenshot.
**Ask:** "At noon, make sunlit walls stand out more from walls in shade by lowering sky light slightly. Leave the sun's position and the exposure alone."

### 1.2 Fill light: the sky · TUNE
**Look:** shaded walls are bluish and readable, never dead grey.
**In Venice:** in a 5 m wide canal most of the light comes from a thin strip of sky. The top floors are bright and the bottom is dim.
**Game now:** sky light depends on which way the surface faces. Walls also get a little darker towards the foot, the same everywhere.
**Change:** make that darkening depend on how closed-in the place is. In a narrow canal the foot of a wall could keep 45 to 55 per cent of the sky light. On the open lagoon it could keep 85 to 95 per cent. Work the value out when the city is built and store it per wall corner, so the phone does no extra work per pixel.
**Cost:** low on the GPU, but the city data must be rebuilt.
**Check:** go from the Grand Canal into a side canal. It should feel like entering a corridor.
**Avoid:** darkening everything equally, which only looks like lower brightness.
**Ask:** "Store an 'openness to the sky' value per wall vertex when the city is baked, and use it to dim sky light in narrow canals. Leave the Grand Canal and the lagoon as they are."

### 1.3 Bounce light · TUNE
**Look:** warm light on the underside of arches and balconies, and a hint of a sunny red wall on the pale wall opposite.
**In Venice:** canals are narrow and walls are colourful, so bounce is stronger here than in most cities.
**Game now:** one ground-light colour for the whole city.
**Change:** use two colours. Over water, bounce is green-grey and faint. Over sunlit paving it is warm and stronger. The baked data can say which one is below each wall.
**Cost:** low, using one more value per wall corner.
**Check:** compare the underside of a balcony over a canal with one over a campo.
**Avoid:** strong colour. If you notice the tint before the wall, halve it.
**Ask:** "Tint the light from below by what is below: cool green-grey over water, warm over sunlit paving. Keep it subtle."

### 1.4 Golden hour · TUNE
**Look:** low orange sun that catches every bump in the plaster, with long violet-tinged shadows.
**In Venice:** brick and plaster glow, Istrian stone turns cream, and the water carries a bright path towards the sun.
**Game now:** warm sun, a glowing horizon band, a pink belt opposite the sun, and a grade that adds 6 per cent red and removes 5 per cent blue.
**Change:** push contrast between lit and unlit walls, not saturation. Keep shadows cool while sunlit parts go warm. The grade is already near its limit.
**Cost:** free.
**Check:** a white boat should be warm on the sunny side and slightly blue on the other.
**Avoid:** an orange filter over the whole picture. If shadows are orange too, it is wrong.
**Ask:** "At golden hour, keep shadows cool and sunlit surfaces warm. Do it through the sun and sky colours, not by raising the colour grade."

### 1.5 Blue hour · TUNE
**Look:** a soft blue city with no hard shadows, while the first lamps look intensely warm.
**In Venice:** this is the hour most postcards are taken. Sky and windows are nearly equal in brightness.
**Game now:** separate blue-hour sky colours, a cool grade, and windows that switch on as light fades.
**Change:** check the balance around sun heights of −3° to −6°. A lit window should be about 2 to 4 times as bright as the sky behind it. If it is 20 times brighter, night has come too early.
**Cost:** free.
**Check:** building outlines, sky colour and lit windows are all readable in one picture.
**Avoid:** jumping from sunset to black. The change should take over half an hour of real time.
**Ask:** "Check the blue hour between −3° and −6° sun height. Balance windows against sky so both keep their colour. Show me five pictures through the transition."

### 1.6 Street lamps · GAP on walls
**Look:** separate pools of warm light with darkness between them.
**In Venice:** lamps are modest and spaced out, often with a pinkish glass lantern. Many small canals are really dark.
**Game now:** paving gets light from stored lamp positions. Walls use a fixed repeating pattern, and the code says so: "No real lamp positions".
**Change:** bake lamp light into the wall corners too, using each lamp's position and distance. Let light reach about 6 to 8 m. If wall corners are too far apart to show a pool, use a small light texture per map tile instead.
**Cost:** medium. It is mostly baking work and stays cheap to draw.
**Check:** every bright patch on a wall has a lamp beside it. Turn round and look for it.
**Avoid:** real-time lights for every lamp. A phone cannot afford it.
**Ask:** "Replace the repeating lamp pattern on walls with light baked from the real lamp positions, reaching 6 to 8 m. Remove the old pattern. Show the same quay at 22:00 before and after."

### 1.7 Light dancing on walls · GAP
**Look:** a bright, slow, rippling net of light on walls and under bridges.
**In Venice:** sunlight bounces off the canal onto the façades. Venetians have a word for it, *gibigiana*. Under a bridge it can be the main light.
**Game now:** moving light patterns exist only for the boat's underwater LEDs.
**Change:** add it to walls and bridge undersides within about 6 m of the water.
- Pattern: two layers of the existing noise texture, drifting against each other and sharpened into thin lines.
- Size: cells of 0.4 to 1.2 m, stretched upwards on walls.
- Strength: up to 25 per cent of sunlight at the water, fading to nothing by 6 m. Allow up to 60 per cent under bridges.
- Only when the sun is up and the water below is sunlit.
- Strongest on surfaces facing the sunlit water, and absent in rain.

Sketch, not tested:

```glsl
float net(vec2 p) {
    float a = texture(uNoise, p * 0.021 + vec2(uTime * 0.0040, 0.0)).g;
    float b = texture(uNoise, p * 0.029 - vec2(0.0, uTime * 0.0050)).g;
    float k = 1.0 - abs(a - b) * 3.0;
    return pow(clamp(k, 0.0, 1.0), 6.0);
}
```

**Cost:** low to medium, with two texture reads on low walls only. Realistica only.
**Check:** stop under a bridge at 11:00 on a sunny day. The underside should ripple slowly.
**Avoid:** a swimming-pool look. If it reads as a projected texture, make it dimmer, slower and softer. Never show it on walls whose water is in shade.
**Ask:** "Do entry 1.7 in Realistica: sunlight rippling on canal walls and under bridges. Start very subtle. Show me a 5 second clip under one bridge and on one façade."

### 1.8 Lit windows · KEEP
**Look:** a scattered, human pattern: some warm, some cooler, some behind curtains.
**In Venice:** many flats are empty or holiday lets, so dark façades are realistic.
**Game now:** each window has its own bedtime, a new pattern every night, and shops and bars keep hours. This is excellent.
**Change:** only add a very faint spill below bright shop windows, 1 to 2 m onto the paving, if it is missing.
**Cost:** low.
**Check:** pass the same palace at 20:00, midnight and 4:00.
**Avoid:** lighting more windows to make the city "livelier".
**Ask:** "Keep the window system exactly as it is. Add only a faint warm spill on the paving in front of lit shops."

### 1.9 Boat lights · KEEP
**Look:** a bright core, a soft edge, and glints where the beam meets ripples.
**In Venice:** boats on the lagoon at night are mostly small red, green and white points.
**Game now:** a proper cone, glow, underwater light and streaked navigation lights.
**Change:** check that the headlight never bleaches a wall at 3 m. The code already softens near light.
**Cost:** free.
**Check:** point the bow at a white wall from 3 m. You should still see its texture.
**Avoid:** more power. Making the night slightly darker works better, and the project already chose that.
**Ask:** "Check the headlight on a pale wall at 3, 10 and 30 m. Fix it only if the wall loses its texture."

### 1.10 The eye and the HDR screen · KEEP
**Game now:** in Realistica the exposure opens a little under a dark bridge and dazzles for a moment coming out; a view that stays returns to the look as made. An optional HDR window makes the sun, its path, lamps and fireworks brighter than white. See `docs/hdr.md`.
**Avoid:** raising the overall exposure to make HDR show. Walls and menus stay at normal brightness.

## Two complete prompts

**Better nights**
> Do entry 1.6 and the shop spill from 1.8. Realistica first, then a version for Semplice that only uses baked vertex values. Place: the quay near Rialto and one narrow side canal, 22:00, clear weather. Night must stay dark between lamps. Show before and after from the same camera, plus one picture where you circle each lamp and its pool.

**Sunny canal**
> Do entries 1.2 and 1.7. Place: one narrow side canal and one bridge, 11:00, clear sky. The canal should be dim at the bottom and bright at the top, with a faint moving net of light on the low walls. Send stills and a 5 second clip.
