#!/usr/bin/env python3
"""Scan local reference assets into a normalized catalog.

Reads only metadata (no modification of references/). Writes tools/catalog.json.
Usage: python3 tools/scan_assets.py
"""
import hashlib
import json
import os
import re
import struct
import sys
import zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.abspath(os.path.join(HERE, ".."))
PICO_ROOT = os.path.abspath(os.path.join(ROOT, ".."))
REFS = os.path.join(PICO_ROOT, "references")
MENAGERIE = os.path.join(REFS, "menagerie")
CATALOG_OUT = os.path.join(HERE, "catalog.json")

MENAGERIE_COMMIT = "c78175e250ba36b0c131b8886bdce64eb77bb22a"

# Priority models (TRAE_ROBOT_LAB §1)
PRIORITY_XML = {
    "unitree_go2": "go2.xml",
    "unitree_g1": "g1.xml",
    "boston_dynamics_spot": "spot.xml",
    "franka_emika_panda": "panda.xml",
}


def sha256_file(path, limit=None):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        while True:
            chunk = f.read(1024 * 1024)
            if not chunk:
                break
            h.update(chunk)
            if limit and f.tell() > limit:
                break
    return h.hexdigest()


def is_lfs_pointer(path):
    try:
        if os.path.getsize(path) > 1024:
            return False
        with open(path, "rb") as f:
            return f.read(64).startswith(b"version https://git-lfs.github.com/spec/v1")
    except OSError:
        return False


def detect_license(dir_path):
    for name in ("LICENSE", "LICENSE.md", "LICENSE.txt", "licensing.md", "LICENSING.md"):
        p = os.path.join(dir_path, name)
        if os.path.isfile(p):
            try:
                txt = open(p, "r", errors="ignore").read(4000)
            except OSError:
                continue
            low = txt.lower()
            if "apache license" in low:
                lic = "Apache-2.0"
            elif "mit license" in low or "permission is hereby granted, free of charge" in low:
                lic = "MIT"
            elif "bsd 3-clause" in low or "redistribution and use in source and binary forms" in low:
                if "neither the name" in low or "3-clause" in low:
                    lic = "BSD-3-Clause"
                else:
                    lic = "BSD"
            elif "gnu general public" in low:
                lic = "GPL"
            elif "creative commons attribution-noncommercial-sharealike" in low or "by-nc-sa" in low:
                lic = "CC-BY-NC-SA-4.0"
            else:
                lic = "OTHER(see file)"
            return lic, os.path.relpath(p, PICO_ROOT)
    return "UNKNOWN", None


def classify(name):
    n = name.lower()
    quadruped = ("go2", "go1", "unitree_a1", "spot", "anymal", "barkour", "softfoot", "soccer")
    humanoid = ("g1", "h1", "t1", "apollo", "humanoid", "n1", "ms_human", "talos", "tiago", "adam", "rby1",
                "booster", "cassie", "op3")
    arm = ("panda", "fr3", "piper", "kuka", "iiwa", "kinova", "gen3", "sawyer", "fanuc", "crx", "flexiv", "rizon",
           "arm", "yam", "taku", "dynamixel", "unitree_z1")
    gripper = ("gripper", "hand", "2f85")
    sensor = ("realsense", "d435", "camera", "lidar")
    drone = ("crazyflie", "skydio")
    if any(k in n for k in drone):
        return "drone"
    if any(k in n for k in sensor):
        return "sensor"
    if any(k in n for k in gripper):
        return "gripper"
    if any(k in n for k in quadruped):
        return "quadruped"
    if any(k in n for k in humanoid):
        return "humanoid"
    if any(k in n for k in arm):
        return "arm"
    if any(k in n for k in ("flybody", "ant", "human", "shadow", "object", "scene")):
        return "non_robot"
    return "other_robot"


def inspect_glb(path):
    """Lightweight GLB summary (nodes/meshes/animations/extensions)."""
    try:
        with open(path, "rb") as f:
            head = f.read(20)
            magic, ver, length, clen, ctype = struct.unpack("<4sIIII", head)
            if magic != b"glTF":
                return {"error": "not glb"}
            js = f.read(clen)
            g = json.loads(js.decode("utf-8"))
        return {
            "glb_nodes": len(g.get("nodes", [])),
            "glb_mesh_nodes": sum(1 for n in g.get("nodes", []) if "mesh" in n),
            "glb_meshes": len(g.get("meshes", [])),
            "glb_animations": len(g.get("animations", [])),
            "glb_extensions_required": g.get("extensionsRequired", []),
            "glb_extensions_used": g.get("extensionsUsed", []),
        }
    except Exception as e:  # noqa: BLE001
        return {"error": str(e)}


def inspect_3mf(path):
    """Parse 3MF container metadata: units, objects/components/instances."""
    out = {"bytes": os.path.getsize(path)}
    try:
        with zipfile.ZipFile(path) as z:
            names = z.namelist()
            out["entries"] = len(names)
            model_name = next((n for n in names if n.lower().endswith(".model")), None)
            if not model_name:
                return out
            xml = z.read(model_name).decode("utf-8", "ignore")
            m = re.search(r'<model[^>]*unit="([^"]+)"', xml)
            out["unit"] = m.group(1) if m else "unknown(spec default millimeter)"
            out["objects"] = len(re.findall(r"<object\b", xml))
            out["components"] = len(re.findall(r"<component\b", xml))
            out["build_items"] = len(re.findall(r"<item\b", xml))
            out["has_transform"] = "transform=" in xml
            out["note"] = "3MF is a print layout; instance transforms reflect print bed placement, not robot assembly pose"
    except Exception as e:  # noqa: BLE001
        out["error"] = str(e)
    return out


def scan_menagerie():
    entries = []
    if not os.path.isdir(MENAGERIE):
        return entries
    for name in sorted(os.listdir(MENAGERIE)):
        d = os.path.join(MENAGERIE, name)
        if not os.path.isdir(d):
            continue
        if not os.path.isfile(os.path.join(d, "README.md")) and not any(
            f.endswith(".xml") for f in os.listdir(d)
        ):
            continue
        files = []
        lfs = []
        total = 0
        for r, _, fs in os.walk(d):
            if ".git" in r:
                continue
            for f in fs:
                p = os.path.join(r, f)
                try:
                    sz = os.path.getsize(p)
                except OSError:
                    continue
                total += sz
                files.append(p)
                if is_lfs_pointer(p):
                    lfs.append(os.path.relpath(p, PICO_ROOT))
        xmls = sorted(f for f in os.listdir(d) if f.endswith(".xml"))
        primary = PRIORITY_XML.get(name)
        if primary and primary not in xmls:
            primary = None
        if primary is None:
            # prefer main robot model xml: skip scene/mjx/keyframe/actuator wrappers
            cands = [
                x for x in xmls
                if not x.startswith("scene") and "mjx" not in x and "keyframe" not in x.lower()
            ]
            main_cands = [
                x for x in cands
                if not any(k in x.lower() for k in ("actuator", "hand.xml", "nohand", "no_gripper"))
            ]
            if main_cands:
                cands = main_cands
            if cands:
                primary = max(cands, key=lambda x: os.path.getsize(os.path.join(d, x)))
            elif xmls:
                primary = xmls[0]
        lic, lic_path = detect_license(d)
        entry = {
            "id": name,
            "name": name,
            "category": classify(name),
            "source_type": "mujoco_menagerie",
            "source_repo": "https://github.com/google-deepmind/mujoco_menagerie",
            "source_ref": MENAGERIE_COMMIT,
            "path": os.path.relpath(d, PICO_ROOT),
            "primary_file": os.path.join(os.path.relpath(d, PICO_ROOT), primary) if primary else None,
            "xml_files": xmls,
            "license": lic,
            "license_file": lic_path,
            "distribution_allowed": lic
            in ("MIT", "BSD-3-Clause", "BSD", "Apache-2.0"),
            "files_count": len(files),
            "total_bytes": total,
            "lfs_pointer_files": lfs,
            "sha256_primary": sha256_file(os.path.join(d, primary)) if primary else None,
            "status": "pending",
            "converted_glb": None,
            "glb_bytes": None,
            "part_count": None,
            "joint_count": None,
            "clip_count": 0,
            "error": None,
            "retry_command": None,
        }
        entries.append(entry)
    return entries


def scan_special():
    entries = []
    # NASA Perseverance
    nasa_glb = os.path.join(REFS, "nasa", "perseverance.glb")
    if os.path.exists(nasa_glb):
        info = inspect_glb(nasa_glb)
        entries.append(
            {
                "id": "nasa_perseverance",
                "name": "NASA Perseverance Mars Rover",
                "category": "aerospace_exhibit",
                "source_type": "nasa_3d_resources",
                "source_repo": "https://science.nasa.gov/3d-resources/mars-2020-perseverance-rover/",
                "source_ref": "local snapshot",
                "path": "references/nasa",
                "primary_file": "references/nasa/perseverance.glb",
                "license": "NASA Media Usage Guidelines (credit NASA/JPL-Caltech; no endorsement)",
                "license_file": None,
                "distribution_allowed": "conditional",
                "files_count": 2,
                "total_bytes": os.path.getsize(nasa_glb)
                + (os.path.getsize(os.path.join(REFS, "nasa", "perseverance.zip")) if os.path.exists(os.path.join(REFS, "nasa", "perseverance.zip")) else 0),
                "lfs_pointer_files": [],
                "sha256_primary": sha256_file(nasa_glb),
                "notes": "native GLB requires KHR_draco_mesh_compression + EXT_texture_webp; Blender resave + extension strip produced compatible runtime copy",
                "status": "converted",
                "converted_glb": "app/src/main/assets/models/exhibits/perseverance.glb",
                "glb_bytes": os.path.getsize(os.path.join(ROOT, "app/src/main/assets/models/exhibits/perseverance.glb")),
                "part_count": info.get("glb_mesh_nodes"),
                "joint_count": None,
                "clip_count": info.get("glb_animations", 0),
                "error": None,
                **info,
            }
        )
    # Falcon 9 (pyrotechnique)
    f9 = os.path.join(REFS, "pyrotechnique", "assets", "models", "spacex_falcon_9_block_4.5.glb")
    if os.path.exists(f9):
        info = inspect_glb(f9)
        entries.append(
            {
                "id": "falcon9",
                "name": "SpaceX Falcon 9 Block 4.5 (pyrotechnique asset)",
                "category": "aerospace_exhibit",
                "source_type": "third_party",
                "source_repo": "https://github.com/elodin-sys/pyrotechnique",
                "source_ref": "a2effe287fd2013e2b6375cf25810c91bec545d3",
                "path": "references/pyrotechnique",
                "primary_file": "references/pyrotechnique/assets/models/spacex_falcon_9_block_4.5.glb",
                "license": "Project Apache-2.0; third-party 3D model provenance not independently verified",
                "license_file": "references/pyrotechnique/LICENSE",
                "distribution_allowed": False,
                "files_count": 1,
                "total_bytes": os.path.getsize(f9),
                "lfs_pointer_files": [],
                "sha256_primary": sha256_file(f9),
                "notes": "local reference only; NOT bundled in APK",
                "status": "skipped_license",
                "converted_glb": None,
                "glb_bytes": None,
                "part_count": info.get("glb_mesh_nodes"),
                "joint_count": None,
                "clip_count": info.get("glb_animations", 0),
                "error": None,
                **info,
            }
        )
    # Raptor 3
    r3 = os.path.join(REFS, "raptor3-viewer", "viewer", "raptor3.glb")
    if os.path.exists(r3):
        info = inspect_glb(r3)
        entries.append(
            {
                "id": "raptor3",
                "name": "SpaceX Raptor 3 (stylized model)",
                "category": "aerospace_exhibit",
                "source_type": "third_party",
                "source_repo": "https://github.com/vinaychawla-ops/raptor3-viewer",
                "source_ref": "5406535f81a641cf517aca9b875a6cbd68bf49d7",
                "path": "references/raptor3-viewer",
                "primary_file": "references/raptor3-viewer/viewer/raptor3.glb",
                "license": "No license file found in repository; artistic stylized model",
                "license_file": None,
                "distribution_allowed": False,
                "files_count": 1,
                "total_bytes": os.path.getsize(r3),
                "lfs_pointer_files": [],
                "sha256_primary": sha256_file(r3),
                "notes": "local reference only; NOT bundled in APK; stylized illustration, not engineering model",
                "status": "skipped_license",
                "converted_glb": None,
                "glb_bytes": None,
                "part_count": info.get("glb_mesh_nodes"),
                "joint_count": None,
                "clip_count": info.get("glb_animations", 0),
                "error": None,
                **info,
            }
        )
    # XGO Duck
    xdg = os.path.join(REFS, "xgoduck")
    if os.path.isdir(xdg):
        files = []
        total = 0
        for r, _, fs in os.walk(xdg):
            if ".git" in r:
                continue
            for f in fs:
                p = os.path.join(r, f)
                total += os.path.getsize(p)
                files.append(p)
        stls = [os.path.relpath(p, PICO_ROOT) for p in files if p.lower().endswith(".stl")]
        threemfs = [p for p in files if p.lower().endswith(".3mf")]
        tmf_info = {os.path.basename(p): inspect_3mf(p) for p in threemfs}
        entries.append(
            {
                "id": "xgo_duck",
                "name": "XGO-Duck robot duck (hardware/3D print)",
                "category": "non_robot_reference" if False else "quadruped_printed",
                "source_type": "third_party",
                "source_repo": "https://github.com/LuwuDynamics/xgoduck_hardware",
                "source_ref": "082243a2bc5dbabfc5103d01311c696b5ea846b4",
                "path": "references/xgoduck",
                "primary_file": "references/xgoduck/3DManufacturingFormat/xgoduckV5.3mf",
                "license": "CC-BY-NC-SA-4.0 + upstream Microduck third-party terms",
                "license_file": "references/xgoduck/LICENSING.md",
                "distribution_allowed": False,
                "files_count": len(files),
                "total_bytes": total,
                "lfs_pointer_files": [],
                "sha256_primary": sha256_file(os.path.join(xdg, "3DManufacturingFormat", "xgoduckV5.3mf"))
                if os.path.exists(os.path.join(xdg, "3DManufacturingFormat", "xgoduckV5.3mf"))
                else None,
                "stl_count": len(stls),
                "stl_assembly_gap": "STL files are individual print parts without assembly/instance transforms; no reliable assembly pose",
                "threemf": tmf_info,
                "notes": "isolated local reference only (CC BY-NC-SA + third-party terms); NOT in APK",
                "status": "skipped_license",
                "converted_glb": None,
                "glb_bytes": None,
                "part_count": None,
                "joint_count": None,
                "clip_count": 0,
                "error": None,
            }
        )
    return entries


def main():
    entries = scan_menagerie() + scan_special()
    # merge previous conversion results if present
    prev = {}
    if os.path.exists(CATALOG_OUT):
        try:
            old = json.load(open(CATALOG_OUT))
            for e in old.get("entries", []):
                prev[e["id"]] = e
        except Exception:
            pass
    for e in entries:
        p = prev.get(e["id"])
        if p and p.get("status") in ("converted", "failed", "skipped_license", "skipped_timeout"):
            if e["id"] != "xgo_duck":
                for k in ("status", "converted_glb", "glb_bytes", "part_count", "joint_count", "clip_count", "error", "retry_command", "validate"):
                    if k in p:
                        e[k] = p[k]
    counts = {}
    for e in entries:
        counts[e["category"]] = counts.get(e["category"], 0) + 1
    out = {
        "generated_by": "tools/scan_assets.py",
        "references_root": "references/",
        "total_entries": len(entries),
        "category_counts": counts,
        "entries": entries,
    }
    with open(CATALOG_OUT, "w") as f:
        json.dump(out, f, ensure_ascii=False, indent=2)
    print("catalog written:", CATALOG_OUT)
    print("entries:", len(entries), "categories:", counts)


if __name__ == "__main__":
    main()
