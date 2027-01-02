// The multiplayer room's rules, independent of where it runs (worker.js wraps it in a Cloudflare Durable Object;
// test/server.mjs in a plain Node server for the tests). Wire format: app/.../core/net/Protocol.kt - keep in step.
// No template literals (the deploy may embed this file in another script).
import { RaceRoom } from "./race.js";

export const P = { RACE: 9, RACE_OUT: 25, HELLO: 1, PING: 2, STATE: 3, NPCS: 4, NAME: 5, INSIDE: 6, TRAFFIC: 7, WELCOME: 10, PONG: 11, SNAP: 12, NPCS_OUT: 13, HOST: 14, LEFT: 15, FULL: 16, NAMES: 17, INSIDE_OUT: 18, TRAFFIC_OUT: 19, ODD: 20, VOICE: 26, VOICE_OUT: 27, POST: 8, MAIL: 21, CASTED: 22, ACK: 23, ALL: 24 };
export const VERSION = 2;
const STATE_F = 10;
const MAX_PLAYERS = 16;
const SNAP_MS = 33;                  // checked 30 times a second (each boat still goes out once per state it sent:
                                     // a 66 ms tick added up to 66 ms of uneven delay to every boat)
const MAX_MSG = 4096;
const MAX_PER_SEC = 220; 
const VOICE_MAX = 1000, VOICE_PER_SEC = 70;   // a voice has a budget of its own, so that talking never costs him his boat
const SILENT_MS = 6000;              // a player heard nothing from for this long is gone (phones ping every 1.5 s):
                                     // a phone that slept left a ghost boat for minutes             // messages a player may send in a second (15 states + 10 npcs + pings...)

// The traffic. From generation 1001 on (core/Traffic.VERSION) each boat is run by one phone, HOLD (or FREE: the police) says where it is (x, y, heading, speed)
// and BACK that nobody has it any more: the nearest phone goes on with it. Before that every phone had the same timetable, and only the boats that minded somebody were
// told about, and here is who has which: one player at a time, the first who asks. NOTE is an entry on the wire: u16 boat, u8 op, f64
// stamp, 4 x f32 (core/NpcRunner.kt TrafficNote). A boat whose player goes quiet is let go in his place, so nobody can keep one by leaving.
const HOLD = 1, BACK = 2, FREE = 3, HIT = 4, NOTE = 27, QUIET_MS = 3000;

function readUtf(dv, off) {          // Java DataOutputStream.writeUTF: u16 length + (modified) UTF-8
  const n = dv.getUint16(off);
  const bytes = new Uint8Array(dv.buffer, dv.byteOffset + off + 2, n);
  return { s: new TextDecoder().decode(bytes), next: off + 2 + n };
}
// a name is 24 characters at most; after \x1f it may carry the player's character code (the game's core/Look)
function clip(s) { const i = s.indexOf(String.fromCharCode(31)); return i < 0 ? s.slice(0, 24) : s.slice(0, Math.min(i, 24)) + s.slice(i, i + 121); }
function utf(s) { const b = new TextEncoder().encode(clip(s)); const o = new Uint8Array(2 + b.length); o[0] = b.length >> 8; o[1] = b.length & 255; o.set(b, 2); return o; }

export class RoomCore {
  constructor(now, hooks) {
    this.now = now;                  // () => ms; hooks: what outlives the room or goes to another one (race.js)
    this.peers = new Map();          // id -> { send, close, name, state: Float32Array|null, stamp, budget, budgetAt }
    this.host = -1;
    this.npcBlob = null; this.npcFresh = false;
    this.namesDirty = false;
    this.relayAny = false;              // an NPC room ("<room>-n"): whoever sends NPCs is relayed to everyone else
    this.npcFrom = -1;
    this.post = new PostRoom(now);
    const self = this; this.race = new RaceRoom(now, function (id, text) { self.raceOut(id, text); }, hooks);
    this.stateOf = function (id) { const p = self.peers.get(id); return p ? p.state : null; };
    this.out = new Map();              // traffic version * 65536 + boat -> { v, id, owner, op, stamp, f: [4], at, until }
  }
  freeId() { for (let i = 1; i < 255; i++) if (!this.peers.has(i)) return i; return -1; }

  /** a new socket: returns its id, or -1 (room full, told and closed) */
  join(send, close) {
    if (this.peers.size >= MAX_PLAYERS) { send(new Uint8Array([P.FULL])); close(); return -1; }
    const id = this.freeId();
    this.peers.set(id, { send: send, close: close, lastMsg: this.now(), name: "", state: null, stamp: 0, seen: 0, fresh: false, hello: false, v: VERSION, budget: MAX_PER_SEC, voice: VOICE_PER_SEC, budgetAt: this.now(), knows: 0, traffic: 0, inside: null });
    return id;
  }

  leave(id) {
    if (!this.peers.delete(id)) return;
    this.post.leave(id); this.race.leave(id);
    this.broadcast(new Uint8Array([P.LEFT, id]));
    for (const o of this.out.values()) if (o.owner === id) this.letGo(o);
    this.tellOdd();
    // (whoever knows INSIDE takes him off that list with the LEFT)
    if (id === this.host) {
      this.host = -1; this.npcBlob = null;
      this.pickHost();
    }
    this.namesDirty = true;
  }

  pickHost() {
    let best = -1;
    for (const [id, p] of this.peers) if (p.hello && !p.traffic && (best < 0 || id < best)) best = id;   // (only the versions that still need one)
    if (best !== this.host) { this.host = best; if (best > 0) this.broadcast(new Uint8Array([P.HOST, best])); }
  }

  message(id, data) {
    const p = this.peers.get(id); if (!p) return;
    const bytes = data instanceof Uint8Array ? data : new Uint8Array(data);
    if (bytes.length < 1 || bytes.length > MAX_MSG) return;
    // a simple budget: a player flooding the room is ignored for the rest of that second
    const t = this.now();
    p.lastMsg = t;
    if (t - p.budgetAt > 1000) { p.budget = MAX_PER_SEC; p.voice = VOICE_PER_SEC; p.budgetAt = t; }
    if (bytes[0] === P.VOICE) { if (--p.voice >= 0 && bytes.length > 1 && bytes.length <= VOICE_MAX + 1) this.speak(id, bytes); return; }
    if (--p.budget < 0) return;
    const dv = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
    try {
      switch (bytes[0]) {
        case P.HELLO: {
          if (bytes[1] !== VERSION && bytes[1] !== 1) { p.close(); return; }
          p.v = bytes[1];                                   // 1: build 138 (no stamps), still welcome while phones update
          const u = readUtf(dv, 2); p.name = u.s; p.hello = true;
          p.knows = u.next < bytes.length ? bytes[u.next] : 0;      // what this version understands (Protocol.KNOWS_INSIDE)
          if ((p.knows & 2) && u.next + 3 <= bytes.length) p.traffic = dv.getUint16(u.next + 1);
          const po = u.next + 1 + (p.traffic ? 2 : 0);
          const w = new DataView(new ArrayBuffer(11));
          w.setUint8(0, P.WELCOME); w.setUint8(1, id);
          if (this.host < 0 && !p.traffic) this.host = id;
          w.setUint8(2, this.host < 0 ? 255 : this.host); w.setFloat64(3, t);
          p.send(new Uint8Array(w.buffer));
          this.namesDirty = true;
          if (p.knows & 1) { const l = this.insideList(); if (l[1] > 0) p.send(l); }
          if (p.traffic) { const l = []; for (const o of this.out.values()) if (o.v === p.traffic) l.push(o); for (let i = 0; i < l.length; i += 100) p.send(this.notes(l.slice(i, i + 100))); }
          this.tellOdd();
          if ((p.knows & 4) && po + 16 <= bytes.length) this.post.join(id, bytes.slice(po, po + 8), dv.getInt32(po + 8), dv.getInt32(po + 12), p.send);
          break;
        }
        case P.PING: {
          const w = new DataView(new ArrayBuffer(17));
          w.setUint8(0, P.PONG); w.setFloat64(1, dv.getFloat64(1)); w.setFloat64(9, t);
          p.send(new Uint8Array(w.buffer));
          break;
        }
        case P.STATE: {
          // f64 stamp (when the boat was there, on this room's clock, as the phone keeps it) + the boat
          const v1 = bytes.length === 1 + STATE_F * 4;
          if (!v1 && bytes.length !== 9 + STATE_F * 4) return;
          if (p.inside) return;                             // no boat in the lagoon while he is in a building
          let st = v1 ? t : dv.getFloat64(1);
          if (!Number.isFinite(st) || Math.abs(st - t) > 3000) st = t;     // a phone whose clock is off: when it came
          if (p.state && st <= p.stamp) return;                               // late or repeated
          const s = p.state || new Float32Array(STATE_F);
          for (let i = 0; i < STATE_F; i++) { const v = dv.getFloat32((v1 ? 1 : 9) + i * 4); s[i] = Number.isFinite(v) ? v : 0; }
          p.state = s; p.stamp = st; p.seen = t; p.fresh = true;
          // straight on to the others, like the NPCs: waiting for the 33 ms tick added up to a tick of uneven
          // delay to every boat, on top of the send interval and the interpolation delay (the ~200 ms behind)
          this.relayState(id, t);
          this.race.state(id, s, st);
          break;
        }
        case P.NPCS: {
          if (!this.relayAny && id !== this.host) return;   // only the host runs the NPC boats
          this.npcBlob = bytes.slice(); this.npcFrom = id;
          // straight on to the others (waiting for the next tick added up to a tick of uneven delay to every NPC)
          this.relayNpcs(t);
          break;
        }
        case P.INSIDE: {
          const kind = bytes[1];
          if (kind === 0) { if (!p.inside) return; p.inside = null; }
          else {
            const x = dv.getFloat32(2), y = dv.getFloat32(6);
            if (!Number.isFinite(x) || !Number.isFinite(y)) return;
            p.inside = { kind: kind, x: x, y: y, name: readUtf(dv, 10).s.slice(0, 40) }; p.state = null;
          }
          const l = this.insideList(), gone = new Uint8Array([P.LEFT, id]);
          for (const [qid, q] of this.peers) {
            if (!q.hello) continue;
            // a version from before INSIDE: his boat leaves (and comes back with his next STATE)
            try { if (q.knows & 1) q.send(l); else if (kind !== 0 && qid !== id) q.send(gone); } catch (e) { }
          }
          break;
        }
        case P.TRAFFIC: {
          if (!p.traffic) return;
          const n = Math.min(bytes[1], (bytes.length - 2) / NOTE | 0), on = [], no = [];
          for (let i = 0; i < n; i++) {
            const o = 2 + i * NOTE, boat = dv.getUint16(o), op = bytes[o + 2]; let st = dv.getFloat64(o + 3); const f = [0, 1, 2, 3].map(function (k) { return dv.getFloat32(o + 11 + k * 4); });
            if (!Number.isFinite(st) || Math.abs(st - t) > 3000) st = t;
            if (!f.every(Number.isFinite)) continue;
            const k = p.traffic * 65536 + boat, cur = this.out.get(k);
            if (op === HIT) { if (cur && cur.owner > 0 && cur.owner !== id) { const q = this.peers.get(cur.owner); if (q) try { q.send(this.notes([{ id: boat, owner: cur.owner, op: HIT, stamp: st, f: f }])); } catch (e) { } } continue; }
            if (op === HOLD || op === FREE) {
              // somebody else has it: he keeps it, unless he only minds it and this is the police taking it off its way
              if (cur && cur.owner > 0 && cur.owner !== id && !(op === FREE && cur.op === HOLD)) { no.push(cur); continue; }
              const e = { v: p.traffic, id: boat, owner: id, op: op, stamp: st, f: f, at: t, until: 0 }; this.out.set(k, e); on.push(e);
              if (cur && cur.owner > 0 && cur.owner !== id) { const q = this.peers.get(cur.owner); if (q) try { q.send(this.notes([e])); } catch (x) { } }
            } else if (op === BACK && cur && cur.owner === id) { cur.op = BACK; cur.owner = 0; cur.stamp = st; cur.f = f; cur.until = t + (p.traffic > 1000 ? 12000 : this.spell(f)); on.push(cur); }
          }
          if (no.length) p.send(this.notes(no));
          if (on.length) this.toTraffic(p.traffic, this.notes(on), id);
          break;
        }
        case P.RACE: { if (p.knows & 8) this.race.message(id, new TextDecoder().decode(bytes.subarray(1))); break; }
        case P.POST: { if (p.knows & 4) this.post.message(id, bytes, dv); break; }
        case P.NAME: { p.name = readUtf(dv, 1).s; this.namesDirty = true; break; }
      }
    } catch (e) { /* a malformed message is dropped */ }
  }

  // ---- the boats of the traffic somebody has, or that are on their way back into the timetable
  notes(l) {
    const w = new DataView(new ArrayBuffer(2 + l.length * (NOTE + 1))); w.setUint8(0, P.TRAFFIC_OUT); w.setUint8(1, l.length);
    l.forEach(function (e, i) { const o = 2 + i * (NOTE + 1); w.setUint8(o, e.owner); w.setUint16(o + 1, e.id); w.setUint8(o + 3, e.op); w.setFloat64(o + 4, e.stamp); for (let k = 0; k < 4; k++) w.setFloat32(o + 12 + k * 4, e.f[k]); });
    return new Uint8Array(w.buffer);
  }
  toTraffic(v, b, but) { for (const [id, p] of this.peers) if (id !== but && p.hello && p.traffic === v) { try { p.send(b); } catch (e) { } } }
  /** how long a boat let go like this needs (ms): Astray.spell, and a little */
  spell(f) { return (4 + Math.max(6, 5 * Math.abs(f[0] + (1 - f[1]) * 2)) + 2) * 1000; }
  /** its player is gone or silent: it goes back to its way from where it would be by now */
  letGo(o) {
    const t = this.now(), dt = Math.min(4, Math.max(0, (t - o.stamp) / 1000));
    o.f = o.op === FREE || o.v > 1000 ? [0, 1, 0, 0] : [o.f[0] + (1 - o.f[1]) * dt, o.f[1], o.f[2], 0]; o.op = BACK; o.owner = 0; o.stamp = t; o.until = t + this.spell(o.f);
    this.toTraffic(o.v, this.notes([o]), -1);
  }
  /** everyone hears how many here have another traffic than his (another version of the game: he sees other boats) */
  tellOdd() {
    for (const [, p] of this.peers) { if (!p.hello || !p.traffic) continue; let n = 0; for (const [, q] of this.peers) if (q.hello && q.traffic !== p.traffic) n++; if (n !== (p.odd || 0)) { p.odd = n; try { p.send(new Uint8Array([P.ODD, n])); } catch (e) { } } }
  }

  /** a voice: to whoever is in the same boat, and to nobody else */
  speak(id, bytes) {
    const me = this.post.peers.get(id); if (!me) return; const near = this.post.mates(me.who); if (!near.size) return;
    const o = new Uint8Array(bytes.length + 4); new DataView(o.buffer).setInt32(1, me.who); o[0] = P.VOICE_OUT; o.set(bytes.subarray(1), 5);
    for (const [i, q] of this.post.peers) { const p = this.peers.get(i); if (i !== id && near.has(q.who) && p && (p.knows & 16)) try { q.send(o); } catch (e) { } }
  }

  raceOut(id, text) { const p = this.peers.get(id); if (!p) return; const b = new TextEncoder().encode(text), o = new Uint8Array(1 + b.length); o[0] = P.RACE_OUT; o.set(b, 1); try { p.send(o); } catch (e) { } }

  /** who is inside which building */
  insideList() {
    const parts = [new Uint8Array([P.INSIDE_OUT, 0])]; let n = 0;
    for (const [id, p] of this.peers) if (p.hello && p.inside) {
      const w = new DataView(new ArrayBuffer(10));
      w.setUint8(0, id); w.setUint8(1, p.inside.kind); w.setFloat32(2, p.inside.x); w.setFloat32(6, p.inside.y);
      const s = new TextEncoder().encode(p.inside.name);
      parts.push(new Uint8Array(w.buffer), new Uint8Array([s.length >> 8, s.length & 255]), s); n++;
    }
    parts[0][1] = n;
    let len = 0; for (const x of parts) len += x.length;
    const out = new Uint8Array(len); let o = 0; for (const x of parts) { out.set(x, o); o += x.length; }
    return out;
  }

  /** every SNAP_MS: everyone's latest boat to everyone, the NPCs to everyone but the host, the names when they change */
  tick() {
    const t = this.now();
    this.post.tick(); this.race.tick(this.stateOf);
    // boats go out the moment they arrive (relayState); the tick only reaps the silent and sends names
    // the silent ones are gone
    for (const [id, p] of this.peers) if (p.lastMsg && t - p.lastMsg > SILENT_MS) { try { p.close(); } catch (e) { } this.leave(id); }
    for (const [k, o] of this.out) if (o.owner > 0 ? t - o.at > QUIET_MS : false) this.letGo(o); else if (o.owner === 0 && t > o.until) this.out.delete(k);
    if (this.namesDirty) {
      this.namesDirty = false;
      const parts = [new Uint8Array([P.NAMES, 0])]; let n = 0;
      for (const [id, p] of this.peers) if (p.hello) { parts.push(new Uint8Array([id])); parts.push(utf(p.name)); n++; }
      parts[0][1] = n;
      let len = 0; for (const x of parts) len += x.length;
      const out = new Uint8Array(len); let o = 0; for (const x of parts) { out.set(x, o); o += x.length; }
      this.broadcast(out);
    }
  }

  /** one player's boat to everyone else at once, in each reader's format (v2 with its stamp, v1 without) */
  relayState(id, t) {
    const p = this.peers.get(id); if (!p || !p.state) return;
    p.fresh = false;
    const w = new DataView(new ArrayBuffer(1 + 8 + 1 + 1 + 8 + STATE_F * 4));
    w.setUint8(0, P.SNAP); w.setFloat64(1, t); w.setUint8(9, 1); w.setUint8(10, id); w.setFloat64(11, p.stamp);
    for (let i = 0; i < STATE_F; i++) w.setFloat32(19 + i * 4, p.state[i]);
    const b2 = new Uint8Array(w.buffer);
    let b1 = null;
    for (const [qid, q] of this.peers) {
      if (qid === id || !q.hello) continue;
      try {
        if (q.v === 1) {
          if (!b1) {
            const w1 = new DataView(new ArrayBuffer(1 + 8 + 1 + 1 + STATE_F * 4));
            w1.setUint8(0, P.SNAP); w1.setFloat64(1, t); w1.setUint8(9, 1); w1.setUint8(10, id);
            for (let i = 0; i < STATE_F; i++) w1.setFloat32(11 + i * 4, p.state[i]);
            b1 = new Uint8Array(w1.buffer);
          }
          q.send(b1);
        } else q.send(b2);
      } catch (e) { }
    }
  }

  relayNpcs(t) {
    if (!this.npcBlob) return;
    const out = new Uint8Array(9 + this.npcBlob.length);
    const w = new DataView(out.buffer); w.setUint8(0, P.NPCS_OUT); w.setFloat64(1, t); out.set(this.npcBlob, 9);
    const from = this.relayAny ? this.npcFrom : this.host;
    for (const [id, p] of this.peers) if (id !== from && p.hello) { try { p.send(out); } catch (e) { } }
  }

  broadcast(b) { for (const [, p] of this.peers) if (p.hello) { try { p.send(b); } catch (e) { } } }
}
export const TICK_MS = SNAP_MS;

// ---- the room's post: ordered messages, and a shelf of entries everybody sees the same. The same rules as core/net/Post.kt PostRoom: keep in step.
const EVENT = 1, SET = 2, DEL = 3, CAST = 4, ENTRIES = 400, MISSED = 200, KEEP_MS = 120000, TOPIC = 60, DATA = 3000;
const enc = new TextEncoder();
/** a player's public number, from his secret (8 bytes) */
export function number(b) { let h = -0x7ee3623b; for (let i = 0; i < 8; i++) { h = Math.imul(h ^ b[i], 0x01000193); } return h === 0 ? 1 : h; }
function join(parts) { let n = 0; for (const x of parts) n += x.length; const o = new Uint8Array(n); let k = 0; for (const x of parts) { o.set(x, k); k += x.length; } return o; }
function head(n, f) { const w = new DataView(new ArrayBuffer(n)); f(w); return new Uint8Array(w.buffer); }
function str(s) { const b = enc.encode(s); return join([new Uint8Array([b.length >> 8, b.length & 255]), b]); }

export class PostRoom {
  constructor(now) { this.now = now; this.epoch = (Math.random() * 0x7fffffff | 0) | 1; this.seq = 0; this.peers = new Map(); this.known = new Map(); this.shelf = new Map(); this.events = []; }
  join(id, secret, epoch, heard, send) {
    const who = number(secret); this.peers.set(id, { who: who, send: send });
    let k = this.known.get(who); if (!k) { k = { last: 0, answers: new Map(), goneAt: -1 }; this.known.set(who, k); } k.goneAt = -1;
    // (first what he missed, then the shelf, which brings him up to now)
    if (epoch === this.epoch) for (const [s, b] of this.events) if (s > heard) send(b);
    const l = [...this.shelf], self = this; let i = 0, first = true;
    do {
      let bytes = 0; const part = [];
      while (i < l.length && (part.length === 0 || bytes + l[i][1].data.length < 16000)) { bytes += l[i][1].data.length + 40; part.push(l[i]); i++; }
      const f = first ? 1 : 0, last = i >= l.length ? 1 : 0; first = false;
      const out = [head(13, function (w) { w.setUint8(0, P.ALL); w.setInt32(1, self.epoch); w.setInt32(5, self.seq); w.setUint8(9, f); w.setUint8(10, last); w.setUint16(11, part.length); })];
      for (const [t, e] of part) out.push(str(t), head(12, function (w) { w.setInt32(0, e.rev); w.setInt32(4, e.owner); w.setUint16(8, e.ttl); w.setUint16(10, e.data.length); }), e.data);
      send(join(out));
    } while (i < l.length);
  }
  leave(id) {
    const p = this.peers.get(id); if (!p) return; this.peers.delete(id);
    for (const q of this.peers.values()) if (q.who === p.who) return;
    const k = this.known.get(p.who); if (k) k.goneAt = this.now();
  }
  message(id, bytes, dv) {
    const p = this.peers.get(id); if (!p) return;
    const op = bytes[1], n = dv.getInt32(2), u = readUtf(dv, 6), topic = u.s; let o = u.next;
    if (!topic || topic.length > TOPIC || bytes.length > DATA + 300) return;
    if (op === CAST) {
      const m = join([head(5, function (w) { w.setUint8(0, P.CASTED); w.setInt32(1, p.who); }), str(topic), bytes.subarray(o)]);
      for (const [i, q] of this.peers) if (i !== id) try { q.send(m); } catch (e) { }
      return;
    }
    const k = this.known.get(p.who), ack = function (ok) { p.send(head(6, function (w) { w.setUint8(0, P.ACK); w.setInt32(1, n); w.setUint8(5, ok ? 1 : 0); })); };
    if (n <= k.last) { ack(k.answers.has(n) ? k.answers.get(n) : true); return; }       // sent again after a cut: it was done already
    k.last = n;
    let expect = -1, ttl = 0; if (op !== EVENT) { expect = dv.getInt32(o); o += 4; } if (op === SET) { ttl = dv.getUint16(o); o += 2; }
    const cur = this.shelf.get(topic); let ok = expect === -1 || expect === (cur ? cur.rev : 0);
    if ((op === SET && !cur && this.shelf.size >= ENTRIES) || (op === DEL && !cur) || op < EVENT || op > DEL) ok = false;
    if (ok) this.put(op, topic, bytes.slice(o), p.who, ttl);
    k.answers.set(n, ok); if (k.answers.size > 64) k.answers.delete(k.answers.keys().next().value);
    ack(ok);
  }
  /** who is in one boat with him (the same rule as core/net/Party.together): crew/<id> and host/<id> are boats, whoever set them has the wheel; what lies under them are the places */
  mates(who) {
    if (!this.boats) { const b = new Map(), of = new Map();
      for (const [topic, e] of this.shelf) { const m = /^((?:crew|host)\/[^\/]+)(?:\/(.+))?$/.exec(topic); if (!m || m[2] === "at") continue; if (!b.has(m[1])) b.set(m[1], new Set()); b.get(m[1]).add(e.owner); if (m[2] || !of.has(e.owner)) of.set(e.owner, m[1]); }
      this.boats = { b: b, of: of }; }
    return this.boats.b.get(this.boats.of.get(who)) || new Set();
  }
  put(op, topic, data, who, ttl) {
    if (op !== EVENT) this.boats = null;
    const seq = ++this.seq;
    if (op === SET) this.shelf.set(topic, { data: data, rev: seq, owner: who, ttl: ttl }); else if (op === DEL) this.shelf.delete(topic);
    const m = join([head(12, function (w) { w.setUint8(0, P.MAIL); w.setUint8(1, op); w.setInt32(2, seq); w.setInt32(6, who); w.setUint16(10, ttl); }), str(topic), data]);
    if (op === EVENT) { this.events.push([seq, m]); if (this.events.length > MISSED) this.events.shift(); }
    for (const q of this.peers.values()) try { q.send(m); } catch (e) { }
  }
  tick() {
    const t = this.now(), gone = [];
    for (const [topic, e] of this.shelf) if (e.ttl > 0) { const k = this.known.get(e.owner); if (!k || (k.goneAt >= 0 && t - k.goneAt >= e.ttl * 1000)) gone.push(topic); }
    for (const x of gone) this.put(DEL, x, new Uint8Array(0), 0, 0);
    for (const [w, k] of this.known) if (k.goneAt >= 0 && t - k.goneAt > KEEP_MS) this.known.delete(w);
  }
}
