// The multiplayer room's rules, independent of where it runs (worker.js wraps it in a Cloudflare Durable Object;
// test/server.mjs in a plain Node server for the tests). Wire format: app/.../core/net/Protocol.kt - keep in step.
// No template literals (the deploy may embed this file in another script).

export const P = { HELLO: 1, PING: 2, STATE: 3, NPCS: 4, NAME: 5, WELCOME: 10, PONG: 11, SNAP: 12, NPCS_OUT: 13, HOST: 14, LEFT: 15, FULL: 16, NAMES: 17 };
export const VERSION = 1;
const STATE_F = 10;
const MAX_PLAYERS = 16;
const SNAP_MS = 66;                  // 15 snapshots a second
const MAX_MSG = 4096;
const MAX_PER_SEC = 60;              // messages a player may send in a second (15 states + 10 npcs + pings...)

function readUtf(dv, off) {          // Java DataOutputStream.writeUTF: u16 length + (modified) UTF-8
  const n = dv.getUint16(off);
  const bytes = new Uint8Array(dv.buffer, dv.byteOffset + off + 2, n);
  return { s: new TextDecoder().decode(bytes), next: off + 2 + n };
}
function utf(s) { const b = new TextEncoder().encode(s.slice(0, 24)); const o = new Uint8Array(2 + b.length); o[0] = b.length >> 8; o[1] = b.length & 255; o.set(b, 2); return o; }

export class RoomCore {
  constructor(now) {
    this.now = now;                  // () => ms
    this.peers = new Map();          // id -> { send, close, name, state: Float32Array|null, stamp, budget, budgetAt }
    this.host = -1;
    this.npcBlob = null; this.npcFresh = false;
    this.namesDirty = false;
  }
  freeId() { for (let i = 1; i < 255; i++) if (!this.peers.has(i)) return i; return -1; }

  /** a new socket: returns its id, or -1 (room full, told and closed) */
  join(send, close) {
    if (this.peers.size >= MAX_PLAYERS) { send(new Uint8Array([P.FULL])); close(); return -1; }
    const id = this.freeId();
    this.peers.set(id, { send: send, close: close, name: "", state: null, stamp: 0, hello: false, budget: MAX_PER_SEC, budgetAt: this.now() });
    return id;
  }

  leave(id) {
    if (!this.peers.delete(id)) return;
    this.broadcast(new Uint8Array([P.LEFT, id]));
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
    if (t - p.budgetAt > 1000) { p.budget = MAX_PER_SEC; p.budgetAt = t; }
    if (--p.budget < 0) return;
    const dv = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
    try {
      switch (bytes[0]) {
        case P.HELLO: {
          if (bytes[1] !== VERSION) { p.close(); return; }
          p.name = readUtf(dv, 2).s; p.hello = true;
          const w = new DataView(new ArrayBuffer(11));
          w.setUint8(0, P.WELCOME); w.setUint8(1, id);
          if (this.host < 0) this.host = id;
          w.setUint8(2, this.host); w.setFloat64(3, t);
          p.send(new Uint8Array(w.buffer));
          this.namesDirty = true;
          break;
        }
        case P.PING: {
          const w = new DataView(new ArrayBuffer(17));
          w.setUint8(0, P.PONG); w.setFloat64(1, dv.getFloat64(1)); w.setFloat64(9, t);
          p.send(new Uint8Array(w.buffer));
          break;
        }
        case P.STATE: {
          if (bytes.length !== 1 + STATE_F * 4) return;
          const s = new Float32Array(STATE_F);
          for (let i = 0; i < STATE_F; i++) { const v = dv.getFloat32(1 + i * 4); s[i] = Number.isFinite(v) ? v : 0; }
          p.state = s; p.stamp = t;
          break;
        }
        case P.NPCS: {
          if (id !== this.host) return;           // only the host runs the NPC boats
          this.npcBlob = bytes.slice(); this.npcFresh = true;
          break;
        }
        case P.NAME: { p.name = readUtf(dv, 1).s; this.namesDirty = true; break; }
      }
    } catch (e) { /* a malformed message is dropped */ }
  }

  /** every SNAP_MS: everyone's latest boat to everyone, the NPCs to everyone but the host, the names when they change */
  tick() {
    const t = this.now();
    const list = [];
    for (const [id, p] of this.peers) if (p.state && t - p.stamp < 3000) list.push([id, p.state]);
    if (list.length > 0) {
      const w = new DataView(new ArrayBuffer(1 + 8 + 1 + list.length * (1 + STATE_F * 4)));
      w.setUint8(0, P.SNAP); w.setFloat64(1, t); w.setUint8(9, list.length);
      let o = 10;
      for (const [id, s] of list) { w.setUint8(o, id); o++; for (let i = 0; i < STATE_F; i++) { w.setFloat32(o, s[i]); o += 4; } }
      this.broadcast(new Uint8Array(w.buffer));
    }
    if (this.npcFresh && this.npcBlob) {
      this.npcFresh = false;
      const out = new Uint8Array(9 + this.npcBlob.length);
      const w = new DataView(out.buffer); w.setUint8(0, P.NPCS_OUT); w.setFloat64(1, t); out.set(this.npcBlob, 9);
      for (const [id, p] of this.peers) if (id !== this.host && p.hello) p.send(out);
    }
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

  broadcast(b) { for (const [, p] of this.peers) if (p.hello) { try { p.send(b); } catch (e) { } } }
}
export const TICK_MS = SNAP_MS;
