"""Run inside UnrealEditor-Cmd (UE 5.9) headless to export Fab MetaHuman garments.

  UnrealEditor-Cmd.exe MyProject.uproject -run=pythonscript -script=export_fab.py \
      -EnablePlugins="PythonScriptPlugin,GLTFExporter" -unattended -nop4 -nosplash -nullrhi

Garment meshes in these packs are unskinned StaticMeshes in body space (the
*_CombinedSkelMesh assets are body-only), so this exports each garment mesh as
.glb plus its material parameters and AO/mask/diffuse textures, and a few
body meshes; skinning (weight transfer from the body) happens VM-side in
skin_garments.py. Read-only wrt project assets; writes only under OUT.
"""
import unreal, os, json, re

OUT = r"W:\GTACTV_Characters\wardrobe_export"
ROOT = "/Game/Fab/MetaHuman"
os.makedirs(os.path.join(OUT, "glb"), exist_ok=True)
os.makedirs(os.path.join(OUT, "tex"), exist_ok=True)
log = open(os.path.join(OUT, "export.log"), "w")
def p(*a):
    s = " ".join(str(x) for x in a); log.write(s + "\n"); log.flush(); unreal.log(s)

try:
    from PIL import Image
    p("PIL available")
except Exception as e:
    Image = None; p("no PIL", e)

# id, folder, slot, body-shape prefix to pick (None = explicit meshes), explicit mesh asset paths
STD = [
    ("boots", "Boots", "shoes", "m_med_nrw"), ("cargo", "Cargopants", "bottom", "m_med_nrw"),
    ("sneakers_casual", "CasualSneakers", "shoes", "m_med_nrw"), ("flats", "Flats", "shoes", "f_med_nrw"),
    ("flipflops", "Flipflops", "shoes", "m_med_nrw"), ("hightop", "Hightop", "shoes", "m_med_nrw"),
    ("hoodie", "Hoodie", "top", "m_med_nrw"), ("jeans", "Jeans", "bottom", "m_med_nrw"),
    ("jeans_akn", "Jeansakn", "bottom", "m_med_nrw"), ("jeans_mcf", "Jeansmcf", "bottom", "m_med_nrw"),
    ("jeans_slim", "Jeans_slm", "bottom", "m_med_nrw"), ("loafers", "Loafers", "shoes", "m_med_nrw"),
    ("crewneck", "OA_Crewneckt", "top", "m_med_nrw"), ("crewneck_tk", "OA_CrewnecktTk", "top", "m_med_nrw"),
    ("crop_3q", "OA_TCrop3QSlv", "top", "f_med_nrw"), ("crop_lngcuf", "OA_TCropLngCufSlv", "top", "f_med_nrw"),
    ("crop_lng", "OA_TCropLngSlv", "top", "f_med_nrw"), ("crop_pushcuf", "OA_TCropPushCufSlv", "top", "f_med_nrw"),
    ("tshirt_3q", "OA_Tshirt3QSlv", "top", "m_med_nrw"), ("tshirt_lngcuf", "OA_TshirtLngCufSlv", "top", "m_med_nrw"),
    ("tshirt_lng", "OA_TshirtLngSlv", "top", "m_med_nrw"), ("tshirt_pushcuf", "OA_TshirtPushCufSlv", "top", "m_med_nrw"),
    ("tshirt_tk_3q", "OA_TshirtTk3QSlv", "top", "m_med_nrw"), ("tshirt_tk_lngcuf", "OA_TshirtTkLngCufSlv", "top", "m_med_nrw"),
    ("tshirt_tk_lng", "OA_TshirtTkLngSlv", "top", "m_med_nrw"), ("tshirt_tk_pushcuf", "OA_TshirtTkPushCufSlv", "top", "m_med_nrw"),
    ("oxfords", "Oxfords", "shoes", "m_med_nrw"), ("running", "Runningshoes", "shoes", "m_med_nrw"),
    ("shorts", "Shorts", "bottom", "m_med_nrw"), ("sweater", "Sweater", "top", "m_med_nrw"),
    ("yoga_akn", "Yogaakn", "bottom", "f_med_nrw"), ("yoga_full", "Yogaful", "bottom", "f_med_nrw"),
]
SPECIAL = [
    ("arcj_shorts", "bottom", ["ARCJ_SHORTS/ARCJ_SHORTS"]),
    ("crew_tee", "top", ["Crew_Neck_T-Shirt/Mesh/MH_SKM_Crew_Neck_T-Shirt"]),
    ("sneakers_custom", "shoes", ["Custom_Sneakers/Meshes/SM_Custom_Sneakers_LOD0"]),
    ("casual_f", "outfit", ["Casual_F_Outfit/Meshes/SM_F_Casual_Shirt", "Casual_F_Outfit/Meshes/SM_F_Casual_Pant"]),
    ("casual_m", "outfit", ["Casual_M_Outfit/Meshes/SM_M_Casual_Shirt", "Casual_M_Outfit/Meshes/SM_M_Casual_Pant"]),
    ("half_outfit", "outfit", ["Half_TshirtAndJean/Meshes/SM_Half_TShirt", "Half_TshirtAndJean/Meshes/SM_HJeans"]),
    ("khaos_mdf255", "outfit", ["KhaosMDF255/Meshes/SM_KhaosMDF255_Size6_Garment"]),
    ("tank_khaos", "top", ["KhaosTankTopA/Meshes/SM_KhaosTankTopA_Size2_Garment"]),
    ("shirt_02", "top", ["Shirt_02/Meshes/SM_Shirt_02_man"]),
    ("shirt_03", "top", ["Shirt_03/Meshes/SM_Shirt_03_man"]),
    ("shirt_05", "top", ["Shirt_05/Meshes/SM_Shirt_05_man"]),
    ("street01", "outfit", ["Street_Wear_01/Meshes/Street_Wear_Combined_Mesh_A"]),
    ("street12", "outfit", ["Street_Wear_12/Meshes/SKM_Hoodie_Streetwear_12", "Street_Wear_12/Meshes/SKM_Short_Streetwear_12"]),
    ("street12_shoes", "shoes", ["Street_Wear_12/Meshes/SKM_Shoes_Streetwear_12"]),
    ("techwear", "outfit", ["techwearOutfit/Meshes/techwear_bodyShapeG_outfit_LOD0"]),
    ("techwear_shoes", "shoes", ["techwearOutfit/Meshes/techwear_bodyShapeG_shoes_LOD0"]),
]
BODIES = {
    "body_m_med_nrw": "Hoodie/meshes/m_med_nrw_CombinedSkelMesh",
    "body_f_med_nrw": "Hoodie/meshes/f_med_nrw_CombinedSkelMesh",
    "body_tall_m": "Casual_M_Outfit/Common/SourceBodies/SK_Metahuman_Tall_Normal_Male",
    "body_tall_mid_m": "Shirt_02/Meshes/SK_Shape_tall_mid_man",
    "body_bof2": "Street_Wear_12/Meshes/SKM_bodyShapeBof2_CombinedSkelMesh_bodyShapeBof2_CombinedSkelMesh",
    "body_g": "techwearOutfit/Meshes/bodyShapeG_CombinedSkelMesh",
    "body_khaos2": "KhaosTankTopA/BodyShapes/SK_KhaosTankTopA_Size2_CombinedSkelMesh",
    "body_khaos6": "KhaosMDF255/BodyShapes/SK_KhaosMDF255_Size6_CombinedSkelMesh",
}

ar = unreal.AssetRegistryHelpers.get_asset_registry()
mel = unreal.MaterialEditingLibrary
TEX_PARAMS = ("AO", "Masks", "Mask", "Diffuse", "BaseColor", "Albedo Texture", "Albedo RGB_Mask", "CustomStitch")

def export_asset(obj, filename):
    task = unreal.AssetExportTask()
    task.object = obj; task.filename = filename
    task.automated = True; task.replace_identical = True; task.prompt = False
    task.write_empty_files = False
    ok = unreal.Exporter.run_asset_export_task(task)
    return ok, os.path.getsize(filename) if os.path.exists(filename) else -1

def materials_of(obj):
    mats = []
    if isinstance(obj, unreal.SkeletalMesh):
        for m in obj.get_editor_property("materials"):
            mats.append(m.get_editor_property("material_interface"))
    else:
        i = 0
        while i < 16:
            try: m = obj.get_material(i)
            except Exception: break
            if not m: break
            mats.append(m); i += 1
    return mats

def dump_material(gid, idx, mat):
    info = {"path": mat.get_path_name() if mat else None, "tex": {}, "vec": {}}
    if not mat: return info
    if isinstance(mat, unreal.MaterialInstance):
        for tp in mel.get_texture_parameter_names(mat):
            if str(tp) in TEX_PARAMS:
                v = mel.get_material_instance_texture_parameter_value(mat, tp)
                if v:
                    fn = os.path.join(OUT, "tex", "%s__%d__%s.png" % (gid, idx, re.sub(r"[^A-Za-z0-9]+", "_", str(tp))))
                    if not os.path.exists(fn):
                        ok, size = export_asset(v, fn)
                        p("  tex", gid, idx, tp, ok, size)
                        if Image and ok and size > 0:
                            try:
                                im = Image.open(fn)
                                if max(im.size) > 1024:
                                    im.thumbnail((1024, 1024))
                                    im.save(fn)
                            except Exception as e: p("  tex resize err", e)
                    info["tex"][str(tp)] = os.path.basename(fn)
        for vp in mel.get_vector_parameter_names(mat):
            v = mel.get_material_instance_vector_parameter_value(mat, vp)
            if v: info["vec"][str(vp)] = [v.r, v.g, v.b, v.a]
    return info

manifest = {}
def do_garment(gid, slot, mesh_paths):
    entry = {"slot": slot, "meshes": []}
    for mi, path in enumerate(mesh_paths):
        obj = unreal.EditorAssetLibrary.load_asset(path)
        if not obj:
            p("MISSING", gid, path); entry["meshes"].append({"path": path, "error": "missing"}); continue
        fn = os.path.join(OUT, "glb", "%s__%d.glb" % (gid, mi))
        ok, size = export_asset(obj, fn)
        mats = [dump_material(gid, i, m) for i, m in enumerate(materials_of(obj))]
        p("GARMENT", gid, mi, obj.get_class().get_name(), ok, size, "mats", len(mats))
        entry["meshes"].append({"path": path, "class": obj.get_class().get_name(),
                                "glb": os.path.basename(fn), "materials": mats})
    manifest[gid] = entry

for gid, folder, slot, prefix in STD:
    assets = ar.get_assets_by_path("%s/%s" % (ROOT, folder), recursive=True)
    cands = []
    for a in assets:
        name = str(a.asset_name)
        if str(a.asset_class_path.asset_name) != "StaticMesh": continue
        if not name.startswith(prefix + "_"): continue
        if "Combined" in name: continue
        if re.search(r"lod[123]|_LOD[123]", name): continue
        cands.append(str(a.package_name))
    if len(cands) != 1:
        p("STD CANDIDATES", gid, cands)
    if cands:
        do_garment(gid, slot, cands[:1])

for gid, slot, rels in SPECIAL:
    do_garment(gid, slot, ["%s/%s" % (ROOT, r) for r in rels])

for bid, rel in BODIES.items():
    obj = unreal.EditorAssetLibrary.load_asset("%s/%s" % (ROOT, rel))
    if not obj:
        p("BODY MISSING", bid, rel); continue
    fn = os.path.join(OUT, "glb", bid + ".glb")
    ok, size = export_asset(obj, fn)
    p("BODY", bid, obj.get_class().get_name(), ok, size)

json.dump(manifest, open(os.path.join(OUT, "export_manifest.json"), "w"), indent=1)
p("DONE", len(manifest))
log.close()
