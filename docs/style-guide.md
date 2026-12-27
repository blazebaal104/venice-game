# GTACTV: art direction (one page)

**The aim:** realistic, warm, recognisably Venice. Not a cartoon, and not over-processed. Every graphics change is judged against this page.

## Palette

**Plaster.** Venetian reds, ochres, salmon, rose and faded cream. Saturation is moderate, and the paint is sun-bleached above the first floor.
- Never pure white walls.
- Never neon.

**Stone.**
- Istrian stone is a cool off-white, warm in low sun. It goes grey-green with damp near the water.
- Brick is a deep, dull red-brown.

**Water.**
- Canals are murky green-teal, darker in the narrow rii.
- The lagoon is a grey-blue-green. It is wider, paler and more reflective, and greyer towards the horizon.
- Never Caribbean blue.

**Wood and boats.**
- Varnished mahogany is warm and glossy.
- Gondolas are a deep black with a soft sheen.
- Boat gelcoat is white or cream and should be brightest at noon.

**The tide line.** A dark band 0.3–0.6 m high runs along every wall at the waterline. Algae green-black, white salt streaks above it.

## Light by time of day

These targets are applied in the final pass by `core/Grade`.

| Time | Sun | Shadows | Grade |
|---|---|---|---|
| Sunrise / golden hour (sun −1° to 16°) | Low, orange-gold | Long and warm-violet, never black | Warmer: red +6 %, blue −5 %, saturation +6 % |
| Noon | High, neutral-white | Short and soft blue from the sky | Neutral (slight warm tint, as before) |
| Dusk / blue hour (sun −9° to 1°) | Gone, sky glow | Lifted and blue | Cooler: blue +5 %, saturation −2 %, a lift in the shadows |
| Night | Moon and lamps | Lifted blue-grey: you can still read shapes | Blue +4 %, saturation −10 %, shadows lifted (never crushed to black). Lamps, windows and boat lights carry the warmth. |
| Rain / heavy cloud | Diffuse | Very soft | Greyer and softer: saturation down by up to 12 %, slightly cooler |

## Materials

Each material has to read differently from the others:
- **Plaster:** rough and matte.
- **Istrian stone:** smooth and slightly glossy.
- **Brick:** rough.
- **Gelcoat:** glossy, with a crisp highlight.
- **Varnished wood:** glossy and warm.
- **Chrome:** a mirror with dark reflections.
- **Rubber:** dark matte.
- **Glass:** reflective, with a dark interior.
- **Fabric:** matte, slightly translucent in the sun.

## Rules

1. **No pure black anywhere.** Even night shadows keep a blue-grey value.
2. **The HUD and boats stay readable** in every weather and at every hour.
3. **Effects are subtle.** Bloom only on real light sources. A vignette you notice is too strong. Sharpening must not create halos.
4. **Every effect can be switched off** (Impostazioni → Grafica) and has a measured cost. Without a phone to measure on, an effect ships only if it is free (the same pixel and the same pass), or it ships off by default.

## More detail

[docs/visual-guide](visual-guide/00-start-here.md) goes deeper: eight chapters on light, shadows, reflections, materials, sky, water, speed and image stability, with what the game had on 27 December 2026 and what is missing. This page wins if the two disagree.
