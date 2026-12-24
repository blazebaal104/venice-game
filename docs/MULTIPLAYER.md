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
| `core/Traffic.kt`, `assets/traffic/loops.bin` | the city's boats: a timetable, the same on every phone |
| `core/NpcRunner.kt` | the boats near this player, and what happens when one has to mind somebody |
| `baker/TrafficBake.kt` | makes the timetable by sailing every boat on the game's own map |

## Who decides what
* **Your own boat:** your phone (no lag on the helm). The room relays it.
* **NPC boats: nobody.** Every boat goes round a loop (berth, trip, berth) in a number of seconds that divides the hour, so its place follows from
  the server's clock. No positions are sent and nobody is the host. Colours and people come from the boat's number and the day.
* **A boat that has to mind somebody** (a player in its way or who rams it, a vaporetto, a siren, the police): the phone of the player concerned
  asks for it, the room gives it to the first who asks. While he has it he tells the others two numbers, how late it is and how far to the
  right of its line; so it never leaves water that was checked. When the way is free he lets go, and every phone works out by itself how it makes up
  the time. A player who leaves or goes silent for 3 s is let go of by the room. The police can take a boat off its way altogether (`FREE`).
* **Versions:** `Traffic.version` goes with HELLO. Public lagoons are `laguna-t<version>-N`, so only phones with the same timetable meet there. In a private room
  the traffic is told only among equals, the older ones keep their own host, and the game says so on screen.
* **The clock:** the server's. Everyone draws the others at the same moment of server time.

## Deploy the room (once)
In `tools/play`: `npx wrangler deploy` with the Cloudflare account of the other workers. The game connects to
`wss://venice-play.perlospam696.workers.dev/room/venezia/ws` (`GameRenderer.ONLINE_URL`).

## Known limits of this first step / next steps
1. Positions are sent as full floats: ~0.5 KB/s up, ~(players x 0.6) KB/s down. Next: quantise.
2. No chat, no shared taxi passengers yet (the taxi job must be decided by the room).
3. Other players' boats show our boat's damage model state; their own damage isn't sent yet (only "wrecked").

## Making the traffic again
When the water changes (new piers, bridges, landmarks, moored boats) the test "traffic: the timetable" says which boat touches what. Then:
`java -Xmx5g -cp <core and baker>:<kotlin-stdlib> baker.TrafficBake app/src/main/assets app/src/main/assets/traffic/loops.bin 380` (about an hour), raise
`TrafficBake.VERSION`, and commit the file. Old and new versions then no longer meet in the public lagoons, which is what one wants.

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
