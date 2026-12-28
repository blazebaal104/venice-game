# HDR light and the HDR screen

Realistica only. Semplice draws in 8 bits and has neither.

## The eye (`core/EyeAdapt.kt`, `render/EyeMeter.kt`) - on by default
- The finished scene is shrunk to 16 x 9 points about 12 times a second and read back without waiting for the GPU.
- The exposure moves by how the picture differs from the usual one of the last ~50 s, **not** by a fixed target. A view that stays the same always returns to the look as made, at any hour. Don't add per-hour numbers here.
- Limits: opens at most +0.5 stop, closes at most -0.4. Closing takes about 0.5 s, opening 1.3 s. Differences under 0.35 stops do nothing (looking around must not pump).

## The HDR screen (`render/HdrScreen.kt`) - off by default
- Window: RGBA16F in extended sRGB. Android 15+, an HDR screen, and a phone that tells its HDR/SDR ratio. Otherwise the ordinary window.
- `hdrBoost` in `MOBILE_FS` and `COMPOSITE_FS`: up to `uHdr.y` nothing changes; above, up to `uHdr.x` times white. `uHdr.x` = 0 must stay bit-identical to the ordinary picture. Passes that draw into ordinary pictures (photo, scanner, doorway) reset it to 0.
- The phone decides how bright: `Display.hdrSdrRatio` is followed all the time, and 1 means no HDR. Pages and menus ask for no HDR.
- The window's pixels can't change while it lives, so the switch takes effect with a new page, made from the main menu.
- If the game closes before showing a picture with HDR on, the next start switches it off.
- A float window can't be copied to RGBA8 or read as bytes: see `freezeFrame` and `evidence`.
- Emulator: `--ez hdr_force true` tries the window without an HDR screen.
