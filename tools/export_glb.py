# Blender başsız (headless) dönüştürücü: .blend / .fbx / .obj → GLB
# Kullanım: blender -b --python tools/export_glb.py -- <kaynak> <çıktı.glb>
import bpy, sys
argv = sys.argv[sys.argv.index("--") + 1:]
src, out = argv[0], argv[1]
low = src.lower()
if low.endswith(".blend"):
    bpy.ops.wm.open_mainfile(filepath=src)
else:
    bpy.ops.wm.read_factory_settings(use_empty=True)
    if low.endswith(".fbx"):
        bpy.ops.import_scene.fbx(filepath=src)
    elif low.endswith(".obj"):
        bpy.ops.wm.obj_import(filepath=src)
# Sahne öğelerini at: kamera, ışık, zemin/arka plan düzlemleri
for o in list(bpy.data.objects):
    n = o.name.lower()
    if o.type in {"CAMERA", "LIGHT", "LIGHT_PROBE"} or any(k in n for k in ("ground", "floor", "backdrop", "plane", "studio", "hdri")):
        bpy.data.objects.remove(o, do_unlink=True)
bpy.ops.export_scene.gltf(
    filepath=out, export_format="GLB", export_apply=True, export_yup=True,
    export_cameras=False, export_lights=False, export_animations=False,
)
print("GLB yazıldı:", out)
