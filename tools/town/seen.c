// What can be seen of the ground from the Grand Canal: for every square metre, out of the points of the wide water within 90 m, how many look at it with no house between.
//   gcc -O3 -march=native -o seen seen.c -lm && ./seen DIR     (land.bin, house.u8 -> seen.u8, 2140 x 1600; and far.u8: metres to the wide water, 255 far)
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <math.h>
#ifndef NX
#define X0 (-1500.f)
#define Y0 (-760.f)
#define NX 8560
#define NY 9280
#endif
#define W (NX/4)
#define H (NY/4)
#ifndef WIDE
#define WIDE(x, y) ((y) > 1000 ? 3.1f : 9)
#endif
static unsigned char land[(long)NX*NY], house[(long)NX*NY], w1[W*H], h1[W*H], wide[W*H], out[W*H]; static float d[W*H];
static void ch(float *A) { for (int j = 0; j < H; j++) for (int i = 0; i < W; i++) { float v = A[j*W+i]; if (i) v = fminf(v, A[j*W+i-1]+1); if (j) { v = fminf(v, A[(j-1)*W+i]+1); if (i) v = fminf(v, A[(j-1)*W+i-1]+1.414f); if (i<W-1) v = fminf(v, A[(j-1)*W+i+1]+1.414f); } A[j*W+i]=v; } for (int j = H-1; j >= 0; j--) for (int i = W-1; i >= 0; i--) { float v = A[j*W+i]; if (i<W-1) v = fminf(v, A[j*W+i+1]+1); if (j<H-1) { v = fminf(v, A[(j+1)*W+i]+1); if (i) v = fminf(v, A[(j+1)*W+i-1]+1.414f); if (i<W-1) v = fminf(v, A[(j+1)*W+i+1]+1.414f); } A[j*W+i]=v; } }
static void rd(char *dir, char *n, unsigned char *b, long k) { char f[512]; snprintf(f, 512, "%s/%s", dir, n); FILE *q = fopen(f, "rb"); if (!q || fread(b, 1, k, q) != k) exit(1); fclose(q); }
int main(int c, char **v) { rd(v[1], "land.bin", land, (long)NX*NY); rd(v[1], "house.u8", house, (long)NX*NY);
    for (int j = 0; j < H; j++) for (int i = 0; i < W; i++) { long k = (long)(j*4+2)*NX + i*4+2; w1[j*W+i] = land[k]; int n = 0; for (int b = 0; b < 4; b++) for (int a = 0; a < 4; a++) n += house[(long)(j*4+b)*NX + i*4+a]; h1[j*W+i] = n > 7; }
    for (int i = 0; i < W*H; i++) d[i] = w1[i] ? 0 : 999; ch(d); for (int i = 0; i < W*H; i++) d[i] = d[i] > WIDE(X0 + i % W, Y0 + i / W) ? 0 : 999; ch(d); for (int i = 0; i < W*H; i++) wide[i] = d[i] < 5 && !w1[i];
    for (int j = 0; j < H; j++) for (int i = 0; i < W; i++) { int p = j*W+i; if (!w1[p] && 0 || h1[p] || d[p] > 95) continue; int n = 0, s = 0; for (int b = -88; b <= 88; b += 8) for (int a = -88; a <= 88; a += 8) { int x = i + a, y = j + b; x -= x % 8; y -= y % 8; if (x < 0 || y < 0 || x >= W || y >= H || !wide[y*W+x]) continue; float l = hypotf(x-i, y-j); if (l > 90) continue; n++; int ok = 1; for (float t = 1.5f; t < l; t += 0.8f) if (h1[(int)(j + (y-j)*t/l + .5f)*W + (int)(i + (x-i)*t/l + .5f)]) { ok = 0; break; } s += ok; } out[p] = s > 250 ? 250 : s; }
    char f[512]; snprintf(f, 512, "%s/seen.u8", v[1]); FILE *q = fopen(f, "wb"); fwrite(out, 1, W*H, q); fclose(q); for (int i = 0; i < W*H; i++) out[i] = d[i] > 254 ? 255 : d[i]; snprintf(f, 512, "%s/far.u8", v[1]); q = fopen(f, "wb"); fwrite(out, 1, W*H, q); fclose(q); return 0; }
