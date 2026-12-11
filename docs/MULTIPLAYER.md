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
| `render/GameRenderer.updateNet` | sends our boat, draws the others (our model, their trim), makes them solid, uses the room's NPCs |

## Who decides what
* **Your own boat:** your phone (no lag on the helm). The room relays it.
* **NPC boats:** the room's **host** (the first player in; the next one when the host leaves) runs them with the
  single-player code (`core/NpcRunner`) and sends them up 10/s; the others draw and collide with those, their own NPCs rest.
* **The clock:** the server's. Everyone draws the others at the same moment of server time.

## Deploy the room (once)
In `tools/play`: `npx wrangler deploy` with the Cloudflare account of the other workers. The game connects to
`wss://venice-play.perlospam696.workers.dev/room/venezia/ws` (`GameRenderer.ONLINE_URL`).

## Known limits of this first step / next steps
1. The host's NPCs live around the host: a player far from the host sees few NPC boats, and NPCs avoid only the host.
   Next: the NPC simulation on the server (or one host per area), NPCs avoiding every player.
2. Positions are sent as full floats: ~0.5 KB/s up, ~(players x 0.6) KB/s down plus ~2 KB/s of NPCs. Next: quantise.
3. No names over the boats, no chat, no shared taxi passengers yet (the taxi job must be decided by the room).
4. Other players' boats show our boat's damage model state; their own damage isn't sent yet (only "wrecked").
