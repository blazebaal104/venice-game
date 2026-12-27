# Night shift, CLAUDE A: co-op police on the water (24 December)

Say "continue" and read this. Work goes out in small pull requests; the branch in progress is named under "Now".

## Done
- [x] Mixamo clips uploaded to the private repository gtactv-animations, with INDEX.md
- [x] The room's post and the shared types (core/net/Post, Contract, Wire), server deployed: #159, build 604
- [x] 45 clips converted: assets/jobs/police/fight.bin (tools/actor/mocap_fight.py)
- [x] core/Raid (the robbery, run by one phone), core/net/Raids (shared, handed over, paid once), tests with 1 and 3 phones, lag, cuts

- [x] Robberies shared by everybody: alert, answer, chase, shots, arrest, tow, summary, pay; seen from start to end on the emulator, by day and by night
- [x] Join a friend: list on the police card, request, seats, the ride, the wheel handed on; rifle with scope, light, bigger magazine and front grip (they come with your arrests)
- [x] A colleague who is down gets up again with your help, or an NPC crew's
- [x] Help in seconds after the motor, no trip back for crates (old chase too); lights only where there is a hull; no bow over 14 degrees
- [x] One person per boat of the traffic, the same near, far, scanned and stopped, for everybody
- [x] Searchlights without the solid cone, stronger; the suspects kept in your light
- [x] One helicopter for the room with hooks for the control room (jobs/HeliLink)
- [x] Words, marks on the map, roadblocks with a real boat
- [x] Played by three real clients over the real server code, the one who ran it leaving (tools/play/raid)

- [x] Released: #160 (build 614) robberies together and a friend's launch; #162 (build 621) robbers who change boat, a phone call no longer holds up a robbery; #163 the tow always in the last scene, both hands on the rifle, holes in the hulls
- [x] Played on the real server (its own test room) by three clients, the one who ran it leaving: the same boats, the same arrests, paid once each

- [x] #164 aboard on foot at a station (core/Gangway), the tow clear of moored boats, no guests while your boat is wrecked
- [x] The last scene's camera keeps off your own boat; at Tronchetto only the dock is waited for (branch police/raid5)

## Not done
- New models for the police and NPC boats: the game's own launch and the 15 boats of #157 are used.
- Walking about on a moving launch: a rider has his place (astern or in the cabin).
- Not tried on real phones: heat, frame rate, two phones on mobile data.

## Decided while you slept
- Robbers scale 1 / 3 / 4 / 6 with 1 / 2 / 3 / 4+ officers, boats 1 / 2 / 2 / 3.
- Nobody is killed: a suspect who is hit goes down alive.
- The rifle's parts come by themselves with 2, 5, 9 and 14 arrests, nothing to buy.
- A robbery every 4 to 6 minutes alone, 2 to 4 with others; never more than 3 at once. PAUSE, SETTINGS, "PROVE POLIZIA", "Rapina (tutti)" starts one at once.

## 24 Dec: arrests aboard, changing boat (police/arrests)
- `core/Arrest.kt`: the whole arrest as a function of the time since it began and the man's seed (same on every phone). Three courses: he goes along, he jumps in the water, he shoves. `core/Hop.kt`: the same for changing boat (step, jump, climb, short jump).
- `core/Raid.kt`: Does.TAKEN / HOP, `take`, `beside`, patrols that come alongside and do it, one officer a man and one arrest at a time on a boat; hands over or starts again if the officer is gone or the boats part. Raids.act 5. Snapshot version 2.
- `jobs/RaidRun.kt`: ARRESTA / MANDA IL COLLEGA, the launch led alongside and held, a rider's request to his driver ("board/<driver>"), the view. `render/RaidScene.kt` draws both, the cuffs on the wrists, the prisoners on the bench.
- Tests: "raid: the arrest aboard", "raid: they change boat on foot", tools/play/raid (three real clients).
- Not done: seen on a phone; the old solo chases (Pursuit/Custody) keep their own arrest; hands jump up to 14 m/s for a frame at a few changes of clip.

## 24 Dec: the traffic lives round the players again (npc/living)
- Out: the fixed rounds (core/Traffic loops, assets/traffic/loops.bin, baker/TrafficBake). They left the lagoon empty (nobody within 520 m 72 % of the time), turned round in the middle of the water and slid sideways.
- In: core/NpcRunner (who is there, who runs whom), core/NpcHelm (steering: tries lanes and paces ahead), core/NpcLook (who it is, from its number). Police boats: PoliceFleet.sails, one in thirty.
- Tests: baker/TrafficTests, tools/play/traffic (real clients). The room needs no new deploy; tools/play/room.js only forgets boats sooner.
- Not done: seen on a phone; people fishing at anchor, boats that moor and stay.

## 24 Dec, night: every animation looked at frame by frame (anim/overhaul)
- `baker/BodyCheck`, `BodyScenes`, `BodyGate`: the checker, the movements, the numbers that may only go down. `tools/actor/BodyShots.kt`: pictures and films of the faults. `docs/ANIMATION_INVENTORY.md`: the list.
- `core/BodyPose`: legs before arms, feet that never cross or slide, turning at the pace of the feet, high steps taken slowly, arms that let go by their own joints (no more hands turned over), people turn first and reach then, `Act.roof` (they stoop under a low ceiling), no joint faster than a person's.
- `core/TaxiFolk` + `render/Passengers`: taxi passengers on the common body. `core/HelmPose` + `render/Driver`: whoever is at a wheel too; the old Poser is gone.
- `core/CargoWork`, `FishStage`, `AmbulanceScene`: real decks and steps, room between people, the doorway.
- Not done: see "still weak" in the inventory; NearFolk, event scenes and station furniture are not in the checker; not seen on a phone.

## 25 dic, seconda parte delle animazioni (anim/two)
- Difetti gravi: 3.173 -> 2.894 (cargo 339 -> 255, ambulanza 737 -> 671, arresti 402 -> 329, stazioni 267 -> 225).
- Da qui in poi persone, animazioni e motori sono dell'altro Claude; io (A) passo alle barche: tools/blender/boats, modelli, catalog.txt, LOD.
- Ancora debole: ambulanza (corridoio stretto, barella posata a terra), pesca (console della topa), arresti sui corpi robusti, passeggeri del traghetto; folla lontana, eventi e mobili delle stazioni non sono nel controllore; non visto su un telefono.

## 25 dic: tutte le barche rifatte (boats/rebuild)
- `tools/boats/`: le barche nascono da codice (scafi, coperte, cabine con finestre vere, timoni, motori, vele, scritte), tre livelli di dettaglio dallo stesso disegno. `README.md` spiega come aggiungerne una.
- 73 modelli rifatti da zero (anche mototopo, trasporti e idroambulanza), 7 tipi nuovi (cofano, patanella, vallesana, topo, sloop, yacht 12 m, houseboat); 84 modelli e 643 barche diverse nel catalogo.
- Vetri trasparenti con riflessi (`glass_*`), ombra cotta nei modelli (u = -7), volante, manetta, barra, timone, elica e motore come pezzi separati.
- `assets/boats/layout.txt`: posti, guida, motore, elica di ogni barca (formato concordato con l'altro Claude).
- `baker/BoatTests`: triangoli, buchi, facce al contrario, stessa sagoma da lontano, tutti i pezzi presenti, posti dentro la barca.
- Peso: cartella delle barche 24,0 -> 28,6 MB.
- Non rifatte: il taxi (come chiesto) e le barche della polizia.
- `core/FarRows`: le file di barche lontane sono una sola mesh per tratto di riva (nel posto piu' affollato 125 chiamate alla GPU invece di 224).
- Da fare: porte che si aprono; barche della polizia con interni e vetri veri; viste nel gioco solo sull'emulatore, non su un telefono.
## 25-26 dic: stabilita' e memoria, telefoni deboli (fix/stabilita)
- **A15, crash della build 640** (`waterFast` letto prima di esistere): succedeva quando il driver rifiutava uno shader veloce e il gioco passava a quello vecchio. Rifatto uguale (`[jobs:senzafast]`), corretto: ogni shader rifiutato viene sostituito dal suo, uno per uno.
- **Ritorno da sfondo dopo che Android ha buttato via il contesto grafico:** il gioco si chiudeva; ora la pagina riparte, la barca torna dov'era, il turno finisce con un avviso. `[jobs:vita]`.
- **Memoria** (`[jobs:memoria]`, emulatore da 3,6 GB, Semplice): picco 758 -> 611 MB. Barche lontane tolte dalla memoria, immagini delle persone in comune, un solo posto di lavoro per chi cerca le rotte, meta' dei mucchi di lavoro dei tasselli, concessionario e stazioni lasciati quando si esce. Con poca memoria (`MemTrack.tight`) si toglie prima.
- Dopo una chiusura per memoria finita, sui telefoni fino a 6,5 GB la grafica scende a Semplice e un avviso lo dice.
- **Trovato strada facendo:** dalla build 672 gondole e sandoli non partivano piu' dall'ormeggio (mancava `row=` nel catalogo); lo scafo della barca da carico spariva dopo certe scene.
- **1970:** nel database le date erano giuste, le leggeva male chi le guardava; i rapporti pero' non dicevano quando era successo il fatto: ora si'.
- Strumenti: `tools/bench/heap.py` (chi tiene la memoria), parti `memoria`, `vita`, `senzafast` dell'autoprova, righe `TOP STALL` (file letti dal filo che disegna).
- **Regola nuova:** un `object` non tiene mai il Context o il GameRenderer di una pagina (70-150 MB): `applicationContext`, oppure si stacca in `GameRenderer.unhook()`.
- Da provare su un telefono vero: fps su A15/A16/A17/serie S, memoria grafica, 30 minuti di fila con 4 GB.

## 26 December: life on land (branch city/life)
- [x] The prisoner's pickup: #183, build 689 (the call was forgotten when the list of events emptied)
- [x] The race server deployed from main (#182) for the owner
- [x] Shops, tables, stalls, posters, benches, washing: 162 squares
- [x] People: 10 bodies, 3 outfits, three levels of detail, Mixamo movements; about 950 about at once in the plan
- [x] Vaporetto stops (18), goods unloaded at the market, pigeons, sound
- [x] Checks in baker/TownTests; docs/city_life.md
- [x] Films by day, night and in the rain looked at, boarding seen; memory tour +10 MB on average, peak 641 (621); 13.6 MB of files

# Sound overhaul (27 Dec, branch audio/overhaul)
- [x] Every sound listed (docs/sound.md), the game as it was recorded in 17 scenes
- [x] Nine motors from real recordings, read cycle by cycle; start, stop, gear, astern, load, prop out, starving, wear, tuning, twins
- [x] Engines for the private boats and the other players (they were silent)
- [x] Walls and bridges answer; cabin
- [x] Effects recorded instead of synthesised; steps and cabin door were missing
- [x] Water untouched: proved sample by sample, test in baker/SoundTests
- [x] Volumes, limiter, voice limits; empty music channel
- [ ] Seen working in the app (emulator), merged, released
