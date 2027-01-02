# Multiplayer: how it works (groundwork)

**Turn it on:** Impostazioni → ONLINE · IN PROVA → Gioca online. Everyone online is in the same room ("venezia").

## Pieces
| Where | What |
|---|---|
| `core/net/Protocol.kt` | the binary wire format (one byte type, big-endian) |
| `core/net/WsClient.kt` | WebSocket client on plain sockets (the app uses no libraries) |
| `core/net/NetSession.kt` | the link: reconnects, clock in step with the server, sends this boat 15/s, snapshot interpolation of the others (drawn 160 ms in the past) |
| `tools/play/room.js` | the room's rules: ids, host, validation, rate limit, 15 snapshots/s |
| `tools/play/worker.js` | the room as a Cloudflare Durable Object (`venice-play` worker) |
| `tools/play/test/` | a Node server around the same rules + an end-to-end test of the Kotlin client (`run.sh`) |
| `render/GameRenderer.updateNet` | sends our boat, draws the others (our model, their trim), makes them solid |
| `core/NpcRunner.kt` | the city's boats: how many there are round the player, where they come from, which phone runs which |
| `core/NpcHelm.kt`, `core/NpcLook.kt` | how a boat of the traffic is steered; who it is, from its number |
| `tools/play/traffic/TrafficLive.kt` | four real clients in a real room looking at the same traffic |

## Who decides what
* **Your own boat:** your phone (no lag on the helm). The room relays it.
* **NPC boats: the phone of the nearest player,** one phone for each boat. It steers it (`NpcHelm`) and tells the room where it is (`HOLD`: x, y, heading,
  speed; ten times a second when somebody is near, less otherwise); the others draw it on from there. When another player is much nearer, the phone lets
  go of it (`BACK`) and his goes on with it; when a player leaves or is silent for 3 s the room lets go for him. So nobody is the host and nobody
  takes the traffic with him. Hull, colours, people and temper come from the boat's number.
* **How many:** about fifteen round every player at the rush hour, under half at night, in the lagoon as in the city. They come from beyond
  what is drawn or from behind the city, and go only when nobody can see them.
* **The police** take a boat that another phone runs with `FREE`; a second patrol gets a no.
* **Versions:** `Traffic.VERSION` goes with HELLO. Public lagoons are `laguna-t<version>-N`, so only phones with the same traffic meet there. In a private room
  the traffic is told only among equals, the older ones keep their own, and the game says so on screen. Raise it when the notes or `NpcLook` change.
* **The clock:** the server's. Everyone draws the others at the same moment of server time.

## Deploy the room (once)
In `tools/play`: `npx wrangler deploy` with the Cloudflare account of the other workers. The game connects to
`wss://venice-play.perlospam696.workers.dev/room/venezia/ws` (`GameRenderer.ONLINE_URL`).

## Known limits of this first step / next steps
1. Positions are sent as full floats: ~0.5 KB/s up, ~(players x 0.6) KB/s down. Next: quantise.
2. No chat, no shared taxi passengers yet (the taxi job must be decided by the room).
3. Other players' boats show our boat's damage model state; their own damage isn't sent yet (only "wrecked").

## The room's post: messages and the shelf (core/net/Post, Contract, Wire)

For everything that isn't a boat's position. The game calls `Wire.frame(net)` once a frame; alone, a room for one runs on the phone, so code
written for several players runs the same offline. All callbacks come on the game's (GL) thread.

- `Wire.post.event("topic", bytes)`: everybody hears it (you too), in the room's order, once, also after a cut link.
- `Wire.post.set("topic", bytes)`: an entry everybody sees and late comers find. `ttl = n`: it goes n seconds after its player is gone.
- `Wire.post.claim("topic") { ok -> }`: only if nobody has it. Two at once: one gets `true`, the other `false`. Seats, arrests, rewards, who runs an incident.
- `set(..., expect = shelf.rev)`: only if nobody changed it since you looked.
- `Wire.post.cast("topic", bytes)`: many times a second, not kept, not repeated: moving things.
- `val stop = Wire.post.on("inc/") { mail -> }`: hears everything under a topic, and at once what is already there.
- `Wire.now()`: the room's clock in ms. `Wire.me`: your number, the same after a reconnect (the seat number in the room is not).

Limits: topic 60 characters, 3000 bytes a message, 400 entries a room, 220 messages a second from one player.
Types and topics shared by everybody are in `Contract.kt` (`Card`, `Role`, `Crew`, `Incident`, `Suspect`, `Ping`); add fields only at the end, and
enum values only at the end. Each incident has one boss (`inc/<id>/boss`, a claim); only he writes `inc/<id>`.
The rules exist twice, `PostRoom` in Kotlin and in `tools/play/room.js`: change both, `tools/play/test/run.sh` and the logic tests `post:` check them.
A game in the background for 12 seconds leaves the room by itself and comes back when it is opened again.

## Boat races (tools/play/race.js, core/RaceClient, jobs/RaceRun, ui/RacePage + RaceHud, render/RaceScene + RaceGlow + RaceFans)

- **A room of its own.** A normal race is run in a room named `g-<8 letters>` (the same PLAY class): only its racers, and whoever watches. The phone makes the name; `RaceRun.place` says where it is
  (null: the lagoon one plays in; "": nowhere, alone or against the computer's boats; else the race's room) and the renderer's link follows it, whatever Online.room and the settings say,
  so public lagoon, private one and single player all work the same and one comes back to them where one was. In a race room no traffic, no vaporetti, no jobs. The five illegal ones stay in the lagoon.
- **The list.** Race rooms tell the PRESENCE object called "races" what they have (`GET /races?c=<friend code>`: private ones only to who was invited). The page asks every four seconds while it is open.
- **The start.** Everybody ready (or 75 s with two or more): state COUNT, `show <showAt> <gasBy>`; nine seconds of film, then each phone at full throttle says `gas`; when all have, or ten seconds later,
  `startAt` is told, 3.4 s ahead. A phone holds its boat until then and nothing it says counts before it: there is no false start. No throttle at the start: 42 % of the power, all of it after three seconds.
- **Gates.** What is drawn (RaceGlow: an arch as wide as the gate) is what counts: the way of the boat's middle through it, half a boat (1 m) over the edge allowed.
- **After it.** `again` opens the next lobby in the same room for everybody (asked while others still race: when they are home). Leaving before the start gives the fee back.
- **Watching.** `watch` in a race room: nothing of him is sent, his boat is INSIDE. He is never in `in`.
- **Versions.** `me` carries a version (2). An older game can neither open nor join (`no aggiorna`), an older server is "not there" for races (hi 1) and the page offers the computer's boats.
- **Without a room** `SoloReferee` says the same words, with `RaceRival`s if wanted: they take the course by a speed plan of its bends, never leave its clear water, pay half of a free prize.
- **Great events** (`c1`-`c3` in courses.txt, `@hour`): helicopters (`RaceHeli`, core/Heli.follow), the public (`tools/race/public.py` on the floors of tools/town/ground.c, `tools/race/fans.py`), fireworks and beams.

- **Courses.** Written by hand in `tools/race/courses.txt`; `baker/RaceMake` puts them on the real map (navigable grid, bridge heights, gates across the water, a grid,
  the mark where one signs up (illegal ones), places for whoever watches) and writes `assets/race/routes.txt` for the phones and `tools/play/courses.js` for the referee. Change the
  text, run it, commit both. The referee has his own copy: nobody can bring a course of his own. `baker/RaceTests` sails every one of them to the end with the game's physics.
- **The referee** is in the room (`RaceRoom` in `race.js`): lobbies, the line-up, gates, laps, order, penalties, prizes, the police's catch. Text messages in tabs over
  `P.RACE` / `P.RACE_OUT`, only to clients that said `KNOWS_RACE` in their HELLO; older versions just see boats. He judges the positions every client sends anyway: a gate counts when
  the way from one position to the next goes through it, in order, no sooner than that boat can have come. Faster than its boat: that way counts for nothing, six times: out.
- **Money.** The fee goes when the countdown starts, never in the lobby. The result stays with the referee until the phone says `got`; `RaceLedger` on the phone pays each race once and
  settles it once. A race called off, or a referee who no longer knows it, gives the fee back. Results of a race in another lagoon: `GET /room/<room>/race/<id>/<key>`.
- **Lost links.** Thirty seconds to come back, with the same place. The gates sailed through meanwhile count if the time was enough for them.
- **Who touches whom.** Same race: solid. One in a race and one not: they go through each other (dithered, "IN GARA" over the name), and turn solid again only once clear.
- **The water.** `RaceWater.courses` holds the courses being raced: traffic plans round them, vaporetti pull aside, closed canal stretches are emptied out of sight before the start.
- **Others' boats.** Everybody tells the room which boat he drives (`Others.keep("hull")`); others draw it from `assets/race/<boat>.mesh` (9,000 triangles near, 1,500 far; made by
  `tools/race/rivals.mjs`). Paint and decals from the workshop are not sent yet.
- **Records** live in the presence object, best ten a course: `GET /records`.

**The server has to be deployed for races with others** (the phones say so and offer the courses alone until then): in `tools/play`, `npx wrangler deploy`. No new migration, no secret.

Tests: `node --experimental-default-type=module tools/play/race/rules.mjs` (the referee), `tools/play/race/live.sh` (six real clients on lines with 60 to 240 ms, one falls off and comes back,
one gives no throttle, one leaves), `tools/play/test/run.sh`, the logic tests `races:`, and the filmed part `[jobs:gare]`.

## The same boats for everybody (core/net/SameBoats)
- **Vaporetti.** One phone sails them for the room: the claim `fleet/boss`. It goes with him when he leaves, and is taken over when nothing is heard of him for 1.8 s. He casts `fleet` five times a second: every one within 900 m of
  anybody. The others draw those and nothing of their own within 900 m, whatever their timetable, ACTV's report or their setting say; the lateness he tells is theirs too, so whoever goes on after him goes on from there.
- **A phone's own boats** (the one it is after when it isn't from the traffic, its radio's patrols, a big call's): cast `own`, eight times a second, only while another player is within 900 m.
- What isn't heard any more leaves the picture and `Obstacles` in the same frame. The traffic is still core/NpcRunner's, told by notes; online it is drawn to 420 m at least.
- **Versions.** The card carries the build (`Card.build`). With another build in the room it is said when he comes, every three minutes after that, and all the time in the online page.
- Tests: `same boats:` in the logic tests (three phones on uneven lines, first as it was, then with one fleet), `tools/play/same/run.sh` (two processes with the game's own LiveBoats in a real room).

## One launch, two officers (jobs/CrewLink, core/net/CrewWire, Mirror)
- The driver's phone runs the call as when he is alone. `mate/<crew>/st`: all of it, 2.6 times a second (`Mirror` writes the things of the game field by field, about 1.6 KB packed); `/at`: where its boats are, eight times a second;
  `/ev`: every word, sound and line posted while the police's own frame runs, and the pay; `/do`: a tap of somebody aboard, done as if it had been tapped at the wheel.
- Nothing to catch up with: whoever comes aboard in the middle, or comes back, has the next state. Only the crew's driver is believed, only who has a seat may tap. Another build: nothing is read, "Versione diversa".
- `PoliceRun.boarder` is who goes over to the stopped boat. Every phone plays the scene (render/PoliceScene); `mineToBoard` says whose eyes it has. An arrest is made by whoever says so: a dark moment, and it is he who stands there.
- An armed chase of one's own (jobs/ArmedRun) doesn't happen with somebody aboard: the shared robberies are the armed ones.
- `OwnerKit` ("kit"): the owner's upgrades and LEDs. `Armory` ("gun"): what each carries. `cabin`: who sits inside.
- Tests: `crew:` in the logic tests, `tools/play/crew/run.sh` (two real links: radio, stop, papers, a cut line, handcuffs), the filmed part `[jobs:coppia]`.

## Weapons (core/Weapons, jobs/Armory, assets/jobs/gun)
`weapons.txt` says the numbers, prices, ranks and points; a line it hasn't is built in. A shape without a file is drawn by `core/Guns.stand`. A new attachment needs its line and its mesh, no code.

## Two aboard, what went wrong on real phones (31 Dec 2026, after build 811)

- **"è uscito", "è entrato" every half second.** Every key a passenger touches is a message (`CrewLink.send`), sent from the screen's thread; Android throws when that thread uses the network, `WsClient.send` took the exception for a dead link and shut it. `send` now only puts the message in line, a thread of its own writes. A link cut for good reason is made again after 0.12 s, and nobody is told that somebody left until he has been away for 9 s (`core/net/Presence`).
- **The loading screen that never ended.** `GameState.black` was set to 1 once and nobody set it back (a prisoner handed in from another berth, SALTA on the way back aboard). Whoever wants the picture dark now says so every frame; 0.4 s after the last word it gets light by itself.
- **Everything of the police gone until the game was reopened** (helicopter, robberies, whoever is aboard): one exception shut all of it. `core/Faults` leaves the part out for a moment, tries again and reports it.
- **Prisoners gone, cuffs in the air.** Those on the bench were posed and their cuffs drawn, they themselves were not. They belong to the launch (`StationRun.hold`) from the moment the second cuff clicks, whatever becomes of the robbery. Cuffs are measured on each wrist and hang on the hand's joint (`render/CuffArt`).
- **Windscreen whole after shooting from the cabin.** Standing, the eyes are level with the top of the frame: the rounds went a finger over the glass. `WindscreenLife.outward`.
- **The helicopter nobody saw.** Two phones that both flew it each gave way to the other; on a passenger's phone that ran the robbery nobody flew it; it set out from 1250 m.
- **Police boats like walls.** They are moved out of a player's way (`core/GiveWay`), he is never moved by them; and no boat shoves another more than 0.3 m a step, into a wall or into the air (`Boat.collide`).


## What is held aboard, the dash map, your own hull (1 Jan 2027, after build 815)
- **A hand and what it holds are worked out in the boat's own frame, and nowhere else** (`core/GunCarry.kt`, `BodyPose.eyeIn`). The partner's eye was last picture's in the world, taken into this picture's boat: at 95 km/h 44 cm off at 60 pictures a second, 94 at 30. A test with the boat lying still can't see it.
- **How a gun is held** is in `core/GunHold.kt` (found by `tools/actor/GunSweep.kt`, looked at with `tools/actor/GunSheet.kt`), and `baker/GripTests.kt` fails if a hand is more than 2.5 cm from its place for longer than a moment. A new weapon, foregrip or pose goes into `GripPlay.POSES` first.
- **The second hand is told last** (`BodyPose.update`, `Act.both`): the right arm is posed, the gun hung from that hand, the left arm posed to the gun as it lies, all in one picture; a body whose arm is short has the whole gun closer. Measured on all 38 bodies, at 30 and at 8 pictures a second.
- **A body turns all the time, a little behind**, never in steps (`Fighter.deck`): a step is a jump of the elbow.
- **The dash map** (`core/MapPage.kt`, `render/DashMap.kt`): the picture and the place it shows are one thing, handed over at once; the boat moves over it in the shader every frame; the next one is asked for before she gets to its edge. What lies on a plate lies clear of it (0.8 mm, and the glass 2.2) and is worked out from the eye, not from the map's origin: 3 km out a float has a quarter of a millimetre.
- **What is left of your own boat** is in `core/HullParts.kt`: an accident in a job's boat never touches it, whatever becomes of the job meanwhile.

## Who is in my boat, and voices (core/net/Party, 2 Jan 2027)
- `Party.aboard`, `members()`, `head(id, out)`, `sendVoice`, `onVoice`: whatever boat it is, a friend's own or the police's launch. Ids are `Wire.me`'s kind, not the room's seat.
- A boat with room in it is an entry `host/<who>` set by its owner; a place in it is `host/<who>/<place>`, claimed by whoever sits there (ttl 6: gone with him). The police's are `crew/<id>` and `crew/<id>/<seat>`.
- **Voice:** message 26 up, 27 down with the speaker's number in front, 1000 bytes and 70 a second at most, a budget of its own. The room works out from the shelf who is in the same boat
  (`PostRoom.mates` in room.js, the same rule as `Party.together`: change both) and sends it to them only, and only to phones whose HELLO has the bit 16. Nobody can ask for somebody else's.
- Tests: `party:` in the logic tests, `node --experimental-default-type=module tools/play/test/voice.mjs`.
