# Fuel stations: where they are and why

The stations are placed with `tools/blender/fuel/stations.py`. Each one sits on the water at the nearest straight
stretch of quay to its real address. The station and its berth have to fit on open water there, and a channel of at
least 20 m (25 m at the Lido) has to stay free beyond the berth. The positions are scanned against the game's own
land mask and printed into `app/src/main/assets/fuel/stations.txt` and `landmarks/landmarks.txt`.

Real stations come from the national fuel price register (Osservaprezzi carburanti, MIMIT), as listed by
prix-carburant.eu and alvolante.it, December 2026. No brand logos are used: only the operator or brand name is
lettered on the models.

| Game id | Name | Address in the register | Kind in game | Moved from address | Source |
|---|---|---|---|---|---|
| vulcano | Carburanti Vulcano (Vulcano Stefania Impianto Carburanti) | Cannaregio, fronte civico 5012/A (Fondamente Nove) | 1 pontile | ~6 m | https://prix-carburant.eu/it/station/16725 |
| sanpietro | Cantiere Motonautico S. Pietro di Castello | Castello 71 (isola di San Pietro) | 1 pontile | ~77 m | https://prix-carburant.eu/it/station/55458, https://www.aziende.it/cantiere-motonautico-s-pietro-di-castello-s-r-l |
| brussa | TotalErg Brussa Marco | Sestiere Cannaregio, Sacca San Girolamo | 2 banchina | ~185 m (straight quay in the sacca) | https://prix-carburant.eu/it/station/37740 |
| bunker | Veneziana Bunkeraggi | Testata Silo, Venezia Marittima | 2 banchina | ~6 m | https://prix-carburant.eu/it/station/34955 |
| gasparini | Carburanti Gasparini (Impianto Carburanti Gasparini Diego & C.) | Fondamenta Serenella, Murano | 4 storica | ~45 m | https://prix-carburant.eu/it/station/55484 |

Fictional stations fill long stretches with no verified boat pump. They are marked `fittizio` in the data and shown as
"immaginario" on the station's page:

| Game id | Name | Where | Kind | Why |
|---|---|---|---|---|
| fisola | Fisola Carburanti | Giudecca, Sacca Fisola | 2 banchina | Nothing verifiable at Giudecca or Sacca Fisola. |
| lido | Marina del Lido | Lido, lagoon side north of S. Maria Elisabetta | 3 marina | The Api-IP "Lido Energia" stations (Riviera S.M. Elisabetta 15, Riviera San Nicolò) are in the register, but nothing confirms they serve boats. |

Left out:

- **Distributore Laguna Nord** (Burano, Via San Mauro 545): it is real, but Burano is outside the game map.
- **Fra.Ro.Ma (Nautico)** (Via Moranzani 92, Fusina): it is real, but it is outside the game map.
- **Impianto Carburanti Eredi Gasparini** (Serenella 16, Murano): it is real, but it is on the same fondamenta as
  Gasparini Diego. One Murano station stands for both.
- **ENI, ESSO, Q8 and IP stations in Mestre and Marghera**: they are road stations on the mainland.
- **Chioggia**: it is outside the game map.

## Assets

The stations are modelled procedurally in `stations.py`. They use the city's own material layers
(`assets/tex/c_NN`, CC0, see the repository credits) and flat colours. No new textures or models were downloaded.

Prices follow the register's Venice boat and island pumps (December 2026): petrol about 2.1 to 2.4 EUR/L, diesel
about 1.9 to 2.5 EUR/L. In game each station gets its own factor plus a small daily swing (`assets/fuel/fuel.txt`).
