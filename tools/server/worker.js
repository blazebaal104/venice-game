// GTACTV game server (Cloudflare Worker, free plan).
//   /meta   which data the daily job published (timetable hash, routes hash, service days)
//   /day?d=yyyymmdd   one service day of ACTV's timetable, packed (core/GtfsPack.kt)
//   /legs   every vaporetto route, planned by the daily job (core/FleetPlan.kt format)
//   /live   which scheduled trip each boat ACTV reports is, and how late it runs: [tripId, delay s, boat]
// The timetable comes first: every trip of the day is a known boat with a known line; ACTV's live positions only
// say which vessel sails it and how early/late. Each vessel claims at most one trip and each trip one vessel,
// best matches first, so two boats near each other (a 5.2 and a 1 passing) can't both become the same line.
// /live is computed at most once every 15 s for everyone (edge cache), only while someone is playing.
//   /weather   Venice's weather for every player at once (multiplayer: the same sky in a room): Open-Meteo's
//              current conditions and the airport's METAR (LIPZ), fetched at most every 10 minutes

const DATA = "https://github.com/blazebaal104/venice-game/releases/download/data/";
const RT = "https://tpl.actv.it/nav/GTFSRT/vehiclePositions";
const LAT0 = 45.437, LON0 = 12.335, KX = Math.cos(LAT0 * Math.PI / 180) * 111320, KY = 110540;

export default {
  async fetch(req, env, ctx) {
    const url = new URL(req.url);
    try {
      if (url.pathname === "/meta") return asset("meta.json", 300, "application/json");
      if (url.pathname === "/legs") return asset("legs.bin", 3600);
      if (url.pathname === "/day") {
        const d = (url.searchParams.get("d") || romeNow().ymd.toString()).replace(/\D/g, "");
        return asset("day-" + d + ".bin", 3600);
      }
      if (url.pathname === "/live") {
        const cache = caches.default, key = new Request("https://cache.local/live");
        const hit = await cache.match(key);
        if (hit) return hit;
        const body = JSON.stringify(await live());
        const res = new Response(body, { headers: { "content-type": "application/json", "cache-control": "public, max-age=15" } });
        ctx.waitUntil(cache.put(key, res.clone()));
        return res;
      }
      if (url.pathname === "/weather") {
        // shared world state for multiplayer: one weather for everyone, fetched at most every 10 minutes
        const cache = caches.default, key = new Request("https://cache.local/weather");
        const hit = await cache.match(key);
        if (hit) return hit;
        const body = JSON.stringify(await weather());
        const res = new Response(body, { headers: { "content-type": "application/json", "cache-control": "public, max-age=600" } });
        ctx.waitUntil(cache.put(key, res.clone()));
        return res;
      }
      return new Response("GTACTV server", { status: 404 });
    } catch (e) {
      return new Response(JSON.stringify({ error: String(e) }), { status: 502, headers: { "content-type": "application/json" } });
    }
  },
};

async function asset(name, ttl, type = "application/octet-stream") {
  const r = await fetch(DATA + name, { cf: { cacheTtl: ttl, cacheEverything: true } });
  if (!r.ok) return new Response("not found", { status: 404 });
  return new Response(r.body, { headers: { "content-type": type, "cache-control": "public, max-age=" + ttl } });
}

function romeNow() {
  const p = Object.fromEntries(new Intl.DateTimeFormat("en-GB", { timeZone: "Europe/Rome", year: "numeric", month: "2-digit", day: "2-digit", hour: "2-digit", minute: "2-digit", second: "2-digit", hour12: false })
    .formatToParts(new Date()).map(x => [x.type, x.value]));
  return { ymd: +(p.year + p.month + p.day), secs: (+p.hour % 24) * 3600 + +p.minute * 60 + +p.second };
}

// ------------------------------------------------------------------ the day pack (Java DataOutputStream, zlib)
let DAY = null;               // { ymd, trips, byId, routes, stops } kept by this isolate
async function day(ymd) {
  if (DAY && DAY.ymd === ymd) return DAY;
  const r = await fetch(DATA + "day-" + ymd + ".bin", { cf: { cacheTtl: 3600, cacheEverything: true } });
  if (!r.ok) throw new Error("no timetable for " + ymd);
  const buf = new Uint8Array(await new Response(r.body.pipeThrough(new DecompressionStream("deflate"))).arrayBuffer());
  const dv = new DataView(buf.buffer); let p = 0;
  const td = new TextDecoder();
  const i32 = () => { const v = dv.getInt32(p); p += 4; return v; };
  const u16 = () => { const v = dv.getUint16(p); p += 2; return v; };
  const f64 = () => { const v = dv.getFloat64(p); p += 8; return v; };
  const utf = () => { const n = u16(); const s = td.decode(buf.subarray(p, p + n)); p += n; return s; };
  if (i32() !== 0x56445931) throw new Error("bad pack");
  const date = i32();
  const routes = {}; for (let n = i32(); n > 0; n--) { const k = utf(); routes[k] = utf(); }
  const stops = []; for (let n = i32(); n > 0; n--) { const id = utf(), name = utf(), lat = f64(), lon = f64(); stops.push({ id, name, x: (lon - LON0) * KX, y: (lat - LAT0) * KY }); }
  const trips = [], byId = {};
  for (let n = i32(); n > 0; n--) {
    const id = utf(), line = utf(), head = utf(), rid = utf(), m = u16();
    const s = new Uint16Array(m), a = new Int32Array(m), d = new Int32Array(m);
    for (let i = 0; i < m; i++) { s[i] = u16(); a[i] = i32(); d[i] = i32(); }
    const t = { id, line, head, rid, s, a, d };
    trips.push(t); (byId[id] = byId[id] || []).push(t);
  }
  DAY = { ymd: date, trips, byId, routes, stops };
  return DAY;
}

// where the timetable puts a trip at time t (straight lines between stops: plenty to tell boats apart)
function posAt(D, t, time) {
  const n = t.s.length, S = D.stops;
  if (time <= t.d[0]) { const a = S[t.s[0]], b = S[t.s[1]]; return [a.x, a.y, Math.atan2(b.y - a.y, b.x - a.x)]; }
  for (let i = 0; i < n - 1; i++) {
    if (time < t.a[i]) continue;
    const a = S[t.s[i]], b = S[t.s[i + 1]], h = Math.atan2(b.y - a.y, b.x - a.x);
    if (time <= t.d[i]) return [a.x, a.y, h];
    if (time < t.a[i + 1]) { const f = (time - t.d[i]) / Math.max(1, t.a[i + 1] - t.d[i]); return [a.x + (b.x - a.x) * f, a.y + (b.y - a.y) * f, h]; }
  }
  const a = S[t.s[n - 2]], b = S[t.s[n - 1]]; return [b.x, b.y, Math.atan2(b.y - a.y, b.x - a.x)];
}

// the time in [t0, t1] at which the trip is nearest the vessel, and how good a match that is (metres, plus a
// penalty when the vessel sails the other way: the clockwise and anticlockwise circular lines pass the same water)
function best(D, t, v, t0, t1, now) {
  const cost = (time) => {
    const q = posAt(D, t, time), dist = Math.hypot(q[0] - v.x, q[1] - v.y);
    let pen = 0;
    if (v.moving) { const hd = Math.PI / 2 - q[2], vb = v.bearing * Math.PI / 180; pen = 260 * (1 - Math.cos(vb - hd)) / 2; }
    return dist + pen + Math.abs(time - now) * 0.04;
  };
  let bt = NaN, bc = Infinity;
  for (let time = t0; time <= t1; time += 30) { const c = cost(time); if (c < bc) { bc = c; bt = time; } }
  for (let time = bt - 30; time <= bt + 30; time += 5) { const c = cost(time); if (c < bc) { bc = c; bt = time; } }
  return { t: bt, c: bc };
}

// ------------------------------------------------------------------ ACTV's GTFS-Realtime feed
function pb(b, p = 0, end = b.length) {
  const o = {
    more: () => p < end,
    varint() { let r = 0, s = 0; while (p < end) { const x = b[p++]; r += (x & 0x7f) * 2 ** s; if (x < 0x80) break; s += 7; } return r; },
    tag() { const t = o.varint(); return [Math.floor(t / 8), t & 7]; },
    len() { const n = o.varint(); return p + n > end ? end - p : n; },
    sub() { const n = o.len(); const s = pb(b, p, p + n); p += n; return s; },
    str() { const n = o.len(); const s = new TextDecoder().decode(b.subarray(p, p + n)); p += n; return s; },
    f32() { const v = new DataView(b.buffer, b.byteOffset + p, 4).getFloat32(0, true); p += 4; return v; },
    skip(w) { if (w === 0) o.varint(); else if (w === 1) p += 8; else if (w === 2) { const n = o.len(); p += n; } else if (w === 5) p += 4; else p = end; },
  };
  return o;
}
function vessels(bytes) {
  const out = [], f = pb(bytes);
  while (f.more()) {
    const [n, w] = f.tag();
    if (n !== 2 || w !== 2) { f.skip(w); continue; }
    const e = f.sub(); let id = "", veh = null;
    while (e.more()) { const [g, x] = e.tag(); if (g === 1 && x === 2) id = e.str(); else if (g === 4 && x === 2) veh = e.sub(); else e.skip(x); }
    if (!veh) continue;
    const v = { id, tripId: "", routeId: "", lat: NaN, lon: NaN, bearing: NaN, speed: -1, time: 0, status: -1, stopId: "", label: "" };
    while (veh.more()) {
      const [g, x] = veh.tag();
      if (g === 1 && x === 2) { const t = veh.sub(); while (t.more()) { const [h, y] = t.tag(); if (h === 1 && y === 2) v.tripId = t.str(); else if (h === 5 && y === 2) v.routeId = t.str(); else t.skip(y); } }
      else if (g === 2 && x === 2) { const q = veh.sub(); while (q.more()) { const [h, y] = q.tag(); if (h === 1 && y === 5) v.lat = q.f32(); else if (h === 2 && y === 5) v.lon = q.f32(); else if (h === 3 && y === 5) v.bearing = q.f32(); else if (h === 5 && y === 5) v.speed = q.f32(); else q.skip(y); } }
      else if (g === 4 && x === 0) v.status = veh.varint();
      else if (g === 5 && x === 0) v.time = veh.varint();
      else if (g === 7 && x === 2) v.stopId = veh.str();
      else if (g === 8 && x === 2) { const d = veh.sub(); while (d.more()) { const [h, y] = d.tag(); if ((h === 1 || h === 2) && y === 2) { const s = d.str(); if (h === 2 || !v.label) v.label = s; } else d.skip(y); } }
      else veh.skip(x);
    }
    if (!(v.lat > 45 && v.lat < 46)) continue;
    v.x = (v.lon - LON0) * KX; v.y = (v.lat - LAT0) * KY;
    v.moving = !isNaN(v.bearing) && v.speed > 1;
    out.push(v);
  }
  return out;
}

// ------------------------------------------------------------------ matching: timetable first
async function live() {
  const { ymd, secs: now } = romeNow();
  const unix = Math.floor(Date.now() / 1000);
  const [D, r] = await Promise.all([day(ymd), fetch(RT, { headers: { "User-Agent": "GTACTV-server/1.0" }, cf: { cacheTtl: 10 } })]);
  if (!r.ok) throw new Error("ACTV " + r.status);
  const vs = vessels(new Uint8Array(await r.arrayBuffer()));
  const active = D.trips.filter(t => now >= t.d[0] - 900 && now <= t.a[t.a.length - 1] + 1800);
  const taken = new Set(), used = new Set(), out = [];
  const delayOf = (t, v, bt) => {
    // alongside a stop of its trip: the timetable's own time there says how late it is
    if (v.status === 1 && v.stopId) {
      let k = -1, kd = Infinity;
      for (let i = 0; i < t.s.length; i++) if (D.stops[t.s[i]].id === v.stopId && Math.abs(t.d[i] - now) < kd) { kd = Math.abs(t.d[i] - now); k = i; }
      if (k >= 0) return now < t.a[k] ? now - t.a[k] : now <= t.d[k] ? 0 : now - t.d[k];
    }
    const age = v.time > 0 ? Math.min(120, Math.max(0, unix - v.time)) : 0;
    return Math.round(now - (bt + age));
  };
  const assign = (t, v, bt, how) => { taken.add(t); used.add(v); out.push([t.id, delayOf(t, v, bt), v.label || v.id, how]); };
  // 1. vessels that say which trip they sail, if that trip is really around there
  for (const v of vs) {
    const cands = (D.byId[v.tripId] || []).filter(t => active.includes(t));
    for (const t of cands) { const b = best(D, t, v, now - 1800, now + 600, now); if (b.c < 1500 && !taken.has(t)) { assign(t, v, b.t, "trip"); break; } }
  }
  // 2. the rest: every plausible (vessel, trip) pair - same line when ACTV gives one - best first, one each
  const pairs = [];
  for (const v of vs) {
    if (used.has(v)) continue;
    const line = D.routes[v.routeId] || "";
    for (const t of active) {
      if (taken.has(t) || (line && t.line !== line)) continue;
      const q = posAt(D, t, now); if (Math.hypot(q[0] - v.x, q[1] - v.y) > 3000) continue;
      const b = best(D, t, v, now - 1800, now + 600, now);
      if (b.c < 700) pairs.push([b.c, v, t, b.t]);
    }
  }
  pairs.sort((a, b) => a[0] - b[0]);
  for (const [, v, t, bt] of pairs) if (!used.has(v) && !taken.has(t)) assign(t, v, bt, "time");
  return { t: unix, ymd, now, vessels: vs.length, matched: out.length, a: out };
}

// ------------------------------------------------------------------ the weather, shared
async function weather() {
  const om = "https://api.open-meteo.com/v1/forecast?latitude=45.4371&longitude=12.3326" +
    "&current=temperature_2m,weather_code,cloud_cover,wind_speed_10m,wind_direction_10m,wind_gusts_10m,precipitation,visibility,is_day" +
    "&timezone=Europe%2FRome";
  const ua = { headers: { "User-Agent": "GTACTV-server/1.0" } };
  const [a, b] = await Promise.allSettled([
    fetch(om, ua).then(r => r.ok ? r.json() : null),
    fetch("https://aviationweather.gov/api/data/metar?ids=LIPZ&format=json", ua).then(r => r.ok ? r.json() : null),
  ]);
  return { at: Date.now(), om: a.status === "fulfilled" ? a.value : null, metar: b.status === "fulfilled" ? b.value : null };
}
