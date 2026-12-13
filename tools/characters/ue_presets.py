"""Run inside the Unreal Editor (MetaHuman plugin, signed in): for one MetaHuman Creator preset, duplicate it,
auto-rig it and fetch its textures (Epic's cloud), build it with the OPTIMIZED pipeline and export FBX meshes and
PNG pictures for mhp_bake.py.   preset_export(name, out_root='W:/GTACTV_Characters/MetaHuman_Presets', quality='LOW')"""
import os, unreal

def preset_export(name, out_root='W:/GTACTV_Characters/MetaHuman_Presets', quality='LOW'):
    at = unreal.EditorAssetLibrary
    dst = f'/Game/Presets/{name}'
    if not at.does_asset_exist(dst): at.duplicate_asset(f'/MetaHumanCharacter/Optional/Presets/{name}', dst)
    c = unreal.load_asset(dst)
    sub = unreal.get_editor_subsystem(unreal.MetaHumanCharacterEditorSubsystem)
    if not sub.is_object_added_for_editing(c): sub.try_add_object_to_edit(c)
    p = unreal.MetaHumanCharacterAutoRiggingRequestParams(); p.blocking = True; p.report_progress = False; p.rig_type = unreal.MetaHumanRigType.JOINTS_ONLY
    sub.request_auto_rigging(character=c, params=p)
    t = unreal.MetaHumanCharacterTextureRequestParams(); t.blocking = True; t.report_progress = False
    sub.request_texture_sources(character=c, params=t)
    b = unreal.MetaHumanCharacterEditorBuildParameters()
    b.pipeline_type = unreal.MetaHumanDefaultPipelineType.OPTIMIZED
    b.pipeline_quality = getattr(unreal.MetaHumanQualityLevel, quality)
    b.absolute_build_path = f'/Game/MHBuilt/{name}'; b.common_folder_path = '/Game/MHBuilt/Common'
    b.enable_wardrobe_item_validation = False
    try: sub.build_meta_human(character=c, params=b)
    except Exception as e: unreal.log_warning(f'{name} build: {e}')        # the shared face control rig complains; the build is there
    root = f'/Game/MHBuilt/{name}/{name}'
    out = f'{out_root}/{name}'; os.makedirs(out + '/export', exist_ok=True); os.makedirs(out + '/tex', exist_ok=True)
    def fbx(asset, path):
        if asset is None: return
        t = unreal.AssetExportTask(); t.object = asset; t.filename = path; t.automated = True; t.prompt = False; t.replace_identical = True
        o = unreal.FbxExportOption(); o.set_editor_property('export_morph_targets', False); o.set_editor_property('level_of_detail', False); t.options = o
        unreal.Exporter.run_asset_export_task(t)
    def png(asset, path):
        t = unreal.AssetExportTask(); t.object = asset; t.filename = path; t.automated = True; t.prompt = False; t.replace_identical = True
        t.exporter = unreal.TextureExporterPNG(); unreal.Exporter.run_asset_export_task(t)
    fbx(unreal.load_asset(f'{root}/Face/SKM_{name}_FaceMesh'), out + '/export/face.fbx')
    fbx(unreal.load_asset(f'{root}/Body/SKM_{name}_BodyMesh'), out + '/export/body.fbx')
    fbx(unreal.load_asset(f'{root}/Clothing/{name}_Outfits'), out + '/export/outfit.fbx')
    ar = unreal.AssetRegistryHelpers.get_asset_registry()
    grooms = []
    for a in ar.get_assets_by_path(root + '/Grooms', recursive=False):
        n = str(a.asset_name)
        if n.endswith('CardsMesh_Group0_LOD2'):
            fbx(unreal.load_asset(str(a.package_name)), out + '/export/' + n + '.fbx'); grooms.append(n.split('_CardsMesh_')[0])
    for a in ar.get_assets_by_path(root, recursive=True):
        if str(a.asset_class_path.asset_name) == 'Texture2D':
            n = str(a.asset_name)
            if any(k in n for k in ('T_Head_LOD5to7_BC', 'T_Head_LOD5to7_SRMF', 'T_Body_BC', 'T_Body_SRMF', 'T_EyeIrisL_BC', 'T_EyeScleraL_BC', 'T_Teeth_BC')):
                png(unreal.load_asset(str(a.package_name)), out + '/tex/' + n + '.png')
    flt = unreal.ARFilter(class_paths=[unreal.TopLevelAssetPath('/Script/Engine', 'Texture2D')], package_paths=['/MetaHumanCharacter/Optional/Grooms/GroomAssets'], recursive_paths=True)
    for a in ar.get_assets(flt):
        n = str(a.asset_name)
        if any(n == g + '_CardsAtlas_Attribute' for g in grooms): png(unreal.load_asset(str(a.package_name)), out + '/tex/' + n + '.png')
    if sub.is_object_added_for_editing(c): sub.remove_object_to_edit(c)
    return grooms
