"""Blender 4.2 background script: build a hierarchical GLB from mjcf_extract output.

Usage:
  Blender -b --python blender_build_glb.py -- <scene.json> <arrays.npz> <out.glb>
"""
import json
import sys

import bpy
import numpy as np
from mathutils import Matrix, Quaternion, Vector


def quat_to_mat(q):
    w, x, y, z = q
    n = w * w + x * x + y * y + z * z
    if n < 1e-12:
        return np.eye(3, dtype=np.float64)
    s = 2.0 / n
    wx, wy, wz = s * w * x, s * w * y, s * w * z
    xx, xy, xz = s * x * x, s * x * y, s * x * z
    yy, yz, zz = s * y * y, s * y * z, s * z * z
    return np.array(
        [
            [1.0 - (yy + zz), xy - wz, xz + wy],
            [xy + wz, 1.0 - (xx + zz), yz - wx],
            [xz - wy, yz + wx, 1.0 - (xx + yy)],
        ],
        dtype=np.float64,
    )


def reset_scene():
    bpy.ops.wm.read_factory_settings(use_empty=True)
    # clear any leftover data
    for coll in (
        bpy.data.objects,
        bpy.data.meshes,
        bpy.data.materials,
        bpy.data.images,
        bpy.data.armatures,
    ):
        for item in list(coll):
            try:
                coll.remove(item)
            except Exception:
                pass


def make_material(name, spec):
    mat = bpy.data.materials.new(name=name)
    mat.use_nodes = True
    bsdf = mat.node_tree.nodes.get("Principled BSDF")
    rgba = spec.get("rgba", [0.8, 0.8, 0.8, 1.0])
    # Blender expects linear color; MuJoCo rgba is linear already
    bsdf.inputs["Base Color"].default_value = (rgba[0], rgba[1], rgba[2], 1.0)
    bsdf.inputs["Metallic"].default_value = float(spec.get("metallic", 0.1))
    bsdf.inputs["Roughness"].default_value = float(spec.get("roughness", 0.55))
    return mat


def main():
    argv = sys.argv
    if "--" in argv:
        argv = argv[argv.index("--") + 1 :]
    else:
        argv = argv[1:]
    scene_json, npz_path, out_glb = argv[0], argv[1], argv[2]

    with open(scene_json) as f:
        scene = json.load(f)
    arrays = np.load(npz_path)

    reset_scene()
    scene_col = bpy.context.scene.collection

    # root empty (identity): keeps MuJoCo Z-up world; glTF exporter converts to Y-up once
    root = bpy.data.objects.new("go2_root", None)
    root.empty_display_size = 0.1
    scene_col.objects.link(root)

    body_objs = {}
    body_by_id = {b["id"]: b for b in scene["bodies"]}
    # create body empties in id order (parents always have smaller ids in MuJoCo)
    for b in scene["bodies"]:
        if b["is_world"]:
            continue
        name = b["name"]
        obj = bpy.data.objects.new(name, None)
        obj.empty_display_size = 0.05
        scene_col.objects.link(obj)
        pos = b["pos"]
        quat = b["quat"]  # wxyz
        obj.location = Vector((pos[0], pos[1], pos[2]))
        obj.rotation_mode = "QUATERNION"
        obj.rotation_quaternion = Quaternion((quat[0], quat[1], quat[2], quat[3]))
        parent = body_by_id.get(b["parent"])
        if parent is None or parent["is_world"]:
            obj.parent = root
        else:
            obj.parent = body_objs.get(parent["id"], root)
        obj.matrix_parent_inverse = Matrix.Identity(4)
        body_objs[b["id"]] = obj

    materials = {name: make_material(name, spec) for name, spec in scene["materials"].items()}
    materials.setdefault("default", make_material("default", {"rgba": [0.7, 0.7, 0.7, 1]}))

    for g in scene["geoms"]:
        idx = g["array"]
        verts = np.asarray(arrays["v%d" % idx], dtype=np.float64)
        normals = np.asarray(arrays["n%d" % idx], dtype=np.float64)
        faces = np.asarray(arrays["f%d" % idx], dtype=np.int32)

        mesh = bpy.data.meshes.new("%s_%s" % (g["body_name"], g["mesh"]))
        mesh.from_pydata(verts.tolist(), [], faces.tolist())
        mesh.update(calc_edges=True)

        # custom split normals from MuJoCo compiled normals
        try:
            mesh.normals_split_custom_set_from_vertices([tuple(n) for n in normals.tolist()])
        except Exception:
            pass
        if not mesh.polygons:
            pass
        for p in mesh.polygons:
            p.use_smooth = True
        mesh.materials.append(materials.get(g["material"], materials["default"]))

        obj = bpy.data.objects.new("%s__%s" % (g["body_name"], g["mesh"]), mesh)
        scene_col.objects.link(obj)
        parent = body_objs.get(g["body"])
        if parent is not None:
            obj.parent = parent
            obj.matrix_parent_inverse = Matrix.Identity(4)

    # export GLB: Y-up conversion once; keep hierarchy and names
    bpy.ops.export_scene.gltf(
        filepath=out_glb,
        export_format="GLB",
        export_yup=True,
        export_apply=False,
        export_normals=True,
        export_tangents=False,
        export_texcoords=True,
        export_materials="EXPORT",
        export_cameras=False,
        export_lights=False,
        export_animations=False,
        export_extras=True,
        export_skins=False,
        export_morph=False,
    )
    print("exported GLB:", out_glb)


if __name__ == "__main__":
    main()
