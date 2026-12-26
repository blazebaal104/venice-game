// The boats one can own as the others see them in a race: assets/race/<id>.mesh (near, about 9,000 triangles) and <id>_far.mesh (about 1,500), out of the
// full models the dealer shows (15,000 to 60,000 each: eight of those on a grid are too many for a small phone). Motor(s) on the transom, the glass with it,
// in the boat's own frame: x to the bow, 0 at the middle of the hull, metres, water at z 0.
//   npm i meshoptimizer; node tools/race/rivals.mjs [node_modules]
import fs from "node:fs"; import zlib from "node:zlib"; import path from "node:path"; import { pathToFileURL } from "node:url";
const mod = process.argv[2] || "node_modules"; const { MeshoptSimplifier: S } = await import(pathToFileURL(path.resolve(mod, "meshoptimizer/index.js"))); await S.ready;
const A = "app/src/main/assets/", F = 12;
function read(f) { const b = zlib.inflateSync(fs.readFileSync(A + f)), n = b.readInt32BE(0), o = new Float32Array(n * F); for (let i = 0; i < o.length; i++) o[i] = b.readFloatBE(4 + i * 4); return o; }
function write(f, d) { const b = Buffer.alloc(4 + d.length * 4); b.writeInt32BE(d.length / F, 0); for (let i = 0; i < d.length; i++) b.writeFloatBE(d[i], 4 + i * 4); fs.writeFileSync(A + f, zlib.deflateSync(b, { level: 9 })); }
const SCALE = +process.env.SCALE, KX = +process.env.KX, KY = +process.env.KY, EK = +process.env.EK, CX = +process.env.CX;
const boats = { topetta: ["topetta", 1, 25], cofano: ["cofano520", 1, 70], topa: ["topa", 1, 40], montauk: ["montauk170", 1, 115], selemar: ["selemar570", 1, 115], barchino: ["barchino", 1, 115], adriatic: ["adriatic195", 1, 150], shadow: ["shadow19", 1, 175], asmarine: ["asmarine580", 1, 150], keylargo: ["keylargo27", 2, 500], albatro: ["albatro28race", 2, 800] };
const cat = (l) => { let n = 0; for (const x of l) n += x.length; const o = new Float32Array(n); let k = 0; for (const x of l) { o.set(x, k); k += x.length; } return o; };
function starter() { const d = read("boat.mesh"); for (let i = 0; i < d.length; i += F) { const x = d[i], y = d[i + 1], e = x < 0.02 && (Math.abs(y) < 0.24 || (x < -0.02 && Math.abs(y) < 0.36)); if (e) { d[i] = -0.08 + (x + 0.08) * EK; d[i + 1] = y * EK; d[i + 2] = 0.55 + (d[i + 2] - 0.55) * EK; } else { if (x > 0) d[i] = x * KX; d[i + 1] = y * KY; } d[i] = (d[i] - CX) * SCALE; d[i + 1] *= SCALE; d[i + 2] *= SCALE; } return d; }
function own([mesh, n, hp]) {
  const d = read("dealer/boats/" + mesh + ".mesh"), g = fs.existsSync(A + "dealer/boats/" + mesh + "_glass.mesh") ? read("dealer/boats/" + mesh + "_glass.mesh") : new Float32Array(0), ob = read("dealer/outboard.mesh"); let lo = 1e9, hi = -1e9; for (let i = 0; i < d.length; i += F) { lo = Math.min(lo, d[i]); hi = Math.max(hi, d[i]); } let zt = 0.3; for (let i = 0; i < d.length; i += F) if (d[i] < lo + 0.15 && Math.abs(d[i + 1]) < 0.3) zt = Math.max(zt, d[i + 2]); zt = Math.min(zt, 1.1);
  const k = Math.min(1.25, Math.max(0.62, Math.cbrt(hp / n / 115))), parts = [d, g]; for (const y of n > 1 ? [-0.42, 0.42] : [0]) { const e = ob.slice(); for (let i = 0; i < e.length; i += F) { e[i] = e[i] * k + lo + 0.02; e[i + 1] = e[i + 1] * k + y; e[i + 2] = e[i + 2] * k + zt; } parts.push(e); }
  const o = cat(parts), c = (lo + hi) / 2; for (let i = 0; i < o.length; i += F) o[i] -= c; return o;
}
function simplify(d, tris, err, far) {
  // the same corner, the same vertex
  const ids = new Map(), v = [], ix = new Uint32Array(d.length / F); for (let i = 0; i < ix.length; i++) { let k = ""; for (let j = 0; j < F; j++) k += Math.round(d[i * F + j] * (j < 3 ? 2000 : j < 6 ? 12 : 200)) + ","; let n = ids.get(k); if (n === undefined) { n = v.length / F; ids.set(k, n); for (let j = 0; j < F; j++) v.push(d[i * F + j]); } ix[i] = n; }
  const V = new Float32Array(v), N = V.length / F, at = new Float32Array(N * 9); for (let i = 0; i < N; i++) for (let j = 0; j < 9; j++) at[i * 9 + j] = V[i * F + 3 + j];
  let keep = []; for (let i = 0; i < ix.length; i += 3) if (ix[i] !== ix[i + 1] && ix[i + 1] !== ix[i + 2] && ix[i] !== ix[i + 2]) keep.push(ix[i], ix[i + 1], ix[i + 2]); let cur = new Uint32Array(keep);
  const w = far ? [0.03, 0.03, 0.03, 0, 0, 0.1, 0.22, 0.22, 0.22] : [0.12, 0.12, 0.12, 0.02, 0.02, 0.6, 0.35, 0.35, 0.35]; let r = S.simplifyWithAttributes(cur, V, F, at, 9, w, null, tris * 3, err, far ? ["Permissive"] : ["Prune"])[0];
  const o = new Float32Array(r.length * F); for (let i = 0; i < r.length; i++) o.set(V.subarray(r[i] * F, r[i] * F + F), i * F); return o;
}
let all = 0; for (const [id, b] of [["starter", null], ...Object.entries(boats)]) { const d = b ? own(b) : starter(), n = simplify(d, 9000, 0.02), f = simplify(n, 1500, 0.5, true); write("race/" + id + ".mesh", n); write("race/" + id + "_far.mesh", f); const k = fs.statSync(A + "race/" + id + ".mesh").size + fs.statSync(A + "race/" + id + "_far.mesh").size; all += k; console.log(id.padEnd(10), d.length / 36, "->", n.length / 36, "/", f.length / 36, (k / 1024).toFixed(0) + " KB"); } console.log((all / 1024).toFixed(0) + " KB in all");
