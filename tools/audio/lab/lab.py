"""One voice of the cast: designed by Qwen3-TTS from words, then kept the same for every line by cloning that very recording. usage: lab.py NAME OUTDIR qwen|chatter"""
import sys, json, time, os, numpy as np, soundfile as sf, torch
n, out, how = sys.argv[1:4]; c = json.load(open(os.path.dirname(os.path.abspath(__file__)) + '/cast.json'))[n]; os.makedirs(out, exist_ok=True); torch.set_num_threads(os.cpu_count())
LINES = ["Centrale a tutte le pattuglie: barca rubata, vista passare a Rialto. Chi è in zona?", "Attenzione, sono armati! Ripeto, sono armati! State indietro e aspettate i rinforzi!", "Va bene, ragazzi, ottimo lavoro. Per stanotte può bastare, andate a casa."]
if how == 'qwen':
    from qwen_tts import Qwen3TTSModel
    m = Qwen3TTSModel.from_pretrained("Qwen/Qwen3-TTS-12Hz-1.7B-VoiceDesign", device_map="cpu", dtype=torch.float32)
    for k in range(3):
        torch.manual_seed(11 + k); t = time.time(); w, sr = m.generate_voice_design(text=c['ref'], language="Italian", instruct=c['what']); sf.write(f'{out}/{n}_ref{k}.wav', w[0], sr); print('ref', k, round(len(w[0]) / sr, 1), 's in', round(time.time() - t), flush=True)
    del m
    m = Qwen3TTSModel.from_pretrained("Qwen/Qwen3-TTS-12Hz-1.7B-Base", device_map="cpu", dtype=torch.float32)
    for k in range(2):
        p = m.create_voice_clone_prompt(ref_audio=f'{out}/{n}_ref{k}.wav', ref_text=c['ref'])
        for i, l in enumerate(LINES):
            torch.manual_seed(5); t = time.time(); w, sr = m.generate_voice_clone(text=l, language="Italian", voice_clone_prompt=p); sf.write(f'{out}/{n}_q{k}_{i}.wav', w[0], sr); print('line', k, i, round(len(w[0]) / sr, 1), 's in', round(time.time() - t), flush=True)
else:
    from chatterbox.mtl_tts import ChatterboxMultilingualTTS
    m = ChatterboxMultilingualTTS.from_pretrained(device="cpu")
    for i, l in enumerate(LINES):
        torch.manual_seed(5); t = time.time(); w = m.generate(l, language_id="it", audio_prompt_path=f'{out}/{n}_ref0.wav', exaggeration=.65, cfg_weight=.4).squeeze().cpu().numpy(); sf.write(f'{out}/{n}_c0_{i}.wav', w, m.sr); print('line', i, round(len(w) / m.sr, 1), 's in', round(time.time() - t), flush=True)
