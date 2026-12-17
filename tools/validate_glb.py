#!/usr/bin/env python3
"""Validate a GLB file: header, nodes/hierarchy, meshes, materials, animations, bbox.

Usage:
  validate_glb.py <file.glb> [--json out.json]
"""
import argparse
import json
import math
import os
import struct
import sys


def read_glb(path):
    with open(path, "rb") as f:
        data = f.read()
    magic, version, length = struct.unpack_from("<4sII", data, 0)
    if magic != b"glTF":
        raise ValueError("not a GLB file (bad magic)")
    if version != 2:
        raise ValueError("unsupported glTF version %d" % version)
    if length != len(data):
        raise ValueError("GLB length mismatch: header=%d file=%d" % (length, len(data)))
    offset = 12
    json_chunk = None
    bin_len = 0
    while offset < len(data):
        clen, ctype = struct.unpack_from("<II", data, offset)
        chunk = data[offset + 8 : offset + 8 + clen]
        if ctype == 0x4E4F534A:
            json_chunk = json.loads(chunk.decode("utf-8"))
        elif ctype == 0x004E4942:
            bin_len = clen
        offset += 8 + clen
    if json_chunk is None:
        raise ValueError("missing JSON chunk")
    return json_chunk, bin_len


def quat_to_mat(q):
    x, y, z, w = q
    n = x * x + y * y + z * z + w * w
    if n < 1e-12:
        return [[1, 0, 0], [0, 1, 0], [0, 0, 1]]
    s = 2.0 / n
    xx, yy, zz = x * x * s, y * y * s, z * z * s
    xy, xz, yz = x * y * s, x * z * s, y * z * s
    wx, wy, wz = w * x * s, w * y * s, w * z * s
    return [
        [1 - (yy + zz), xy - wz, xz + wy],
        [xy + wz, 1 - (xx + zz), yz - wx],
        [xz - wy, yz + wx, 1 - (xx + yy)],
    ]


def node_local_matrix(n):
    if "matrix" in n:
        m = n["matrix"]
        # glTF column-major -> rows
        return [[m[c * 4 + r] for c in range(4)] for r in range(4)]
    t = n.get("translation", [0, 0, 0])
    r = n.get("rotation", [0, 0, 0, 1])
    s = n.get("scale", [1, 1, 1])
    R = quat_to_mat(r)
    M = [[R[i][j] * s[j] for j in range(3)] + [t[i]] for i in range(3)]
    M.append([0, 0, 0, 1])
    return M


def mat_mul(a, b):
    return [[sum(a[i][k] * b[k][j] for k in range(4)) for j in range(4)] for i in range(4)]


def transform_point(m, p):
    return [
        m[i][0] * p[0] + m[i][1] * p[1] + m[i][2] * p[2] + m[i][3] for i in range(3)
    ]


def inspect(path):
    gltf, bin_len = read_glb(path)
    nodes = gltf.get("nodes", [])
    meshes = gltf.get("meshes", [])
    materials = gltf.get("materials", [])
    animations = gltf.get("animations", [])
    accessors = gltf.get("accessors", [])
    scene_idx = gltf.get("scene", 0)
    scenes = gltf.get("scenes", [])
    roots = scenes[scene_idx].get("nodes", []) if scenes else []

    parents = {}
    for i, n in enumerate(nodes):
        for c in n.get("children", []):
            parents[c] = i

    world = {}

    def compute(i, parent_m):
        m = mat_mul(parent_m, node_local_matrix(nodes[i]))
        world[i] = m
        for c in nodes[i].get("children", []):
            compute(c, m)

    ident = [[1, 0, 0, 0], [0, 1, 0, 0], [0, 0, 1, 0], [0, 0, 0, 1]]
    for r in roots:
        compute(r, ident)

    # world bbox from POSITION accessors of mesh nodes
    bmin = [1e30] * 3
    bmax = [-1e30] * 3
    mesh_nodes = []
    for i, n in enumerate(nodes):
        if "mesh" not in n:
            continue
        mesh_nodes.append(n.get("name", "node_%d" % i))
        m = world.get(i, ident)
        for prim in meshes[n["mesh"]].get("primitives", []):
            acc_idx = prim.get("attributes", {}).get("POSITION")
            if acc_idx is None:
                continue
            acc = accessors[acc_idx]
            lo, hi = acc.get("min"), acc.get("max")
            if not lo or not hi:
                continue
            for cx in (lo[0], hi[0]):
                for cy in (lo[1], hi[1]):
                    for cz in (lo[2], hi[2]):
                        w = transform_point(m, [cx, cy, cz])
                        for k in range(3):
                            bmin[k] = min(bmin[k], w[k])
                            bmax[k] = max(bmax[k], w[k])

    node_names = [n.get("name", "") for n in nodes]
    root_nodes = [nodes[r].get("name", "root_%d" % r) for r in roots]
    anim_info = []
    for a in animations:
        channels = a.get("channels", [])
        targets = sorted({node_names[c["target"]["node"]] for c in channels if "node" in c["target"]})
        # number of independent time clusters (rough estimate from sampler inputs)
        samplers = a.get("samplers", [])
        anim_info.append(
            {
                "name": a.get("name", ""),
                "channels": len(channels),
                "samplers": len(samplers),
                "targets": len(targets),
                "duration": _anim_duration(gltf, a),
            }
        )

    report = {
        "file": os.path.abspath(path),
        "bytes": os.path.getsize(path),
        "bin_bytes": bin_len,
        "generator": gltf.get("asset", {}).get("generator", ""),
        "extensionsUsed": gltf.get("extensionsUsed", []),
        "scenes": len(scenes),
        "root_nodes": root_nodes,
        "nodes": len(nodes),
        "mesh_nodes": len(mesh_nodes),
        "mesh_nodes_names": mesh_nodes,
        "meshes": len(meshes),
        "materials": [
            {
                "name": m.get("name", ""),
                "baseColorFactor": m.get("pbrMetallicRoughness", {}).get("baseColorFactor"),
                "metallic": m.get("pbrMetallicRoughness", {}).get("metallicFactor"),
                "roughness": m.get("pbrMetallicRoughness", {}).get("roughnessFactor"),
            }
            for m in materials
        ],
        "animations": len(animations),
        "animation_details": anim_info,
        "accessors": len(accessors),
        "world_bbox_min": [round(v, 4) for v in bmin],
        "world_bbox_max": [round(v, 4) for v in bmax],
        "size": [round(bmax[k] - bmin[k], 4) for k in range(3)],
        "hierarchy": {
            nodes[i].get("name", "node_%d" % i): {
                "children": [nodes[c].get("name", "") for c in nodes[i].get("children", [])],
                "mesh": nodes[i].get("mesh"),
                "translation": nodes[i].get("translation"),
                "rotation": nodes[i].get("rotation"),
            }
            for i in range(len(nodes))
        },
    }
    return report


def _anim_duration(gltf, anim):
    accessors = gltf.get("accessors", [])
    dur = 0.0
    for s in anim.get("samplers", []):
        inp = accessors[s["input"]]
        if "max" in inp:
            dur = max(dur, float(inp["max"][0]))
    return round(dur, 3)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("glb")
    ap.add_argument("--json", default=None)
    ap.add_argument("--quiet", action="store_true")
    args = ap.parse_args()
    rep = inspect(args.glb)
    if args.json:
        with open(args.json, "w") as f:
            json.dump(rep, f, indent=2)
    if not args.quiet:
        slim = {k: v for k, v in rep.items() if k != "hierarchy"}
        print(json.dumps(slim, indent=2))
    return 0


if __name__ == "__main__":
    sys.exit(main())
