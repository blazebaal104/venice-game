# 5. Sky and atmosphere

**The question:** what is in the air between you and the thing you are looking at?

## What the game has today

- A sky that changes with the real sun, with a glow round it, a dusk band and a pink belt opposite sunset.
- Puffy clouds and thin high clouds that drift with the real wind.
- Stars that fade near the horizon, and a faint Milky Way.
- Fog that is thicker near the water, the local *caligo*.
- Live weather with a grey sky, rain, storms, lightning and delayed thunder.
- Fog that hides the edge of the loaded city, blended into the sky.

The fog has two jobs: mood, and hiding where the city stops loading. Any fog change must keep the second job working.

## What each weather should look like

| Weather | Sky | Distance | Shadows | Water |
|---|---|---|---|---|
| Clear winter day | Deep blue | Very sharp, Alps possible | Long, crisp | Blue-green, bright |
| Summer afternoon | Pale, milky | Hazy after 1 to 2 km | Strong, short | Pale green, glittering |
| Overcast | Even grey-white | Soft | Almost none | Grey-green mirror |
| Fog | None visible | 50 to 200 m | None | Merges with the sky |
| Storm | Dark on one side | Curtains of rain | None | Dark, rough |
| After rain | Broken clouds | The clearest of all | Crisp | Still disturbed |

---

### 5.1 Blue that changes with height · KEEP
**Look:** rich blue above, paler towards the horizon.
**In Venice:** lagoon haze keeps the horizon pale even on good days.
**Game now:** done.
**Change:** make the overhead blue 10 to 15 per cent deeper on clear, windy winter days.
**Cost:** free.
**Check:** compare a real webcam picture for the same hour.
**Avoid:** saturated postcard blue.
**Ask:** "On clear winter days with north-east wind, deepen the blue overhead a little and push haze further away."

### 5.2 Distance haze · TUNE
**Look:** each farther row of buildings is paler, with less contrast.
**In Venice:** San Giorgio seen from San Marco is already softer than the quay in front of you.
**Game now:** fog by distance, with one colour for every direction.
**Change:** let haze take its colour from the sky in that direction. Towards a low sun it is warm and bright, and on the opposite side it is cool. This is usually the best value change in this chapter.
**Cost:** low, one extra calculation per pixel, or per corner in Semplice.
**Check:** at sunset, turn in a full circle. The haze should change colour smoothly.
**Avoid:** breaking the match between fog and sky at the horizon. Both must use the same formula.
**Ask:** "Tint the fog by direction: warmer towards a low sun, cooler away from it. Use the same formula in the sky so the horizon has no line."

### 5.3 Clouds with depth · TUNE
**Look:** bright tops, grey flat bases, glowing edges near the sun.
**In Venice:** summer clouds pile up over the mainland in the afternoon.
**Game now:** clouds shade themselves and have bright edges near the sun.
**Change:** vary size. Mix a few large clouds with many small ones, and let them flatten and close up towards the horizon.
**Cost:** low, no extra texture reads if packed well.
**Check:** watch for two minutes. Clouds should drift with the wind shown in the game.
**Avoid:** real 3D clouds. They are too heavy for phones.
**Ask:** "Give clouds more variety in size, a few large and many small. Stay within the texture reads used today."

### 5.4 Cloud shadows · GAP
**Look:** wide soft patches of shade sliding across the lagoon and rooftops.
**In Venice:** on a windy day, San Giorgio can be in full sun while the Salute is in shade.
**Game now:** an overcast sky dims the sun everywhere at once, but single clouds cast no shade on the ground.
**Change:** read the same cloud pattern for each place on the ground, following the sun's direction up to the clouds at 1.5 km. Reduce sunlight by up to 55 per cent under a thick cloud. Use soft edges, 60 to 150 m wide.

**One trap:** today the clouds are drawn relative to the camera, so they travel with the player. If ground shadows used that, they would slide along with the boat. Fix the clouds to the world first, by adding the camera's position in the sky shader and in its mirrored version.

**Cost:** low, one texture read. Calculate it per corner for walls and per pixel for water and ground.
**Check:** stop the boat. Shade should cross the water at the speed and direction of the clouds.
**Avoid:** small sharp blotches, or shadows on an overcast day.
**Ask:** "Do entry 5.4. First fix clouds to the world instead of the camera, then use the same cloud pattern to shade the ground, the water and the walls. Show 20 seconds from the San Marco basin."

### 5.5 Fog (*caigo*) · KEEP
**Look:** palaces turn to grey outlines. Lamps become soft balls of light.
**In Venice:** thick fog comes mostly in autumn and winter, often in the morning.
**Game now:** fog follows live visibility and is thicker low down.
**Change:** at night, widen the glow around lamps in fog, up to about 3 times. Lower their contrast at the same time.
**Cost:** low.
**Check:** at 60 m a lamp should be a glow, not a point.
**Avoid:** pure white fog at night.
**Ask:** "In fog at night, make lamp glows wider and softer with distance. The fog itself must stay dark."

### 5.6 Sunbeams in mist · GAP outdoors
**Look:** soft slanting beams between buildings.
**In Venice:** a low sun through morning mist at the end of a canal.
**Game now:** beams exist inside the workshop and the dealer, not in the city.
**Change:** use a few simple see-through shapes placed in gaps between buildings, only when three things are true: sun below 20°, mist present, camera facing within 60° of the sun. Fade them within 8 m of the camera.
**Cost:** medium, because see-through layers are drawn on top of each other. Limit it to 6 on screen.
**Check:** follow each beam back. It must start at a real gap.
**Avoid:** beams on a clear noon.
**Ask:** "Add up to 6 soft sunbeams between buildings, only in morning mist with a low sun. Show me when they appear and when they do not."

### 5.7 Sunset opposite the sun · KEEP
**Look:** a dusty pink band above a blue-grey one, opposite the sunset.
**Game now:** the pink belt exists.
**Change:** add the darker blue band of the Earth's shadow below it, rising for about 15 minutes after sunset.
**Cost:** free.
**Check:** at sunset, turn your back to the sun.
**Avoid:** neon pink.
**Ask:** "Add the thin blue-grey band under the pink belt just after sunset. Keep it very soft."

### 5.8 Storm coming in · TUNE
**Look:** one side of the sky goes dark while the other stays bright.
**In Venice:** summer storms often arrive quickly from the mainland, with sudden gusts.
**Game now:** the whole sky turns grey together over a few seconds to minutes.
**Change:** darken from the direction the wind comes from, crossing the sky over 60 to 90 seconds. Raise the wind before the rain starts.
**Cost:** low.
**Check:** for a minute you should be able to point at the storm.
**Avoid:** changing the live weather data. This is only about how a change looks.
**Ask:** "When a storm starts, bring darkness in from the windward side over about a minute, gusts first and rain after."

### 5.9 Lightning · TUNE
**Look:** the cloud lights up from inside, and façades flash for an instant.
**Game now:** flashes brighten the whole picture. Thunder follows about a second later.
**Change:** give each flash a direction. Light that part of the sky and the walls facing it. Delay thunder by 3 seconds per kilometre.
**Cost:** low.
**Check:** walls facing away from the flash stay dark.
**Avoid:** strong full-screen flashing. The "Lampi" setting should limit this as well.
**Ask:** "Give lightning a position. Light the clouds and the walls facing it, delay thunder by distance, and respect the Lampi setting."

### 5.10 The far horizon · TUNE
**Look:** a thin line of land, bell towers and cranes, sometimes the Alps.
**In Venice:** on clear winter mornings snowy mountains stand behind the city to the north.
**Game now:** the project has a skyline file, `core/Skyline.kt`. Check what it draws before adding anything.
**Change:** on days with visibility above about 25 km, show a very pale Alpine line to the north and north-west.
**Cost:** almost free.
**Check:** visible on a clear January morning, gone on a hazy August afternoon.
**Avoid:** tall dramatic peaks. They are a thin strip, about 1° high.
**Ask:** "Check what Skyline.kt already draws. Then add a faint Alpine line to the north, only on very clear days."

## Two complete prompts

**A living sky**
> Do entries 5.4 and 5.2. Place: San Marco basin, 16:00, scattered clouds, moderate wind. Clouds must be fixed to the world and shadows must match them. Send a 20 second clip with the boat still, then one while driving.

**Misty morning**
> Do entries 5.5 and 5.6. Place: the end of a long side canal, 30 minutes after sunrise, light mist. Then show the same place at a clear noon, where the beams must be absent.
