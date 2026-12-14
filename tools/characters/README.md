# Characters

People for the game (character creator now, the boat's driver and NPCs next), as `.chr` files in
`app/src/main/assets/characters/` with their pictures in `tex/` and portraits in `thumbs/`.

- `chr_writer.py` - the file format (documented at the top), shared by both bakers.
- `mh_bake.py` - MetaHumans, from the glb files of the-hosts-selection pipeline (Unreal export -> Blender -> glb).
  All MetaHumans are baked together: every face is carried onto every other one (matched through the shared UV
  layout) as a face blend, which is what the creator's VOLTO page mixes.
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
(omit fix=1 for the old build-164 assembly). Creator thumbnails:
`python3 -I make_thumbs.py` -> assets/characters/thumbs/*.webp.
