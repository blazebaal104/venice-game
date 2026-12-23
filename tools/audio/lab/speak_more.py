"""Speaks a share of the script. Every take is listened to by a recogniser; what it can't make out, or what comes out too long or too short, is spoken again. usage: speak.py SHARD OF VOICESDIR OUT"""
import sys, json, os, time, re, difflib, glob, subprocess, numpy as np, soundfile as sf, torch, librosa
from qwen_tts import Qwen3TTSModel
from faster_whisper import WhisperModel
i, of, vd, out = int(sys.argv[1]), int(sys.argv[2]), sys.argv[3], sys.argv[4]; os.makedirs(out, exist_ok=True); torch.set_num_threads(os.cpu_count()); here = os.path.dirname(os.path.abspath(__file__))
I = json.load(open(here + '/items_new.json')); n = len(I); I = I[n * i // of:n * (i + 1) // of]
have = {os.path.splitext(os.path.basename(f))[0] for f in glob.glob(vd + '/takes/**/*.opus', recursive=True)}; I = [x for x in I if x['id'] not in have]
cast = json.load(open(here + '/cast.json')); REF = {'marta': 'voce-marta/marta_ref0.wav', 'nicola': 'voce-nicola/nicola_ref0.wav', 'tu': 'voce-tu/tu_ref0.wav', 'falco': 'voce-falco/falco_ref0.wav', 'signora': 'voce-signora/signora_ref0.wav'}
def ref(v): return (f'{vd}/{REF[v]}', cast[v]['ref']) if v in REF else (f'{vd}/cast/{v}.wav', json.load(open(f'{vd}/cast/{v}.json'))['text'])
LA = {'it': 'Italian', 'en': 'English', 'fr': 'French', 'de': 'German', 'es': 'Spanish'}; norm = lambda s: re.sub(r'[^a-zàâçèéêëìíîïñòóôöùúûüœß0-9]+', '', s.lower())
W = WhisperModel('small', device='cpu', compute_type='int8'); m = Qwen3TTSModel.from_pretrained("Qwen/Qwen3-TTS-12Hz-1.7B-Base", device_map="cpu", dtype=torch.float32); P = {}; log = []; t0 = time.time()
for q, it in enumerate(I):
    if time.time() - t0 > 5 * 3600: break
    v = it['v']; best = None
    if v not in P: a, t = ref(v); P[v] = m.create_voice_clone_prompt(ref_audio=a, ref_text=t)
    for k in range(4):
        torch.manual_seed(1000 * k + 7)
        w, sr = m.generate_voice_clone(text=it['t'], language=LA[it['l']], voice_clone_prompt=P[v], max_new_tokens=int(60 + len(it['t']) * 2.2)); x = np.asarray(w[0], 'f4')
        z = np.where(np.abs(x) > .02 * max(.2, np.abs(x).max()))[0]
        if len(z) < 200: continue
        x = x[max(0, z[0] - int(.03 * sr)):z[-1] + int(.12 * sr)]; pace = len(it['t']) / (len(x) / sr)
        h = ' '.join(s.text for s in W.transcribe(np.pad(librosa.resample(x, orig_sr=sr, target_sr=16000), (4000, 8000)), language=it['l'], beam_size=1, condition_on_previous_text=False)[0]); acc = difflib.SequenceMatcher(None, norm(it['t']), norm(h), autojunk=False).ratio()
        s = acc - (max(0, 7 - pace) + max(0, pace - 24)) * .06 - (.5 if len(x) / np.abs(x).max() > 1e9 else 0)
        if best is None or s > best[0]: best = (s, acc, pace, h, x, sr, k)
        if s >= (.93 if len(it['t']) > 24 else .85): break
    if best is None: log.append(dict(id=it['id'], v=v, t=it['t'], bad='silent')); continue
    s, acc, pace, h, x, sr, k = best; x = x / max(1e-6, np.abs(x).max()) * .9
    subprocess.run(['ffmpeg', '-y', '-loglevel', 'error', '-f', 'f32le', '-ar', str(sr), '-ac', '1', '-i', '-', '-c:a', 'libopus', '-b:a', '28k', f"{out}/{it['id']}.opus"], input=x.astype('f4').tobytes(), check=True)
    log.append(dict(id=it['id'], v=v, t=it['t'], acc=round(acc, 2), pace=round(pace, 1), tries=k + 1, heard=h))
    if q % 20 == 0: print(q, len(I), round(time.time() - t0), json.dumps(log[-1], ensure_ascii=False), flush=True)
json.dump(log, open(f'{out}/log_{i}.json', 'w'), ensure_ascii=False, indent=0); print('done', len(log), 'of', len(I), round(time.time() - t0), 's; doubtful', sum(l.get('acc', 0) < .75 for l in log))
