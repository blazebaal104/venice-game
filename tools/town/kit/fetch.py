"""Models and surfaces of Poly Haven (CC0) for the town kit, made small: each model one mesh with its picture. Runs on GitHub. Usage: python3 fetch.py OUT models|textures"""
import bpy, sys, os, json, urllib.request, tempfile, numpy as np
from PIL import Image
OUT, WHAT = sys.argv[-2:]; UA = {'User-Agent': 'GTACTV/1.0 (https://github.com/blazebaal104/venice-game)'}
def get(u):
    for k in range(4):
        try: return urllib.request.urlopen(urllib.request.Request(u, headers=UA), timeout=90).read()
        except Exception as e: err = e
    raise err
MODELS = '''outdoor_table_chair_set_01 painted_wooden_chair_02 painted_wooden_chair_01 dining_chair_02 WoodenChair_01 bar_chair_round_01 folding_wooden_stool round_wooden_table_01 round_wooden_table_02 WoodenTable_02 plastic_monobloc_chair_01 gallinera_chair gallinera_table
 wicker_basket_01 wicker_basket_02 wooden_crate_01 wooden_crate_02 plastic_crate_01 plastic_crate_02 plastic_crate_03 cardboard_box_01 wine_barrel_01 wine_bottles_01 brass_goblets tea_set_01 croissant carrot_cake strawberry_chocolate_cake hamburger_buns bananas lemon food_apple_01 food_kiwi_01 food_lime_01 food_pomegranate_01 food_pears_asian_01 yellow_onion sweet_potato
 potted_plant_01 potted_plant_02 potted_plant_04 planter_box_01 planter_box_02 planter_pot_clay ceramic_vase_01 ceramic_vase_03 antique_ceramic_vase_01 brass_vase_01 wooden_display_shelves_01 wooden_bookshelf_worn book_encyclopedia_set_01 decorative_book_set_01 Shelf_01 vintage_cabinet_01 mantel_clock_01 standing_chalkboard_01 hand_truck modern_ceiling_lamp_01 hanging_industrial_lamp Lantern_01 GothicCabinet_01 metal_jug wooden_bowl_01 russian_food_cans_01 long_life_food CoffeeCart_01 ArmChair_01 painted_wooden_bench plastic_container wooden_cutting_board'''.split()
TEX = '''green_rough_planks wood_peeling_paint_weathered blue_painted_planks dark_wood wood_table_001 weathered_planks oak_veneer_01 rosewood_veneer1 painted_metal_shutter rusted_shutter metal_plate green_metal_rust rusty_painted_metal marble_01 terrazzo_tiles square_tiled_wall long_white_tiles brown_leather leather_red_02 hessian_230 rough_linen cotton_jersey wool_boucle poly_wool_herringbone caban denim_fabric
 polar_fleece knitted_fleece gingham_check plastered_wall_02 beige_wall_001 old_wooden_floor_01 herringbone_parquet ribbed_corduroy scuba_suede red_brick_plaster_patch_02 dark_paneled_wood wooden_panels bi_stretch crepe_satin'''.split()
if WHAT == 'textures':
    for t in TEX:
        try:
            f = json.loads(get('https://api.polyhaven.com/files/' + t))
            for k, n in (('Diffuse', 'd'), ('nor_gl', 'n')):
                p = f'{OUT}/{t}_{n}.jpg'; open(p, 'wb').write(get(f[k]['1k']['jpg']['url'])); im = Image.open(p).convert('RGB').resize((768, 768), Image.LANCZOS); im.save(p, quality=88)
            print('ok', t, flush=True)
        except Exception as e: print('NO', t, e, flush=True)
    sys.exit()
os.environ['T'] = ''
for m in MODELS:
    try:
        f = json.loads(get('https://api.polyhaven.com/files/' + m))['gltf']['1k']['gltf']; d = tempfile.mkdtemp(); p = d + '/' + m + '.gltf'; open(p, 'wb').write(get(f['url']))
        for k, v in f['include'].items(): os.makedirs(os.path.dirname(d + '/' + k), exist_ok=True); open(d + '/' + k, 'wb').write(get(v['url']))
        bpy.ops.wm.read_factory_settings(use_empty=True); bpy.ops.import_scene.gltf(filepath=p); obs = [o for o in bpy.data.objects if o.type == 'MESH']; n = 0
        for o in obs:
            o.data.calc_loop_triangles(); n += len(o.data.loop_triangles)
        lim = 9000
        for o in obs:
            if n > lim: q = o.modifiers.new('d', 'DECIMATE'); q.ratio = max(lim / n, 0.02)
        for im in bpy.data.images:
            if im.size[0] > 512 and im.has_data or im.size[0] > 512: im.scale(512, 512)
        lo = np.min([(o.matrix_world @ v.co)[:] for o in obs for v in o.data.vertices], 0); hi = np.max([(o.matrix_world @ v.co)[:] for o in obs for v in o.data.vertices], 0)
        bpy.ops.export_scene.gltf(filepath=f'{OUT}/{m}.glb', export_format='GLB', export_apply=True, export_image_format='JPEG', export_jpeg_quality=85)
        print('ok', m, n, 'tris', len(obs), 'parts', np.round(hi - lo, 2).tolist(), os.path.getsize(f'{OUT}/{m}.glb') // 1024, 'KB', flush=True)
        # a look at it
        s = bpy.context.scene; s.render.engine = 'BLENDER_WORKBENCH' if False else 'CYCLES'; s.cycles.samples = 12; s.cycles.use_denoising = False; s.render.resolution_x = s.render.resolution_y = 220; w = bpy.data.worlds.new('w'); s.world = w; w.use_nodes = True; w.node_tree.nodes['Background'].inputs[0].default_value = (.9, .93, 1, 1); w.node_tree.nodes['Background'].inputs[1].default_value = 1.1
        c = bpy.data.objects.new('c', bpy.data.cameras.new('c')); s.collection.objects.link(c); s.camera = c; import mathutils; mid = mathutils.Vector((lo + hi) / 2); r = float(np.linalg.norm(hi - lo)); dr = mathutils.Vector((.8, -1.3, .75)).normalized(); c.location = mid + dr * r * 1.6; c.rotation_euler = (-dr).to_track_quat('-Z', 'Y').to_euler(); s.render.filepath = f'{OUT}/look_{m}.png'; bpy.ops.render.render(write_still=True)
    except Exception as e: print('NO', m, repr(e)[:200], flush=True)
ls = sorted(q for q in os.listdir(OUT) if q.startswith('look_')); from PIL import ImageDraw
sh = Image.new('RGB', (10 * 180, -(-len(ls) // 10) * 180), (40, 40, 40)); dr = ImageDraw.Draw(sh)
for i, q in enumerate(ls): sh.paste(Image.open(OUT + '/' + q).convert('RGB').resize((178, 178)), (i % 10 * 180, i // 10 * 180)); dr.text((i % 10 * 180 + 4, i // 10 * 180 + 4), q[5:-4], fill=(255, 0, 0)); os.remove(OUT + '/' + q)
sh.save(OUT + '/looks.jpg', quality=88)
