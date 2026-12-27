# 2. Shadows and contact

**The question:** does everything look attached to the place where it stands?

## What the game has today

- A city shadow map: 2048 × 2048 over a square of about 460 m, centred 120 m ahead of the camera.
- A separate boat shadow map, 768 or 1024, redrawn every frame.
- The city map is redrawn only when its square moves or new city tiles arrive, which saves a lot of work.
- Shadows fade out at the edge of each map.
- Semplice and the "Prestazioni" preset have no shadow maps.

**The number that matters:** 460 m divided by 2048 is about 22 cm per shadow pixel. Anything thinner than roughly 45 cm cannot cast a clean shadow. Railings, cables and poles need another method.

---

### 2.1 Shadow shape and direction · KEEP
**Look:** rooflines and chimneys drawn clearly on the opposite wall.
**In Venice:** narrow canals are full of these stepped roof shadows, and they are a big part of the look.
**Game now:** handled by the city map.
**Change:** none.
**Check:** follow one chimney's shadow back to the chimney.
**Avoid:** removing chimneys and roof terraces from the shadow pass to save time. Their outlines matter most.
**Ask:** "Check that chimneys and roof terraces cast shadows on the walls opposite. Fix any that are missing."

### 2.2 Shadow sharpness · TUNE
**Look:** crisp near the object, a little softer far away.
**In Venice:** the sun is small in the sky. A shadow cast from 15 m away is blurred by only about 14 cm.
**Game now:** one city shadow pixel is about 22 cm, so shadows are already softer than real life.
**Change:** do not ask for softer shadows on clear days. Under thin cloud, fade shadow strength instead of blurring.
**Cost:** free.
**Check:** the shadow edge on a wall has no staircase when the camera is 10 m away.
**Avoid:** "soft realistic shadows" as a request. It usually produces grey smears and a slower game.
**Ask:** "Keep sun shadows crisp. If you see steps along the edge at 10 m, fix the filtering and leave the overall softness alone."

### 2.3 More detail near the camera · GAP
**Look:** close shadows sharp, distant shadows simple.
**In Venice:** you often drive 3 m from a wall, where 22 cm blocks can be seen.
**Game now:** one map covers everything at the same sharpness.
**Change:** add a second city map covering about 90 m around the player at 1024. That gives about 9 cm per pixel. Blend between the two over 10 m. Redraw it only after moving about 12 m, using the same caching idea.
**Cost:** medium. It adds one more pass, some memory and one more texture read. Best for the "Qualità" and "Ultra" presets.
**Check:** drive along a sunny wall. No visible line where one map takes over.
**Avoid:** raising the existing map to 4096. It costs four times the pixels and gains less close up.
**Ask:** "Add a second cached shadow map covering 90 m near the player, for Qualità and Ultra only. Blend it with the large one. Show the frame time with and without it."

### 2.4 Shadow colour · TUNE
**Look:** blue-grey at noon, violet at sunset, never black.
**In Venice:** pale stone and water throw light back into shade.
**Game now:** shade gets sky and ground light. The style guide forbids pure black.
**Change:** tune sky light if shade looks dirty, and see entry 1.2 for narrow places.
**Cost:** free.
**Check:** pick the darkest wall on screen at noon. You should still see its colour.
**Avoid:** lifting shadows with the final colour grade. That makes dark boats look foggy.
**Ask:** "In sunny scenes, give shaded walls a faint blue tint from the sky light. Black gondolas must stay deep."

### 2.5 Shade in corners · TUNE
**Look:** gentle darkening under eaves, inside window openings, and where walls meet paving.
**In Venice:** deep window reveals and heavy cornices give façades their depth.
**Game now:** façades calculate this directly, and landmarks have it baked into their textures.
**Change:** extend the baked version to props and shop fronts that lack it. Darken by 20 to 40 per cent, over 10 to 40 cm.
**Cost:** nothing per frame when baked.
**Check:** view a balcony from below. It should look joined to the wall.
**Avoid:** a full-screen effect (SSAO). It costs a lot on phones and puts dark halos around boats.
**Ask:** "Bake corner shading into the props and shop fronts that have none. Do not add a screen-space effect."

### 2.6 Where walls meet the water · GAP
**Look:** a thin, dark, wet, slightly moving line where stone enters the canal.
**In Venice:** the wall is wet, green and shaded at the waterline, and the water right beside it is darker.
**Game now:** the wall side is good, with algae and a tide band. I found nothing on the water side, so the water's colour does not know a wall is near.
**Change:** darken the water by 25 to 40 per cent within about 40 cm of a wall. Add a thin broken line of foam only where waves or a wake arrive. The wake simulation already has a map of which cells are solid, which is a good starting point, though its 75 cm cells are coarse. A stored distance-to-wall map would be sharper.
**Cost:** low, with one texture read in the water.
**Check:** crouch the camera near a palace. There should be no clean, bright edge.
**Avoid:** a constant white outline. That is a cartoon look.
**Ask:** "Do entry 2.6: darken the water close to walls and poles, with a little broken foam only when waves hit. Show a palace foot from 4 m away."

### 2.7 Under bridges · TUNE
**Look:** a clear step from sun into shade, with bright water at the far end.
**In Venice:** the underside is dim but alive with reflected light.
**Game now:** the shadow map darkens it, but sky light still arrives as if the bridge were not there.
**Change:** cut sky light under bridges by 50 to 70 per cent using a stored value on the bridge and a simple box for the boat and water. Pair it with entry 1.7.
**Cost:** low.
**Check:** drive under Rialto at noon. The boat should darken and brighten smoothly over about half a second.
**Avoid:** changing the exposure so that the outside turns white.
**Ask:** "Make the space under bridges properly shaded for the walls, the water and my boat, with a smooth change going in and out."

### 2.8 Boat on the water · KEEP
**Look:** a dark contact area that moves with the hull.
**In Venice:** hulls sit in the water, with a soft shadow and a broken reflection touching them.
**Game now:** the boat shadow is redrawn every frame. At very low sun it is faded on purpose, because it once drew a long black slab.
**Change:** if boats seem to float, darken the water 15 to 25 cm around the hull. Do not strengthen the sun shadow.
**Cost:** low.
**Check:** look at a moored boat under cloud, when there is no sun shadow to help.
**Avoid:** undoing the low-sun fade. It fixed a real bug.
**Ask:** "On cloudy days boats seem to float. Add a soft dark contact line at the hull. Leave the low-sun fade alone."

### 2.9 People and small things · GAP
**Look:** feet touch the ground.
**In Venice:** quays are full of people, bollards, signs and café tables.
**Game now:** the shaders for the people and shops on the quays do not read the shadow map, and I found no shadow under them. The city shadow pass draws walls, props, trees and landmarks, not people.
**Change:** where there is none, draw one soft dark oval under each person within 40 m, 40 to 60 per cent dark and stretched away from the sun.
**Cost:** low if all the ovals are drawn together.
**Check:** pause at a busy vaporetto stop.
**Avoid:** adding a crowd to the shadow map.
**Ask:** "Give the people on the quays a cheap soft shadow on the ground, drawn in one batch, up to 40 m. Also darken people who stand in the shade of a building."

### 2.10 Semplice: shade without shadow maps · GAP
**Look:** simple, but not flat.
**Game now:** no shadow maps in Semplice.
**Change:** bake a rough "sun or shade" value for each wall and quay corner for a few sun positions, then blend between them.
**Cost:** nearly free to draw, but it adds data to the download.
**Check:** compare the same canal in both looks. The sunny side should match.
**Avoid:** turning on real shadows for weak phones.
**Ask:** "Work out how much data it would take to bake sun and shade per vertex for Semplice. Give me the size before you build it."

## Two complete prompts

**Stop things floating**
> Do entries 2.6, 2.8 and 2.9. Place: a vaporetto stop and a row of moored boats, cloudy noon. Walls, boats and people must look attached to the scene. Use baked or batched methods and no new full-screen pass. Show close-ups before and after.

**Better bridges**
> Do entry 2.7 together with 1.7. Place: Rialto and one small bridge, 11:00, sunny. Film one slow pass under each in third person and first person.
