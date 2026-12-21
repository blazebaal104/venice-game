// node --experimental-sqlite tools/reports/test.mjs : the worker against a real SQLite database
import { DatabaseSync } from "node:sqlite"; import { readFileSync } from "node:fs"; import assert from "node:assert";
import w from "./worker.js";
const db = new DatabaseSync(":memory:"); db.exec(readFileSync(new URL("./schema.sql", import.meta.url), "utf8"));
const prepare = (q) => ({ a: {}, bind(...v) { v.forEach((x, i) => this.a["?" + (i + 1)] = x); return this; }, async first() { return db.prepare(q).get(this.a); }, async run() { return db.prepare(q).run(this.a); } });
const env = { DB: { prepare, async batch(l) { for (const s of l) await s.run(); } } };
const post = async (b, m = "POST", p = "/report") => (await w.fetch(new Request("https://x" + p, { method: m, body: m === "POST" ? (typeof b === "string" ? b : JSON.stringify(b)) : undefined }), env)).status;
const c = { kind: "crash", title: "NullPointerException at Boat.kt:10", body: "stack", build: 90, model: "motorola moto g14", android: 34, gpu: "Mali-G57", ramMb: 3700, mode: "simple" };
assert.equal(await post(c), 200); assert.equal(await post(c), 200);
assert.equal(db.prepare("SELECT n FROM reports").get().n, 2, "the same crash counts up");
assert.equal(await post({ ...c, build: 91 }), 200);
assert.equal(db.prepare("SELECT count(*) c FROM reports").get().c, 2, "a new build is a new row");
for (const t of ["31 fps", "35 fps"]) assert.equal(await post({ ...c, kind: "bench", title: t }), 200);
assert.equal(db.prepare("SELECT title FROM reports WHERE kind='bench'").get().title, "35 fps");
const b2={...c,kind:"bench",title:"60 fps",body:JSON.stringify({schema:2,frames:3600,fps:60,quality:1,p99Ms:17})};
assert.equal(await post(b2),200); assert.equal(await post(b2),200);
assert.equal(db.prepare("SELECT count(*) c FROM reports WHERE sig LIKE 'bench2:%'").get().c,2);
assert.equal(await post({...b2,body:JSON.stringify({schema:2,frames:0,fps:0})}),400);

assert.equal(await post("{nope"), 400); assert.equal(await post("null"), 400); assert.equal(await post({ kind: "x" }), 400);
assert.equal(await post({ ...c, body: "x".repeat(20000) }), 413);
assert.equal(await post(null, "GET"), 405); assert.equal(await post(c, "POST", "/"), 404);
assert.equal(await post({ ...c, title: "'); DROP TABLE reports;--", model: { a: 1 } }), 200);
db.exec("UPDATE quota SET n = 1000"); assert.equal(await post(c), 429);
console.log("reports server: all ok");
