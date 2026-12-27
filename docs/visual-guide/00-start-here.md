# GTACTV visual guide: start here

Eight chapters on making the Venice of GTACTV look more real, written for this game and checked against its code (repo `venice-game`, commit `6b7c23d`, 27 Dec 2026). The code changes often, so whoever does the work must read the current files first.

| File | Attach it when you want to change |
|---|---|
| `01-lighting.md` | Sun, sky light, sunset, night lamps, lit windows |
| `02-shadows-and-contact.md` | Shadows, dark corners, things that seem to float |
| `03-reflections.md` | Palaces, lamps and boats mirrored in the canals |
| `04-materials.md` | Plaster, stone, brick, wood, paint, wet stone |
| `05-sky-and-atmosphere.md` | Clouds, fog, haze, storms |
| `06-water-and-weather.md` | Waves, wakes, foam, spray, rain, tide |
| `07-rendering-and-speed.md` | Frame rate, detail distance, phones |
| `08-image-stability.md` | Flicker, jagged edges, popping, colour, final image |

## How to use it

1. Attach **one** chapter, two at most, or name its file in `docs/visual-guide/`. More than that dilutes the request.
2. Name **one to three** entries by number, such as "do 6.7 and 4.6".
3. Say **where** to look: a place, an hour, the weather and the camera.
4. Ask for before and after pictures from the same spot.

## How to read an entry

- **Look**: what a person sees when it is right.
- **In Venice**: how it behaves in the real city.
- **Game now**: what the code did on 27 December.
- **Change**: what to do, with starting numbers. They are starting points to tune by eye.
- **Cost**: free, low, medium or high. These are estimates until measured on a phone.
- **Check**: how to tell that it worked.
- **Avoid**: the usual way it goes wrong.
- **Ask**: a sentence you can paste.

Entries marked **GAP** are things I looked for in the code and did not find. They are where a change will show most. **TUNE** means the game has it and it can be improved. **KEEP** means it already works, so protect it.

## The best ten changes, in order

| # | Entry | Why | Cost |
|---|---|---|---|
| 1 | 4.6 Wet stone shines | Rain only darkens the city today. Wet paving should reflect the sky | Low |
| 2 | 8.6 Dithering | Dark skies and fog can show visible steps | Almost free |
| 3 | 1.7 Light dancing on walls | The most Venetian effect there is, and it is missing | Low to medium |
| 4 | 6.9 Rain rings on the water | Rain falls but the canal does not react | Low |
| 5 | 2.6 Dark line where walls meet water | Fixes the "placed on top" look | Low |
| 6 | 5.4 Cloud shadows | Makes a big lagoon view feel alive | Low |
| 7 | 1.6 Lamps light the walls where they really are | Night walls use a repeating pattern today | Medium |
| 8 | 3.5 Balconies in the reflection | The mirror leaves them out | Medium |
| 9 | 5.6 Sunbeams in mist | Strong mood at dawn, a few minutes a day | Medium |
| 10 | 6.10 Tide you can see | The game already calculates the tide, but only the fish notice | Low for wet walls, high for moving water |

## The prompt to copy

```text
Work on GTACTV (repo venice-game). Read AGENTS.md, docs/style-guide.md and the
notes on the agents-board branch first. Then read the attached chapter.

GOAL: [entry numbers, for example 4.6 and 6.9]
WHERE: [place, hour, weather, camera]
MODES: Realistica: [yes]. Semplice: [no, or a cheap version]

RULES
- Read the current code first. If the game already does this, tell me and improve
  it. Do not add a second system.
- Change only what the goal needs. Never touch the water sounds.
- No new full-screen pass unless you explain why it is needed.
- Follow the project's rule on effects: free, or measured, or off by default.

PROVE IT
- Before and after pictures: same place, hour, weather and camera.
- Look at it moving, not only in stills.
- Run the tests. Say which phones it was and was not measured on.

REPORT: what you changed, what it costs, and what is still weak.
```

## Rules that hold in every chapter

1. **Venice before spectacle.** If a change makes a prettier picture that looks less like Venice, drop it.
2. **Every light has a source.** The sun, the sky, a lamp, a window or a boat.
3. **No pure black and no pure white walls.** This is already in the style guide.
4. **One change at a time.** Five changes at once cannot be judged.
5. **Two looks, two budgets.** Realistica can afford most of this guide. Semplice can afford very little.
6. **An emulator says nothing about phone speed.** The project's own notes make this point.
