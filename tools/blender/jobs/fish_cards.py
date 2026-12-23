# small side views of the fish for the diary, drawn from the game's own models: python3 thumb.py ASSETS OUT
import sys,zlib,struct,glob,os
import numpy as np
from PIL import Image
A,O=sys.argv[1:3]; W,H=640,320
ims=[]
for f in sorted(glob.glob(A+'/*_0.mesh')):
    i=os.path.basename(f)[:-7]; d=zlib.decompress(open(f,'rb').read()); n=struct.unpack('>i',d[:4])[0]
    a=np.frombuffer(d,'>f4',n*12,4).reshape(-1,3,12).astype('f4'); T=np.asarray(Image.open(f'{A}/{i}.webp').convert('RGBA'),'f4')/255
    top=i in('moeca','sepa','canocia'); P=a[:,:,0:3]
    if i in('passera','sfogio'): P=P*np.array([-1,-1,1],'f4'); a=a.copy(); a[:,:,3:5]*=-1    # the side with the eyes
    sx=-P[:,:,0]; sy=P[:,:,1] if top else P[:,:,2]; z=P[:,:,2] if top else P[:,:,1]     # head to the left
    k=min(W*.94/np.ptp(sx),H*.94/np.ptp(sy)); X=(sx-(sx.max()+sx.min())/2)*k+W/2; Y=H/2-(sy-(sy.max()+sy.min())/2)*k
    zb=np.full((H,W),-9.,'f4'); C=np.zeros((H,W,4),'f4'); th,tw=T.shape[:2]
    for t in range(len(a)):
        x,y=X[t],Y[t]; x0,x1=int(max(0,x.min())),int(min(W-1,x.max()+1)); y0,y1=int(max(0,y.min())),int(min(H-1,y.max()+1))
        D=(y[1]-y[2])*(x[0]-x[2])+(x[2]-x[1])*(y[0]-y[2])
        if abs(D)<1e-6 or x1<x0 or y1<y0: continue
        gx,gy=np.meshgrid(np.arange(x0,x1+1),np.arange(y0,y1+1)); u=((y[1]-y[2])*(gx-x[2])+(x[2]-x[1])*(gy-y[2]))/D; v=((y[2]-y[0])*(gx-x[2])+(x[0]-x[2])*(gy-y[2]))/D; w=1-u-v
        zz=u*z[t,0]+v*z[t,1]+w*z[t,2]; m=(u>=-.01)&(v>=-.01)&(w>=-.01)&(zz>zb[y0:y1+1,x0:x1+1])
        if not m.any(): continue
        q=u[...,None]*a[t,0]+v[...,None]*a[t,1]+w[...,None]*a[t,2]; c=T[np.clip((q[...,7]*th).astype(int),0,th-1),np.clip((q[...,6]*tw).astype(int),0,tw-1)]
        N=q[...,3:6]/np.maximum(np.linalg.norm(q[...,3:6],axis=-1,keepdims=True),1e-4); f_=N[...,2] if top else N[...,1]; up=N[...,1] if top else N[...,2]
        l=.55+.35*np.abs(f_)+.25*up; m&=c[...,3]>.04; s=np.concatenate([np.clip(c[...,:3]*l[...,None]+(np.clip(.6*up+.75*np.abs(f_),0,1)**24*.25)[...,None],0,1),c[...,3:]],-1)
        C[y0:y1+1,x0:x1+1][m]=s[m]; zb[y0:y1+1,x0:x1+1][m]=zz[m]
    im=Image.fromarray((C*255).astype('u1'),'RGBA').resize((W//2,H//2),Image.LANCZOS); im.save(f'{O}/{i}_card.webp',quality=82); ims.append(im)
s=Image.new('RGB',(W//2*4,H//2*4),(20,50,66))
for j,im in enumerate(ims): s.paste(im,(j%4*W//2,j//4*H//2),im)
s.save('/tmp/fishB/sheet.png')
