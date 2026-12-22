# Jobs balance

All numbers live in the job's config file (`assets/jobs/fishing.txt` for the fisherman). The taxi's numbers live in `jobs/Jobs.kt` and `core/TaxiShift`.

The wallet is shared: `Jobs.cents`.

## Taxi (reference)

- A ride pays (40 + 23·km) × the customer's wealth × 2 × (1 + 0.03 per upgrade). That is about €150 for a 1.5 km ride, or roughly €2,000–2,500 an hour of play.
- The whole upgrade ladder costs about €60,000.

## Pescatore

| Level | 0 | 1 | 2 | 3 | 4 | 5 |
|---|---|---|---|---|---|---|
| Motore: top speed while fishing (km/h) | 42 | 50 | 58 | 66 | 74 | 82 |
| Motore: price (€) | 0 | 700 | 1,800 | 3,600 | 6,500 | 11,000 |
| Attrezzatura: longest cast (m) | 18 | 22 | 26 | 30 | 35 | 40 |
| Attrezzatura: strike window (s) | 0.55 | 0.65 | 0.75 | 0.85 | 0.95 | 1.10 |
| Attrezzatura: line strength (×) | 1.00 | 1.12 | 1.25 | 1.40 | 1.55 | 1.75 |
| Attrezzatura: reel speed (m/s) | 2.2 | 2.5 | 2.8 | 3.1 | 3.5 | 4.0 |
| Attrezzatura: price (€) | 0 | 500 | 1,300 | 2,600 | 4,800 | 8,500 |
| Stiva: capacity (kg) | 12 | 18 | 26 | 36 | 50 | 70 |
| Stiva: ice, hours "freschissimo" | 1 | 1.5 | 2.5 | 4 | 6 | 9 |
| Stiva: price (€) | 0 | 450 | 1,200 | 2,500 | 4,500 | 8,000 |

- **Value of a fish:** kg × €/kg × 3 (pay) × the market's factor (Rialto 1.0, Tronchetto 0.6) × (0.35 + 0.65 × freshness).
- **Freshness:** stays at 1 for the ice hours, then falls linearly to 0 over the same length of time again.

Examples of what one fish is worth:

| Fish | Weight | Value |
|---|---|---|
| Ghiozzo | 0.12 kg | about €6 |
| Branzino 50 cm | 1.4 kg | about €125 |
| Orata 40 cm | 0.77 kg | about €65 |
| Moeca | 0.06 kg | about €11 |

- **Pace:** a full cycle (cast, wait 4–14 s, fight 10–40 s) takes 30–60 s. A base 12 kg hold fills in about 15–25 minutes. One Rialto run is worth about €400–900 at the start, and €2,500 or more with a full Stiva and Attrezzatura. That is in line with the taxi.
- **Total ladder cost:** €52,950.

## Trasporto merci

**Pay:** (€60 + €45 per km) × (0.8 + 0.4 × the load's weight share) × how intact the cargo is, × 1.25 if delivered on time.
- On time means within the allowed time: 25 s + the distance at 18 km/h × 1.6.
- The route distance counts as 1.35 × the straight line.

**Load:** 150–900 kg. The top speed falls by up to 25 % at full load.

**Damage to the cargo:**
- A knock removes impact × 2 % of the cargo, less with the Carico ladder (−12 % per level).
- A sloppy mooring removes 5 %.

**Top speed (km/h) by Motore level:**

| Level | 0 | 1 | 2 | 3 | 4 | 5 |
|---|---|---|---|---|---|---|
| Speed | 38 | 44 | 50 | 56 | 62 | 68 |

**Ladder prices:** about €25,000 for Motore, €18,700 for Carico, €17,750 for Scafo.

## Idroambulanza

**Pay:** (€90 + €60 per km) × (0.4 + 0.9 × the patient's health at delivery).

**The patient's health:**
- Starts between 55 and 90.
- Falls by 0.55 a second while on the way to the hospital.
- A knock removes impact × 2.2.
- A sloppy mooring removes 4.
- The Medico ladder slows all of this by 12 % per level. The Sospensioni ladder reduces knock damage by 10 % per level.
- At 0 health the mission fails and pays nothing.

**Top speed (km/h) by Motore level:**

| Level | 0 | 1 | 2 | 3 | 4 | 5 |
|---|---|---|---|---|---|---|
| Speed | 55 | 62 | 69 | 76 | 83 | 90 |

## Polizia locale

**How a chase works:**
- A call places the suspect 150–300 m away, on open water.
- The suspect follows real canal routes (RoutePlanner, run on a worker thread) to escape points 0.8–1.5 km away.

**The suspect's speed:**
- Top speed is 10–14 m/s; it rises with the number of arrests you have made (it reaches the maximum after 12).
- It slows in bends, speeds up 18 % when you are within 40 m, and halves for a moment after a knock.

**The arrest:**
- To fill the arrest bar, stay within 11 m (+1.5 m per Equipaggiamento level) and within 3.5 m/s of the suspect's speed.
- The bar fills at 0.28/s (+0.05/s per level) and drains at 0.12/s when you are not alongside.

**Escape:** the suspect gets away if you stay more than 450 m behind (+60 m per level) for 8 s, or after 240 s.

**Pay:** €220 + €900 × the share of the time limit you had left.

**Top speed (km/h) by Motore level:**

| Level | 0 | 1 | 2 | 3 | 4 | 5 |
|---|---|---|---|---|---|---|
| Speed | 60 | 67 | 74 | 81 | 88 | 95 |

## Traghetto

**Rowing:**
- The best stroke interval ("beat") is 1.25 s, 0.06 s shorter per Remo level.
- A stroke within ±0.28 s of the beat is a good stroke: rhythm +0.25.
- A stroke earlier than 0.55 × the beat slips: rhythm −0.35.
- Each stroke adds 0.35 + 0.55 × rhythm m/s, up to a maximum of 2.4 + 0.18 per Remo level.
- Between strokes the gondola slows by 0.32 + 0.25 × (1 − rhythm) m/s².

**Passengers:** 5–15 at a time, boarding and leaving one every 0.7 s.

**Pay:** passengers × €2 × 6 × a speed factor of (90 s / crossing time), kept between 0.6 and 1.6, × (1 + 0.06 per Gondola level).
