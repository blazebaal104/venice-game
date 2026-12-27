// The races' referee: lobbies, the grid, the countdown, who passed which gate and when, the order at the finish, what it pays, the police's catch.
// One of these in every room (room.js calls it); it knows the courses by itself (courses.js) and sees every boat's STATE as it comes, so a phone can
// neither bring its own gates nor say it won. The game's end is core/net/RaceWire.kt + jobs/RaceRun.kt. The money rules are core/RaceRoutes.kt RacePrize's.
//
// The wire: Protocol.RACE (9, from a phone) and RACE_OUT (25, to those whose HELLO says KNOWS_RACE): one byte, then utf-8 text, fields between tabs.
// A normal race has a room of its own (g-..., opts.own): only its racers, and whoever watches. The illegal ones stay in the lagoons' rooms.
// The start: everybody ready -> state COUNT with startAt 0 and "show race showAt gasBy": the boats are lined up and shown; then full throttle ("gas") by all of
// them, or gasBy, and startAt is told. Nobody can start too early: before it a phone holds its boat, and what it says doesn't count.
//  from a phone                                         to the phones
//   me key code name boat air top v who I am             hi version
//   new route paid private          a lobby of mine      race ...            everything about one race (see tell)
//   join race / leave / ready 0|1   (leave: any time)    gone race           it isn't there any more
//   again race                      the same lobby again (while others are still racing: as soon as they are home)
//   route id paid                   (the host) another course
//   watch                           I only look
//   gas                             full throttle        gas race slot      so has he
//                                                        pass race slot k ms a boat went through its k-th gate, ms after the start
//   invite code                     a friend here        pos race slot:done:left ...   four times a second
//   back                            to my last gate      place x y h ms      be there; ms: the penalty so far
//   duty 0|1                        an officer           miss k              that was not your next gate
//   ask race                        what became of it?   out race slot why   (off: gave up, gone, cheat, late, caught)
//   got race                        paid, forget it      catch race slot k   how nearly an officer has him, 0..1
//   rec route                       the best times       result race place prize fine ms void  what it is worth to you: once, until "got"
//                                                        invited race route name paid / rec route name|boat|ms ... / no why
// No template literals (the deploy may embed this file in another script).
import { COURSES } from "./courses.js";

export const VERSION = 2;
const LOBBY = 0, COUNT = 1, RACE = 2, DONE = 3;
const GO_MS = 2500, FAR_MS = 9000, CLEAR_MS = 16000;  // from "everybody is ready" to the line-up: longer where a canal of the lagoon has to be cleared first
export const SHOW_MS = 9000;           // the line-up's film
export const GAS_MS = 10000;           // full throttle by then, or it starts without
const THREE_MS = 3400;                 // three, two, one
const WAIT_MS = 75000;                 // with two or more in it a lobby waits no longer than this for whoever isn't ready
const BACK_MS = 5000;                  // the penalty: back to the last gate
const GATE_MORE = 1.0;                 // half a boat: with half of it inside the light it is through
const GONE_MS = 30000;                 // cut off in a race: so long to come back
const LOBBY_GONE_MS = 15000;           // cut off in a lobby
const KEEP_MS = 3600000;               // results wait so long for a phone that wasn't there
const LINGER_MS = 90000;               // the podium
const CATCH_M = 15, CATCH_S = 6;
const PACE = 69.4;

// ---- the money (cents): the same as RacePrize
function round50(c) { return Math.max(500, Math.floor(c / 500 + 0.5) * 500); }
function hardK(h) { return 0.85 + 0.15 * h; }
export function champK(c) { return c ? 1.8 : 1; }
export function fee(par, hard, night, champ) { return round50(par * PACE * hardK(hard) * (night ? 0.9 : 0.6) * champK(champ)); }
export function prize(par, hard, night, fee, place, n, champ) {
  if (place < 1 || place > n) return 0;
  const crowd = n <= 1 ? 0.35 : Math.min(1, 0.62 + 0.095 * n), share = place === 1 ? 1.5 : place === 2 ? 1.05 : place === 3 ? 0.75 : 0.4;
  const cut = n === 1 ? [1] : n === 2 ? [0.7, 0.3] : [0.5, 0.3, 0.2];
  return round50(par * PACE * hardK(hard) * crowd * share * (night ? 1.5 : 1) * champK(champ)) + (fee > 0 && place <= cut.length ? Math.floor(fee * n * cut[place - 1] / 100 + 1e-6) * 100 : 0);
}
export function fine(par, hard) { return round50(par * PACE * hardK(hard) * 0.8); }

function clean(s, n) { return String(s || "").replace(/[\t\n\r|:]/g, " ").slice(0, n); }
function wrap(a) { while (a > Math.PI) a -= 2 * Math.PI; while (a < -Math.PI) a += 2 * Math.PI; return a; }
function newId() { let s = ""; for (let i = 0; i < 8; i++) s += "abcdefghjkmnpqrstuvwxyz23456789"[Math.floor(Math.random() * 31)]; return s; }

/** does the way from (ax, ay) to (bx, by) go through gate g, forwards? the share of the way at which it does, or -1 */
export function through(g, ax, ay, bx, by, more) {
  const c = Math.cos(g[2]), s = Math.sin(g[2]), a = (ax - g[0]) * c + (ay - g[1]) * s, b = (bx - g[0]) * c + (by - g[1]) * s;
  if (!(a < 0 && b >= 0)) return -1;
  const f = a / (a - b), x = ax + (bx - ax) * f - g[0], y = ay + (by - ay) * f - g[1];
  return Math.abs(-x * s + y * c) <= g[3] + more ? f : -1;
}

export class RaceRoom {
  /** send(peer, text); hooks.record(route, entry), hooks.records(route, cb) are the worker's (best times that outlive the room) */
  constructor(now, send, hooks) { this.own = false; this.postAt = 0; this.posted = ""; this.now = now; this.send = send; this.hooks = hooks || {}; this.men = new Map(); this.races = new Map(); this.owed = new Map(); this.best = new Map(); this.posAt = 0; }

  // ---- who is here
  man(id) { return this.men.get(id); }
  byKey(key) { for (const m of this.men.values()) if (m.key === key) return m; return null; }
  all(text) { for (const m of this.men.values()) this.send(m.id, text); }
  raceOf(m) { return m && m.race ? this.races.get(m.race) || null : null; }
  entry(m) { const r = this.raceOf(m); return r ? r.in.get(m.key) || null : null; }

  leave(id) {
    const m = this.men.get(id); if (!m) return; this.men.delete(id);
    const r = this.races.get(m.race), e = r && r.in.get(m.key); if (!e) return;
    // (in a lobby too: a phone that loses its line for a moment finds its place again)
    if (r.state === LOBBY) { e.goneAt = this.now(); this.tell(r); } else { e.goneAt = this.now(); e.seat = 0; e.away = e.last; e.last = null; this.tell(r); }
  }

  message(id, text) {
    const f = text.split("\t"), op = f[0]; let m = this.men.get(id);
    if (op === "me") {
      if (!/^[0-9a-f]{16}$/.test(f[1] || "")) return;
      const was = this.byKey(f[1]); if (was && was.id !== id) this.leave(was.id);
      if (m && m.key !== f[1]) this.leave(id);
      m = this.men.get(id) || { id: id, race: "", duty: false }; m.key = f[1]; m.code = /^[A-Z2-9]{6}$/.test(f[2] || "") ? f[2] : ""; m.name = clean(f[3], 24) || "Giocatore"; m.boat = clean(f[4], 24); m.air = +f[5] || 1.5; m.top = Math.min(270, Math.max(20, +f[6] || 140)); m.v = +f[7] || 1;
      this.men.set(id, m); this.send(id, "hi\t" + VERSION);
      for (const r of this.races.values()) {
        const e = r.in.get(m.key);
        if (e && !m.race && r.state !== DONE) { m.race = r.id; e.seat = id; e.goneAt = 0; e.name = m.name; if (r.state === LOBBY) { e.boat = m.boat; e.top = m.top; } }
      }
      // another boat while he waits in a lobby: that is the one he races with
      { const r = this.raceOf(m), e = this.entry(m); if (r && e && r.state === LOBBY) { if (r.c.air < m.air) this.quit(m); else { e.boat = m.boat; e.top = m.top; e.name = m.name; } } }
      for (const r of this.races.values()) { this.send(id, this.line(r)); if (r.state === COUNT) { this.send(id, this.show(r)); for (const e of r.in.values()) if (e.gas) this.send(id, "gas\t" + r.id + "\t" + e.slot); } }
      if (m.race) this.tell(this.races.get(m.race));
      this.pay(m); return;
    }
    if (!m) return;
    // (an older version of the game has other starts and other rooms: it is told so, and can go on with everything else)
    if (m.v < 2 && (op === "new" || op === "join" || op === "again")) return this.no(m, "aggiorna");
    if (op === "new") this.open(m, f[1], f[2] === "1", f[3] === "1", 0);
    else if (op === "join") this.join(m, f[1]);
    else if (op === "leave") this.quit(m);
    else if (op === "ready") { const r = this.raceOf(m), e = this.entry(m); if (r && e && r.state === LOBBY) { e.ready = f[1] === "1"; this.check(r); this.tell(r); } }
    else if (op === "again") this.again(m, f[1]);
    else if (op === "route") { const r = this.raceOf(m); if (r && r.state === LOBBY && r.host === m.key) this.change(r, m, f[1], f[2] === "1"); }
    else if (op === "watch") { const r = this.raceOf(m); if (!r) { m.watch = true; this.list(); } }
    else if (op === "gas") { const r = this.raceOf(m), e = this.entry(m); if (r && e && r.state === COUNT && !e.gas && r.showAt && this.now() > r.showAt + SHOW_MS - 1500) { e.gas = true; this.all("gas\t" + r.id + "\t" + e.slot); } }
    else if (op === "invite") this.invite(m, f[1]);
    else if (op === "back") this.back(m);
    else if (op === "duty") { m.duty = f[1] === "1"; }
    else if (op === "ask") { const o = (this.owed.get(m.key) || []).some(function (x) { return x.race === f[1]; }), r = this.races.get(f[1]); if (o) this.pay(m); else if (!r || !r.in.has(m.key)) this.send(id, "result\t" + clean(f[1], 12) + "\t0\t0\t0\t0\t1"); }
    else if (op === "got") { const l = this.owed.get(m.key); if (l) { const k = l.filter(function (x) { return x.race !== f[1]; }); if (k.length) this.owed.set(m.key, k); else this.owed.delete(m.key); } }
    else if (op === "rec") this.records(id, f[1]);
  }

  // ---- lobbies
  open(m, route, paid, priv, rounds) {
    const c = Object.prototype.hasOwnProperty.call(COURSES, route) ? COURSES[route] : null; if (!c || !!c.night === this.own) return this.no(m, "percorso");
    if (this.own) for (const r of this.races.values()) if (r.state !== DONE) return r.state === LOBBY ? this.join(m, r.id) : this.no(m, "partita");
    const old = this.raceOf(m); if (old && (old.state === COUNT || old.state === RACE)) return this.no(m, "in gara"); if (old) this.quit(m);
    let mine = 0; for (const r of this.races.values()) if (r.state !== DONE) { if (r.route === route) mine++; }
    if (this.races.size > 24) return this.no(m, "troppe");
    if (mine > 0) for (const r of this.races.values()) if (r.route === route && (r.state === COUNT || r.state === RACE)) return this.no(m, "occupato");
    if (c.air < m.air) return this.no(m, "ponti");
    const r = { id: newId(), route: route, c: c, fee: paid || c.night ? fee(c.par, c.hard, c.night, c.champ) : 0, priv: priv, state: LOBBY, host: m.key, in: new Map(), asked: new Set([m.code]), made: this.now(), twoAt: 0, showAt: 0, gasBy: 0, startAt: 0, n: 0, next: "", doneAt: 0, firstAt: 0 };
    this.races.set(r.id, r); this.join(m, r.id);
  }
  /** once more, all together: whoever asks first opens the lobby, the others find it; asked while somebody is still racing it opens as he comes home */
  again(m, id) {
    const r = this.races.get(id); if (!r) return this.no(m, "finita"); const e = r.in.get(m.key);
    if (r.state === RACE) { if (e && (e.end || e.out)) { e.again = true; this.send(m.id, "wait\t" + r.id); } return; } if (r.state !== DONE) return;
    const q = r.next && this.races.get(r.next); if (q) return this.join(m, q.id);
    this.open(m, r.route, r.fee > 0, r.priv, r.n); if (m.race && m.race !== r.id) { r.next = m.race; const n = this.races.get(r.next); if (n) for (const c of r.asked) n.asked.add(c); for (const x of r.in.values()) { const o = this.byKey(x.key); if (o && n) n.asked.add(o.code); } this.tell(r); }
  }
  /** the host picks another course: everybody looks at it anew (whoever's boat doesn't fit under its bridges is told, and out) */
  change(r, m, route, paid) {
    const c = Object.prototype.hasOwnProperty.call(COURSES, route) ? COURSES[route] : null; if (!c || !!c.night === this.own) return this.no(m, "percorso"); if (c.air < m.air) return this.no(m, "ponti"); if (r.in.size > c.seats) return this.no(m, "piena");
    r.route = route; r.c = c; r.fee = paid || c.night ? fee(c.par, c.hard, c.night, c.champ) : 0; r.twoAt = r.in.size > 1 ? this.now() : 0; for (const e of r.in.values()) e.ready = false;
    for (const q of this.men.values()) if (q.race === r.id && c.air < q.air) { this.quit(q); this.no(q, "ponti"); } if (this.races.has(r.id)) this.tell(r);
  }
  no(m, why) { this.send(m.id, "no\t" + why); }
  join(m, id) {
    const r = this.races.get(id); if (!r) return this.no(m, "finita");
    if (r.in.has(m.key) && r.state !== DONE) { m.race = id; this.tell(r); return; }
    if (r.state !== LOBBY) return this.no(m, "partita"); if (r.in.size >= r.c.seats) return this.no(m, "piena"); if (r.priv && r.host !== m.key && !r.asked.has(m.code)) return this.no(m, "invito"); if (r.c.air < m.air) return this.no(m, "ponti");
    const old = this.raceOf(m); if (old && (old.state === COUNT || old.state === RACE)) return this.no(m, "in gara"); if (old) this.quit(m);
    r.in.set(m.key, { key: m.key, seat: m.id, name: m.name, boat: m.boat, top: m.top, ready: false, slot: -1, k: 0, ms: 0, pen: 0, out: "", end: 0, place: 0, goneAt: 0, last: null, strikes: 0, held: 0, left: 0, gas: false, missAt: 0 });
    m.race = id; m.watch = false; if (r.in.size === 2) r.twoAt = this.now(); this.tell(r);
  }
  invite(m, code) {
    const r = this.raceOf(m); if (!r || r.state !== LOBBY || !/^[A-Z2-9]{6}$/.test(code || "")) return; r.asked.add(code); let here = false;
    for (const q of this.men.values()) if (q.code === code) { here = true; if (q.race !== r.id) this.send(q.id, "invited\t" + r.id + "\t" + r.route + "\t" + m.name + "\t" + r.fee); }
    if (!here && this.hooks.away) this.hooks.away(code, m, r);
  }
  /** out of a race by his own will: before the start for nothing (his fee comes back), after it he has given up */
  quit(m) {
    const r = this.raceOf(m); m.race = ""; if (!r) return; const e = r.in.get(m.key); if (!e) return;
    if (r.state === LOBBY) this.drop(r, m.key); else if (r.state === COUNT) { r.in.delete(m.key); r.n = r.in.size; this.owe(m.key, { race: r.id, place: 0, prize: 0, fine: 0, ms: 0, none: 1, at: this.now() }); if (r.host === m.key && r.in.size) r.host = r.in.keys().next().value; if (r.in.size === 0) { this.races.delete(r.id); this.all("gone\t" + r.id); this.list(); } else this.tell(r); }
    else if (r.state === RACE) { if (!e.end && !e.out) this.off(r, e, "ritirato"); e.seat = 0; this.tell(r); }
  }
  drop(r, key) { r.in.delete(key); if (r.in.size < 2) r.twoAt = 0; if (r.in.size === 0) { this.races.delete(r.id); this.all("gone\t" + r.id); return; } if (r.host === key) r.host = r.in.keys().next().value; this.check(r); this.tell(r); }
  /** is everybody ready, or has it waited long enough? */
  check(r) {
    if (r.state !== LOBBY || r.in.size === 0) return; const t = this.now(), l = [...r.in.values()]; if (l.some(function (e) { return e.goneAt; })) return;
    if (!l.every(function (e) { return e.ready; }) && !(r.twoAt && t - r.twoAt > WAIT_MS && l.some(function (e) { return e.ready; }))) return;
    // the grid: drawn, so that nobody has the middle for ever
    r.state = COUNT; r.startAt = 0; r.showAt = t + (this.own ? GO_MS : r.c.canal ? CLEAR_MS : FAR_MS); r.gasBy = r.showAt + SHOW_MS + GAS_MS; r.n = r.in.size; const o = l.map(function (e) { return [Math.random(), e]; }).sort(function (a, b) { return a[0] - b[0]; }); o.forEach(function (x, i) { x[1].slot = i; });
    this.tell(r); this.all(this.show(r));
  }

  // ---- what everybody is told
  line(r) {
    const o = ["race", r.id, r.route, r.fee, r.priv ? 1 : 0, r.state, Math.round(r.startAt), r.n || r.in.size, Math.round(r.twoAt ? r.twoAt + WAIT_MS : 0), r.next, r.in.has(r.host) ? r.in.get(r.host).seat : 0];
    for (const e of r.in.values()) o.push([e.seat, e.name, e.boat, Math.round(e.top), e.ready ? 1 : 0, e.slot, e.k, Math.round(e.ms), e.pen, e.out || "-", Math.round(e.end), e.place, e.key.slice(0, 6)].join("|"));
    return o.join("\t");
  }
  tell(r) { this.all(this.line(r)); this.list(); }
  show(r) { return ["show", r.id, Math.round(r.showAt), Math.round(r.gasBy)].join("\t"); }
  /** the room's race for the list everybody picks from (worker.js): when it changes, and now and then */
  list() {
    if (!this.own || !this.hooks.list) return; let q = null; for (const r of this.races.values()) if (r.state !== DONE) q = r; let w = 0; for (const m of this.men.values()) if (m.watch) w++;
    const o = q ? { id: q.id, route: q.route, fee: q.fee, priv: q.priv ? 1 : 0, state: q.state, n: q.in.size, host: q.in.has(q.host) ? q.in.get(q.host).name : "", names: [...q.in.values()].map(function (e) { return e.name; }).slice(0, 10), at: q.state === RACE ? Math.round(q.startAt) : 0, codes: [...q.asked].filter(Boolean).slice(0, 20), watch: w } : null;
    const s = JSON.stringify(o), t = this.now(); if (s === this.posted && t - this.postAt < 20000) return; if (!o && this.posted === s) return; this.posted = s; this.postAt = t; this.hooks.list(o);
  }

  // ---- the race
  /** every STATE as it comes in: st is when the boat was there */
  state(id, s, st) {
    const m = this.men.get(id); if (!m || !m.race) return; const r = this.races.get(m.race), e = r && r.in.get(m.key); if (!e || e.out || e.end || (r.state !== COUNT && r.state !== RACE)) return;
    const t = this.now(); st = Math.min(t + 60, Math.max(t - 1500, st)); const p = e.last, x = s[0], y = s[1]; if (p && st <= p.t) return;
    const q = { x: x, y: y, t: st, h: s[3], v: s[6] };
    if (r.state === COUNT || st < r.startAt) { e.last = q; return; }
    if (!p && e.away && st - e.away.t < GONE_MS + 5000) { const a = e.away; e.away = null; e.last = q; if (a.t < r.startAt) a.t = r.startAt; if (this.bridge(r, e, a, x, y, st, Math.min(75, e.top / 3.6 * 1.25 + 5))) return; if (!e.last) return; const g = r.c.gates[(e.k + 1) % r.c.gates.length]; e.left = Math.hypot(g[0] - x, g[1] - y); return; }
    if (!p) { e.last = q; e.raw = q; return; }
    const dt = (st - p.t) / 1000, d = Math.hypot(x - p.x, y - p.y), most = Math.min(75, e.top / 3.6 * 1.25 + 5);
    // faster than the boat can: that way counts for nothing, and done again and again it is a cheat's
    // (a jump no stutter explains is one at once)
    const w = e.raw || p, leap = Math.hypot(x - w.x, y - w.y) > most * (st - w.t) / 1000 + 120 && st - w.t < 5000; e.raw = q; if (leap && t > (e.placedAt || 0) + 3000) { e.strikes++; if (e.strikes >= 6) { this.off(r, e, "squalificato"); return; } }
    // (measured from the last place that was believed: a phone that stuttered is believed again a moment later, and no gate is lost; a cheat never is)
    if (d > most * dt + 9) {
      if (!e.fastAt) e.fastAt = st; if (st - e.fastAt > 900 && t > (e.placedAt || 0) + 3000) { e.fastAt = st; e.strikes++; if (e.strikes >= 6) { this.off(r, e, "squalificato"); return; } }
      if (dt > 8) { e.last = q; e.fastAt = 0; } return;
    }
    e.fastAt = 0;
    if (dt > 1.2) { e.last = q; if (this.bridge(r, e, p, x, y, st, most)) return; }
    // (small steps too: the way made in the last seconds, all together)
    e.way = (e.way || 0) + d; if (!e.wayAt) e.wayAt = p.t; if (st - e.wayAt > 4000) { if (e.way > most * (st - e.wayAt) / 1000 + 14) { e.strikes++; if (e.strikes >= 6) { this.off(r, e, "squalificato"); return; } } else if (e.strikes > 0 && Math.random() < 0.5) e.strikes--; e.way = 0; e.wayAt = st; }
    e.last = q;
    const c = r.c, total = c.loop ? c.gates.length * c.laps : c.gates.length - 1, G = c.gates.length;
    // more than one in a step when a phone was silent for a moment
    for (let turn = 0; turn < 3; turn++) {
      const g = c.gates[(e.k + 1) % G], f = through(g, p.x, p.y, x, y, GATE_MORE); if (f < 0) break; const ms = Math.max(0, p.t + (st - p.t) * f - r.startAt), was = c.gates[e.k % G];
      // sooner than his boat can have come from the last one: he didn't sail it
      if (ms - e.ms < Math.hypot(g[0] - was[0], g[1] - was[1]) / most * 850) { e.last = p; if (!e.soonAt || st - e.soonAt > 900) { e.soonAt = st; e.strikes++; if (e.strikes >= 6) this.off(r, e, "squalificato"); } return; }
      e.k++; e.ms = ms; this.all("pass\t" + r.id + "\t" + e.slot + "\t" + e.k + "\t" + Math.round(e.ms));
      if (e.k >= total) { this.finish(r, e); return; }
    }
    if (t - e.missAt > 4000) for (let j = 2; j <= 3; j++) if (e.k + j <= total) { const g = c.gates[(e.k + j) % G]; if (through(g, p.x, p.y, x, y, GATE_MORE) >= 0) { e.missAt = t; this.send(id, "miss\t" + (e.k + 1)); break; } }
    const g = c.gates[(e.k + 1) % G]; e.left = Math.hypot(g[0] - x, g[1] - y);
  }
  /** his phone was silent for a while and he sailed on: the gates he can have passed meanwhile, at a speed his boat has, count as passed. True: he is home */
  bridge(r, e, p, x, y, st, most) {
    const c = r.c, G = c.gates.length, total = c.loop ? G * c.laps : G - 1, dt = st - p.t; let d = 0, ax = p.x, ay = p.y, best = 0, whole = 0; const at = [];
    for (let j = 1; j <= 6 && e.k + j <= total; j++) {
      const g = c.gates[(e.k + j) % G]; d += Math.hypot(g[0] - ax, g[1] - ay); ax = g[0]; ay = g[1]; at.push(d); const rest = Math.hypot(x - ax, y - ay); if (d + rest > most * dt / 1000 + 9) break;
      // past this gate, on the way to the next
      const past = (x - g[0]) * Math.cos(g[2]) + (y - g[1]) * Math.sin(g[2]) >= 0; if (e.k + j === total) { if (past && rest < 90) { best = j; whole = d + rest; } break; }
      const n = c.gates[(e.k + j + 1) % G], leg = Math.hypot(n[0] - g[0], n[1] - g[1]), next = Math.hypot(n[0] - x, n[1] - y); if (rest + next < leg * 1.35 + 30 && (past || rest > 60)) { best = j; whole = d + rest; }
    }
    for (let j = 1; j <= best; j++) { e.k++; e.ms = Math.max(e.ms, p.t + dt * at[j - 1] / Math.max(1, whole) - r.startAt); this.all("pass\t" + r.id + "\t" + e.slot + "\t" + e.k + "\t" + Math.round(e.ms)); }
    if (e.k >= total) { this.finish(r, e); return true; } return false;
  }
  finish(r, e) { e.end = e.ms + e.pen; if (!r.firstAt) r.firstAt = this.now(); this.tell(r); this.over(r); }
  off(r, e, why) { e.out = why; this.all("out\t" + r.id + "\t" + e.slot + "\t" + why); this.over(r); }
  /** back to the last gate he passed (the grid's place before the first), standing still, for five seconds */
  back(m) {
    const r = this.raceOf(m), e = this.entry(m), t = this.now(); if (!r || !e || e.end || e.out) return;
    if (r.state === COUNT || t < r.startAt) { const g = r.c.grid[e.slot]; if (g) { e.last = null; this.send(m.id, ["place", g[0], g[1], g[2], e.pen].join("\t")); } return; }
    if (r.state !== RACE || t < (e.placedAt || 0) + 2500) return;
    e.pen += BACK_MS; e.placedAt = t; e.last = null; e.raw = null; e.way = 0; e.wayAt = 0; const G = r.c.gates.length, g = e.k === 0 ? r.c.grid[e.slot] : r.c.gates[e.k % G];
    // (a little past the gate, so that it isn't passed again; two who come back together stand side by side)
    let side = 0; if (e.k > 0 && g[3] > 4.5) side = (e.slot % 3 - 1) * Math.min(5, g[3] - 2.5); const c = Math.cos(g[2]), s = Math.sin(g[2]), on = e.k > 0 ? 3 : 0;
    this.send(m.id, ["place", (g[0] + c * on - s * side).toFixed(2), (g[1] + s * on + c * side).toFixed(2), g[2], e.pen].join("\t")); this.all("pen\t" + r.id + "\t" + e.slot + "\t" + e.pen + "\tripresa dalla porta");
  }
  /** nobody left on the water? then it is over */
  over(r) {
    if (r.state !== RACE && r.state !== COUNT) return; const l = [...r.in.values()]; if (l.some(function (e) { return !e.end && !e.out; })) return;
    const f = l.filter(function (e) { return e.end > 0; }).sort(function (a, b) { return a.end - b.end || a.slot - b.slot; }); f.forEach(function (e, i) { e.place = i + 1; }); r.state = DONE; r.doneAt = this.now();
    for (const e of l) {
      const fined = e.out === "preso" ? fine(r.c.par, r.c.hard) : 0;
      this.owe(e.key, { race: r.id, place: e.place, prize: e.place ? prize(r.c.par, r.c.hard, r.c.night, r.fee, e.place, r.n, r.c.champ) : 0, fine: fined, ms: Math.round(e.end), none: 0, at: this.now() });
      if (e.place) this.keep(r.route, { name: e.name, boat: e.boat, ms: Math.round(e.end), key: e.key.slice(0, 6) });
    }
    this.tell(r); for (const e of l) if (e.again) { const m = this.byKey(e.key); if (m) this.again(m, r.id); }
  }
  /** called off: everybody has his fee back */
  callOff(r) { for (const e of r.in.values()) { this.owe(e.key, { race: r.id, place: 0, prize: 0, fine: 0, ms: 0, none: 1, at: this.now() }); const m = this.byKey(e.key); if (m && m.race === r.id) m.race = ""; } this.races.delete(r.id); this.all("gone\t" + r.id); }
  owe(key, o) { const l = this.owed.get(key) || []; l.push(o); this.owed.set(key, l.slice(-8)); const m = this.byKey(key); if (m) this.pay(m); }
  pay(m) { for (const o of this.owed.get(m.key) || []) this.send(m.id, ["result", o.race, o.place, o.prize, o.fine, o.ms, o.none].join("\t")); }
  /** for a phone that is in another room now: what became of its race here (worker.js) */
  what(id, key) { const o = (this.owed.get(key) || []).find(function (x) { return x.race === id; }); if (o) return o; const r = this.races.get(id); return r && r.in.has(key) ? { running: true } : { race: id, none: 1 }; }

  // ---- the best times
  keep(route, e) { const l = (this.best.get(route) || []).filter(function (x) { return x.key !== e.key || x.ms < e.ms; }); if (!l.some(function (x) { return x.key === e.key; })) l.push(e); l.sort(function (a, b) { return a.ms - b.ms; }); this.best.set(route, l.slice(0, 10)); if (this.hooks.record) this.hooks.record(route, e); }
  records(id, route) {
    if (!Object.prototype.hasOwnProperty.call(COURSES, route)) return; const self = this, say = function (l) { self.send(id, "rec\t" + route + l.slice(0, 10).map(function (x) { return "\t" + [clean(x.name, 24), clean(x.boat, 24), x.ms | 0].join("|"); }).join("")); };
    if (this.hooks.records) this.hooks.records(route, say); else say(this.best.get(route) || []);
  }

  // ---- a few times a second
  tick(stateOf) {
    const t = this.now();
    for (const r of [...this.races.values()]) {
      if (r.state === LOBBY) for (const e of [...r.in.values()]) if (e.goneAt && t - e.goneAt > LOBBY_GONE_MS && this.races.has(r.id)) this.drop(r, e.key);
      if (!this.races.has(r.id)) continue;
      if (r.state === LOBBY) { this.check(r); if (r.state === LOBBY && t - r.made > 900000) { for (const e of r.in.values()) { const m = this.byKey(e.key); if (m) m.race = ""; } this.races.delete(r.id); this.all("gone\t" + r.id); } }
      if (r.state === COUNT) {
        if ([...r.in.values()].every(function (e) { return e.out || e.goneAt; })) { this.callOff(r); continue; }
        // full throttle, all of them (or those who are here at all), or the time is up: three, two, one
        if (!r.startAt && t > r.showAt + SHOW_MS && (t >= r.gasBy || [...r.in.values()].every(function (e) { return e.gas || e.out || e.goneAt; }))) { r.startAt = t + THREE_MS; this.tell(r); }
        if (r.startAt && t >= r.startAt) { r.state = RACE; this.tell(r); }
      }
      if (r.state === RACE) {
        for (const e of r.in.values()) if (!e.end && !e.out && e.goneAt && t - e.goneAt > GONE_MS) this.off(r, e, "scollegato");
        const late = r.firstAt ? t - r.firstAt > Math.max(45000, (r.firstAt - r.startAt) * 0.4) : t - r.startAt > r.c.par * 5000 + 180000;
        if (late) for (const e of r.in.values()) if (!e.end && !e.out) this.off(r, e, "fuori tempo");
        if (r.c.night && r.state === RACE) this.patrol(r, stateOf, t);
      }
      if (r.state === DONE && t - r.doneAt > LINGER_MS) { for (const e of r.in.values()) { const m = this.byKey(e.key); if (m && m.race === r.id) m.race = ""; } this.races.delete(r.id); this.all("gone\t" + r.id); }
    }
    this.list();
    if (t - this.posAt > 240) {
      const dt = this.posAt ? Math.min(1, (t - this.posAt) / 1000) : 0; this.posAt = t; void dt;
      for (const r of this.races.values()) if (r.state === RACE) { let s = "pos\t" + r.id; for (const e of r.in.values()) if (e.slot >= 0) s += "\t" + e.slot + ":" + e.k + ":" + Math.round(e.left); this.all(s); }
      for (const [k, l] of this.owed) { const q = l.filter(function (o) { return t - o.at < KEEP_MS; }); if (q.length !== l.length) { if (q.length) this.owed.set(k, q); else this.owed.delete(k); } }
    }
  }
  /** an illegal one: an officer who stays close to a boat for six seconds has it */
  patrol(r, stateOf, t) {
    const dt = r.copAt ? Math.min(0.5, (t - r.copAt) / 1000) : 0; r.copAt = t; const cops = []; for (const m of this.men.values()) if (m.duty && !(m.race === r.id)) { const s = stateOf(m.id); if (s) cops.push([m, s]); }
    for (const e of [...r.in.values()]) {
      if (e.end || e.out || !e.last || t - e.last.t > 2500) continue; let by = null; for (const [m, s] of cops) if (Math.hypot(s[0] - e.last.x, s[1] - e.last.y) < CATCH_M) by = m;
      const was = e.held; e.held = Math.max(0, Math.min(1, e.held + (by ? dt / CATCH_S : -dt / 4)));
      if (Math.floor(was * 10) !== Math.floor(e.held * 10)) this.all("catch\t" + r.id + "\t" + e.slot + "\t" + e.held.toFixed(2));
      if (e.held >= 1) { this.off(r, e, "preso"); this.owe(by.key, { race: r.id + "-" + e.slot, place: 0, prize: Math.floor(fine(r.c.par, r.c.hard) / 200) * 100, fine: 0, ms: 0, none: 0, at: t }); if (r.state === DONE) return; }
    }
  }
}
