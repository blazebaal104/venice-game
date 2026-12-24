# Night shift, CLAUDE A: co-op police on the water (24 December)

Say "continue" and read this. Work goes out in small pull requests; the branch in progress is named under "Now".

## Done
- [x] Mixamo clips uploaded to the private repository gtactv-animations, with INDEX.md
- [x] The room's post and the shared types (core/net/Post, Contract, Wire), server deployed: #159, build 604
- [x] 45 clips converted: assets/jobs/police/fight.bin (tools/actor/mocap_fight.py)
- [x] core/Raid (the robbery, run by one phone), core/net/Raids (shared, handed over, paid once), tests with 1 and 3 phones, lag, cuts

## Now (branch police/raid)
- [ ] jobs/RaidRun, render/RaidScene, ui/RaidHud: alert, accept, chase, shots, arrest, tow, summary

## Then
- [ ] Join a friend: list, request, seats, the ride, taking the wheel
- [ ] Weapons: rifle for the passenger, scope, upgrades, downed and revived
- [ ] Old single chase: help in seconds after the motor, no trip back for crates
- [ ] Boats seen as lights without a hull; bow on throttle
- [ ] One identity per NPC, no swap; people never through doors
- [ ] Beam without a solid cone, stronger lights, hooks for the helicopter
- [ ] Pings, preset radio lines, blockades
- [ ] Bug hunt, live test, morning report

## Decided while you slept
- Robbers scale 1 / 3 / 4 / 6 with 1 / 2 / 3 / 4+ officers, boats 1 / 2 / 2 / 3.
- Nobody is killed: a suspect who is hit goes down alive.
