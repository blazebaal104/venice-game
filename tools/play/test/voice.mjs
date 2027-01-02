// Who hears whom (room.js PostRoom.mates, RoomCore.speak). node --experimental-default-type=module tools/play/test/voice.mjs
import { RoomCore, P, number } from "../room.js";
let t = 1000, ok = 0, bad = 0; const room = new RoomCore(() => t, {});
const is = (what, a, b) => { if (JSON.stringify(a) === JSON.stringify(b)) ok++; else { bad++; console.log("FAIL " + what + ": " + JSON.stringify(a) + " instead of " + JSON.stringify(b)); } };
const utf = (s) => { const b = Buffer.from(s); return Buffer.concat([Buffer.from([b.length >> 8, b.length & 255]), b]); };
function man(name, n, knows) {
  const m = { got: [], n: 0 }; const secret = Buffer.alloc(8, n); m.who = number(secret);
  m.id = room.join((b) => { if (b[0] === P.VOICE_OUT) m.got.push(b); }, () => { });
  room.message(m.id, new Uint8Array(Buffer.concat([Buffer.from([P.HELLO, 2]), utf(name), Buffer.from([knows]), knows & 4 ? Buffer.concat([secret, Buffer.alloc(8)]) : Buffer.alloc(0)])));
  m.put = (op, topic) => { const h = Buffer.alloc(6); h[0] = P.POST; h[1] = op; h.writeInt32BE(++m.n, 2); room.message(m.id, new Uint8Array(Buffer.concat([h, utf(topic), op === 2 ? Buffer.from([255, 255, 255, 255, 0, 6]) : Buffer.from([255, 255, 255, 255])]))); };
  m.say = (len) => { t += 1100; for (const q of all) q.got = []; room.message(m.id, new Uint8Array([P.VOICE, ...new Array(len).fill(7)])); return all.filter((q) => q.got.length).map((q) => q.name); };
  m.name = name; return m;
}
const all = []; for (const [n, k] of [["Anna", 21], ["Bepi", 21], ["Carlo", 21], ["Dario", 21], ["Vecchio", 5], ["Antico", 1]]) all.push(man(n, all.length + 1, k));
const [a, b, c, d, v] = all;
is("alone nobody hears", a.say(50), []);
a.put(2, "host/" + "a"); is("an empty boat", a.say(50), []);
b.put(2, "host/a/1"); c.put(2, "host/a/2"); is("the host to both", a.say(50), ["Bepi", "Carlo"]); is("a passenger", b.say(50), ["Anna", "Carlo"]); is("somebody else", d.say(50), []);
const g = (b.say(3), a.got[0]); is("his number first", new DataView(g.buffer, g.byteOffset).getInt32(1), b.who); is("the packet whole", [...g.subarray(5)], [7, 7, 7]);
is("1000 bytes", b.say(1000), ["Anna", "Carlo"]); is("too long", b.say(1001), []);
v.put(2, "host/a/3"); is("an older game aboard is sent nothing", a.say(9), ["Bepi", "Carlo"]);
d.put(2, "crew/x"); c.put(3, "host/a/2"); c.put(2, "crew/x/gunner"); d.put(2, "crew/x/at"); is("police", d.say(9), ["Carlo"]); is("who got off", a.say(9), ["Bepi"]); is("a colleague", c.say(9), ["Dario"]);
t += 1100; a.got = []; for (let i = 0; i < 200; i++) room.message(b.id, new Uint8Array([P.VOICE, 1])); is("seventy a second", a.got.length, 70);
room.message(b.id, new Uint8Array(Buffer.concat([Buffer.from([P.NAME]), utf("Bepi2")]))); is("and his other words still count", room.peers.get(b.id).name, "Bepi2");
room.leave(a.id); for (let i = 0; i < 10; i++) { t += 1000; for (const q of all) if (q !== a) room.peers.get(q.id).lastMsg = t; room.tick(); } is("the host gone, his boat too", b.say(9).includes("Anna"), false);
console.log(ok + " of " + (ok + bad)); process.exit(bad ? 1 : 0);
