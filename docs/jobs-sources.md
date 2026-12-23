# Jobs: real places, names and hours, with sources

## Pescatore (assets/jobs/fishing.txt)

**Mercato ittico di Rialto (Pescheria).** San Polo, Campo de le Becarie. Open Tuesday to Saturday, 7:00–14:00; closed on Sundays and Mondays.
- Source: Città di Venezia, "Mercati" — https://www.veneziaunica.it/it/cosa-fare-a-venezia/il-territorio-di-venezia/mercati
- In the game, the selling dock is on the Grand Canal next to the Rialto Mercato ACTV stop.

**Mercato ittico all'ingrosso, Tronchetto.** The real wholesale fish market is at the Tronchetto.
- Source: https://www.dissapore.com/cucina/tutti-i-pesci-della-laguna-veneta
- Its hours and its 60 % price are **made up** (marked `fittizio`). It gives players a place to sell outside Rialto's hours.

**Venetian names of the fish.**

| Venetian | Italian |
|---|---|
| anguela | latterino |
| barbon | triglia |
| bisato | anguilla |
| branzin (baicolo when small) | branzino |
| canocia | canocchia |
| go | ghiozzo |
| sepe | seppie |
| sfogio | sogliola |

- Source: Dissapore, "5 posti dove comprare il pesce fresco come un veneziano doc" — https://www.dissapore.com/spesa/venezia-dove-comprare-il-pesce-fresco/
- orada (orata): Great Italian Chefs, "Fish of the Venetian lagoons" — https://greatitalianchefs.com/features/fish-varieties-venice
- volpina (Mugil cephalus) and bosega (Chelon labrosus): EU register of commercial fish names — https://fish-commercial-names.ec.europa.eu/fish-names/species/mugil-cephalus_it and https://fish-commercial-names.ec.europa.eu/fish-names/species/chelon-labrosus_it
- moeca / masaneta (Carcinus aestuarii) and the list of lagoon products: Regione Veneto, "Pesca gastronomica" — https://www.regione.veneto.it/static/www/agricoltura-e-foreste/PescagastronomicaITA.pdf
- passera (Platichthys flesus): the Venetian name is written the same as the Italian one; no separate source was found.

**Fishing zones.** These are real places in the lagoon, taken from their public map positions: Sacca della Misericordia, Canale Orfano, Canale di Sant'Elena, Sacca Sessola, Canale delle Navi (Certosa), Canale di San Secondo, the lagoon north of Murano, and Canale di Fusina.
- Which species lives in which zone is a game approximation, based on depth (channels versus shallows).
- The positions are checked by LogicTests: each zone is open water within 40 m.

**Sizes and weights.**
- Sizes are typical lagoon catch ranges.
- Weights use the standard formula W = a·L^b, with common literature values for each family. They are approximations, not taken from a single source.

**Prices.** The price per kg is a game balance value in the range of retail prices. It is **not** a real quote.

## Assets

- The fish are modelled and painted from numbers by tools/blender/jobs/fish.py, the rubbish by fish_junk.py, the gear by fishing_gear.py. No outside model, texture or photo is used.
- The fish log and the catch card draw those same meshes.

## Trasporto merci and Idroambulanza (assets/jobs/errands.txt)

**Ospedale Civile SS. Giovanni e Paolo.** Water ambulances land at the hospital's own pier for the emergency department, on the Fondamente Nove, right next to the "Ospedale" ACTV stop. In the game, patients are delivered to the Ospedale berth.
- Sources: https://europeforvisitors.com/venice/articles/venice-ambulances-and-hospital-emergency-room.htm and https://venicexplorer.com/the-city/explore-venice/venetian-boats/water-ambulance

**Goods depots.** Tronchetto (the wholesale market and goods hub), Tronchetto Mercato, Sacca Fisola, Rialto Mercato (the market), Murano Faro and San Marcuola.
- Their positions are the game's audited taxi call points.
- Deliveries go to any fondamenta. That is a generalisation of the real city's goods boats.

**Pay and timing.** Fares, kilograms and planned speeds are game balance values. They are **not** real tariffs.

## Traghetto (core/Traghetto, jobs/TraghettoRun)

**What a traghetto is.** Traghetti da parada are gondolas that ferry passengers across the Canal Grande. They carry up to about 10 passengers, who traditionally ride standing.

**Crossings in the game.** These are the real crossings:
- Santa Sofia (Ca' d'Oro) – Pescheria (Rialto Mercato)
- San Tomà – Sant'Angelo
- Santa Maria del Giglio – Salute
- San Samuele – Ca' Rezzonico
- Dogana – San Marco Vallaresso

In the game, each end of a crossing uses the nearest audited call point.
- Sources: https://europeforvisitors.com/venice/articles/traghetto.htm, https://www.reidsguides.com/italy/destinations/veneto/venice/planning/around-traghetto.html and https://www.travelsignposts.com/Venice/getting-around/traghetti-in-venice

**Fare.** The real fare for visitors is €2 (Europe for Visitors). The game pays €2 × 6 per passenger, scaled by how quickly you cross, so it keeps pace with the other jobs.

**Passengers.** The game takes 5–15 passengers, slightly above the real maximum of about 10, so that busy crossings feel full.

## Polizia locale (core/PoliceCalls, Pursuit, Pilot; render/PoliceScene; tools/blender/jobs/police_boat.py)

- **The boat** is modelled from scratch from what the Comune di Venezia's 2022 tender for the Polizia Locale's "pilotine" asks for, as gathered in the lead's reference notes: a motoscafo with a wheel cabin, an open cockpit aft and a second helm in it. Length 8.9 m, beam 2.65 m, livery and fittings are **assumptions** within the size of such boats, not a copy of one. No real badge or insignia; "PL 07" is invented.
- **Calls, names, plates, papers and fines** are made up. The verdicts (fine or arrest) are game rules, **not** legal advice.
- **The voices** are the phone's own Italian text-to-speech; the radio's noise is synthesised (audio/Audio.radio).
- **The suspects' boats** are the dealer's hulls already in the game; their pictures are rendered from them (tools/blender/jobs/render_suspects.py).

## Recorded movements (ambulance)
`assets/jobs/ambulance/mocap.bin`: "Kneeling Down", "Standing" and "Administering Cpr" from Mixamo (Adobe), downloaded with the
owner's account. Mixamo lets a game contain its animations free of charge, but not hand the clips on as files: the FBX files are
therefore NOT in this public repo, only the joint turns the game needs, made with `tools/actor/mocap_export.py`.
