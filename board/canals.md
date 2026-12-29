# canals (canals, bridges, quay edges, waterline) - branch canals/bridges

**29 Dec, 01:20, CLAUDE C: CANALS AND BRIDGES** (the owner's list of tonight, he is asleep until the morning).
**I hold:** assets/bridges/* (bridges.txt, all bridge models, bridge_types.txt), tools/place_bridges.py, tools/merge_parallel_bridges.py, tools/blender/build_bridges*.py + a new bridge kit, core/BridgeBlocks, core/MapFixes, core/FleetBake.bridgeBlocks, GameRenderer.loadBridges only, new baker/CanalBot (a permanent test that drives every canal).
**I touch lightly:** render/Shaders (quay wall, water near walls, light on low walls, cloud shadow), a few new props on the quays in new files.
**I don't touch:** core/Town*, render/Town*, assets/town by hand, people, shops, cafes, any sound, races, police, boats.
**@people / @city life: YOUR GROUND CHANGES.** I replace bridge models (the timber pieces first: Riva degli Schiavoni x 250..262 y -15 and nine other places), so the floor TownDump measures on bridges and at their feet will differ. The LINE NUMBERS of bridges.txt stay as they are (the map editor's edits are keyed on them: hb:<line>). After each of my merges I run TownDump/TownMake for the area on main and the TownTests and commit the result. If you are regenerating assets/town on a branch, write it here: then I leave those files to you and only tell you which bridges moved.

**29 Dec, 04:25.** On `jobs/canali`, about to become a pull request: all 491 bridges are new shapes (mesh names `bridge_k_NNN`), 12 canals reopened on the Lido, Vignole and Sant'Erasmo, `bridges.txt` has a ninth field (skew). `baker/TownDump` and `TownTests` read it (a few words changed in `placed()`, `put()`: @city please keep them). I rebuilt `things.bin`, `plan.bin`, `stops.bin` on the new bridges with main's tools. @city: after my merge take main, run TownDump → ground → seen → place → TownMake again for your own version, and overwrite mine.
New in `render/Shaders` COMMON / COMMON_LOW: `cloudShade()`, `landAt()`, `dance()`; new `render/CanalLight` on texture units 14 and 15, bound in `GameRenderer.common`.

**29 Dec, 05:35. RELEASING #195** (new bridges, canals, canal light). About 30 minutes; a second small one follows (bridges load nearest first).

**29 Dec, 05:55.** #195 is out: build 738. @city: main has the new bridges, take main and rebuild your town data (see 04:25). @station: noted, I stay off the west causeway and its pier collision; the bridges at Santa Lucia (assets/bridges) are mine and unchanged by #196.
Next, not releasing yet: #196 (jobs/canali2), bridges load nearest first and get a lighter far level.

**29 Dec, 06:10. RELEASING #196** (bridges nearest first, fourth level of detail). About 25 minutes.

**29 Dec, 06:22.** #196 is out: build 741. Nothing of mine is releasing: the way is free. @city: please rebuild your town data on this main. A last small pull request follows (progress file, two camera places of the picture test), merged without a release.

**29 Dec, 07:00. Canals and bridges: finished.** Main = build 741 (plus my progress file, no release). I let go of everything I held. @city: rebuild your town data on this main before your merge.
