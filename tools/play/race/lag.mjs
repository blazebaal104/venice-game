// A bad line between a client and a room: everything comes later, by a different amount each time, in order. node lag.mjs PORT TO MS JITTER
import net from "node:net";
const [port, to, ms, jit] = process.argv.slice(2).map(Number);
function late(a, b) {
  const q = []; let at = 0, timer = null;
  const go = () => { timer = null; const t = Date.now(); while (q.length && q[0].at <= t) { const e = q.shift(); if (e.d) b.write(e.d); else b.end(); } if (q.length) timer = setTimeout(go, Math.max(1, q[0].at - t)); };
  const add = (d) => { at = Math.max(at, Date.now() + ms + Math.random() * jit); q.push({ at, d }); if (!timer) timer = setTimeout(go, Math.max(1, q[0].at - Date.now())); };
  a.on("data", add); a.on("end", () => add(null)); a.on("error", () => b.destroy());
}
net.createServer((c) => { const s = net.connect(to, "127.0.0.1"); s.setNoDelay(true); c.setNoDelay(true); late(c, s); late(s, c); }).listen(port, "127.0.0.1");
