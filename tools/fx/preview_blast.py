#!/usr/bin/env python3
"""Preview sheet for the blast VFX: composites the real atlas billboards with the same
timings/colours as Blast+BLAST_FS over a Venice-ish backdrop. Approximation of the game
(no HDR/bloom, flat hull chunks), but the puffs themselves are the shipped texture."""
import numpy as np
from PIL import Image, ImageDraw, ImageFilter
import os, math, random

ROOT = os.path.normpath(os.path.join(os.path.dirname(__file__), "..", ".."))
ATLAS = np.asarray(Image.open(os.path.join(ROOT, "app/src/main/assets/fx/blast_atlas.png")).convert("RGBA")).astype(np.float32) / 255
CELL = ATLAS.shape[0] // 4
W, H = 560, 420
rng = random.Random(7)

def backdrop():
    img = Image.new("RGB", (W, H))
    d = ImageDraw.Draw(img)
    for y in range(H):
        t = y / H
        if y < 250: c = tuple(int(a + (b - a) * (y / 250)) for a, b in zip((52, 74, 110), (196, 168, 140)))
        else: c = tuple(int(a + (b - a) * ((y - 250) / 170)) for a, b in zip((38, 74, 86), (16, 38, 48)))
        d.line([(0, y), (W, y)], fill=c)
    r = random.Random(3)
    x = -10
    while x < W:
        bw, bh = r.randint(46, 84), r.randint(70, 150)
        col = r.choice([(122, 84, 62), (140, 96, 66), (104, 74, 60), (150, 108, 76)])
        d.rectangle([x, 250 - bh, x + bw, 250], fill=col)
        for wy in range(250 - bh + 12, 240, 20):
            for wx in range(x + 8, x + bw - 8, 16):
                if r.random() < 0.75: d.rectangle([wx, wy, wx + 6, wy + 10], fill=(52, 44, 40))
        x += bw + r.randint(2, 8)
    img = img.filter(ImageFilter.GaussianBlur(1.6))
    d = ImageDraw.Draw(img, "RGBA")
    for _ in range(260):
        y = r.randint(254, H - 4); x = r.randint(0, W - 30)
        d.line([(x, y), (x + r.randint(8, 30), y)], fill=(200, 220, 225, r.randint(18, 60)))
    return np.asarray(img).astype(np.float32) / 255

def cell(i):
    return ATLAS[(i // 4) * CELL:(i // 4 + 1) * CELL, (i % 4) * CELL:(i % 4 + 1) * CELL]

def stamp(canvas, cx, cy, size, cell_i, rot, color_fn, alpha_mul, additive):
    tex = cell(cell_i)
    n = max(4, int(size))
    small = np.asarray(Image.fromarray((tex * 255).astype(np.uint8)).resize((n, n), Image.BILINEAR).rotate(math.degrees(rot), resample=Image.BILINEAR, expand=False)).astype(np.float32) / 255
    x0, y0 = int(cx - n / 2), int(cy - n / 2)
    x1, y1 = min(W, x0 + n), min(H, y0 + n)
    if x1 <= max(x0, 0) or y1 <= max(y0, 0): return
    sub = small[max(0, -y0):max(0, -y0) + (y1 - max(y0, 0)), max(0, -x0):max(0, -x0) + (x1 - max(x0, 0))]
    col, a = color_fn(sub)
    a = (a * alpha_mul)[..., None]
    region = canvas[max(y0, 0):y1, max(x0, 0):x1]
    if additive: region[:] = np.clip(region + col * a, 0, 1)
    else: region[:] = col * a + region * (1 - a)

def fire_col(heat, t):
    def f(tx):
        core = tx[..., 0] * heat * (0.92 - t * 0.42)
        c = np.zeros(tx.shape[:2] + (3,), np.float32)
        stops = [(0.0, (0.42, 0.03, 0.005)), (0.5, (1.0, 0.32, 0.03)), (1.0, (1.0, 0.82, 0.42)), (1.25, (1.0, 0.97, 0.88))]
        for (a0, c0), (a1, c1) in zip(stops, stops[1:]):
            m = np.clip((core - a0) / (a1 - a0), 0, 1)[..., None]
            base = np.array(c0, np.float32) if a0 == 0 else c
            c = np.where((core >= a0)[..., None], base * (1 - m) + np.array(c1, np.float32) * m, c)
        erode = t * t * 0.85
        shape = np.clip((tx[..., 3] * (0.35 + 0.85 * tx[..., 1]) - erode) / 0.45, 0, 1)
        return c * (0.5 + 0.65 * heat), shape * (0.3 + 0.32 * heat)
    return f

def smoke_col(dark, t):
    def f(tx):
        base = np.array([0.58, 0.59, 0.60]) * (1 - dark) + np.array([0.09, 0.09, 0.10]) * dark
        shade = (0.45 + 0.85 * tx[..., 2])[..., None]
        col = base * shade * 0.8
        col = col + np.array([1.0, 0.42, 0.12]) * max(0.0, 1 - t / 0.35) * (1 - tx[..., 2])[..., None] * 0.4
        erode = t * t * 0.85
        shape = np.clip((tx[..., 3] * (0.35 + 0.85 * tx[..., 1]) - erode) / 0.45, 0, 1)
        return col, shape * (0.35 + 0.65 * tx[..., 0])
    return f

class P:
    pass

def simulate():
    ps = []
    def add(x, y, z, vx, vy, vz, delay, life, s0, s1, heat, kind):
        p = P(); p.x, p.y, p.z, p.vx, p.vy, p.vz = x, y, z, vx, vy, vz
        p.age, p.life, p.s0, p.s1, p.heat, p.kind = -delay, life, s0, s1, heat, kind
        p.seed, p.rot, p.rv = rng.random(), rng.uniform(0, 6.28), rng.uniform(-0.5, 0.5)
        ps.append(p)
    for _ in range(6): add(rng.uniform(-.4,.4), rng.uniform(-.4,.4), rng.uniform(.2,.8), 0,0,rng.uniform(.5,1.5),0,rng.uniform(.28,.4),2.5,rng.uniform(8,11),1,0)
    for wave in range(2):
        for _ in range(46 if wave == 0 else 26):
            a = rng.uniform(0, 6.28); up = rng.uniform(.35, 1); k = math.sqrt(1-up*up); sp = rng.uniform(2.5,7)*(1 if wave==0 else .7)
            add(rng.uniform(-1,1), rng.uniform(-1,1), rng.uniform(0,1.2), math.cos(a)*k*sp, math.sin(a)*k*sp, up*sp+1.5, wave*.18+rng.uniform(0,.12), rng.uniform(2.2,3.6), rng.uniform(1.6,2.6), rng.uniform(5,8.5), rng.uniform(.85,1), 0)
    for i in range(58):
        late = i >= 46
        add(rng.uniform(-1.5,1.5), rng.uniform(-1.5,1.5), rng.uniform(1,3.5), rng.uniform(-.6,.6), rng.uniform(-.6,.6), rng.uniform(1.2,3.2),
            rng.uniform(2.5,4.5) if late else rng.uniform(.3,1.8), rng.uniform(7,10) if late else rng.uniform(5.5,9), rng.uniform(2.5,4), rng.uniform(9,14), .55 if late else .9, 1)
    for _ in range(30):
        a = rng.uniform(0,6.28); up = rng.uniform(.3,1); k = math.sqrt(1-up*up); sp = rng.uniform(5,14)
        add(0,0,.6, math.cos(a)*k*sp, math.sin(a)*k*sp, up*sp, rng.uniform(0,.1), rng.uniform(1,2.2), rng.uniform(.12,.22), .12, .7, 2)
    pieces = []
    for i in range(16):
        a = rng.uniform(0, 6.28); sp = rng.uniform(3, 10)
        pieces.append(dict(x=rng.uniform(-2,2), y=rng.uniform(-.8,.8), z=.6, vx=math.cos(a)*sp*.7, vy=math.sin(a)*sp*.4, vz=rng.uniform(5,14),
                           burn=rng.uniform(5,12) if rng.random() < .6 else 0, wet=False, t=0, ang=rng.uniform(0,6.28), w=rng.uniform(-6,6), s=rng.uniform(26,52)))
    return ps, pieces

def step(ps, pieces, dt):
    for p in list(ps):
        p.age += dt
        if p.age < 0: continue
        if p.age > p.life: ps.remove(p); continue
        if p.kind == 0:
            heat = p.heat * math.exp(-p.age * 1.15)
            p.vz += dt * (1.5 + 4 * heat); dr = math.exp(-dt*2.2); p.vx *= dr; p.vy *= dr; p.vz *= math.exp(-dt*.9)
        elif p.kind == 1:
            dr = math.exp(-dt*.7); p.vx = p.vx*dr + 2.5*.45*dt; p.vy = p.vy*dr + 1.2*.45*dt; p.vz = p.vz*math.exp(-dt*.35) + dt*.3
        else:
            p.vz -= 9.8*dt
            if p.z < 0: p.life = p.age
        p.x += p.vx*dt; p.y += p.vy*dt; p.z += p.vz*dt
    for pc in pieces:
        pc['t'] += dt
        if not pc['wet']:
            pc['vz'] -= 9.8*dt; pc['x'] += pc['vx']*dt; pc['y'] += pc['vy']*dt; pc['z'] += pc['vz']*dt; pc['ang'] += pc['w']*dt
            if pc['burn'] > 0 and rng.random() < dt*11:
                q = P(); q.x,q.y,q.z,q.vx,q.vy,q.vz,q.age,q.life,q.s0,q.s1,q.heat,q.kind = pc['x'],pc['y'],pc['z'],0,0,.5,0,rng.uniform(.5,.9),.5,rng.uniform(1.2,1.9),rng.uniform(.55,.8),0
                q.seed,q.rot,q.rv = rng.random(),rng.uniform(0,6.28),rng.uniform(-.5,.5); ps.append(q)
            if pc['z'] < 0:
                pc['wet'] = True; pc['vz'] = 0; pc['vx'] *= .35; pc['vy'] *= .35; pc['w'] *= .3
                if pc['burn'] > 0 and rng.random() < .4: pc['burn'] = 0
        else:
            pc['vx'] *= math.exp(-dt*1.2); pc['vy'] *= math.exp(-dt*1.2); pc['w'] *= math.exp(-dt*1.5)
            pc['x'] += pc['vx']*dt; pc['y'] += pc['vy']*dt; pc['ang'] += pc['w']*dt
            sink = max(0, pc['t']-10); pc['z'] = -.08 - sink*sink*.06 + .05*math.sin(pc['t']*1.7)
            if pc['burn'] > 0 and pc['z'] > -.55:
                pc['burn'] -= dt
                if rng.random() < dt*8*min(1, pc['burn']/2.5):
                    q = P(); q.x,q.y,q.z,q.vx,q.vy,q.vz,q.age,q.life,q.s0,q.s1,q.heat,q.kind = pc['x'],pc['y'],.18,0,0,.65,0,rng.uniform(.6,1.1),.45,rng.uniform(.9,1.6),rng.uniform(.5,.85),0
                    q.seed,q.rot,q.rv = rng.random(),rng.uniform(0,6.28),rng.uniform(-.5,.5); ps.append(q)
                if rng.random() < dt*5:
                    q = P(); q.x,q.y,q.z,q.vx,q.vy,q.vz,q.age,q.life,q.s0,q.s1,q.heat,q.kind = pc['x'],pc['y'],.7,0,0,.85,0,rng.uniform(3,5),.5,rng.uniform(2,3.2),.85,1
                    q.seed,q.rot,q.rv = rng.random(),rng.uniform(0,6.28),rng.uniform(-.5,.5); ps.append(q)

def render(ps, pieces, bg):
    canvas = bg.copy()
    # project: x right, z up, y depth (scale/offset), waterline y=250, 26 px per metre
    def proj(x, y, z):
        s = 26 * (1 - y * 0.012)
        return W/2 + x * s, 250 - z * s + y * 2.2, s
    # pieces (dark hull chunks with pale deck edge)
    img = Image.fromarray((canvas*255).astype(np.uint8)); d = ImageDraw.Draw(img, "RGBA")
    for pc in pieces:
        cx, cy, s = proj(pc['x'], pc['y'], max(pc['z'], -1.2))
        if pc['z'] < -1.4: continue
        wdt, hgt = pc['s'], pc['s'] * 0.34
        ca, sa = math.cos(pc['ang']), math.sin(pc['ang'])
        pts = [(cx + (dx*ca - dy*sa), cy + (dx*sa + dy*ca)) for dx, dy in [(-wdt/2,-hgt/2),(wdt/2,-hgt/3),(wdt/2.6,hgt/2),(-wdt/2.4,hgt/2)]]
        sink_a = 255 if pc['z'] > -0.4 else max(0, int(255 * (1 - (-pc['z']-0.4))))
        d.polygon(pts, fill=(38, 34, 36, sink_a), outline=(210, 205, 195, sink_a))
    canvas = np.asarray(img).astype(np.float32) / 255
    ordered = sorted([p for p in ps if p.age >= 0], key=lambda p: -p.y)
    for additive in (False, True):
        for p in ordered:
            t = min(1, p.age / p.life)
            heat = p.heat * math.exp(-p.age * 1.15) if p.kind == 0 else 0
            is_add = (p.kind == 2) or (p.kind == 0 and heat > 0.16)
            if is_add != additive: continue
            cx, cy, s = proj(p.x, p.y, p.z)
            size = (p.s0 + (p.s1 - p.s0) * (1 - math.exp(-p.age * 2.4))) * s * 1.35
            if p.kind == 0 and heat > 0.16:
                stamp(canvas, cx, cy, size, 8 + int(p.seed*3.99), p.rot + p.rv*p.age, fire_col(heat, t), 0.92*(1-t*t), True)
            elif p.kind == 2:
                stamp(canvas, cx, cy, max(3, size), 12 + int(p.seed*3.99), p.rot, fire_col(0.8*(1-0.7*t), t), 1-t*t, True)
            elif p.kind == 0:
                stamp(canvas, cx, cy, size, int(p.seed*7.99), p.rot + p.rv*p.age, smoke_col(0.92, t), 0.78*(1-t*t), False)
            else:
                stamp(canvas, cx, cy, size, int(p.seed*7.99), p.rot + p.rv*p.age, smoke_col(p.heat, t), 0.6*min(1,p.age*2)*(1-t)*(1-t*0.35), False)
    return Image.fromarray((np.clip(canvas,0,1)*255).astype(np.uint8))

def main():
    bg = backdrop()
    ps, pieces = simulate()
    times = [0.12, 0.45, 1.0, 2.2, 5.0, 9.0, 12.5, 15.0]
    frames = []; t = 0.0
    for target in times:
        while t < target:
            step(ps, pieces, 1/30); t += 1/30
        frames.append((target, render(ps, pieces, bg)))
    sheet = Image.new("RGB", (W*2, (H+26)*4), (10,10,12))
    d = ImageDraw.Draw(sheet)
    for i, (tt, fr) in enumerate(frames):
        x, y = (i % 2) * W, (i // 2) * (H + 26)
        sheet.paste(fr, (x, y)); d.text((x+10, y+H+5), f"t={tt:.2f}s", fill=(235,235,235))
    out = os.path.expanduser("~/workspace/your_files/remote-explosion-v2-sheet.png")
    os.makedirs(os.path.dirname(out), exist_ok=True)
    sheet.save(out); print(out)

if __name__ == "__main__":
    main()
