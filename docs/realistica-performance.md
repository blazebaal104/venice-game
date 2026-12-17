# Realistica engine performance

Target 50–60 FPS (16.7–20 ms) at sustained load. No device performance results yet. This branch retains the original device defaults, resolution limits, distances, textures, shader quality, reflection cadence and thermal governor. For 60 FPS testing choose Realistica and 60 FPS on both builds. A previously saved 30 FPS cap is respected.

- Water uses shared vertices with the original wave spacing, ring boundaries and diagonals. Benchmark vertex counts include submitted indices, not measured vertex shader invocations.
- The wake mask samples the same points with tile lookups by horizontal span and moves retained rows in place.
- Normal streaming queues at most eight outstanding chunks. Builders pack masks off-thread. The render thread checks a 1.5 ms soft budget between transfers and swaps in a complete tile atomically. Individual GL calls can exceed this budget.
- Cell bounds are tested against camera, reflected or light planes. Test for edge popping during camera spins and under bridges.
- Compare build 264 and candidate on the same handset, route, settings, starting temperature and weather. Run Impostazioni → Archivio → Prova prestazioni. Compare average, 1% lows, hitches and temperature. The candidate adds counts over 20 ms and identifies hitches following uploads or resolution changes. Repeat after 15 min online, compare against the S26, and look for flicker, water seams and missing buildings. CI has no on-device rendering check.

## A/B on a real phone
Keep Realistica, resolution scale, graphics settings, hour, and camera the same. In the debug APK, the existing benchmark supports a new `citycells` switch. A held Rialto test:
```sh
adb shell am start -S -n com.blazebaal.venice/.MainActivity --es bench_mode real --ez bench_perf true --ez bench_start true --ez bench_drive true --es bench_phases 1000 --es bench_cycle citycells --ez bench_uncap true --es bench_scale 0.75
adb logcat -s VenicePerf
```
Compare CYCLE lines with off=none (new culling active) and off=citycells (added city draw-range filtering disabled, other optimizations still on). Discard the first round, compare several rounds at similar temperature. Check per-second vertices/draws as well as frame time. The existing generic/detail culling remains on in both conditions. To compare actual gameplay and stutter, also run the built-in phone benchmark in Realistica on build 264 and the candidate, using identical settings and a similar starting temperature.

Acceptance: no missing buildings/shadows/trees during a camera spin, at sunrise/night or when driving quickly through tile boundaries. Verify close and distant facades around the LOD transition, reflections, and 1% lows during streaming. 