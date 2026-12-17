#!/usr/bin/env python3
"""MJCF -> intermediate scene extraction using the official MuJoCo compiler.

Usage:
  mjcf_extract.py <model.xml> <out.npz> <out.json> [--keyframe home]

Extracts:
  - body hierarchy + local poses (compiled by MuJoCo)
  - joints (axis / range / qpos address / initial home value)
  - visual mesh geoms (group 2 or class containing 'visual'), excluding collision-only geoms
  - per-geom vertices/normals transformed into body-local frame
  - flat RGBA materials
Does NOT create substitute geometry: vertices/faces come from compiled mesh assets.
"""
import argparse
import json
import os
import sys

import numpy as np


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


MATERIAL_DEFAULT_ROUGH = 0.55
MATERIAL_DEFAULT_METAL = 0.15


def guess_pbr(name, rgba):
    n = (name or "").lower()
    metal = MATERIAL_DEFAULT_METAL
    rough = MATERIAL_DEFAULT_ROUGH
    if "metal" in n or "steel" in n or "alu" in n or "chrome" in n:
        metal, rough = 0.85, 0.32
    elif "black" in n or "rubber" in n:
        metal, rough = 0.05, 0.78
    elif "white" in n or "gray" in n or "grey" in n:
        metal, rough = 0.18, 0.48
    return metal, rough


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("xml")
    ap.add_argument("out_npz")
    ap.add_argument("out_json")
    ap.add_argument("--keyframe", default=None)
    ap.add_argument("--exclude-groups", default="3")
    ap.add_argument("--include-groups", default="auto")
    args = ap.parse_args()

    import mujoco

    model_path = os.path.abspath(args.xml)
    model = mujoco.MjModel.from_xml_path(model_path)
    data = mujoco.MjData(model)

    kf_id = -1
    if args.keyframe is not None:
        kf_id = mujoco.mj_name2id(model, mujoco.mjtObj.mjOBJ_KEY, args.keyframe)
    if kf_id is None or kf_id < 0:
        mujoco.mj_resetData(model, data)
    else:
        mujoco.mj_resetDataKeyframe(model, data, kf_id)
    mujoco.mj_forward(model, data)

    auto_groups = args.include_groups.strip() == "auto"
    include_groups = set() if auto_groups else {int(x) for x in args.include_groups.split(",") if x.strip()}
    exclude_groups = {int(x) for x in args.exclude_groups.split(",") if x.strip()}
    visual_only_free0 = False
    if auto_groups:
        counts = {}
        for gid in range(model.ngeom):
            if int(model.geom_type[gid]) != int(mujoco.mjtGeom.mjGEOM_MESH):
                continue
            grp = int(model.geom_group[gid])
            if grp in exclude_groups:
                continue
            counts.setdefault(grp, []).append(gid)
        # Per-model visual group: Menagerie uses group 2 or group 1; some models only define group 0.
        if 2 in counts:
            include_groups = {2}
        elif 1 in counts:
            include_groups = {1}
        elif 0 in counts:
            include_groups = {0}
            free0 = [
                g for g in counts[0]
                if int(model.geom_contype[g]) == 0 and int(model.geom_conaffinity[g]) == 0
            ]
            visual_only_free0 = bool(free0)
        print(
            "visual group auto:",
            sorted(include_groups),
            "free0_filter:",
            visual_only_free0,
            "counts:",
            {k: len(v) for k, v in counts.items()},
        )

    def body_name(bid):
        try:
            return mujoco.mj_id2name(model, mujoco.mjtObj.mjOBJ_BODY, int(bid))
        except Exception:
            return None

    def body_parent(bid):
        return int(model.body_parentid[bid]) if bid > 0 else -1

    bodies = []
    for bid in range(model.nbody):
        name = body_name(bid)
        if not name:
            name = "world" if bid == 0 else "body_%d" % bid
        bodies.append(
            {
                "id": int(bid),
                "name": name,
                "parent": body_parent(bid),
                "pos": [float(v) for v in model.body_pos[bid]],
                "quat": [float(v) for v in model.body_quat[bid]],
                "mass": float(model.body_mass[bid]),
                "is_world": bid == 0,
            }
        )

    joints = []
    for jid in range(model.njnt):
        jname = mujoco.mj_id2name(model, mujoco.mjtObj.mjOBJ_JOINT, jid) or ("joint_%d" % jid)
        jtype = int(model.jnt_type[jid])
        jtypes = {0: "free", 1: "ball", 2: "slide", 3: "hinge"}
        qadr = int(model.jnt_qposadr[jid])
        q_init = float(data.qpos[qadr]) if jtype in (2, 3) else 0.0
        joints.append(
            {
                "name": jname,
                "body": int(model.jnt_bodyid[jid]),
                "body_name": body_name(model.jnt_bodyid[jid]),
                "type": jtypes.get(jtype, str(jtype)),
                "axis": [float(v) for v in model.jnt_axis[jid]],
                "range": [float(v) for v in model.jnt_range[jid]],
                "limited": bool(model.jnt_limited[jid]),
                "qpos_addr": qadr,
                "qpos_initial": q_init,
            }
        )

    materials = {}
    for mid in range(model.nmat):
        mname = mujoco.mj_id2name(model, mujoco.mjtObj.mjOBJ_MATERIAL, mid) or ("mat_%d" % mid)
        rgba = [float(v) for v in model.mat_rgba[mid]]
        metal, rough = guess_pbr(mname, rgba)
        materials[mname] = {
            "rgba": rgba,
            "metallic": metal,
            "roughness": rough,
            "texture": None,
        }

    geoms = []
    arrays = {}
    v_idx = 0
    for gid in range(model.ngeom):
        gtype = int(model.geom_type[gid])
        if gtype != int(mujoco.mjtGeom.mjGEOM_MESH):
            continue
        group = int(model.geom_group[gid])
        if group in exclude_groups:
            continue
        if include_groups and group not in include_groups:
            continue
        if visual_only_free0 and (
            int(model.geom_contype[gid]) != 0 or int(model.geom_conaffinity[gid]) != 0
        ):
            continue
        mid = int(model.geom_dataid[gid])
        if mid < 0:
            continue
        mesh_name = mujoco.mj_id2name(model, mujoco.mjtObj.mjOBJ_MESH, mid) or ("mesh_%d" % mid)
        vadr, vnum = int(model.mesh_vertadr[mid]), int(model.mesh_vertnum[mid])
        fadr, fnum = int(model.mesh_faceadr[mid]), int(model.mesh_facenum[mid])
        verts = np.asarray(model.mesh_vert[vadr : vadr + vnum], dtype=np.float64)
        normals = np.asarray(model.mesh_normal[vadr : vadr + vnum], dtype=np.float64)
        faces = np.asarray(model.mesh_face[fadr : fadr + fnum], dtype=np.int32)

        # body-local transform: compiled geom_pos / geom_quat are already in body frame
        gpos = np.asarray(model.geom_pos[gid], dtype=np.float64)
        gquat = np.asarray(model.geom_quat[gid], dtype=np.float64)
        R = quat_to_mat(gquat)
        verts_local = verts @ R.T + gpos
        normals_local = normals @ R.T

        matid = int(model.geom_matid[gid])
        if matid >= 0:
            matname = mujoco.mj_id2name(model, mujoco.mjtObj.mjOBJ_MATERIAL, matid) or (
                "mat_%d" % matid
            )
            if matname not in materials:
                rgba = [float(v) for v in model.mat_rgba[matid]]
                metal, rough = guess_pbr(matname, rgba)
                materials[matname] = {
                    "rgba": rgba,
                    "metallic": metal,
                    "roughness": rough,
                    "texture": None,
                }
        else:
            matname = "default"

        bid = int(model.geom_bodyid[gid])
        arrays["v%d" % v_idx] = verts_local.astype(np.float32)
        arrays["n%d" % v_idx] = normals_local.astype(np.float32)
        arrays["f%d" % v_idx] = faces.astype(np.int32)
        geoms.append(
            {
                "body": bid,
                "body_name": body_name(bid),
                "mesh": mesh_name,
                "material": matname,
                "array": v_idx,
                "vert_count": int(vnum),
                "face_count": int(fnum),
                "local_pos": [float(v) for v in gpos],
                "local_quat": [float(v) for v in gquat],
                "group": group,
                "bbox_min": [float(v) for v in verts_local.min(0)],
                "bbox_max": [float(v) for v in verts_local.max(0)],
            }
        )
        v_idx += 1

    arrays["_dummy"] = np.zeros(1, dtype=np.float32)
    np.savez_compressed(args.out_npz, **arrays)

    scene = {
        "source_xml": model_path,
        "model_name": model.names[: model.names.find(b"\x00")].decode("utf-8", "ignore")
        if model.names
        else "",
        "nq": int(model.nq),
        "nv": int(model.nv),
        "nbody": int(model.nbody),
        "ngeom": int(model.ngeom),
        "nmesh": int(model.nmesh),
        "keyframe": args.keyframe,
        "keyframe_qpos": [float(v) for v in data.qpos],
        "bodies": bodies,
        "joints": joints,
        "materials": materials,
        "geoms": geoms,
        "units": "meter",
        "up_axis": "Z (MuJoCo), converted to glTF Y-up on export",
    }
    with open(args.out_json, "w") as f:
        json.dump(scene, f, indent=2)
    print(
        "extracted: bodies=%d joints=%d visual_geoms=%d materials=%d"
        % (len(bodies), len(joints), len(geoms), len(materials))
    )


if __name__ == "__main__":
    main()
