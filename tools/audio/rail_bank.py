"""Rebuild rail/rail.bank with eSpeak NG 1.52 Italian, numpy and scipy.
No recordings. Usage from root: python3 tools/audio/rail_bank.py
"""
import io
import os
from pathlib import Path
import struct
import subprocess
import numpy as np
from scipy.io.wavfile import read
from scipy.signal import butter, sosfilt, resample_poly

rate = 12000
rng = np.random.default_rng(4512)

def band(x, low, high):
    return sosfilt(butter(2, (low, high), btype='bandpass', fs=rate, output='sos'), x)

def announcement(city, platform):
    args = ['espeak-ng', '-v', 'it', '-s', '156', '--stdout']
    if os.getenv('ESPEAK_DATA_PATH'):
        args.append('--path='+os.environ['ESPEAK_DATA_PATH'])
    phrase = f'Il treno per {city} è in partenza dal binario {platform}.'
    hz, samples = read(io.BytesIO(subprocess.check_output([*args, phrase])))
    voice = band(resample_poly(samples.astype(float), rate, hz), 280, 3800)
    voice = np.tanh(voice / 6500)
    # Early reflections from the hall.
    out = np.pad(voice, (0, 3600))
    for delay, gain in [(920,.24),(1640,.13),(3250,.07)]:
        out[delay:delay+len(voice)] += voice*gain
    return out

def mechanical(brake):
    t = np.arange(rate*2)/rate
    noise = rng.normal(size=t.size)
    if brake:
        x = band(noise,1400,4800)*np.exp(-2*t)
        x += .18*np.sin(2*np.pi*(1920*t-85*t*t))*np.exp(-3*t)
    else:
        x = band(noise,55,320)+.13*band(noise,720,2600)
        for hit in (.23,.35,1.34,1.46):
            u = t-hit
            x += np.where(u>0,np.exp(-34*u),0)*(band(noise,240,900)+.44*np.sin(710*u))
    return x*np.clip(np.minimum(t,2-t)*9,0,1)

trips = [('Verona',13),('Milano',10),('Treviso',16),('Roma',8),('Padova',20),('Udine',6)]
clips = [announcement(*trip) for trip in trips]+[mechanical(False),mechanical(True)]
with Path('app/src/main/assets/rail/rail.bank').open('wb') as bank:
    bank.write(b'SFX1'+struct.pack('<H',len(clips)))
    for i, x in enumerate(clips):
        key = f'rail{i}'.encode()
        bank.write(bytes([len(key)])+key+struct.pack('<iii',rate,len(x),0))
        bank.write((x*24500/np.max(np.abs(x))).astype('<i2').tobytes())
