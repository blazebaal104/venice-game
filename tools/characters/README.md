# Characters

People for the game (character creator now, the boat's driver and NPCs next), as `.chr` files in
`app/src/main/assets/characters/` with their pictures in `tex/` and portraits in `thumbs/`.

- `chr_writer.py` - the file format (documented at the top), shared by both bakers.
- `mh_bake.py` - MetaHumans, from the glb files of the-hosts-selection pipeline (Unreal export -> Blender -> glb).
  It can bake every face onto every other one (matched through the shared UV layout) as a face blend for the
  creator's VOLTO page, but the shipped `.chr` files carry NO morphs (checked r14: 0 morphs in all 38 presets),
  so `Preset.morphs` is false everywhere and the VOLTO tab stays hidden. Baking morphs means flipping that
  flag for the presets that really carry them; a LogicTests test fails as the reminder.
  `python3 -I mh_bake.py OUT mh_marco=host_01.glb mh_giulia=host_02.glb mh_sara=host_03.glb`
- `rb_bake.py` - Microsoft Rocketbox avatars (MIT) with a Rocketbox idle, through Blender as the `bpy` module. It also
  makes the skin mask (where the body picture is skin) so the skin tone can change without touching the clothes.
  `python3 -I rb_bake.py OUT rb_m01 .../Avatars/Adults/Male_Adult_01 .../m_idle_breathe_01.max.fbx`
- `wardrobe_bake.py` - clothing-pack garments -> wardrobe parts: each garment baked once as an independent
  skinned `.chr` in `app/src/main/assets/characters/wardrobe/` (+ textures in `tex/`, `manifest.json`,
  `catalogue.kt.txt`), combined with any MetaHuman at load time. Never bake character x outfit combinations.
  Runs on Windows with plain python3 (`py -3 -m pip install numpy pillow` once):
  `py -3 wardrobe_bake.py ..\..\app\src\main\assets\characters --batch "W:\GTACTV_Characters\packs\some pack" --source "Pack name / URL" --licence "CC0"`
  or one garment: `py -3 wardrobe_bake.py OUT pack_jacket="W:\...\jacket.glb" --label "Giacca" --slot top`.
  The `.glb` must be skinned to the MetaHuman skeleton (export the garment worn by a MetaHuman from Unreal,
  or bind it to a MetaHuman armature in Blender; glTF Binary, skins + textures embedded). Material names
  decide the slot (`Jacket_Top`, `Jeans_Bottom`, `Sneaker_Shoes`, dress/skirt/hoodie/boot...; see `kind_of`
  in the script), body/skin/hair materials are skipped, textures are downscaled to 1024 (512 for shoes).
  Then paste the `Garment(...)` lines from `catalogue.kt.txt` into `Wardrobe.all` in `core/Look.kt`
  (append only) and record the pack in `wardrobe/LICENSES.txt`. Check a bake with
  `py -3 wardrobe_bake.py --self-test` (synthetic garment, no pack needed).
- `chr_preview.py` - reads a `.chr` like the game does and draws it posed, to check a bake without a phone.

The sources (Rocketbox library, MetaHuman exports, free clothing packs) live outside the repo, on the W: drive
(`W:\GTACTV_Characters`).
- `fab_export/` - the Fab MetaHuman clothing packs in MyProject 5.9: `export_fab.py` runs headless in
  UnrealEditor-Cmd (`-EnablePlugins="PythonScriptPlugin,GLTFExporter"`, no project changes) and exports
  each garment mesh (unskinned static meshes in body space; the CombinedSkelMesh assets are body-only)
  plus material parameters and AO/mask/diffuse textures; `skin_garments.py` then skins them VM-side by
  region-aware weight transfer from the matching body mesh and composes diffuse textures from the
  material mask/colour parameters. 48 garments baked 2026-12-14, each modelled on one medium body
  shape (mostly m_med_nrw; crop/yoga/flats/casual_f on f_med_nrw) and fitted at load time.

## Wardrobe fit fix (build 164 follow-up)
Garments modelled tight on one medium body clipped through broader presets.
`ChrData.loadLook` now: anchored scaling (tops from neck, bottoms from pelvis,
shoes grounded), per-vertex conforming to a clearance shell around the wearer
(region-aware), and covered body triangles dropped. Top-garment leg weights
(hems/cuffs following thighs) repaired in the .chr files by
`fix_garment_weights.py`; `skin_garments.py` region rule fixed for future bakes.
Preview any look: `python3 -I look_preview.py out.png preset=mhp_bruce top=fab_hoodie bottom=fab_jeans shoes=fab_boots fix=1`
(omit fix=1 for the old build-164 assembly). Creator thumbnails (solid renders, cropped per slot):
`xvfb-run -a ~/workspace/tools/render-venv/bin/python -I make_thumbs.py [visible|garments|hair|beard|styles]`
-> assets/characters/thumbs/*.webp. Regenerate the affected subset after any fitting change, or tiles stop
matching what tapping applies. Hidden garments keep stale thumbs on purpose (no tile); re-enabling one means
regenerating its thumb too. LogicTests checks every selector tile has a picture and no grid repeats one
(style tiles use hidden-garment representatives, never a copy of a visible garment's tile), and a saved
look code that names a since-hidden garment decodes to the procedural style in that slot.
Shader link audit (includes the character/studio programs):
`cd app/src/main/java/com/blazebaal/venice && python3 ../../../../../tools/audit/shader_link_check.py`.

## Seams, hems and streaks (30 December 2026)
`core/Cloth.kt` has the rules, `ChrData.loadLook` uses them, `baker/ClothTests.kt` checks every garment. In short: vertices that a
picture's cut doubles must share weights and the direction the cloth's thickness pushes them (`stitch`, last of all), four weights must
make 255 (`weights`: cut off one by one they gave saw teeth of up to 18 mm), and a hem is where the cloth ends, not where its picture is
cut (`ends`). `look_preview.py` doesn't have these three yet: it shows gaps and folded hems the game no longer has.
- `calm_streaks.py` - takes the scan's dark dashes out of `fab_street12_top0.jpg` (run once, on the original).
