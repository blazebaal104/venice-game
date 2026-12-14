"""Prototype: headless garment thumbnail via SceneCapture2D in UnrealEditor-Cmd.

  UnrealEditor-Cmd.exe MyProject.uproject -run=pythonscript -script=render_thumb.py \
      -EnablePlugins="PythonScriptPlugin" -unattended -nop4 -nosplash -AllowCommandletRendering
(no -nullrhi: real RHI needed). Read-only wrt project; writes only under OUT.
Spawns body+garment in a blank unsaved map, captures front view (body faces +Y).
Findings baked in: lights must be MOVABLE (unbuilt map), auto-exposure never
adapts in a commandlet (no tick), manual exposure bias is EV100 (lower=brighter),
keep RectLight editor plane out of the camera frustum.
Rotator positional order is (roll, pitch, yaw) in UE Python!
"""
import unreal, os, time

OUT = r"W:\GTACTV_Characters\wardrobe_export\thumbs"
os.makedirs(OUT, exist_ok=True)
log = open(os.path.join(OUT, "thumb.log"), "w")
T0 = time.time()
def p(*a):
    s = "[%6.1fs] " % (time.time() - T0) + " ".join(str(x) for x in a)
    log.write(s + "\n"); log.flush(); unreal.log(s)

try:
    p("thumbnail-ish API:", [n for n in dir(unreal) if "humbnail" in n])
    hoodie = unreal.EditorAssetLibrary.load_asset(
        "/Game/Fab/MetaHuman/Hoodie/meshes/m_med_nrw_top_hoodie_nrm")
    body = unreal.EditorAssetLibrary.load_asset(
        "/Game/Fab/MetaHuman/Hoodie/meshes/m_med_nrw_CombinedSkelMesh")
    p("hoodie", hoodie.get_class().get_name(), "body", body.get_class().get_name())
    bb = hoodie.get_bounding_box()
    p("hoodie bbox min", bb.min, "max", bb.max)

    unreal.EditorLoadingAndSavingUtils.new_blank_map(False)
    eas = unreal.get_editor_subsystem(unreal.EditorActorSubsystem)
    world = unreal.EditorLevelLibrary.get_editor_world()

    def spawn(cls, loc, rot=None):
        return eas.spawn_actor_from_class(cls, loc, rot or unreal.Rotator(0, 0, 0))

    ba = spawn(unreal.SkeletalMeshActor, unreal.Vector(0, 0, 0))
    ba.get_component_by_class(unreal.SkeletalMeshComponent).set_skeletal_mesh_asset(body)
    ga = spawn(unreal.StaticMeshActor, unreal.Vector(0, 0, 0))
    ga.get_component_by_class(unreal.StaticMeshComponent).set_static_mesh(hoodie)

    plain = unreal.EditorAssetLibrary.load_asset(
        "/Engine/BasicShapes/BasicShapeMaterial")
    p("plain material", plain)
    bc = ba.get_component_by_class(unreal.SkeletalMeshComponent)
    for i in range(16):
        try: bc.set_material(i, plain)
        except Exception: break
    ga.get_component_by_class(unreal.StaticMeshComponent).set_mobility(
        unreal.ComponentMobility.MOVABLE)

    cube = unreal.EditorAssetLibrary.load_asset("/Engine/BasicShapes/Cube")
    for loc, scale in ((unreal.Vector(0, -140, 100), unreal.Vector(5, 0.1, 4)),
                       (unreal.Vector(0, 0, -5), unreal.Vector(5, 5, 0.1))):
        pa = spawn(unreal.StaticMeshActor, loc)
        c = pa.get_component_by_class(unreal.StaticMeshComponent)
        c.set_static_mesh(cube); pa.set_actor_scale3d(scale)
        c.set_cast_shadow(False); c.set_mobility(unreal.ComponentMobility.MOVABLE)
        c.set_material(0, plain)

    def movable(actor, comp_cls):
        c = actor.get_component_by_class(comp_cls)
        c.set_mobility(unreal.ComponentMobility.MOVABLE)
        return c

    dl = spawn(unreal.DirectionalLight, unreal.Vector(0, 0, 300),
               unreal.Rotator(0, -45, -60))  # roll,pitch,yaw
    movable(dl, unreal.DirectionalLightComponent).set_intensity(6.0)
    sl = spawn(unreal.SkyLight, unreal.Vector(0, 0, 300))
    movable(sl, unreal.SkyLightComponent).set_intensity(2.0)
    rl = spawn(unreal.RectLight, unreal.Vector(120, 340, 200),
               unreal.Rotator(0, -15, -90))
    rlc = movable(rl, unreal.RectLightComponent)
    rlc.set_intensity(8.0)
    rlc.set_editor_property("source_width", 250.0)
    rlc.set_editor_property("source_height", 250.0)

    rt = unreal.RenderingLibrary.create_render_target2d(
        world, 512, 512, unreal.TextureRenderTargetFormat.RTF_RGBA8)
    cap = spawn(unreal.SceneCapture2D, unreal.Vector(0, 300, 122),
                unreal.Rotator(0, 0, -90))
    cc = cap.get_component_by_class(unreal.SceneCaptureComponent2D)
    cc.set_editor_property("texture_target", rt)
    cc.set_editor_property("capture_source",
                           unreal.SceneCaptureSource.SCS_FINAL_COLOR_LDR)
    cc.set_editor_property("fov_angle", 32.0)
    cc.set_editor_property("capture_every_frame", False)
    cc.set_editor_property("capture_on_movement", False)
    p("cc show/flag props:",
      [n for n in dir(cc) if "show" in n.lower() or "flag" in n.lower()])

    def set_ev(ev):
        pp = cc.get_editor_property("post_process_settings")
        pp.set_editor_property("override_auto_exposure_method", True)
        pp.set_editor_property("auto_exposure_method",
                               unreal.AutoExposureMethod.AEM_MANUAL)
        pp.set_editor_property("override_auto_exposure_bias", True)
        pp.set_editor_property("auto_exposure_bias", ev)
        cc.set_editor_property("post_process_settings", pp)
        cc.set_editor_property("post_process_blend_weight", 1.0)

    def shoot(name):
        t = time.time(); cc.capture_scene(); cc.capture_scene()
        unreal.RenderingLibrary.export_render_target(world, rt, OUT, name + ".png")
        fn = os.path.join(OUT, name + ".png")
        p(name, "%.2fs" % (time.time() - t), os.path.getsize(fn))

    set_ev(-7.0)
    # garment fabric shaders compile async; keep capturing until they land
    for i in range(12):
        t = time.time(); cc.capture_scene()
        p("warm capture", i, "%.2fs" % (time.time() - t))
        if i in (0, 5, 11):
            unreal.RenderingLibrary.export_render_target(
                world, rt, OUT, "hoodie_thumb_warm%d.png" % i)
        time.sleep(3)
    shoot("hoodie_thumb")
    p("DONE")
except Exception as e:
    import traceback
    p("ERROR", e); p(traceback.format_exc())
log.close()

# FINDINGS (2026-12-14, UE 5.9, RX 7700 XT, PC idle 1-15% CPU):
# - Pipeline works: ~20s editor startup (114s first run), capture+export
#   ~0.02-0.15s/shot at 512x512. Batch of 86 in one launch = startup + ~1min.
# - Body faces +Y; camera (0,300,122) yaw=-90 fov32 frames torso/full body.
# - Garment alone renders correctly (thumb_test/diag_hoodie_alone_plain.png);
#   on the CombinedSkelMesh body it is fully occluded (garment inside body
#   volume; even 1.05x scale did not clear it in test).
# - BLOCKER for real fabric look: Fab materials render BLACK. Project has
#   107 materials with no cached shadermap (never compiled in editor GUI);
#   commandlet shader compilation never completes/applies (tested: 90s wait,
#   recompile_material on root M_fabric_simpler, -d3d11/SM5). Plain-material
#   override renders as grey checker (default material fallback).
# - Fix options: open project in editor GUI once and let shaders compile,
#   then this script should produce real fabric thumbnails; or render
#   locally from exported GLB+textures (recommended, see report).
# - No Python thumbnail-export API (only ThumbnailInfo/AssetThumbnailWidget).
