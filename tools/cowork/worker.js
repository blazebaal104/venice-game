// Venice co-working room (Cloudflare Worker + Durable Object) and Claude's MCP server.
//
//   /room/<room>/ws?key=..&name=..&role=user   the map editors (WebSocket): poses, edits, Claude's requests
//   /room/<room>/approved                       the approved draft, plain text (the game's build job reads it)
//   /mcp/<secret>                               MCP (Streamable HTTP, JSON responses) for Claude: its tools are
//                                               answered by the room, most of them by an editor that is online
//
// No template literals in this file (it is deployed embedded in another script).

const SERVER_NAME = "venice-map-editor";
const PALETTE = [[0.25, 0.6, 1.0], [0.3, 0.85, 0.6], [0.75, 0.45, 1.0], [1.0, 0.45, 0.7], [0.95, 0.85, 0.3], [0.4, 0.9, 0.95]];
const CLAUDE_COLOUR = [0.85, 0.47, 0.34];

export default {
  async fetch(req, env) {
    const url = new URL(req.url);
    const parts = url.pathname.split("/").filter(Boolean);
    const cors = { "Access-Control-Allow-Origin": "*" };
    if (parts[0] === "room" && parts.length >= 3) {
      const stub = env.ROOM.get(env.ROOM.idFromName(parts[1]));
      if (parts[2] === "ws") {
        if (url.searchParams.get("key") !== env.ROOM_KEY) return new Response("wrong room key", { status: 403 });
        return stub.fetch(req);
      }
      if (parts[2] === "approved") return stub.fetch(new Request("https://room/approved"));
      return new Response("not found", { status: 404 });
    }
    if (parts[0] === "mcp") {
      if (parts[1] !== env.MCP_SECRET) return new Response("not found", { status: 404 });
      if (req.method === "OPTIONS") return new Response(null, { headers: { ...cors, "Access-Control-Allow-Headers": "*", "Access-Control-Allow-Methods": "POST, GET, OPTIONS" } });
      if (req.method !== "POST") return new Response("MCP endpoint: POST JSON-RPC here", { status: 405, headers: { Allow: "POST" } });
      const room = url.searchParams.get("room") || "venice";
      const stub = env.ROOM.get(env.ROOM.idFromName(room));
      return stub.fetch(new Request("https://room/mcp", { method: "POST", body: await req.text(), headers: { "content-type": "application/json" } }));
    }
    if (url.pathname === "/" || url.pathname === "") return new Response("Venice map editor room server", { headers: cors });
    return new Response("not found", { status: 404 });
  },
};

// ---------------------------------------------------------------------------------------------- the room
export class Room {
  constructor(state, env) {
    this.state = state; this.env = env;
    this.peers = new Map();        // id -> { ws, name, role, colour, pose, sel, active, joined }
    this.pending = new Map();      // rpc id -> { resolve, timer }
    this.edits = null;             // Map id -> line
    this.claude = null;            // pose [x y z yaw pitch]
    this.approved = null;          // { text, at, by, count }
    this.seq = 1;
  }

  async load() {
    if (this.edits) return;
    const saved = await this.state.storage.get(["edits", "claude", "approved"]);
    this.edits = new Map(Object.entries(saved.get("edits") || {}));
    this.claude = saved.get("claude") || null;
    this.approved = saved.get("approved") || null;
  }
  editsText() {
    let s = "# Venice map edits (map editor). id|del|dx|dy|dz|rot|sx|sy|sz|from|props\n";
    for (const line of this.edits.values()) s += line + "\n";
    return s;
  }
  async saveEdits() { await this.state.storage.put("edits", Object.fromEntries(this.edits)); }
  approvedInfo() { return this.approved ? (this.approved.count + " changes, by " + this.approved.by + ", " + this.approved.at) : ""; }

  async fetch(req) {
    await this.load();
    const url = new URL(req.url);
    if (url.pathname.endsWith("/ws")) return this.join(url);
    if (url.pathname === "/approved") return new Response(this.approved ? this.approved.text : "", { headers: { "content-type": "text/plain; charset=utf-8", "x-approved-at": this.approved ? this.approved.at : "" } });
    if (url.pathname === "/mcp") return this.mcp(await req.json().catch(() => null));
    return new Response("not found", { status: 404 });
  }

  // ------------------------------------------------------------------ editors
  join(url) {
    const pair = new WebSocketPair();
    const ws = pair[1];
    ws.accept();
    const id = "p" + (this.seq++);
    const users = [...this.peers.values()].filter(p => p.role === "user").length;
    const me = { ws, name: (url.searchParams.get("name") || "Someone").slice(0, 32), role: "user", colour: PALETTE[users % PALETTE.length], pose: null, sel: null, active: Date.now(), joined: Date.now() };
    this.peers.set(id, me);
    const others = [];
    for (const [pid, p] of this.peers) if (pid !== id) others.push(this.peerMsg(pid, p));
    this.send(me, { t: "welcome", you: id, state: { edits: this.editsText(), claude: this.claude, approved: this.approvedInfo() }, peers: others });
    this.broadcast(this.peerMsg(id, me), id);
    ws.addEventListener("message", (ev) => this.onMessage(id, ev.data));
    const bye = () => { if (this.peers.delete(id)) this.broadcast({ t: "left", id }, id); };
    ws.addEventListener("close", bye); ws.addEventListener("error", bye);
    return new Response(null, { status: 101, webSocket: pair[0] });
  }
  peerMsg(id, p) { return { t: "peer", id, name: p.name, role: p.role, colour: p.colour, pose: p.pose, sel: p.sel }; }
  send(p, o) { try { p.ws.send(JSON.stringify(o)); } catch (e) { } }
  broadcast(o, except) { const s = JSON.stringify(o); for (const [id, p] of this.peers) if (id !== except) { try { p.ws.send(s); } catch (e) { } } }

  async onMessage(id, data) {
    const me = this.peers.get(id); if (!me) return;
    let m; try { m = JSON.parse(data); } catch (e) { return; }
    switch (m.t) {
      case "pose": {
        const moved = !me.pose || !m.pose || m.pose.some((v, i) => Math.abs(v - me.pose[i]) > 0.01);
        me.pose = m.pose; me.sel = m.sel || null;
        if (moved) me.active = Date.now();
        this.broadcast(this.peerMsg(id, me), id);
        break;
      }
      case "edit": {
        me.active = Date.now();
        if (m.line) { const key = m.line.split("|")[0]; this.edits.set(key, m.line); }
        else if (m.remove) this.edits.delete(m.remove);
        await this.saveEdits();
        this.broadcast({ t: "edit", line: m.line || "", remove: m.remove || "", from: id, by: me.name, what: m.what || "" }, id);
        break;
      }
      case "claude_pose": this.claude = m.pose; await this.state.storage.put("claude", this.claude); this.broadcast({ t: "claude_pose", pose: m.pose }, id); break;
      case "point": this.broadcast({ t: "point", ids: m.ids || [], by: m.by || me.name }, id); break;
      case "approve": {
        this.approved = { text: this.editsText(), at: new Date().toISOString(), by: m.by || me.name, count: this.edits.size };
        await this.state.storage.put("approved", this.approved);
        this.broadcast({ t: "approved", info: this.approvedInfo() });
        break;
      }
      case "rpc_result": {
        const w = this.pending.get(m.id);
        if (w) { clearTimeout(w.timer); this.pending.delete(m.id); w.resolve(m.content || []); }
        break;
      }
    }
  }

  /** the editor that answers Claude: the user who moved most recently */
  host() {
    let best = null;
    for (const p of this.peers.values()) if (p.role === "user" && (!best || p.active > best.active)) best = p;
    return best;
  }
  rpc(method, params, timeoutMs) {
    const h = this.host();
    if (!h) return Promise.resolve([{ type: "text", text: "No map editor is open in the room right now, so I can't see or change the city. Ask the person to open the Venice Map Editor (and join the room)." }]);
    const id = "r" + (this.seq++);
    return new Promise((resolve) => {
      const timer = setTimeout(() => { this.pending.delete(id); resolve([{ type: "text", text: "The editor didn't answer in time (it may be loading or busy). Try again." }]); }, timeoutMs || 25000);
      this.pending.set(id, { resolve, timer });
      this.send(h, { t: "rpc", id, method, params: params || {} });
    });
  }

  // ------------------------------------------------------------------ MCP
  async mcp(msg) {
    const headers = { "content-type": "application/json", "Access-Control-Allow-Origin": "*" };
    if (!msg) return new Response(JSON.stringify({ jsonrpc: "2.0", id: null, error: { code: -32700, message: "parse error" } }), { status: 400, headers });
    if (Array.isArray(msg)) {
      const out = [];
      for (const one of msg) { const r = await this.mcpOne(one); if (r) out.push(r); }
      return out.length ? new Response(JSON.stringify(out), { headers }) : new Response(null, { status: 202, headers });
    }
    const r = await this.mcpOne(msg);
    return r ? new Response(JSON.stringify(r), { headers }) : new Response(null, { status: 202, headers });
  }

  async mcpOne(m) {
    if (m.id === undefined || m.id === null) return null;       // notifications
    const ok = (result) => ({ jsonrpc: "2.0", id: m.id, result });
    switch (m.method) {
      case "initialize":
        return ok({
          protocolVersion: (m.params && m.params.protocolVersion) || "2025-03-26",
          capabilities: { tools: { listChanged: false } },
          serverInfo: { name: SERVER_NAME, version: "1.0.0" },
          instructions: INSTRUCTIONS,
        });
      case "ping": return ok({});
      case "tools/list": return ok({ tools: TOOLS });
      case "tools/call": {
        const name = m.params && m.params.name; const a = (m.params && m.params.arguments) || {};
        try { return ok({ content: await this.call(name, a) }); }
        catch (e) { return ok({ content: [{ type: "text", text: "Failed: " + e.message }], isError: true }); }
      }
      default: return { jsonrpc: "2.0", id: m.id, error: { code: -32601, message: "unknown method " + m.method } };
    }
  }

  async call(name, a) {
    switch (name) {
      case "room_status": {
        const now = Date.now();
        let s = "";
        const users = [...this.peers.entries()].filter(([, p]) => p.role === "user");
        if (!users.length) s += "Nobody is in the room (no map editor open).\n";
        for (const [id, p] of users) {
          s += "- " + p.name + (p === this.host() ? " (answers your requests)" : "") + ": ";
          if (p.pose) s += "at (" + Math.round(p.pose[0]) + ", " + Math.round(p.pose[1]) + "), " + Math.round(p.pose[2]) + " m up, facing " + compass(p.pose[3]) + (p.sel ? ", has selected " + p.sel : "") + ", last moved " + Math.round((now - p.active) / 1000) + " s ago\n";
          else s += "just joined\n";
        }
        s += "Claude's head: " + (this.claude ? "(" + Math.round(this.claude[0]) + ", " + Math.round(this.claude[1]) + "), " + Math.round(this.claude[2]) + " m up" : "not placed yet") + "\n";
        s += "Draft: " + this.edits.size + " changed objects. Last approved for the game: " + (this.approvedInfo() || "never") + ".";
        return [{ type: "text", text: s }];
      }
      case "view": return this.rpc("view", { who: a.who || "user", image: a.image !== false, width: a.width || 1100, limit: a.limit || 14 }, 30000);
      case "pick_in_view": return this.rpc("pick", { who: a.who || "user", x: a.x, y: a.y });
      case "find_objects": return this.rpc("find", a);
      case "get_object": return this.rpc("object", { id: a.id });
      case "edit_object": return this.rpc("edit", a);
      case "move_claude": return this.rpc("goto", a);
      case "highlight": return this.rpc("point", { ids: a.ids || [] });
      case "say": {
        const text = String(a.text || "").slice(0, 200);
        this.broadcast({ t: "say", text });
        return [{ type: "text", text: "Shown over Claude's head: \"" + text + "\"" }];
      }
      case "set_layers": return this.rpc("layers", a);
      case "draft": return this.rpc("draft", {});
      case "undo": return this.rpc("undo", {});
      case "redo": return this.rpc("redo", {});
      default: return [{ type: "text", text: "Unknown tool " + name }];
    }
  }
}

function compass(yaw) {
  const d = (((90 - yaw * 180 / Math.PI) % 360) + 360) % 360;
  const n = ["north", "north-east", "east", "south-east", "south", "south-west", "west", "north-west"];
  return n[Math.floor((d + 22.5) / 45) % 8];
}

const INSTRUCTIONS = "You are co-working on the 3D map of Venice for a boat game, inside the Venice Map Editor, together with the person (they live in Venice and know it in detail). " +
  "They fly a drone camera; you have an orange head they can see. When they say 'this bridge' or 'that building on the left', call view (it shows what they see, with a cross in the middle, and lists the objects in view with ids) - " +
  "the middle of their view is usually what they mean; use pick_in_view for 'on the left/right'. Move your head to what you work on (move_claude with the id) so they see where you are, and highlight objects to confirm before big changes. " +
  "Edits go into a shared draft; they only reach the game when the person presses Approve in the editor. Coordinates are metres: x east, y north, z up. Map ids: b:=building, p:=point (bricola, lamp, tree...), br:=bridge line, pi:=pier, pp:=pontoon area, lm:=landmark, hb:=hand-built bridge, st:=ACTV pontoon, mb:=moored boat (set {variant: number} to change its model), ss:=stop or canopy put up in the editor (built from props: build, floating, len, width, height, roof, fascia, cabin, posts, deck, booth, railing; duplicate an ACTV stop to put one up), n:=copy.";

const WHO = { type: "string", description: "whose eyes: 'user' (the person at the editor, default), 'claude', or a participant's name" };
const TOOLS = [
  { name: "room_status", description: "Who is in the co-working room, where each person is and what they selected, where Claude's head is, the draft size and the last approval.", inputSchema: { type: "object", properties: {} } },
  { name: "view", description: "See through someone's eyes: their position and heading, the object in the middle of their view, other objects in view with their screen position (left/centre/right, top/middle/bottom), and a picture of the view (an orange cross marks the middle). Use it whenever they refer to 'this', 'here', 'that one'.", inputSchema: { type: "object", properties: { who: WHO, image: { type: "boolean", description: "include the picture (default true)" }, limit: { type: "integer", description: "how many visible objects to list (default 14)" } } } },
  { name: "pick_in_view", description: "Which object is at a point of someone's view, as fractions of the picture (x 0 left .. 1 right, y 0 top .. 1 bottom), e.g. x 0.2 y 0.5 for 'the one on the left'.", inputSchema: { type: "object", properties: { who: WHO, x: { type: "number" }, y: { type: "number" } }, required: ["x", "y"] } },
  { name: "find_objects", description: "Find objects near a point (x, y metres), near an object (near_id) or near someone (who), optionally of a type (building, bridge, landmark, pontoon, pier, tree, street lamp, bricola, moored boat, Buildings/Bridges/Landmarks/Pontoons/Points/Piers/Boats) or with a name containing some text. Only the area around the editor's camera is loaded.", inputSchema: { type: "object", properties: { x: { type: "number" }, y: { type: "number" }, near_id: { type: "string" }, who: WHO, radius: { type: "number", description: "metres (default 120)" }, type: { type: "string" }, name: { type: "string" }, limit: { type: "integer" } } } },
  { name: "get_object", description: "Everything about one object: type, size, position, its edit in the draft, what it collides with, how much of it stands over water, what can be changed.", inputSchema: { type: "object", properties: { id: { type: "string" } }, required: ["id"] } },
  { name: "edit_object", description: "Change an object in the shared draft (everyone sees it at once). op: move_by (dx, dy, dz metres; x east, y north, z up), move_to (x, y), rotate_by (degrees, counter-clockwise seen from above), scale_by (along, across, height factors), set (props: {height: '18'} / {kind: '3'} / {seed: '123'} / {style: '1'} (0 house, 1 gothic, 2 renaissance, 3 baroque, 4 19th c.) / {wall: '2'} (0 plaster, 1 peeling, 2 brick, 3 stone) / {roof: '2'} (0 hipped, 1 gabled, 2 flat) for buildings - seed gives a new facade look; {width: '3'} / {steps: '1'} for bridges and piers; {extend: '4'} (metres added to a pier's end) / {sections: '6:0,4:90'} (new pier pieces, length:turn degrees) for piers; {variant: '12'} for moored boats), delete, restore (back to the original), duplicate (offset metres).", inputSchema: { type: "object", properties: { id: { type: "string" }, op: { type: "string", enum: ["move_by", "move_to", "rotate_by", "scale_by", "set", "delete", "restore", "duplicate"] }, dx: { type: "number" }, dy: { type: "number" }, dz: { type: "number" }, x: { type: "number" }, y: { type: "number" }, degrees: { type: "number" }, along: { type: "number" }, across: { type: "number" }, height: { type: "number" }, props: { type: "object" }, offset: { type: "number" } }, required: ["id", "op"] } },
  { name: "move_claude", description: "Fly Claude's orange head (everyone sees it): to look at an object (id), next to a participant looking the same way (follow: name or 'user'), or to a pose (x, y, z metres; heading degrees: 0 north, 90 east; pitch degrees, negative looks down).", inputSchema: { type: "object", properties: { id: { type: "string" }, follow: { type: "string" }, x: { type: "number" }, y: { type: "number" }, z: { type: "number" }, heading: { type: "number" }, pitch: { type: "number" } } } },
  { name: "highlight", description: "Highlight objects in orange for everyone (to show what you mean or are about to change). Empty list clears.", inputSchema: { type: "object", properties: { ids: { type: "array", items: { type: "string" } } }, required: ["ids"] } },
  { name: "say", description: "Show a short caption over Claude's head in the editor (for when the person isn't looking at the chat).", inputSchema: { type: "object", properties: { text: { type: "string" } }, required: ["text"] } },
  { name: "set_layers", description: "Switch what the host editor draws. set: {sky, ground, buildings, details, vegetation, landmarks, bridges, pontoons, waterbuses, moored, water, textures, fog: true/false}; overlay: None | Categories | Building kind | Building height | Edited objects | Land / water; hour: 0-24.", inputSchema: { type: "object", properties: { set: { type: "object" }, overlay: { type: "string" }, hour: { type: "number" } } } },
  { name: "draft", description: "The changes in the shared draft and the latest actions.", inputSchema: { type: "object", properties: {} } },
  { name: "undo", description: "Undo the last change made in the host editor.", inputSchema: { type: "object", properties: {} } },
  { name: "redo", description: "Redo the last undone change.", inputSchema: { type: "object", properties: {} } },
];
