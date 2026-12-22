# Where the job boats can go

Checked from every job's base to all 499 berths of the game (`assets/taxi_points.txt`), on the water map, with each boat's own beam (plus 35 cm each side) and air draught against the 536 bridges measured from their models. A route that meets a bridge too low or a canal too narrow is planned again round it; there is no straight-line fallback.

| Job | Beam | Air draught | Reachable | Within 2 km | Not reachable |
|---|---|---|---|---|---|
| Polizia locale | 2.55 m | 2.45 m | 478 | 147 | 21 |
| Idroambulanza | 2.60 m | 2.80 m | 481 | 103 | 18 |
| Trasporto merci | 3.30 m | 2.90 m | 481 | 153 | 18 |

Before this check the routes to 165 berths (police), 69 (ambulance) and 141 (cargo) passed under bridges too low for the boat.

The berths below are never offered to that job. The game plans the route before it offers a trip (`core/JobTrips`), so this holds for new berths too.

## Polizia locale: 21

- Lido (x, y = 2385,-293)
- Tronchetto (x, y = -2745,494)
- Dorsoduro (x, y = -1164,-445)
- Lido (x, y = 54,-1093)
- Castello (x, y = 549,-33)
- Giudecca (x, y = -1166,-1159)
- Piazza San Marco (x, y = -154,21)
- Giudecca (x, y = -1987,-969)
- San Marco (x, y = -240,110)
- Tronchetto (x, y = -2878,539)
- Dorsoduro (x, y = -2241,-275)
- Laguna di Venezia (x, y = -2522,1929)
- Arsenale (x, y = 634,-45)
- Piazza San Marco (x, y = -125,-96)
- Giudecca (x, y = -487,-1197)
- Bacino Di San Marco (x, y = 152,-55)
- Arsenale (x, y = 1057,66)
- Castello (x, y = 1813,455)
- Piazza San Marco (x, y = -4,-64)
- Dorsoduro (x, y = -1226,-449)
- Dorsoduro (x, y = -1764,54)

## Idroambulanza: 18

- Lido (x, y = 1961,-1034)
- Giudecca (x, y = -1355,-1104)
- Castello (x, y = 1432,313)
- Dorsoduro (x, y = -1728,-308)
- Castello (x, y = 1525,37)
- Castello (x, y = 1889,464)
- Cannaregio (x, y = -379,1256)
- Piazza San Marco (x, y = -154,21)
- Dorsoduro (x, y = -1402,185)
- Sant'Elena (x, y = 1988,-336)
- San Marco (x, y = -240,110)
- Cannaregio (x, y = -704,933)
- Giudecca (x, y = -786,-979)
- Santa Croce (x, y = -1866,952)
- Castello (x, y = 1527,-53)
- Giudecca (x, y = -1089,-1137)
- Tronchetto (x, y = -2723,871)
- Castello (x, y = 1471,8)

## Trasporto merci: 18

- Castello (x, y = 1791,642)
- Tronchetto (x, y = -2603,1082)
- Tronchetto (x, y = -2745,494)
- Dorsoduro (x, y = -1164,-445)
- Castello (x, y = 1525,37)
- Castello (x, y = 549,-33)
- Giudecca (x, y = -1166,-1159)
- Piazza San Marco (x, y = -154,21)
- Giudecca (x, y = -851,-1048)
- Dorsoduro (x, y = -1754,-1)
- San Marco (x, y = -240,110)
- Tronchetto (x, y = -2878,539)
- Giudecca (x, y = -678,-1204)
- Castello (x, y = 1527,-53)
- Bacino Di San Marco (x, y = 152,-55)
- Castello (x, y = 967,439)
- Dorsoduro (x, y = -1355,-375)
- Castello (x, y = 1471,8)
