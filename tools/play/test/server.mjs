// A plain Node WebSocket server around the room's rules (../room.js), for testing the game's client (NetSession)
// without Cloudflare. No packages: the handshake and the frames by hand. Usage: node server.mjs [port]
import http from "node:http";
import crypto from "node:crypto";
import { RoomCore, TICK_MS } from "../room.js";

const port = +(process.argv[2] || 8787);
const rooms = new Map(), list = new Map();
function room(name) {
  let r = rooms.get(name);
  if (!r) { const n = name; r = new RoomCore(() => Date.now(), { list: (o) => { if (o) list.set(n, o); else list.delete(n); } }); r.race.own = /^g-/.test(name); r.timer = setInterval(() => r.tick(), TICK_MS); rooms.set(name, r); }
  return r;
}
const srv = http.createServer((q, s) => {
  if (q.url.startsWith("/races")) return s.end(JSON.stringify([...list].filter((x) => !x[1].priv).map((x) => ({ room: x[0], ...x[1] }))));
  if (q.url.startsWith("/newrace")) return s.end(JSON.stringify({ room: "g-" + Math.random().toString(36).slice(2, 10) }));
  if (q.url.startsWith("/records") || q.url.startsWith("/friends")) return s.end("[]");
  s.end("GTACTV test rooms"); });
srv.on("upgrade", (req, sock) => {
  const m = /^\/room\/([a-z0-9-]+)\/ws/.exec(req.url || "");
  if (!m) { sock.destroy(); return; }
  const accept = crypto.createHash("sha1").update(req.headers["sec-websocket-key"] + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").digest("base64");
  sock.write("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: " + accept + "\r\n\r\n");
  sock.setNoDelay(true);
  const r = room(m[1]);
  const send = (b) => {
    const n = b.length; let h;
    if (n < 126) h = Buffer.from([0x82, n]);
    else if (n < 65536) { h = Buffer.alloc(4); h[0] = 0x82; h[1] = 126; h.writeUInt16BE(n, 2); }
    else { h = Buffer.alloc(10); h[0] = 0x82; h[1] = 127; h.writeBigUInt64BE(BigInt(n), 2); }
    if (!sock.destroyed) sock.write(Buffer.concat([h, Buffer.from(b)]));
  };
  const id = r.join(send, () => sock.end());
  let buf = Buffer.alloc(0);
  sock.on("data", (d) => {
    buf = Buffer.concat([buf, d]);
    while (buf.length >= 2) {
      const op = buf[0] & 15; let len = buf[1] & 127; let o = 2;
      if (len === 126) { if (buf.length < 4) return; len = buf.readUInt16BE(2); o = 4; }
      else if (len === 127) { if (buf.length < 10) return; len = Number(buf.readBigUInt64BE(2)); o = 10; }
      const masked = buf[1] & 128; if (buf.length < o + (masked ? 4 : 0) + len) return;
      const mask = masked ? buf.subarray(o, o + 4) : null; o += masked ? 4 : 0;
      const data = Buffer.from(buf.subarray(o, o + len)); buf = buf.subarray(o + len);
      if (mask) for (let i = 0; i < data.length; i++) data[i] ^= mask[i & 3];
      if (op === 8) { sock.end(); return; }
      if (op === 2 && id > 0) r.message(id, new Uint8Array(data));
    }
  });
  const gone = () => { if (id > 0) r.leave(id); };
  sock.on("close", gone); sock.on("error", gone);
});
srv.listen(port, () => console.log("test rooms on " + port));
