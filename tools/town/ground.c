// Where a person can stand along the canal: the city's triangles (baker.TownDump) stacked into columns of solid stuff over a grid of 25 cm, a floor wherever two metres
// are free above something flat, and of those the ones that can be reached on foot from the quays, a step at a time (a cell on a stair can hold two of them).
//   gcc -O3 -march=native -o ground ground.c -lm && ./ground DIR     (reads tris.bin, land.bin, houses.txt; writes floor.f32: metres, NaN nowhere to stand; room.u8: 25 cm steps to the nearest wall or edge)
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <math.h>
// the area: -DX0= -DY0= -DNX= -DNY= (core/TownAreas); WIDE(x, y): half of how wide the water must be for its quays to count
#ifndef X0
#define X0 (-1500.f)
#define Y0 (-760.f)
#define NX (2140*4)
#define NY (2320*4)
#endif
#ifndef WIDE
#define WIDE(x, y) ((y) > 1000 ? 3.3f : 11)
#endif
#define C 0.25f
typedef struct { float lo, hi; int next; unsigned char flat; } Span;
static int *head; static Span *pool; static int np, cap; static unsigned char *land, *in, *house;
static void add(int c, float lo, float hi, int flat) {
    int *p = &head[c];
    while (*p >= 0) { Span *s = &pool[*p]; if (s->lo > hi + 0.02f) break; if (s->hi < lo - 0.02f) { p = &s->next; continue; }
        if (s->hi > hi + 0.03f) flat = s->flat; else if (s->hi > hi - 0.03f) flat |= s->flat; if (s->lo < lo) lo = s->lo; if (s->hi > hi) hi = s->hi; *p = s->next; }
    if (np == cap) { cap = cap * 3 / 2; pool = realloc(pool, cap * sizeof(Span)); if (!pool) { puts("no memory"); exit(1); } }
    // p may point into the old pool: find the place again
    p = &head[c]; while (*p >= 0 && pool[*p].hi < lo) p = &pool[*p].next;
    pool[np] = (Span){lo, hi, *p, flat}; *p = np++; }
static int clip(const float *a, int n, float *o, int ax, float v, int keepLess) { int m = 0; for (int i = 0; i < n; i++) { const float *p = a + i * 3, *q = a + (i + 1) % n * 3; float dp = keepLess ? v - p[ax] : p[ax] - v, dq = keepLess ? v - q[ax] : q[ax] - v;
        if (dp >= 0) { memcpy(o + m * 3, p, 12); m++; } if ((dp >= 0) != (dq >= 0)) { float t = dp / (dp - dq); for (int k = 0; k < 3; k++) o[m * 3 + k] = p[k] + (q[k] - p[k]) * t; m++; } } return m; }
int main(int argc, char **argv) {
    char fn[512]; long N = (long)NX * NY; head = malloc(N * 4); for (long i = 0; i < N; i++) head[i] = -1; land = malloc(N); in = calloc(N, 1); house = calloc(N, 1); cap = 30000000; pool = malloc(cap * sizeof(Span));
    snprintf(fn, 512, "%s/land.bin", argv[1]); FILE *f = fopen(fn, "rb"); if (fread(land, 1, N, f) != N) return 1; fclose(f);
    // the wide water, and what is within 75 m of it: opened (eroded 9 m, then grown) at one metre
    int w = NX / 4, h = NY / 4; float *d = malloc(w * h * 4); 
    #define CH(A) for (int j = 0; j < h; j++) for (int i = 0; i < w; i++) { float v = A[j*w+i]; if (i) v = fminf(v, A[j*w+i-1]+1); if (j) { v = fminf(v, A[(j-1)*w+i]+1); if (i) v = fminf(v, A[(j-1)*w+i-1]+1.414f); if (i<w-1) v = fminf(v, A[(j-1)*w+i+1]+1.414f); } A[j*w+i]=v; } for (int j = h-1; j >= 0; j--) for (int i = w-1; i >= 0; i--) { float v = A[j*w+i]; if (i<w-1) v = fminf(v, A[j*w+i+1]+1); if (j<h-1) { v = fminf(v, A[(j+1)*w+i]+1); if (i) v = fminf(v, A[(j+1)*w+i-1]+1.414f); if (i<w-1) v = fminf(v, A[(j+1)*w+i+1]+1.414f); } A[j*w+i]=v; }
    for (int j = 0; j < h; j++) for (int i = 0; i < w; i++) d[j*w+i] = land[(long)(j*4+2)*NX + i*4+2] ? 0 : 999; CH(d)
    for (int i = 0; i < w * h; i++) d[i] = d[i] > WIDE(X0 + i % w, Y0 + i / w) ? 0 : 999; CH(d)
    for (long j = 0; j < NY; j++) for (long i = 0; i < NX; i++) in[j*NX+i] = d[(j/4)*w + i/4] < 88 || X0 + i/4 > -45 && X0 + i/4 < 112 && Y0 + j/4 > -140 && Y0 + j/4 < 75;
    snprintf(fn, 512, "%s/houses.txt", argv[1]); f = fopen(fn, "r"); static char line[200000]; static float X[4000], Y[4000];
    while (fgets(line, sizeof line, f)) { int rs[64], nr = 0; char *p = line, *c = strchr(line, ':'); if (!c) continue; for (char *r = strchr(p, 'r'); r && r < c; r = strchr(r + 1, 'r')) rs[nr++] = atoi(r + 1); int n = 0; p = c + 1; while (n < 4000) { char *q; float x = strtof(p, &q); if (q == p) break; float y = strtof(q, &p); X[n] = x; Y[n++] = y; }
        float y0 = 1e9, y1 = -1e9; for (int i = 0; i < n; i++) { y0 = fminf(y0, Y[i]); y1 = fmaxf(y1, Y[i]); } for (int j = fmaxf(0, (y0 - Y0) / C); j <= fminf(NY - 1, (y1 - Y0) / C); j++) { float y = Y0 + (j + .5f) * C, xs[256]; int k = 0, s = 0; for (int r = 0; r < nr; r++) { for (int i = 0; i < rs[r]; i++) { int a = s + i, b = s + (i + 1) % rs[r]; if ((Y[a] <= y) != (Y[b] <= y) && k < 256) xs[k++] = X[a] + (y - Y[a]) / (Y[b] - Y[a]) * (X[b] - X[a]); } s += rs[r]; }
            for (int a = 1; a < k; a++) for (int b = a; b > 0 && xs[b] < xs[b-1]; b--) { float t = xs[b]; xs[b] = xs[b-1]; xs[b-1] = t; } for (int a = 0; a + 1 < k; a += 2) for (int i = fmaxf(0, ceilf((xs[a] - X0) / C - .5f)); i <= fminf(NX - 1, floorf((xs[a+1] - X0) / C - .5f)); i++) house[(long)j*NX+i] = 1; } } fclose(f);
    for (long i = 0; i < N; i++) if (in[i] && land[i]) add(i, -2, 1.1f, 1);
    snprintf(fn, 512, "%s/tris.bin", argv[1]); f = fopen(fn, "rb"); struct { int k; float p[9]; } t; long nt = 0;
    while (fread(&t, 40, 1, f) == 1) { nt++; float *p = t.p, ux = p[3]-p[0], uy = p[4]-p[1], uz = p[5]-p[2], vx = p[6]-p[0], vy = p[7]-p[1], vz = p[8]-p[2], nx = uy*vz-uz*vy, ny = uz*vx-ux*vz, nz = ux*vy-uy*vx, l = sqrtf(nx*nx+ny*ny+nz*nz); if (l < 1e-9f) continue; int flat = fabsf(nz) / l > 0.75f;
        int j0 = fmaxf(0, floorf((fminf(p[1], fminf(p[4], p[7])) - Y0) / C)), j1 = fminf(NY-1, floorf((fmaxf(p[1], fmaxf(p[4], p[7])) - Y0) / C));
        for (int j = j0; j <= j1; j++) { float a[30], b[30], g[30]; int n = clip(p, 3, a, 1, Y0 + j * C, 0); n = clip(a, n, b, 1, Y0 + (j + 1) * C, 1); if (n < 3) continue; float x0 = 1e9, x1 = -1e9; for (int i = 0; i < n; i++) { x0 = fminf(x0, b[i*3]); x1 = fmaxf(x1, b[i*3]); }
            int i0 = fmaxf(0, floorf((x0 - X0) / C)), i1 = fminf(NX-1, floorf((x1 - X0) / C)); for (int i = i0; i <= i1; i++) { long c = (long)j*NX+i; if (!in[c]) continue; int m = clip(b, n, a, 0, X0 + i * C, 0); m = clip(a, m, g, 0, X0 + (i + 1) * C, 1); if (m < 3) continue; float lo = 1e9, hi = -1e9; for (int k = 0; k < m; k++) { lo = fminf(lo, g[k*3+2]); hi = fmaxf(hi, g[k*3+2]); } if (hi < 0.3f || lo > 14) continue; add(c, lo, hi, flat); } } }
    printf("%ld triangles, %d spans\n", nt, np);
    // the floors that can be reached
    float *z = malloc(N * 4); for (long i = 0; i < N; i++) z[i] = NAN; long *q = malloc(N * 8); long a = 0, b = 0;
    for (long c = 0; c < N; c++) if (in[c] && land[c] && !house[c]) { int s = head[c]; while (s >= 0 && pool[s].hi < 1.05f) s = pool[s].next; if (s >= 0 && pool[s].flat && pool[s].hi < 1.32f && pool[s].next < 0) { z[c] = pool[s].hi; q[b++] = c; } }
    printf("%ld cells on the ground\n", b);
    while (a < b) { long c = q[a++]; int i = c % NX, j = c / NX; for (int k = 0; k < 4; k++) { int u = i + (k == 0) - (k == 1), v = j + (k == 2) - (k == 3); if (u < 0 || v < 0 || u >= NX || v >= NY) continue; long e = (long)v*NX+u; if (!in[e] || !isnan(z[e]) || house[e] && z[c] < 1.3f) continue;
        for (int s = head[e]; s >= 0; s = pool[s].next) if (pool[s].flat && fabsf(pool[s].hi - z[c]) <= 0.32f && (pool[s].next < 0 || pool[pool[s].next].lo - pool[s].hi > 2.f)) { z[e] = pool[s].hi; q[b++] = e; break; } } }
    printf("%ld cells to walk on\n", b);
    // the tread itself in the middle of each cell, not the next one's edge
    float *zc = malloc(N * 4); memcpy(zc, z, N * 4); unsigned char *got = calloc(N, 1); for (long c = 0; c < N; c++) if (land[c] && fabsf(z[c] - 1.1f) < 0.005f) got[c] = 1; f = fopen((snprintf(fn, 512, "%s/tris.bin", argv[1]), fn), "rb");
    while (fread(&t, 40, 1, f) == 1) { float *p = t.p, ux = p[3]-p[0], uy = p[4]-p[1], vx = p[6]-p[0], vy = p[7]-p[1], D = ux*vy-uy*vx; if (fabsf(D) < 1e-7f) continue; int i0 = fmaxf(0, (fminf(p[0], fminf(p[3], p[6])) - X0) / C - 1), i1 = fminf(NX-1, (fmaxf(p[0], fmaxf(p[3], p[6])) - X0) / C + 1), j0 = fmaxf(0, (fminf(p[1], fminf(p[4], p[7])) - Y0) / C - 1), j1 = fminf(NY-1, (fmaxf(p[1], fmaxf(p[4], p[7])) - Y0) / C + 1);
        for (int j = j0; j <= j1; j++) for (int i = i0; i <= i1; i++) { long c = (long)j*NX+i; if (isnan(z[c])) continue; float x = X0 + (i+.5f)*C - p[0], y = Y0 + (j+.5f)*C - p[1], a = (x*vy-y*vx)/D, b = (ux*y-uy*x)/D; if (a < -1e-4f || b < -1e-4f || a + b > 1.0001f) continue; float h = p[2] + a*(p[5]-p[2]) + b*(p[8]-p[2]); if (h > z[c] + 0.02f || h < z[c] - 0.36f) continue; if (!got[c] || h > zc[c]) { zc[c] = h; got[c] = 1; } } } fclose(f);
    unsigned char *room = calloc(N, 1); // steps to the nearest cell that is no floor or a jump away
    float *r = malloc(N * 4); for (long c = 0; c < N; c++) { int i = c % NX, j = c / NX; r[c] = 0; if (isnan(z[c]) || !i || !j || i == NX-1 || j == NY-1) continue; r[c] = 255; for (int k = 0; k < 4; k++) { float o = z[c + (k==0) - (k==1) + (k==2?NX:0) - (k==3?NX:0)]; if (isnan(o) || fabsf(o - z[c]) > 0.32f) r[c] = 0.5f; } }
    { int w = NX, h = NY; CH(r) } for (long c = 0; c < N; c++) room[c] = r[c] > 250 ? 250 : (unsigned char)(r[c]);
    snprintf(fn, 512, "%s/floor.f32", argv[1]); f = fopen(fn, "wb"); fwrite(zc, 4, N, f); fclose(f); snprintf(fn, 512, "%s/room.u8", argv[1]); f = fopen(fn, "wb"); fwrite(room, 1, N, f); fclose(f); snprintf(fn, 512, "%s/near.u8", argv[1]); f = fopen(fn, "wb"); fwrite(in, 1, N, f); fclose(f); snprintf(fn, 512, "%s/house.u8", argv[1]); f = fopen(fn, "wb"); fwrite(house, 1, N, f); fclose(f); return 0; }
