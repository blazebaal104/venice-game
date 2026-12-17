# Realistica: performance pass 1
The goal is smoother gameplay on entry-level GPUs without switching to Semplice. This pass does not change the water, shaders, textures, shadows, render distances, population, or the simulation. It extends spatial culling to facades and vegetation and uses the light camera's frustum when submitting city shadow geometry. Facade cell bounds also avoid submitting cells to a LOD shader that would discard every fragment (with a conservative margin around the existing dither band).

Sub-cells are rebuilt on the existing tile builder threads from the existing baked/cache data; no rebake or cache-format bump is necessary. Grouping adds some CPU work during streaming and may increase draw calls when visible ranges are fragmented; the gain on individual GPUs must be measured.

## A/B on a real phone
Keep Realistica, resolution scale, graphics settings, hour, and camera the same. In the debug APK, the existing benchmark supports a new `citycells` switch. A held Rialto test:
```sh
adb shell am start -S -n com.blazebaal.venice/.MainActivity --es bench_mode real --ez bench_perf true --ez bench_start true --ez bench_drive true --es bench_phases 1000 --es bench_cycle citycells --ez bench_uncap true --es bench_scale 0.75
adb logcat -s VenicePerf
```
Compare CYCLE lines with off=none (new culling active) and off=citycells (new culling disabled). Discard the first round, compare several rounds at similar temperature. Check per-second vertices/draws as well as frame time. The existing generic/detail culling remains on in both conditions. To compare actual gameplay and stutter, also run the built-in phone benchmark in Realistica on build 264 and the candidate, using identical settings and a similar starting temperature.

Acceptance: no missing buildings/shadows/trees during a camera spin, at sunrise/night or when driving quickly through tile boundaries. Verify close and distant facades around the LOD transition, reflections, and 1% lows during streaming. Target a sustainable 30 FPS on budget devices, not a claim of guaranteed 60 FPS. Test on a budget phone and an S26 before publishing broadly.
