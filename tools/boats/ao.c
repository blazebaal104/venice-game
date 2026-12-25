// ambient occlusion of a boat's own shapes, at its vertices, and first hits for the checks. gcc -O3 -march=native -ffast-math -fopenmp -shared -fPIC ao.c -o ao.so -lm
#include <math.h>
#include <stdlib.h>
#include <string.h>
typedef struct {float lo[3],hi[3]; int a,n;} N; // n>0: leaf; else children a, a+1
static N*nd; static int nn,*ix; static const float*T; static float*ce;
static int cmpax; static int cmp(const void*p,const void*q){float d=ce[*(int*)p*3+cmpax]-ce[*(int*)q*3+cmpax];return d<0?-1:d>0;}
static void build(int k,int a,int n){ N*b=nd+k; for(int c=0;c<3;c++){b->lo[c]=1e9;b->hi[c]=-1e9;} float cl[3]={1e9,1e9,1e9},ch[3]={-1e9,-1e9,-1e9};
  for(int i=a;i<a+n;i++){const float*t=T+ix[i]*9;for(int v=0;v<3;v++)for(int c=0;c<3;c++){float x=t[v*3+c];if(x<b->lo[c])b->lo[c]=x;if(x>b->hi[c])b->hi[c]=x;}for(int c=0;c<3;c++){float x=ce[ix[i]*3+c];if(x<cl[c])cl[c]=x;if(x>ch[c])ch[c]=x;}}
  if(n<=4){b->a=a;b->n=n;return;} int ax=0;for(int c=1;c<3;c++)if(ch[c]-cl[c]>ch[ax]-cl[ax])ax=c; cmpax=ax;qsort(ix+a,n,sizeof(int),cmp); int l=nn;nn+=2;b->a=l;b->n=0;build(l,a,n/2);build(l+1,a+n/2,n-n/2);}
void setup(const float*t,int n){T=t;nd=realloc(nd,sizeof(N)*(2*n+4));ix=realloc(ix,sizeof(int)*(n+1));ce=realloc(ce,sizeof(float)*3*(n+1));for(int i=0;i<n;i++){ix[i]=i;for(int c=0;c<3;c++)ce[i*3+c]=(t[i*9+c]+t[i*9+3+c]+t[i*9+6+c])/3;}nn=1;build(0,0,n);}
static float hit(const float*o,const float*d,float far,int*who){ float id[3];for(int c=0;c<3;c++)id[c]=1.f/(fabsf(d[c])<1e-9f?1e-9f:d[c]);int st[64],sp=0;st[sp++]=0;float best=far;
  while(sp){N*b=nd+st[--sp];float t0=0,t1=best;for(int c=0;c<3;c++){float a=(b->lo[c]-o[c])*id[c],e=(b->hi[c]-o[c])*id[c];if(a>e){float q=a;a=e;e=q;}if(a>t0)t0=a;if(e<t1)t1=e;}if(t0>t1)continue;
    if(!b->n){st[sp++]=b->a;st[sp++]=b->a+1;continue;}
    for(int i=b->a;i<b->a+b->n;i++){const float*t=T+ix[i]*9;float e1[3],e2[3],p[3],s[3],q[3];for(int c=0;c<3;c++){e1[c]=t[3+c]-t[c];e2[c]=t[6+c]-t[c];s[c]=o[c]-t[c];}
      p[0]=d[1]*e2[2]-d[2]*e2[1];p[1]=d[2]*e2[0]-d[0]*e2[2];p[2]=d[0]*e2[1]-d[1]*e2[0];float dt=e1[0]*p[0]+e1[1]*p[1]+e1[2]*p[2];if(fabsf(dt)<1e-12f)continue;float iv=1/dt,u=(s[0]*p[0]+s[1]*p[1]+s[2]*p[2])*iv;if(u<0||u>1)continue;
      q[0]=s[1]*e1[2]-s[2]*e1[1];q[1]=s[2]*e1[0]-s[0]*e1[2];q[2]=s[0]*e1[1]-s[1]*e1[0];float v=(d[0]*q[0]+d[1]*q[1]+d[2]*q[2])*iv;if(v<0||u+v>1)continue;float r=(e2[0]*q[0]+e2[1]*q[1]+e2[2]*q[2])*iv;if(r>1e-5f&&r<best){best=r;if(who)*who=dt>0?ix[i]+1:-(ix[i]+1);}}}
  return best;}
void ao(const float*p,const float*nr,int m,int rays,float far,float*out){
#pragma omp parallel for schedule(dynamic,64)
  for(int i=0;i<m;i++){const float*n=nr+i*3;float t[3],b[3];if(fabsf(n[2])<.9f){t[0]=-n[1];t[1]=n[0];t[2]=0;}else{t[0]=0;t[1]=-n[2];t[2]=n[1];}float l=sqrtf(t[0]*t[0]+t[1]*t[1]+t[2]*t[2]);for(int c=0;c<3;c++)t[c]/=l;b[0]=n[1]*t[2]-n[2]*t[1];b[1]=n[2]*t[0]-n[0]*t[2];b[2]=n[0]*t[1]-n[1]*t[0];
    float a=0;for(int k=0;k<rays;k++){float u=(k+.5f)/rays,ph=k*2.39996323f,r=sqrtf(u),z=sqrtf(1-u),x=r*cosf(ph),y=r*sinf(ph);float d[3];for(int c=0;c<3;c++)d[c]=x*t[c]+y*b[c]+z*n[c];float h=hit(p+i*3,d,far,0);a+=h/far>1?1:h/far;}out[i]=a/rays;}}
void cast(const float*o,const float*d,int m,float far,float*t,int*who){for(int i=0;i<m;i++){who[i]=0;t[i]=hit(o+i*3,d+i*3,far,who+i);}}
