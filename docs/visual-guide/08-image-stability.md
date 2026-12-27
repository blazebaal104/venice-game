# 8. Image stability

**The question:** does it still look good when it moves?

Screenshots hide these problems. Every check in this chapter needs movement.

## What the game has today

- Edge smoothing in the final step, looking at each pixel's four neighbours (similar to FXAA).
- Sharpening that backs off on strong edges.
- Texture filtering at up to 8× for surfaces seen at a slant.
- Protection against sparkle on distant water.
- Dot-pattern blending when detail changes.
- A filmic curve (ACES) that turns bright light into screen colours.
- Bloom only on very bright things, at a quarter of the resolution.

It does **not** use earlier frames to smooth the picture (TAA). That avoids ghost trails, but thin lines can shimmer.

## Name the problem first

| What you see | Its name | Entry |
|---|---|---|
| Stair steps on roof edges | Aliasing | 8.1 |
| Thin lines crawl or blink | Shimmer | 8.2 |
| Flashing white dots | Specular aliasing | 8.3 |
| Wavy patterns on shutters or tiles | Moiré | 8.4 |
| Things appear suddenly | Popping | 8.5 |
| Visible bands in the sky | Banding | 8.6 |
| Surfaces flicker through each other | Z-fighting | 8.7 |
| Uneven movement at high fps | Bad frame pacing | 8.11 |

Using the right name in a prompt saves a lot of guessing.

---

### 8.1 Jagged edges · TUNE
**Look:** clean roof lines against the sky.
**In Venice:** rooflines, bell towers, poles and railings are everywhere.
**Game now:** smoothing happens after the picture is finished, so it cannot recover lines thinner than a pixel.
**Change:** test 4× MSAA on the main scene for strong phones. Phone chips are designed to do this fairly cheaply, but it depends on the chip. This game draws to its own HDR picture, so MSAA has to be set up there.
**Cost:** unknown until tested. Try it as an option for Ultra.
**Check:** look at mooring poles and railings at 40 m while moving slowly.
**Avoid:** stronger blur.
**Ask:** "Try 4× MSAA on the main HDR scene, as an Ultra option. Compare it with today's smoothing on railings and poles. Tell me the cost before we decide."

### 8.2 Thin things that blink · TUNE
**Look:** cables, railings and aerials stay steady.
**Change:** never let a line become thinner than one pixel. Keep it one pixel wide and make it more transparent instead. The game already does something like this for lights, with a minimum of about 3 pixels.
**Cost:** low.
**Check:** pan slowly past roof aerials at 60 to 100 m.
**Avoid:** simply removing them. Rooftops lose character.
**Ask:** "Keep aerials, cables and railings at least one pixel wide and fade them instead of thinning them. Test with a slow pan."

### 8.3 Sparkling water and metal · KEEP
**Look:** lively glitter without single flashing pixels.
**Game now:** water highlights widen and dim with distance.
**Change:** apply the same idea to wet paving when 4.6 is built, and to chrome.
**Cost:** low.
**Check:** record at 60 fps and step through. A dot that is white for only one frame is a fault.
**Avoid:** removing the glitter.
**Ask:** "Use the water's highlight protection on wet stone and chrome. Step through a clip and count single-frame white dots before and after."

### 8.4 Wavy patterns · TUNE
**Look:** distant tiles, shutters and paving turn into a calm, even colour.
**Game now:** textures handle this well. Patterns that the shader *calculates*, such as slats and ribs, do not get that protection automatically. The code notes mention stripes on the western warehouses for this reason.
**Change:** fade each calculated pattern to its average colour when one repeat is smaller than about 3 pixels.
**Cost:** nearly free.
**Check:** approach a wall of shutters from 100 m.
**Avoid:** fading by distance alone. Resolution and zoom change it too.
**Ask:** "Find patterns that shaders calculate and that have no fade when they get small. Fade each to its average when a repeat is under 3 pixels."

### 8.5 Popping · TUNE
**Look:** nothing appears while you look at it.
**Game now:** dot-pattern blends for walls and details, and fog for the city's edge.
**Change:** test at top speed, where blends have less time. Load earlier in the direction of travel.
**Cost:** low.
**Check:** drive the Giudecca canal at full speed and look at the far bank.
**Avoid:** thicker fog as the first answer.
**Ask:** "Record the Giudecca canal at full speed. List everything that pops, with distance. Load earlier in the direction of travel before changing the fog."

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

### 8.7 Flickering surfaces · KEEP
**Look:** posters, signs and overlapping stones stay still.
**Why it happens:** two surfaces sit at nearly the same depth.
**Game now:** the model tools include a z-fighting step.
**Change:** keep overlapping parts at least 1 cm apart up close and 3 to 5 cm apart if seen from far away.
**Check:** look at signs and quay edges from 200 m while drifting.
**Ask:** "Check new models for surfaces closer than 1 cm to each other. Fix the models, not the camera settings."

### 8.8 Bright areas · TUNE
**Look:** white boats, clouds and sunlit stone keep their detail.
**Game now:** the ACES-style curve is contrasty, and bright colours drift towards white.
**Change:** if noon façades lose detail, lower sunlight by 5 to 10 per cent before touching the curve. The curve affects every scene and hour.
**Cost:** free.
**Check:** a white boat beside white stone at noon. You should see both textures.
**Avoid:** changing the curve for one place.
**Ask:** "Measure how much of the screen is fully white in 6 test scenes at noon. If it is above 1 per cent outside the sun and its glints, lower the light and leave the curve alone."

### 8.9 Bloom and dark corners · TUNE
**Look:** lamps glow gently. You never notice the corners.
**Game now:** bloom touches only very bright things. The corners get up to about 17 per cent darker.
**Change:** try halving the dark corners. The style guide says that a vignette you notice is too strong, and 17 per cent can show on a pale foggy sky.
**Cost:** free.
**Check:** fog at noon. The corners should not look grey.
**Avoid:** more bloom to make things "cinematic".
**Ask:** "Halve the vignette and compare in fog, at noon and at night. Leave bloom as it is."

### 8.10 Sharpening · TUNE
**Look:** crisp, without bright outlines.
**Game now:** adjustable, 50 per cent by default in Realistica and 30 in Semplice.
**Change:** lower it as rendering resolution approaches 100 per cent. Sharpening makes up for low resolution, and at full resolution it mostly adds shimmer.
**Cost:** free.
**Check:** a dark roof against a bright sky. No pale line around it.
**Ask:** "Tie sharpening to the current resolution: full strength at 75 per cent, about half at 100 per cent. Check roof edges for halos."

### 8.11 Even movement · KEEP
**Look:** smooth panning.
**Game now:** frames are timed to the display. Fixing this took the S26 from 66 to 120 fps.
**Change:** protect it. Check it after any change to loading or timing.
**Check:** follow a distant bell tower through a long steady turn.
**Avoid:** judging by the fps number only.
**Ask:** "After this change, record the time between frames for 60 seconds and list every frame more than 50 per cent late, with its cause."

### 8.12 Motion blur and smoothing over time · Do not add for now
**Motion blur** costs time and hides the city, which is the point of the game.
**TAA** could calm thin lines, but it needs movement data for every wave, boat, person and flag. Without that, water smears and boats leave trails.
Try 8.1 and 8.2 first.

## The movement test

Do this after every visual change:

1. Drive slowly, 10 km/h, beside palaces for 20 seconds.
2. Turn the camera a full circle in 8 seconds, on the Grand Canal.
3. Drive at full speed for 30 seconds across a loading area.
4. Pass under one bridge.
5. Stop and stay still for 10 seconds. Nothing should shimmer.
6. Repeat 1 and 2 at night.

## Two complete prompts

**Clean up the picture**
> Do entries 8.6 and 8.9. They are small and cheap, so apply them to both looks. Show night sky, noon fog and sunset, before and after, plus a version with contrast boosted so I can see the difference.

**Calm the shimmer**
> Run the movement test in chapter 8 and record it. List every shimmer, pop and flashing dot, with place and distance, sorted from worst to least. Fix the worst three using entries 8.2, 8.3 and 8.4. Then record the same route again.
