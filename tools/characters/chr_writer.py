"""Writes the game's character file (.chr): a skinned, animated person, deflated like the .mesh files.

Layout (little endian, then zlib-deflated whole):
  "CHR1"  u16 version(2)
  f32 x3 bboxMin, f32 x3 bboxMax              (rest pose, metres, Z up, facing -Y)
  u16 nJoints;  per joint: str name, i16 parent, f32[16] rest model matrix (column major)
  u16 nParts;   per part:  u8 kind, u8 flags, str colorTex, str extraTex, str maskTex, f32[8] params (v1: 4),
                           u32 nVerts, u32 nIdx, verts (nVerts * 40 bytes), u16 or u32 indices
                vertex = pos f32x3, normal i8x4 (xyz, bulk 0..127), uv f32x2, joints u8x4, weights u8x4  -> 36 bytes
                (flags bit0: 32-bit indices, bit1: alpha test, bit2: alpha blend, bit3: double sided)
  u16 nClips;   per clip: str name, f32 fps, u16 frames, f32[frames * nJoints * 12] skin matrices (3x4 rows)
  u16 nMorphs;  per morph: str name, u8 part, i16[nVerts*3] position delta in 1/4 mm, i8[nVerts*3] normal delta*127
"""
import struct, zlib, numpy as np

KIND = dict(skin_face=1, skin_body=2, teeth=3, eye=4, lash=5, hair=6, top=7, bottom=8, shoes=9, outfit=10, rb_body=11, rb_head=12, rb_hair=13)
F_IDX32, F_ATEST, F_BLEND, F_2SIDED = 1, 2, 4, 8

def s(t): b = t.encode('utf-8'); return struct.pack('<H', len(b)) + b

def write(path, joints, parts, clips, morphs):
    out = bytearray(b'CHR1' + struct.pack('<H', 2))
    allp = np.concatenate([p['pos'] for p in parts])
    out += struct.pack('<6f', *allp.min(0), *allp.max(0))
    out += struct.pack('<H', len(joints))
    for j in joints:
        out += s(j['name']) + struct.pack('<h', j['parent']) + np.asarray(j['rest'], np.float32).T.reshape(16).astype('<f4').tobytes()
    out += struct.pack('<H', len(parts))
    for p in parts:
        n = len(p['pos']); idx = np.asarray(p['idx'], np.uint32)
        flags = p.get('flags', 0) | (F_IDX32 if n > 65535 else 0)
        out += struct.pack('<BB', KIND[p['kind']], flags) + s(p.get('tex', '')) + s(p.get('tex2', '')) + s(p.get('mask', ''))
        prm = list(p.get('params', ())) + [0.0] * 8
        out += struct.pack('<8f', *prm[:8])
        out += struct.pack('<II', n, len(idx))
        v = np.zeros(n, dtype=[('p', '<f4', 3), ('n', 'i1', 4), ('uv', '<f4', 2), ('j', 'u1', 4), ('w', 'u1', 4)])
        v['p'] = p['pos']
        nr = p['nrm'] / np.maximum(1e-8, np.linalg.norm(p['nrm'], axis=1, keepdims=True))
        v['n'][:, :3] = np.clip(np.round(nr * 127), -127, 127)
        v['n'][:, 3] = np.clip(np.round(p.get('bulk', np.zeros(n)) * 127), 0, 127)
        v['uv'] = p['uv']; v['j'] = p['joints']
        w = np.asarray(p['weights'], np.float64); w = w / np.maximum(1e-8, w.sum(1, keepdims=True))
        wq = np.floor(w * 255 + 0.5).astype(np.int32)
        wq[np.arange(n), wq.argmax(1)] += 255 - wq.sum(1)          # the four bytes always add up to 255
        v['w'] = np.clip(wq, 0, 255)
        out += v.tobytes()
        out += idx.astype('<u4' if flags & F_IDX32 else '<u2').tobytes()
    out += struct.pack('<H', len(clips))
    for c in clips:
        m = np.asarray(c['mats'], np.float32)                      # frames, joints, 3, 4
        out += s(c['name']) + struct.pack('<fH', c['fps'], m.shape[0]) + m.astype('<f4').tobytes()
    out += struct.pack('<H', len(morphs))
    for mo in morphs:
        d = np.clip(np.round(np.asarray(mo['dpos']) * 4000), -32767, 32767).astype('<i2')
        dn = np.clip(np.round(np.asarray(mo['dnrm']) * 127), -127, 127).astype('i1')
        out += s(mo['name']) + struct.pack('<B', mo['part']) + d.tobytes() + dn.tobytes()
    open(path, 'wb').write(zlib.compress(bytes(out), 9))
    return len(out)
