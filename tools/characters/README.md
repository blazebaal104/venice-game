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
- `chr_preview.py` - reads a `.chr` like the game does and draws it posed, to check a bake without a phone.

The sources (Rocketbox library, MetaHuman exports, free clothing packs) live outside the repo, on the W: drive
(`W:\GTACTV_Characters`).
