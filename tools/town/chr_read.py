import struct,zlib,numpy as np
def load(p):
    b=open(p,'rb').read()
    try: d=zlib.decompress(b)
    except Exception as e: raise SystemExit((b[:8],str(e)))
    o=[0]
    def rd(f): v=struct.unpack_from('<'+f,d,o[0]); o[0]+=struct.calcsize('<'+f); return v if len(v)>1 else v[0]
    def st(): n=rd('H'); s=d[o[0]:o[0]+n].decode(); o[0]+=n; return s
    assert d[:4]==b'CHR1'; o[0]=4; ver=rd('H'); bb=rd('6f'); J=[]
    for _ in range(rd('H')): J.append((st(),rd('h'),np.array(rd('16f')).reshape(4,4).T))
    P=[]
    for _ in range(rd('H')):
        k,f=rd('BB'); t=[st(),st(),st()]; pr=rd('8f'); nv,ni=rd('II'); v=np.frombuffer(d,np.dtype([('p','<f4',3),('n','i1',4),('uv','<f4',2),('j','u1',4),('w','u1',4)]),nv,o[0]); o[0]+=nv*v.itemsize; i=np.frombuffer(d,'<u4' if f&1 else '<u2',ni,o[0]); o[0]+=i.nbytes; P.append(dict(kind=k,flags=f,tex=t,params=pr,v=v,i=i.astype(int)))
    C=[]
    for _ in range(rd('H')): n=st(); fps=rd('f'); fr=rd('H'); a=np.frombuffer(d,'<f4',fr*len(J)*12,o[0]); o[0]+=a.nbytes; C.append((n,fps,fr))
    return bb,J,P,C
