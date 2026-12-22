"""Casting: five takes of a voice described in words (Qwen3-TTS, Apache 2.0); the one a recogniser understands best and whose pitch is the person's is kept. usage: cast2.py NAME OUT"""
import sys, json, os, time, re, difflib, numpy as np, soundfile as sf, torch, librosa
from qwen_tts import Qwen3TTSModel
from faster_whisper import WhisperModel
n, out = sys.argv[1:3]; c = json.load(open(os.path.dirname(os.path.abspath(__file__)) + '/cast2.json'))[n]; os.makedirs(out, exist_ok=True); torch.set_num_threads(os.cpu_count())
W = WhisperModel('small', device='cpu', compute_type='int8'); m = Qwen3TTSModel.from_pretrained("Qwen/Qwen3-TTS-12Hz-1.7B-VoiceDesign", device_map="cpu", dtype=torch.float32)
norm = lambda s: re.sub(r'[^a-zàèéìòù0-9]+', ' ', s.lower()).split(); res = []
for k in range(5):
    torch.manual_seed(100 + k); w, sr = m.generate_voice_design(text=c['ref'], language="Italian", instruct=c['what']); x = np.asarray(w[0], 'f4'); sf.write(f'{out}/{n}_t{k}.wav', x, sr)
    f0, v, _ = librosa.pyin(x, fmin=60, fmax=480, sr=sr, frame_length=2048); g = f0[v]; med = float(np.median(g)); st = 12 * np.log2(g / med); rng = float(np.percentile(st, 90) - np.percentile(st, 10))
    h = ' '.join(s.text for s in W.transcribe(librosa.resample(x, orig_sr=sr, target_sr=16000), language='it', beam_size=3)[0]); acc = difflib.SequenceMatcher(None, norm(c['ref']), norm(h), autojunk=False).ratio()
    lo, hi = c['f']; off = max(0, 12 * np.log2(lo / med), 12 * np.log2(med / hi)); score = acc * 10 - off - max(0, 3 - rng) - max(0, rng - 14) * .4
    res.append(dict(k=k, sec=round(len(x) / sr, 1), pitch=round(med), range=round(rng, 1), acc=round(acc, 2), score=round(float(score), 2), heard=h)); print(json.dumps(res[-1], ensure_ascii=False), flush=True)
b = max(res, key=lambda r: r['score']); os.replace(f"{out}/{n}_t{b['k']}.wav", f'{out}/{n}.wav'); json.dump(dict(best=b, all=res, text=c['ref']), open(f'{out}/{n}.json', 'w'), ensure_ascii=False, indent=1)
