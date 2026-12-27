import wave,numpy as np,glob,os,sys
A,B=(sys.argv+['out/before','out/after'])[1:3] if len(sys.argv)>2 else ('out/before','out/after')
def rd(f): w=wave.open(f); return np.frombuffer(w.readframes(w.getnframes()),'<i2').reshape(-1,2)/32768
def aw(x):
    X=np.fft.rfft(x,axis=0); f=np.fft.rfftfreq(len(x),1/24000)+1e-6; a=(12194**2*f**4)/((f**2+20.6**2)*np.sqrt((f**2+107.7**2)*(f**2+737.9**2))*(f**2+12194**2))*1.2589; return np.fft.irfft(X*a[:,None],len(x),axis=0)
for f in sorted(glob.glob(A+'/*.wav')):
    g=B+'/'+os.path.basename(f)
    if not os.path.exists(g): continue
    a,b=rd(f),rd(g); n=min(len(a),len(b)); d=np.abs(a[:n]-b[:n]).max(); L=lambda x:20*np.log10(np.sqrt((aw(x)**2).mean())+1e-9); R=lambda x:20*np.log10(np.sqrt((x**2).mean())+1e-9)
    print(f'{os.path.basename(f)[:-4]:26} rms {R(a):6.1f}->{R(b):6.1f}  A {L(a):6.1f}->{L(b):6.1f}  peak {abs(a).max():.2f}->{abs(b).max():.2f}  largest difference {d:.5f}')
