// GTACTV multiplayer (Cloudflare Worker + Durable Objects, free plan).
//   /room/<name>/ws        a player's WebSocket (binary, see room.js and app/.../core/net/Protocol.kt)
//   /room/<name>/status    how many are in the room, JSON
//   /public                which public lagoon to join: the fullest of laguna-1..8 that still has a seat, JSON {room}
//   /public?t=N            the same among laguna-tN-1..8: only phones with traffic N (core/Traffic) meet there, so everybody sees the same boats
//   /create                a new private room: {code, room} - the 6-letter code is the invitation
//   /presence  POST {code, name, room}   "I'm online, here" (every 30 s while playing online)
//   /friends?c=CODE,CODE   for each friend code: name, online, room
//   /room/<name>/race/<id>/<key>   what became of a race of mine there (race.js): JSON, for a phone that is in another room by now
//   /races                 the race rooms one can join or watch now, JSON (they tell the PRESENCE object called "races")
//   /newrace               a race room nobody is in: {room: "g-..."}
//   /records?r=<route>     the ten best times of a course, over all the rooms (kept in the PRESENCE object called "records")
// Rooms: public ones are laguna-N, private ones p-<code>. A friend code is the player's own (made on the phone, kept
// in its settings); friends are a list of codes kept on the phone - the server only knows who is online right now.
// Deploy: in this folder, "npx wrangler deploy", or through the Cloudflare API (both modules, the two DO classes).
// No template literals (the deploy may embed this file in another script).
import { RoomCore, TICK_MS } from "./room.js";

const PUBLIC = 8;                       // public lagoons
const SEATS = 16;                       // keep in step with room.js MAX_PLAYERS
const CODE_ABC = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";   // no 0/O, 1/I: easy to read out
const json = (o, s) => new Response(JSON.stringify(o), { status: s || 200, headers: { "content-type": "application/json", "cache-control": "no-store" } });

function newCode() {
  const b = new Uint8Array(6); crypto.getRandomValues(b);
  let s = ""; for (const x of b) s += CODE_ABC[x % CODE_ABC.length];
  return s;
}
async function seats(env, room) {
  const r = await env.PLAY.get(env.PLAY.idFromName(room)).fetch("https://room/room/" + room + "/status");
  return (await r.json()).players | 0;
}

export default {
  async fetch(req, env) {
    const url = new URL(req.url);
    const parts = url.pathname.split("/").filter(Boolean);
    try {
      if (parts[0] === "room" && parts.length >= 3 && /^[a-z0-9-]{1,32}$/.test(parts[1])) {
        if (parts[2] === "invite") return new Response("not found", { status: 404 });
        const stub = env.PLAY.get(env.PLAY.idFromName(parts[1]));
        return stub.fetch(req);
      }
      if (parts[0] === "races" && req.method === "GET") return env.PRESENCE.get(env.PRESENCE.idFromName("races")).fetch(req);
      if (parts[0] === "newrace") return json({ room: "g-" + newCode().toLowerCase() + newCode().toLowerCase().slice(0, 2) });
      if (parts[0] === "records" && req.method === "GET") return env.PRESENCE.get(env.PRESENCE.idFromName("records")).fetch(req);
      if (parts[0] === "public") {
        // fill one lagoon before opening the next, so players meet each other
        const tr = url.searchParams.get("t") || "", pre = /^[0-9]{1,5}$/.test(tr) ? "laguna-t" + tr + "-" : "laguna-";
        let pick = pre + "1", best = -1;
        const counts = await Promise.all(Array.from({ length: PUBLIC }, (_, i) => seats(env, pre + (i + 1))));
        counts.forEach((n, i) => { if (n < SEATS && n > best) { best = n; pick = pre + (i + 1); } });
        return json({ room: pick, players: Math.max(0, best), lagoons: counts });
      }
      if (parts[0] === "create") {
        for (let k = 0; k < 5; k++) {
          const code = newCode(), room = "p-" + code.toLowerCase();
          if (await seats(env, room) === 0) return json({ code: code, room: room });
        }
        return json({ error: "busy" }, 503);
      }
      if (parts[0] === "presence" || parts[0] === "friends") {
        return env.PRESENCE.get(env.PRESENCE.idFromName("all")).fetch(req);
      }
      if (parts.length === 0) return new Response("GTACTV multiplayer");
      return new Response("not found", { status: 404 });
    } catch (e) {
      return json({ error: String(e) }, 502);
    }
  },
};

export class PlayRoom {
  constructor(state, env) {
    this.state = state;
    const hall = function () { return env.PRESENCE.get(env.PRESENCE.idFromName("records")); };
    this.core = new RoomCore(function () { return Date.now(); }, {
      list: function (o) { if (!self.name) return; env.PRESENCE.get(env.PRESENCE.idFromName("races")).fetch("https://room/races", { method: "POST", body: JSON.stringify({ room: self.name, race: o }) }).catch(function () { }); },
      record: function (route, e) { hall().fetch("https://room/records", { method: "POST", body: JSON.stringify({ route: route, name: e.name, boat: e.boat, ms: e.ms, key: e.key }) }).catch(function () { }); },
      records: function (route, cb) { hall().fetch("https://room/records?r=" + route).then(function (r) { return r.json(); }).then(cb).catch(function () { cb([]); }); },
      // a friend who is in another lagoon: his room tells him
      away: function (code, m, r) {
        env.PRESENCE.get(env.PRESENCE.idFromName("all")).fetch("https://room/friends?c=" + code).then(function (x) { return x.json(); }).then(function (l) {
          const f = l[0]; if (!f || !f.online || !f.room) return;
          return env.PLAY.get(env.PLAY.idFromName(f.room)).fetch("https://room/room/" + f.room + "/invite", { method: "POST", body: JSON.stringify({ code: code, race: r.id, route: r.route, name: m.name, fee: r.fee, room: self.name }) });
        }).catch(function () { });
      },
    });
    const self = this; this.name = "";
    this.timer = null;
  }
  async fetch(req) {
    const url = new URL(req.url);
    const at = url.pathname.split("/").filter(Boolean); if (at[0] === "room" && at[1]) { this.name = at[1]; this.core.race.own = /^g-/.test(at[1]); }
    if (at[2] === "invite" && url.hostname === "room" && req.method === "POST") {      // (only from another room: the worker never passes it on from outside)
      const b = await req.json(); for (const m of this.core.race.men.values()) if (m.code === b.code && m.v >= 2) this.core.raceOut(m.id, ["invited", b.race, b.route, b.name, b.fee, b.room].join("\t")); return json({ ok: true });
    }
    if (at[2] === "race" && at.length >= 5) return json(this.core.race.what(at[3], at[4]));
    if (url.pathname.endsWith("/status")) return json({ players: this.core.peers.size, host: this.core.host });
    if (req.headers.get("Upgrade") !== "websocket") return new Response("WebSocket only", { status: 426 });
    const pair = new WebSocketPair();
    const ws = pair[1];
    ws.accept();
    const core = this.core;
    if (/^\/room\/[a-z0-9-]+-n\//.test(url.pathname)) core.relayAny = true;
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

// who is online and where: kept in memory only (a heartbeat every 30 s; gone after 75 s without one)
export class Presence {
  constructor(state, env) { this.seen = new Map(); this.rooms = new Map(); this.store = state.storage; }
  async fetch(req) {
    const url = new URL(req.url), now = Date.now();
    if (url.pathname.endsWith("/races")) {
      if (req.method === "POST") { const b = await req.json(); if (/^g-[a-z0-9-]{1,30}$/.test(b.room || "")) { if (b.race) this.rooms.set(b.room, { at: now, race: b.race }); else this.rooms.delete(b.room); } return json({ ok: true }); }
      for (const [k, v] of this.rooms) if (now - v.at > 50000) this.rooms.delete(k);
      const code = String(url.searchParams.get("c") || "").toUpperCase();
      return json([...this.rooms].filter(function (x) { return !x[1].race.priv || (code && x[1].race.codes.indexOf(code) >= 0); }).slice(0, 60).map(function (x) { const q = Object.assign({ room: x[0] }, x[1].race); delete q.codes; return q; }));
    }
    if (url.pathname.endsWith("/records")) {
      const b = req.method === "POST" ? await req.json() : { route: url.searchParams.get("r") }, route = String(b.route || ""); if (!/^[a-z]{1,24}$/.test(route)) return json([]);
      let l = (await this.store.get("r/" + route)) || []; if (req.method !== "POST") return json(l.map(function (x) { return { name: x.name, boat: x.boat, ms: x.ms }; }));
      if (l.some(function (x) { return x.key === b.key && x.ms <= b.ms; })) return json({ ok: true });
      l = l.filter(function (x) { return x.key !== b.key; }); l.push({ name: b.name, boat: b.boat, ms: b.ms, key: b.key }); l.sort(function (x, y) { return x.ms - y.ms; }); await this.store.put("r/" + route, l.slice(0, 10)); return json({ ok: true });
    }
    for (const [k, v] of this.seen) if (now - v.at > 75000) this.seen.delete(k);
    if (url.pathname.endsWith("/presence") && req.method === "POST") {
      const b = await req.json().catch(function () { return {}; });
      const code = String(b.code || "").toUpperCase();
      if (!/^[A-Z2-9]{6}$/.test(code)) return json({ error: "code" }, 400);
      if (b.offline) { this.seen.delete(code); return json({ ok: true }); }
      const room = /^[a-z0-9-]{1,32}$/.test(String(b.room || "")) ? String(b.room) : "";
      this.seen.set(code, { name: String(b.name || "").slice(0, 24), room: room, at: now });
      return json({ ok: true });
    }
    if (url.pathname.endsWith("/friends")) {
      const codes = String(url.searchParams.get("c") || "").toUpperCase().split(",").filter(function (c) { return /^[A-Z2-9]{6}$/.test(c); }).slice(0, 50);
      return json(codes.map((c) => { const v = this.seen.get(c); return v ? { code: c, name: v.name, online: true, room: v.room } : { code: c, online: false }; }));
    }
    return new Response("not found", { status: 404 });
  }
}
