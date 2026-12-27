
import wave,numpy as np,glob,sys,os
def rd(f): w=wave.open(f); return np.frombuffer(w.readframes(w.getnframes()),'<i2').reshape(-1,2)/32768
D=sys.argv[1]; TH=float(sys.argv[2]) if len(sys.argv)>2 else 11
for f in sorted(glob.glob(D+'/*.wav')):
    x=rd(f); y=np.diff(x,2,axis=0); d=np.abs(y).max(1); p=(y**2).mean(1); n=241; c=np.cumsum(np.insert(p,0,0)); N=len(p); i0=np.clip(np.arange(N)-n//2,0,N); i1=np.clip(np.arange(N)+n//2+1,0,N); j0=np.clip(np.arange(N)-4,0,N); j1=np.clip(np.arange(N)+5,0,N); e=np.sqrt(np.maximum(0,(c[i1]-c[i0])-(c[j1]-c[j0]))/(n-9))+3e-4; r=d/e; k=np.where((r>TH)&(d>.012))[0]; g=[]
    for q in k:
        if not g or q-g[-1]>1200: g.append(q)
    print(f'{os.path.basename(f)[:-4]:26} peak {abs(x).max():.2f}  full-scale samples {(abs(x)>.995).sum()}  sudden jumps {len(g)}', [round(q/24000,2) for q in g][:14])
