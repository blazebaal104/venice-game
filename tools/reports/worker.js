// GTACTV reports server (Cloudflare Worker + D1 database "venice-reports", free plan).
//   POST /report   a crash, an abnormal exit or a performance test from a phone whose player agreed (app Reports.kt)
// Write-only: there is no way to read reports from the internet, they are read in the Cloudflare dashboard.
// No address or identity is stored. Limits: 16 KB each, 1000 a day in total, 90 days kept.
const MAX = 16384, PER_DAY = 1000, KINDS = ["crash", "exit", "bench"];
const str = (v, n) => String(v ?? "").slice(0, n);
const int = (v) => Number.isFinite(+v) ? Math.trunc(+v) : 0;
const say = (status, text) => new Response(text, { status });

export default {
  async fetch(req, env) {
    if (new URL(req.url).pathname !== "/report") return say(404, "GTACTV reports");
    if (req.method !== "POST") return say(405, "POST only");
    if (int(req.headers.get("content-length")) > MAX) return say(413, "too big");
    const text = await req.text();
    if (text.length > MAX) return say(413, "too big");
    let r; try { r = JSON.parse(text); } catch { return say(400, "not JSON"); }
    if (!r || typeof r !== "object" || !KINDS.includes(r.kind) || !r.title || !r.model) return say(400, "not a report");
    const now = new Date().toISOString(), day = now.slice(0, 10);
    try {
      const q = await env.DB.prepare("INSERT INTO quota (day, n) VALUES (?1, 1) ON CONFLICT (day) DO UPDATE SET n = n + 1 RETURNING n").bind(day).first();
      if (q.n > PER_DAY) return say(429, "enough for today");
      if (q.n === 1) {
        const old = new Date(Date.now() - 90 * 864e5).toISOString();
        await env.DB.batch([env.DB.prepare("DELETE FROM reports WHERE last_at < ?1").bind(old), env.DB.prepare("DELETE FROM quota WHERE day < ?1").bind(old.slice(0, 10))]);
      }
      const title = str(r.title, 200), mode = str(r.mode, 10);
      let bench = null;
      if (r.kind === "bench") {
        try { const parsed = JSON.parse(r.body); if (parsed?.schema === 2) bench = parsed; } catch {}
        if (bench && (typeof r.body !== "string" || r.body.length > 12000 ||
            !Number.isFinite(bench.fps) || !Number.isFinite(bench.frames) || bench.frames <= 0))
          return say(400, "invalid benchmark");
      }
      // a performance test replaces the last one of that phone, build and graphics mode
      // Schema 2 retains each independent consenting run, with no persistent player ID.
      // Legacy clients retain the original one-row-per-model/build/mode behavior.
      const sig = r.kind === "bench" ? (bench ? "bench2:" + now + ":" + crypto.randomUUID() : "bench:" + mode) : r.kind + ":" + title;
      await env.DB.prepare("INSERT INTO reports (sig, build, model, kind, title, body, android, gpu, ram_mb, mode, first_at, last_at) " +
        "VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?11) " +
        "ON CONFLICT (sig, build, model) DO UPDATE SET n = n + 1, title = excluded.title, body = excluded.body, gpu = excluded.gpu, android = excluded.android, ram_mb = excluded.ram_mb, mode = excluded.mode, last_at = excluded.last_at")
        .bind(sig, int(r.build), str(r.model, 80), r.kind, title, str(r.body, bench ? 12000 : 8000), int(r.android), str(r.gpu, 80), int(r.ramMb), mode, now).run();
      return say(200, "ok");
    } catch (e) { console.error(e); return say(503, "try later"); }
  },
};
