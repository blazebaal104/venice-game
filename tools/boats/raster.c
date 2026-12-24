// A small software renderer for the boats' contact sheets: z-buffer, sky/sun light, specular, glass, back faces in magenta.
// gcc -O3 -march=native -ffast-math -shared -fPIC raster.c -o raster.so -lm
#include <math.h>
#include <stdlib.h>
#include <string.h>
static inline float mx(float a,float b){return a>b?a:b;} static inline float mn(float a,float b){return a<b?a:b;}
// v: n vertices x 12 (pos nrm uv attr), cam: right[3] up[3] fwd[3] eye[3] f(ortho>0: metres/pixel, <0: focal in pixels)
// rgb: h*w*3 floats, z: h*w floats (cleared by the caller to 1e9); alpha: 1 opaque pass skips glass, 2 only glass; cull 1: back faces shown magenta if seen
void draw(const float*v,int n,const float*cam,int w,int h,float*rgb,float*z,int pass,int mark){
  const float*R=cam,*U=cam+3,*F=cam+6,*E=cam+9; float foc=cam[12];
  const float S[3]={0.45f,-0.55f,0.70f}; float Hh[3]; for(int i=0;i<3;i++)Hh[i]=S[i]-F[i]; float hl=sqrtf(Hh[0]*Hh[0]+Hh[1]*Hh[1]+Hh[2]*Hh[2]); for(int i=0;i<3;i++)Hh[i]/=hl;
  for(int t=0;t+2<n;t+=3){ const float*a=v+t*12; float g=a[8]; int glass=(g<-2.9f&&g>-3.1f); if(pass==1&&glass)continue; if(pass==2&&!glass)continue;
    float X[3],Y[3],Z[3]; int bad=0;
    for(int k=0;k<3;k++){const float*p=a+k*12; float d[3]={p[0]-E[0],p[1]-E[1],p[2]-E[2]}; float x=d[0]*R[0]+d[1]*R[1]+d[2]*R[2],y=d[0]*U[0]+d[1]*U[1]+d[2]*U[2],q=d[0]*F[0]+d[1]*F[1]+d[2]*F[2];
      if(foc>0){X[k]=w*.5f+x/foc;Y[k]=h*.5f-y/foc;Z[k]=q;} else {if(q<0.05f){bad=1;break;} X[k]=w*.5f-x*foc/q;Y[k]=h*.5f+y*foc/q;Z[k]=q;} }
    if(bad)continue; float ar=(X[1]-X[0])*(Y[2]-Y[0])-(X[2]-X[0])*(Y[1]-Y[0]); if(fabsf(ar)<1e-7f)continue; int back=ar>0; if(back&&!mark&&!glass)continue;
    int x0=(int)mx(0,floorf(mn(X[0],mn(X[1],X[2])))),x1=(int)mn(w-1,ceilf(mx(X[0],mx(X[1],X[2])))),y0=(int)mx(0,floorf(mn(Y[0],mn(Y[1],Y[2])))),y1=(int)mn(h-1,ceilf(mx(Y[0],mx(Y[1],Y[2]))));
    float ia=1.f/ar; int persp=foc<0;
    for(int y=y0;y<=y1;y++)for(int x=x0;x<=x1;x++){ float px=x+.5f,py=y+.5f; float w1=((px-X[0])*(Y[2]-Y[0])-(X[2]-X[0])*(py-Y[0]))*ia,w2=((X[1]-X[0])*(py-Y[0])-(px-X[0])*(Y[1]-Y[0]))*ia,w0=1-w1-w2; if(w0<-1e-5f||w1<-1e-5f||w2<-1e-5f)continue;
      float q; if(persp){float iz=w0/Z[0]+w1/Z[1]+w2/Z[2];q=1/iz;w0=w0/Z[0]*q;w1=w1/Z[1]*q;w2=w2/Z[2]*q;}else q=w0*Z[0]+w1*Z[1]+w2*Z[2];
      int i=y*w+x; if(q>=z[i]-1e-5f)continue; float*o=rgb+i*3;
      if(back&&!glass){z[i]=q;o[0]=1;o[1]=0;o[2]=.9f;continue;}
      float N[3];for(int c=0;c<3;c++)N[c]=w0*a[3+c]+w1*a[15+c]+w2*a[27+c]; float l=sqrtf(N[0]*N[0]+N[1]*N[1]+N[2]*N[2])+1e-9f;for(int c=0;c<3;c++)N[c]/=l; 
      float C[3];for(int c=0;c<3;c++)C[c]=w0*a[9+c]+w1*a[21+c]+w2*a[33+c]; float gl=g<=-1?mn(1,-1-g):0.35f;
      if(a[6]<-6.5f){float ao=w0*a[7]+w1*a[19]+w2*a[31];for(int c=0;c<3;c++)C[c]*=ao;} float d=mx(0,N[0]*S[0]+N[1]*S[1]+N[2]*S[2]),sk=.5f+.5f*N[2]; float nh=mx(0,N[0]*Hh[0]+N[1]*Hh[1]+N[2]*Hh[2]); float sp=powf(nh,8+gl*gl*180)*gl*gl*1.1f; float nv=mx(0,-(N[0]*F[0]+N[1]*F[1]+N[2]*F[2])); float fr=(.04f+.96f*powf(1-nv,5))*gl;
      float grain=1; if(g>0){float u=w0*a[6]+w1*a[18]+w2*a[30],vv=w0*a[7]+w1*a[19]+w2*a[31];(void)vv; float yy=w0*a[1]+w1*a[13]+w2*a[25],zz=w0*a[2]+w1*a[14]+w2*a[26];(void)u; float f=(fabsf(N[2])>.6f?yy:zz)*9; f-=floorf(f); grain=f<.05f?.72f:1;}
      if(glass){ float al=.22f+.6f*fr; float r[3]={.62f,.74f,.85f}; for(int c=0;c<3;c++)o[c]=o[c]*(1-al)*(.75f+.25f*C[c])+al*r[c]+sp; continue; }
      z[i]=q; float sky[3]={.62f,.72f,.86f}; for(int c=0;c<3;c++)o[c]=C[c]*grain*(d*1.05f+(.16f+.36f*sk)*(c==2?1.05f:c==0?.95f:1))+sp+fr*sky[c]*.8f; } } }
