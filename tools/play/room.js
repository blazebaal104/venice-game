// The multiplayer room's rules, independent of where it runs (worker.js wraps it in a Cloudflare Durable Object;
// test/server.mjs in a plain Node server for the tests). Wire format: app/.../core/net/Protocol.kt - keep in step.
// No template literals (the deploy may embed this file in another script).

export const P = { HELLO: 1, PING: 2, STATE: 3, NPCS: 4, NAME: 5, INSIDE: 6, WELCOME: 10, PONG: 11, SNAP: 12, NPCS_OUT: 13, HOST: 14, LEFT: 15, FULL: 16, NAMES: 17, INSIDE_OUT: 18 };
export const VERSION = 2;
const STATE_F = 10;
const MAX_PLAYERS = 16;
const SNAP_MS = 33;                  // checked 30 times a second (each boat still goes out once per state it sent:
                                     // a 66 ms tick added up to 66 ms of uneven delay to every boat)
const MAX_MSG = 4096;
const MAX_PER_SEC = 140; 
const SILENT_MS = 6000;              // a player heard nothing from for this long is gone (phones ping every 1.5 s):
                                     // a phone that slept left a ghost boat for minutes             // messages a player may send in a second (15 states + 10 npcs + pings...)

function readUtf(dv, off) {          // Java DataOutputStream.writeUTF: u16 length + (modified) UTF-8
  const n = dv.getUint16(off);
  const bytes = new Uint8Array(dv.buffer, dv.byteOffset + off + 2, n);
  return { s: new TextDecoder().decode(bytes), next: off + 2 + n };
}
// a name is 24 characters at most; after \x1f it may carry the player's character code (the game's core/Look)
function clip(s) { const i = s.indexOf(String.fromCharCode(31)); return i < 0 ? s.slice(0, 24) : s.slice(0, Math.min(i, 24)) + s.slice(i, i + 121); }
function utf(s) { const b = new TextEncoder().encode(clip(s)); const o = new Uint8Array(2 + b.length); o[0] = b.length >> 8; o[1] = b.length & 255; o.set(b, 2); return o; }

export class RoomCore {
  constructor(now) {
    this.now = now;                  // () => ms
    this.peers = new Map();          // id -> { send, close, name, state: Float32Array|null, stamp, budget, budgetAt }
    this.host = -1;
    this.npcBlob = null; this.npcFresh = false;
    this.namesDirty = false;
    this.relayAny = false;              // an NPC room ("<room>-n"): whoever sends NPCs is relayed to everyone else
    this.npcFrom = -1;
  }
  freeId() { for (let i = 1; i < 255; i++) if (!this.peers.has(i)) return i; return -1; }

  /** a new socket: returns its id, or -1 (room full, told and closed) */
  join(send, close) {
    if (this.peers.size >= MAX_PLAYERS) { send(new Uint8Array([P.FULL])); close(); return -1; }
    const id = this.freeId();
    this.peers.set(id, { send: send, close: close, lastMsg: this.now(), name: "", state: null, stamp: 0, seen: 0, fresh: false, hello: false, v: VERSION, budget: MAX_PER_SEC, budgetAt: this.now(), knows: 0, inside: null });
    return id;
  }

  leave(id) {
    if (!this.peers.delete(id)) return;
    this.broadcast(new Uint8Array([P.LEFT, id]));
    // (whoever knows INSIDE takes him off that list with the LEFT)
    if (id === this.host) {
      this.host = -1; this.npcBlob = null;
      this.pickHost();
    }
    this.namesDirty = true;
  }

  pickHost() {
    let best = -1;
    for (const [id, p] of this.peers) if (p.hello && (best < 0 || id < best)) best = id;
    if (best !== this.host) { this.host = best; if (best > 0) this.broadcast(new Uint8Array([P.HOST, best])); }
  }

  message(id, data) {
    const p = this.peers.get(id); if (!p) return;
    const bytes = data instanceof Uint8Array ? data : new Uint8Array(data);
    if (bytes.length < 1 || bytes.length > MAX_MSG) return;
    // a simple budget: a player flooding the room is ignored for the rest of that second
    const t = this.now();
    p.lastMsg = t;
    if (t - p.budgetAt > 1000) { p.budget = MAX_PER_SEC; p.budgetAt = t; }
    if (--p.budget < 0) return;
    const dv = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
    try {
      switch (bytes[0]) {
        case P.HELLO: {
          if (bytes[1] !== VERSION && bytes[1] !== 1) { p.close(); return; }
          p.v = bytes[1];                                   // 1: build 138 (no stamps), still welcome while phones update
          const u = readUtf(dv, 2); p.name = u.s; p.hello = true;
          p.knows = u.next < bytes.length ? bytes[u.next] : 0;      // what this version understands (Protocol.KNOWS_INSIDE)
          const w = new DataView(new ArrayBuffer(11));
          w.setUint8(0, P.WELCOME); w.setUint8(1, id);
          if (this.host < 0) this.host = id;
          w.setUint8(2, this.host); w.setFloat64(3, t);
          p.send(new Uint8Array(w.buffer));
          this.namesDirty = true;
          if (p.knows & 1) { const l = this.insideList(); if (l[1] > 0) p.send(l); }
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
        case P.NAME: { p.name = readUtf(dv, 1).s; this.namesDirty = true; break; }
      }
    } catch (e) { /* a malformed message is dropped */ }
  }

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
    // boats go out the moment they arrive (relayState); the tick only reaps the silent and sends names
    // the silent ones are gone
    for (const [id, p] of this.peers) if (p.lastMsg && t - p.lastMsg > SILENT_MS) { try { p.close(); } catch (e) { } this.leave(id); }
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
