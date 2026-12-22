# Jobs balance

Every job is worth the same hour of play as the water taxi, give or take 20 %. The hourly rate is one number, `eurhour` in `assets/jobs/jobs.txt`; a task pays its par time (the way by water at the job's cruising speed, plus the work at the quay) at that rate, times how well it went (0.8 to 1.2), plus 3 % for each upgrade fitted.

## Measured

Simulated on the desktop with the game's own logic (`core/`), the real map and the real routes, at stock level, with a careful player: 14 s to line up at each berth, no knocks. These are model figures, not times taken from people playing.

| Job | Task | Pay per task | Time per task | EUR per hour | Against the taxi |
|---|---|---|---|---|---|
| Taxi d'acqua | corsa | EUR 221 | 5:06 | 2,598 | - |
| Pescatore | uscita (stiva piena) | EUR 493 | 11:50 | 2,499 | -4 % |
| Traghetto | traversata | EUR 102 | 2:34 | 2,380 | -8 % |
| Polizia locale | chiamata (14 simulated calls, one escape) | EUR 135 | 2:50 | about 2,860 | +10 % |
| Idroambulanza | paziente | EUR 148 | 3:32 | 2,523 | -3 % |
| Trasporto merci | consegna | EUR 185 | 4:00 | 2,765 | +6 % |

Fishing before this change made about EUR 1,000 an hour by the same measure, so the price multiplier went from 3 to 7.4. One police stop used to pay up to EUR 1,120.

## Time to afford the upgrades

At stock pay, buying nothing else. In play it is shorter: each upgrade adds 3 % to the pay.

| Job | Ladder | 1 | 2 | 3 | 4 | 5 | Whole ladder |
|---|---|---|---|---|---|---|---|
| Taxi d'acqua | Motore | 900 (21 min) | 2,200 (51 min) | 4,500 (1 h 44) | 8,000 (3 h 05) | 14,000 (5 h 23) | 29,600 (11 h 24) |
| Taxi d'acqua | Comfort | 500 (12 min) | 1,200 (28 min) | 2,000 (46 min) | 3,500 (1 h 21) | 6,000 (2 h 19) | 13,200 (5 h 05) |
| Taxi d'acqua | Scafo | 400 (9 min) | 1,500 (35 min) | 3,000 (1 h 09) | 5,500 (2 h 07) | 9,000 (3 h 28) | 19,400 (7 h 28) |
| Pescatore | Esche | 200 (5 min) | 600 (14 min) | 1,500 (36 min) | 3,000 (1 h 12) | 5,500 (2 h 12) | 10,800 (4 h 19) |
| Pescatore | Attrezzatura | 500 (12 min) | 1,300 (31 min) | 2,600 (1 h 02) | 4,800 (1 h 55) | 8,500 (3 h 24) | 17,700 (7 h 05) |
| Pescatore | Stiva | 450 (11 min) | 1,200 (29 min) | 2,500 (1 h 00) | 4,500 (1 h 48) | 8,000 (3 h 12) | 16,650 (6 h 40) |
| Traghetto | Remo | 400 (10 min) | 1,100 (28 min) | 2,300 (58 min) | 4,200 (1 h 46) | 7,500 (3 h 09) | 15,500 (6 h 31) |
| Traghetto | Gondola | 300 (8 min) | 900 (23 min) | 2,000 (50 min) | 3,800 (1 h 36) | 7,000 (2 h 56) | 14,000 (5 h 53) |
| Traghetto | Scafo | 300 (8 min) | 800 (20 min) | 1,700 (43 min) | 3,200 (1 h 21) | 6,000 (2 h 31) | 12,000 (5 h 03) |
| Polizia locale | Motore | 1,000 (22 min) | 2,400 (52 min) | 4,500 (1 h 38) | 8,000 (2 h 55) | 13,000 (4 h 44) | 28,900 (10 h 31) |
| Polizia locale | Equipaggiamento | 600 (13 min) | 1,500 (33 min) | 3,000 (1 h 05) | 5,500 (2 h 00) | 9,500 (3 h 27) | 20,100 (7 h 19) |
| Polizia locale | Scafo | 500 (11 min) | 1,400 (31 min) | 2,800 (1 h 01) | 5,000 (1 h 49) | 9,000 (3 h 16) | 18,700 (6 h 48) |
| Idroambulanza | Motore | 900 (21 min) | 2,200 (52 min) | 4,200 (1 h 40) | 7,500 (2 h 58) | 12,500 (4 h 57) | 27,300 (10 h 49) |
| Idroambulanza | Medico | 700 (17 min) | 1,800 (43 min) | 3,500 (1 h 23) | 6,000 (2 h 23) | 10,000 (3 h 58) | 22,000 (8 h 43) |
| Idroambulanza | Sospensioni | 600 (14 min) | 1,500 (36 min) | 3,000 (1 h 11) | 5,200 (2 h 04) | 9,000 (3 h 34) | 19,300 (7 h 39) |
| Trasporto merci | Motore | 800 (17 min) | 2,000 (43 min) | 3,800 (1 h 22) | 6,800 (2 h 28) | 11,500 (4 h 10) | 24,900 (9 h 00) |
| Trasporto merci | Carico | 500 (11 min) | 1,400 (30 min) | 2,800 (1 h 01) | 5,000 (1 h 48) | 9,000 (3 h 15) | 18,700 (6 h 46) |
| Trasporto merci | Scafo | 450 (10 min) | 1,300 (28 min) | 2,700 (59 min) | 4,800 (1 h 44) | 8,500 (3 h 04) | 17,750 (6 h 25) |

## Time to afford the boats

At the taxi's hourly pay.

| Boat | Price | Time |
|---|---|---|
| Topetta (usata) | 2,500 | 58 min |
| Cofano Spazio 520 | 8,500 | 3 h 16 |
| Topa | 12,000 | 4 h 37 |
| Boston Whaler Montauk 170 | 15,000 | 5 h 46 |
| Selemar 570 Open | 17,000 | 6 h 33 |
| Barchino veneziano | 21,000 | 8 h 05 |
| Adriatic 19.5 | 25,000 | 9 h 37 |
| Ranieri Shadow 19 | 33,000 | 12 h 42 |
| AS Marine 580 | 45,000 | 17 h 19 |
| Sessa Key Largo 27 | 72,000 | 27 h 43 |
| Albatro 28 Race | 100,000 | 38 h 29 |

## Speeds

Top speeds in km/h, stock to fully upgraded, set in `assets/jobs/jobs.txt`. No job caps the boat: the figures tune the boat itself, so it accelerates up to its speed.

| Job | Stock | Fully upgraded |
|---|---|---|
| Polizia locale | 110 | 140 |
| Idroambulanza | 100 | 130 |
| Trasporto merci | 55 | 75 |
| Traghetto (rowed) | 6 | 10 |
| Pescatore | your own boat | your own boat |
| Taxi | 85 | 105 |
