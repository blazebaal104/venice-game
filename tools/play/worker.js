// GTACTV multiplayer rooms (Cloudflare Worker + Durable Object, one object per room).
//   /room/<name>/ws        a player's WebSocket (binary, see room.js and app/.../core/net/Protocol.kt)
//   /room/<name>/status    how many are in the room, JSON
// Deploy: in this folder, `npx wrangler deploy` (needs the Cloudflare account the other workers use). Free plan is
// enough for testing: Durable Objects with SQLite storage, WebSockets.
import { RoomCore, TICK_MS } from "./room.js";

export default {
  async fetch(req, env) {
    const url = new URL(req.url);
    const parts = url.pathname.split("/").filter(Boolean);
    if (parts[0] === "room" && parts.length >= 3 && /^[a-z0-9-]{1,32}$/.test(parts[1])) {
      const stub = env.PLAY.get(env.PLAY.idFromName(parts[1]));
      return stub.fetch(req);
    }
    if (parts.length === 0) return new Response("GTACTV multiplayer rooms");
    return new Response("not found", { status: 404 });
  },
};

export class PlayRoom {
  constructor(state, env) {
    this.state = state;
    this.core = new RoomCore(function () { return Date.now(); });
    this.timer = null;
  }
  async fetch(req) {
    const url = new URL(req.url);
    if (url.pathname.endsWith("/status")) return new Response(JSON.stringify({ players: this.core.peers.size, host: this.core.host }), { headers: { "content-type": "application/json" } });
    if (req.headers.get("Upgrade") !== "websocket") return new Response("WebSocket only", { status: 426 });
    const pair = new WebSocketPair();
    const ws = pair[1];
    ws.accept();
    const core = this.core;
    const id = core.join(function (b) { ws.send(b); }, function () { try { ws.close(1000, "bye"); } catch (e) { } });
    if (id > 0) {
      ws.addEventListener("message", function (ev) { if (typeof ev.data !== "string") core.message(id, ev.data); });
      const gone = () => { core.leave(id); if (core.peers.size === 0 && this.timer) { clearInterval(this.timer); this.timer = null; } };
      ws.addEventListener("close", gone); ws.addEventListener("error", gone);
      if (!this.timer) this.timer = setInterval(function () { core.tick(); }, TICK_MS);
    }
    return new Response(null, { status: 101, webSocket: pair[0] });
  }
}
