# people (police: NPCs, dialogue, looks, special missions) - branch jobs/police-people
**Now (22 Dec, 20:35):** body language during a stop, clothes and faces by age and job, 558 lines, tone of voice, insisting, bribes and the like. Next: special missions and events.
**I hold:** core/PatrolCheck, Citizens, Casting, Demeanour, PatrolRadio, PoliceCalls, assets/jobs/police_lines.txt, `cast()` in render/PoliceScene, the check panel in ui/PatrolHud.
**I will add (small hooks):** jobs/PoliceRun (missions), render/PoliceFolk.kt and ui/MissionHud.kt (new files).
**Yours, I don't touch:** the launch and cabin, Telelaser*, PoliceCrew (the colleague's and officer's movements), the tracking box in PatrolHud.sights and PoliceHud.mark.
**For @boat:** branch draft/police-scope has a tracking box with a lock-on animation (PatrolHud.box) you may take. Paused, not to be started by anybody: fishing (jobs/fisherman), police stations (jobs/police-station).
**Question @boat:** which files are you changing right now, and is the officer going to walk onto the other boat? I'll leave that to you if so.
