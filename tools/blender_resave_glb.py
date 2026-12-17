"""Blender background script: re-serialize a GLB into plain glTF (no Draco, PNG textures).

Usage: Blender -b --python blender_resave_glb.py -- <in.glb> <out.glb>
Preserves node hierarchy, meshes, materials, textures and animations. Used only when the
native GLB requires GPU extensions unsupported by the target runtime.
"""
import sys
import bpy

argv = sys.argv
argv = argv[argv.index("--") + 1:] if "--" in argv else argv[1:]
src, dst = argv[0], argv[1]

bpy.ops.wm.read_factory_settings(use_empty=True)
bpy.ops.import_scene.gltf(filepath=src)
print("imported objects:", len(bpy.data.objects), "meshes:", len(bpy.data.meshes),
      "actions:", len(bpy.data.actions), "images:", len(bpy.data.images))
bpy.ops.export_scene.gltf(
    filepath=dst,
    export_format="GLB",
    export_draco_mesh_compression_enable=False,
    export_image_format="AUTO",
    export_animations=True,
    export_animation_mode="ACTIONS",
    export_nla_strips=True,
    export_skins=True,
    export_morph=True,
    export_yup=True,
    export_materials="EXPORT",
    export_extras=True,
)
print("resaved:", dst)
