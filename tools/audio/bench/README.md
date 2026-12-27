The game's real mixer on the desktop: compile `Fake*.kt`, `Settings.kt`, `Run.kt` with `audio/*.kt`, `core/StationSound.kt`, `core/SoundPack.kt`, `core/Motors.kt` and the rest of `core`, then
`java -Dassets=app/src/main/assets -cp ... RunKt <out dir> [scenes, e.g. 06,07] [motor 0-8]`; `cmp.py <before> <after>`; `clicks.py <dir> 6`. See docs/sound.md.
