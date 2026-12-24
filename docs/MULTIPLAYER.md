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
