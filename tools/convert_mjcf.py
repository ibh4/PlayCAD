#!/usr/bin/env python3
"""Reusable MJCF -> GLB (+ assembly.json) converter.

Usage:
  convert_mjcf.py <model.xml> <out_dir> [--name go2] [--keyframe home] [--timeout 600]

Outputs in out_dir:
  <name>.glb           real visual geometry with preserved body hierarchy
  assembly.json        motion layer (bodies/joints/ranges) + display layer (parts, local matrices)
  clips.json           animation metadata stub (app fills motion clips or keeps empty)
Writes only to a local cache directory; never modifies source assets.
"""
import argparse
import json
import os
import subprocess
import sys
import time

HERE = os.path.dirname(os.path.abspath(__file__))
BLENDER_CANDIDATES = [
    "/Applications/Blender-4.2.23.app/Contents/MacOS/Blender",
    "/Applications/Blender.app/Contents/MacOS/Blender",
]


def find_blender():
    for p in BLENDER_CANDIDATES:
        if os.path.exists(p):
            return p
    return "blender"


def mujoco_to_gltf_vec(v):
    # Blender glTF exporter (+Y up) maps (x, y, z)_mujoco -> (x, z, -y)_gltf
    return [v[0], v[2], -v[1]]


def mujoco_to_gltf_quat(q):
    # wxyz, rotate frame by -90deg about X
    w, x, y, z = q
    # R_gltf = Rx(-90) * R_mujoco * Rx(90)  => quat' = qx * q * qx^-1
    # qx = (-90deg about X): (w=cos(-45)=c, x=sin(-45)=-c)
    c = 0.7071067811865476
    # multiply quaternions (wxyz)
    def mul(a, b):
        aw, ax, ay, az = a
        bw, bx, by, bz = b
        return [
            aw * bw - ax * bx - ay * by - az * bz,
            aw * bx + ax * bw + ay * bz - az * by,
            aw * by - ax * bz + ay * bw + az * bx,
            aw * bz + ax * by - ay * bx + az * bw,
        ]

    qx = [c, -c, 0.0, 0.0]
    qxi = [c, c, 0.0, 0.0]
    return mul(mul(qx, [w, x, y, z]), qxi)


def build_assembly(scene, glb_rel):
    bodies = scene["bodies"]
    body_by_id = {b["id"]: b for b in bodies}

    # display parts = rigid bodies that own visual geometry (real separable parts)
    parts = []
    for b in bodies:
        if b["is_world"]:
            continue
        geoms = [g for g in scene["geoms"] if g["body"] == b["id"]]
        if not geoms:
            continue
        bbox_min = [1e9, 1e9, 1e9]
        bbox_max = [-1e9, -1e9, -1e9]
        for g in geoms:
            for k in range(3):
                bbox_min[k] = min(bbox_min[k], g["bbox_min"][k])
                bbox_max[k] = max(bbox_max[k], g["bbox_max"][k])
        parent = body_by_id.get(b["parent"])
        joints = [j for j in scene["joints"] if j["body"] == b["id"]]
        parts.append(
            {
                "id": b["name"],
                "node": b["name"],
                "body_id": b["id"],
                "parent": None if (parent is None or parent["is_world"]) else parent["name"],
                "mjcf_local_position": b["pos"],
                "mjcf_local_quaternion_wxyz": b["quat"],
                "local_position": [round(v, 6) for v in mujoco_to_gltf_vec(b["pos"])],
                "local_quaternion_xyzw": [
                    round(v, 6) for v in mujoco_to_gltf_quat(b["quat"])[1:] + [mujoco_to_gltf_quat(b["quat"])[0]]
                ],
                "meshes": [g["mesh"] for g in geoms],
                "materials": sorted(set(g["material"] for g in geoms)),
                "mjcf_bbox_local_min": [round(v, 5) for v in bbox_min],
                "mjcf_bbox_local_max": [round(v, 5) for v in bbox_max],
                "bbox_local_min_gltf": [
                    round(bbox_min[0], 5),
                    round(bbox_min[2], 5),
                    round(-bbox_max[1], 5),
                ],
                "bbox_local_max_gltf": [
                    round(bbox_max[0], 5),
                    round(bbox_max[2], 5),
                    round(-bbox_min[1], 5),
                ],
                "joints": [
                    {
                        "name": j["name"],
                        "type": j["type"],
                        "axis_mjcf": j["axis"],
                        "axis_gltf": [round(v, 6) for v in mujoco_to_gltf_vec(j["axis"])],
                        "range": j["range"],
                        "limited": j["limited"],
                        "qpos_initial": j["qpos_initial"],
                        "qpos_addr": j["qpos_addr"],
                    }
                    for j in joints
                ],
            }
        )

    return {
        "model": scene.get("model_name", ""),
        "glb": glb_rel,
        "units": "meter",
        "up_axis": "glTF Y-up (converted once from MuJoCo Z-up)",
        "source_xml": scene["source_xml"],
        "keyframe": scene.get("keyframe"),
        "keyframe_qpos": scene.get("keyframe_qpos", []),
        "keyframe_base_position_gltf": (
            [scene["keyframe_qpos"][0], scene["keyframe_qpos"][2], -scene["keyframe_qpos"][1]]
            if len(scene.get("keyframe_qpos", [])) >= 3
            else None
        ),
        "bodies": bodies,
        "joints": scene["joints"],
        "materials": scene["materials"],
        "parts": parts,
        "mesh_count": len(scene["geoms"]),
        "body_count": len([b for b in bodies if not b["is_world"]]),
        "part_count": len(parts),
    }


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("xml")
    ap.add_argument("out_dir")
    ap.add_argument("--name", default=None)
    ap.add_argument("--keyframe", default=None)
    ap.add_argument("--timeout", type=int, default=900)
    ap.add_argument("--reuse", action="store_true", help="reuse cached outputs if present")
    args = ap.parse_args()

    os.makedirs(args.out_dir, exist_ok=True)
    name = args.name or os.path.splitext(os.path.basename(args.xml))[0]
    glb_path = os.path.join(args.out_dir, name + ".glb")
    assembly_path = os.path.join(args.out_dir, "assembly.json")
    clips_path = os.path.join(args.out_dir, "clips.json")
    meta_path = os.path.join(args.out_dir, "extract.json")
    npz_path = os.path.join(args.out_dir, "extract.npz")

    if args.reuse and os.path.exists(glb_path) and os.path.exists(assembly_path):
        print("reuse cached:", glb_path)
        return 0

    t0 = time.time()
    extract_cmd = [
        sys.executable,
        os.path.join(HERE, "mjcf_extract.py"),
        args.xml,
        npz_path,
        meta_path,
    ]
    if args.keyframe:
        extract_cmd += ["--keyframe", args.keyframe]
    r = subprocess.run(extract_cmd, timeout=args.timeout, capture_output=True, text=True)
    print(r.stdout.strip())
    if r.returncode != 0:
        sys.stderr.write(r.stderr)
        return r.returncode

    blender_cmd = [
        find_blender(),
        "-b",
        "--python",
        os.path.join(HERE, "blender_build_glb.py"),
        "--",
        meta_path,
        npz_path,
        glb_path,
    ]
    r2 = subprocess.run(blender_cmd, timeout=args.timeout, capture_output=True, text=True)
    tail = "\n".join(
        [ln for ln in r2.stdout.splitlines() if ("exported GLB" in ln or "Error" in ln)]
    )
    print(tail)
    if r2.returncode != 0 or not os.path.exists(glb_path):
        sys.stderr.write(r2.stdout[-2000:])
        sys.stderr.write(r2.stderr[-2000:])
        return r2.returncode or 1

    with open(meta_path) as f:
        scene = json.load(f)
    assembly = build_assembly(scene, name + ".glb")
    with open(assembly_path, "w") as f:
        json.dump(assembly, f, indent=2)
    if not os.path.exists(clips_path):
        with open(clips_path, "w") as f:
            json.dump({"model": name, "clips": []}, f, indent=2)
    print(
        "converted %s in %.1fs -> %s (parts=%d, meshes=%d, joints=%d, bytes=%d)"
        % (
            name,
            time.time() - t0,
            glb_path,
            assembly["part_count"],
            assembly["mesh_count"],
            len(assembly["joints"]),
            os.path.getsize(glb_path),
        )
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
