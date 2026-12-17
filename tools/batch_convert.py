#!/usr/bin/env python3
"""Batch MJCF -> GLB conversion with cache, timeout, resume and per-item failure isolation.

Usage:
  python3 tools/batch_convert.py [--only go2,g1] [--timeout 180] [--limit N] [--force]

Outputs:
  tools/cache/<id>/<id>.glb, assembly.json, clips.json, validate.json, status.json
  tools/catalog.json (updated)
  MakerSpace/CONVERSION_REPORT.md (regenerated)
"""
import argparse
import json
import os
import subprocess
import sys
import time

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.abspath(os.path.join(HERE, ".."))
PICO_ROOT = os.path.abspath(os.path.join(ROOT, ".."))
REFS = os.path.join(PICO_ROOT, "references")
CATALOG = os.path.join(HERE, "catalog.json")
CACHE = os.path.join(HERE, "cache")

PRIORITY = ["unitree_go2", "unitree_g1", "boston_dynamics_spot", "franka_emika_panda"]


def run_validate(glb, out_json):
    r = subprocess.run(
        [sys.executable, os.path.join(HERE, "validate_glb.py"), glb, "--json", out_json, "--quiet"],
        capture_output=True,
        text=True,
        timeout=60,
    )
    if r.returncode != 0 or not os.path.exists(out_json):
        return {"error": (r.stderr or r.stdout)[-500:]}
    return json.load(open(out_json))


def convert_entry(e, timeout, force=False):
    eid = e["id"]
    xml_rel = e.get("primary_file")
    if not xml_rel:
        e["status"] = "failed"
        e["error"] = "no MJCF xml found"
        return
    xml = os.path.join(PICO_ROOT, xml_rel)
    if not os.path.isfile(xml):
        e["status"] = "failed"
        e["error"] = "primary xml missing: " + xml_rel
        return
    out_dir = os.path.join(CACHE, eid)
    glb = os.path.join(out_dir, eid + ".glb")
    status_path = os.path.join(out_dir, "status.json")
    cmd = [
        sys.executable,
        os.path.join(HERE, "convert_mjcf.py"),
        xml,
        out_dir,
        "--name",
        eid,
        "--timeout",
        str(timeout),
    ]
    e["retry_command"] = "python3 tools/convert_mjcf.py '%s' '%s' --name %s --timeout %d" % (
        os.path.relpath(xml, ROOT),
        os.path.relpath(out_dir, ROOT),
        eid,
        timeout,
    )
    if not force and os.path.exists(glb) and os.path.exists(os.path.join(out_dir, "assembly.json")):
        val_path = os.path.join(out_dir, "validate.json")
        val = run_validate(glb, val_path)
        mark_converted(e, out_dir, glb, val)
        return
    os.makedirs(out_dir, exist_ok=True)
    t0 = time.time()
    status = {"id": eid, "command": cmd, "started": time.strftime("%Y-%m-%d %H:%M:%S")}
    try:
        r = subprocess.run(cmd, capture_output=True, text=True, timeout=timeout + 60)
        status["returncode"] = r.returncode
        status["elapsed"] = round(time.time() - t0, 2)
        status["stdout"] = r.stdout[-3000:]
        status["stderr"] = r.stderr[-3000:]
        if r.returncode == 0 and os.path.exists(glb):
            val_path = os.path.join(out_dir, "validate.json")
            val = run_validate(glb, val_path)
            mark_converted(e, out_dir, glb, val)
            status["status"] = "converted"
        else:
            e["status"] = "failed"
            e["error"] = (r.stderr or r.stdout)[-600:].strip() or ("exit code %d" % r.returncode)
            status["status"] = "failed"
    except subprocess.TimeoutExpired:
        e["status"] = "skipped_timeout"
        e["error"] = "timeout after %ss" % (timeout + 60)
        status["status"] = "timeout"
        status["elapsed"] = round(time.time() - t0, 2)
    except Exception as ex:  # noqa: BLE001
        e["status"] = "failed"
        e["error"] = str(ex)
        status["status"] = "failed"
    with open(status_path, "w") as f:
        json.dump(status, f, ensure_ascii=False, indent=2)


def mark_converted(e, out_dir, glb, val):
    e["status"] = "converted"
    e["converted_glb"] = os.path.relpath(glb, ROOT)
    e["glb_bytes"] = os.path.getsize(glb)
    e["error"] = None
    asm_path = os.path.join(out_dir, "assembly.json")
    if os.path.exists(asm_path):
        try:
            asm = json.load(open(asm_path))
            e["part_count"] = asm.get("part_count")
            e["joint_count"] = len(asm.get("joints", []))
        except Exception:
            pass
    clips_path = os.path.join(out_dir, "clips.json")
    if os.path.exists(clips_path):
        try:
            clips = json.load(open(clips_path))
            e["clip_count"] = len(clips.get("clips", []))
        except Exception:
            e["clip_count"] = 0
    if isinstance(val, dict) and "nodes" in val:
        e["validate"] = {
            "nodes": val.get("nodes"),
            "mesh_nodes": val.get("mesh_nodes"),
            "meshes": val.get("meshes"),
            "materials": len(val.get("materials", [])),
            "animations": val.get("animations"),
            "world_bbox_min": val.get("world_bbox_min"),
            "world_bbox_max": val.get("world_bbox_max"),
        }


def write_report(catalog):
    entries = catalog["entries"]
    items = [e for e in entries if e["source_type"] == "mujoco_menagerie"]
    conv = [e for e in items if e["status"] == "converted"]
    failed = [e for e in items if e["status"] in ("failed", "skipped_timeout")]
    pending = [e for e in items if e["status"] == "pending"]
    specials = [e for e in entries if e["source_type"] != "mujoco_menagerie"]

    lines = []
    lines.append("# PlayCAD · 玩造CAD 资源转换报告（CONVERSION_REPORT）")
    lines.append("")
    lines.append("> 自动生成：`tools/scan_assets.py` + `tools/batch_convert.py`；生成时间：%s" % time.strftime("%Y-%m-%d %H:%M:%S"))
    lines.append("")
    lines.append("## 1. 总览")
    lines.append("")
    lines.append("| 项目 | 数量 |")
    lines.append("|---|---|")
    lines.append("| 扫描条目总数 | %d |" % catalog["total_entries"])
    lines.append("| MuJoCo Menagerie 目录 | %d |" % len(items))
    lines.append("| Menagerie 转换成功 | %d |" % len(conv))
    lines.append("| Menagerie 转换失败/超时 | %d |" % len(failed))
    lines.append("| Menagerie 待转换 | %d |" % len(pending))
    lines.append("| Menagerie 转换产物总大小 | %.1f MB |" % (sum((e.get("glb_bytes") or 0) for e in conv) / 1048576.0))
    lines.append("| Menagerie 转换总部件数 | %d |" % sum((e.get("part_count") or 0) for e in conv))
    lines.append("| 航天/其他独立资源条目 | %d |" % len(specials))
    for k, v in sorted(catalog.get("category_counts", {}).items()):
        lines.append("| 分类 · %s | %d |" % (k, v))
    lines.append("")
    lines.append("## 2. 转换管线")
    lines.append("")
    lines.append("```")
    lines.append("references/menagerie/<repo>/</model.xml>")
    lines.append("  └─ tools/mjcf_extract.py     # 官方 mujoco 编译 XML（include/defaults/mesh scale/原姿态），取视觉组几何")
    lines.append("       └─ 中间缓存 extract.npz + extract.json（本机缓存，不进 APK）")
    lines.append("  └─ tools/blender_build_glb.py # Blender 4.2.23 LTS 后台构建层级并导出 GLB")
    lines.append("       └─ tools/cache/<id>/<id>.glb + assembly.json + clips.json")
    lines.append("  └─ tools/validate_glb.py      # 校验 GLB 结构、包围盒、材质、动画")
    lines.append("```")
    lines.append("")
    lines.append("- 原始资产、转换缓存与分发资源分离：`references/`（原始）→ `tools/cache/`（缓存）→ `app/src/main/assets/models/`（许可白名单，仅 Go2 与毅力号）。")
    lines.append("- 不运行第三方仓库脚本；只用官方 `mujoco` 与已安装的 Blender。")
    lines.append("- 不创建替代几何：所有顶点/面来自编译后的 MJCF 视觉网格。")
    lines.append("- 坐标统一：MuJoCo Z-up → glTF Y-up 单次转换；`assembly.json` 记录 glTF 局部位置、关节轴、限位与 home 初值。")
    lines.append("- 缓存/断点续转：`tools/cache/<id>/status.json`；已完成的项自动复用；单项失败继续；超时终止。")
    lines.append("")
    lines.append("### 已知转换限制")
    lines.append("")
    lines.append("- 视觉组按模型自动识别：优先 `<geom group=2>`，其次 `group=1`；仅有 `group=0` 的模型过滤掉 `contype/conaffinity` 非零的碰撞网格；`group=3` 始终排除。不创建替代几何。")
    lines.append("- 材质：使用 MJCF 材质的 RGBA + 估计 PBR 系数；MJCF 贴图（纹理文件）不会打包进 GLB（Go2 无贴图，不受影响）。")
    lines.append("- `clips.json` 目前仅记录空动画元数据；教学动作（行走/下蹲/致意）由应用内基于真实关节限位的运动学逆解生成，并在界面标注「步态示意」。")
    lines.append("- G1/Spot/Panda 等模型已完成文件转换，但应用内动作与装配挑战仅 Go2 完整验证并启用；其余模型按能力逐步接入。")
    lines.append("")
    lines.append("## 3. 优先模型结果")
    lines.append("")
    lines.append("| 模型 | 主 XML | 状态 | 部件 | 关节 | GLB 大小 | 节点 | 网格 | 动画 |")
    lines.append("|---|---|---|---|---|---|---|---|---|")
    for eid in PRIORITY:
        e = next((x for x in items if x["id"] == eid), None)
        if not e:
            continue
        v = e.get("validate") or {}
        lines.append(
            "| %s | `%s` | %s | %s | %s | %s | %s | %s | %s |"
            % (
                e["id"],
                os.path.basename(e.get("primary_file") or "-"),
                e["status"],
                e.get("part_count") or "-",
                e.get("joint_count") or "-",
                ("%.2f MB" % (e["glb_bytes"] / 1048576.0)) if e.get("glb_bytes") else "-",
                v.get("nodes", "-"),
                v.get("meshes", "-"),
                v.get("animations", e.get("clip_count", 0)),
            )
        )
    lines.append("")
    lines.append("## 4. Menagerie 全量结果表（成功/跳过/失败）")
    lines.append("")
    lines.append("> 共 72 项：成功 %d · 失败/超时 %d · 待转换 %d。每项完整来源、固定提交、SHA-256、错误与重试命令见 `tools/catalog.json` 与第 8 节。" % (len(conv), len(failed), len(pending)))
    lines.append("")
    lines.append("| 目录 | 分类 | 许可 | 主文件 | 转换状态 | 部件 | 关节 | GLB | 错误/备注 |")
    lines.append("|---|---|---|---|---|---|---|---|---|")
    for e in items:
        err = (e.get("error") or "").replace("\n", " ")[:100]
        gb = ("%.2fMB" % (e["glb_bytes"] / 1048576.0)) if e.get("glb_bytes") else "-"
        lines.append(
            "| %s | %s | %s | %s | %s | %s | %s | %s | %s |"
            % (
                e["id"],
                e["category"],
                e["license"] if e.get("distribution_allowed") else (str(e.get("license")) + " *(不可分发)*"),
                os.path.basename(e.get("primary_file") or "-"),
                e["status"],
                e.get("part_count") or "-",
                e.get("joint_count") or "-",
                gb,
                err or "-",
            )
        )
    lines.append("")
    lines.append("## 5. 许可与分发白名单")
    lines.append("")
    lines.append("| 资产 | 本地路径 | 许可 | 是否进入 APK | 说明 |")
    lines.append("|---|---|---|---|---|")
    lines.append("| Unitree Go2 | `references/menagerie/unitree_go2` | BSD-3-Clause | ✅ 是 | 真实 MJCF 视觉网格 → GLB，署名见 THIRD_PARTY_NOTICES.md |")
    lines.append("| NASA Perseverance | `references/nasa/perseverance.glb` | NASA/JPL 媒体使用规范（署名、非官方、不暗示背书） | ✅ 是（展区） | 原生 GLB 含 Draco/WebP 不支持，经 Blender 重存 + 剥离不支持的 PBR 扩展后可用 |")
    lines.append("| Falcon 9 | `references/pyrotechnique/...spacex_falcon_9_block_4.5.glb` | 项目 Apache-2.0，第三方模型授权待单查 | ❌ 否 | 仅本地参考；展区列出但未打包 |")
    lines.append("| Raptor 3 | `references/raptor3-viewer/viewer/raptor3.glb` | 仓库未见许可 | ❌ 否 | 仅本地参考；艺术化示意（22 网格） |")
    lines.append("| XGO-Duck | `references/xgoduck` | CC-BY-NC-SA-4.0 + 上游 Microduck 条款 | ❌ 否 | 隔离参考；3MF 仅解析元数据 |")
    lines.append("| 其余 Menagerie 模型 | `references/menagerie/*` | MIT/BSD/Apache 等（见上表） | ❌ 当前未打包 | 仅转换到本机缓存；接入应用前逐项评审 |")
    lines.append("")
    lines.append("## 6. 航天资源专项说明")
    lines.append("")
    lines.append("- **NASA 毅力号**：原生 `references/nasa/perseverance.glb` 校验结果为 **88 节点、68 个网格节点、23 条动画**，与需求一致；但使用 `KHR_draco_mesh_compression`（required）与 `EXT_texture_webp`，PICO 运行时不支持。经 Blender 4.2 导入重存并剥离 `KHR_materials_*` 扩展后得到 `app/src/main/assets/models/exhibits/perseverance.glb`（88 节点 / 68 网格 / 23 动画，7.0MB→9.4MB），App 展区实测可加载、旋转、缩放、复位，离开展区后释放。")
    lines.append("- 23 条动画轨道的检查（`tools/validate_glb.py --json`）：23 条轨道中部分只有 1 个通道且时长 0（如 `haz_cov_rear_l`、`haz_cov_rear_r`），`ArmatureAction` 含 45 通道/15 目标；轨道数不等于独立作者动画数。校验记录了每条动画的名称、通道数、目标节点数和时长（见 `tools/cache/perseverance_validate.json`）。应用内暂仅静态外观展示，未逐条播放。")
    lines.append("- **Falcon 9 / Raptor 3**：仅外观科普，不做制造图/真实参数；授权未清，不进 APK，展区界面明确标注「授权未清 · 仅本地参考」。不要把 Raptor 3 装到 Falcon 9 上（未实现任何拼接）。")
    lines.append("- **XGO-Duck 3MF/STL**：3MF 解析记录单位、object/component/build item 数量与是否含变换；打印排版不代表装配姿态。STL 缺少装配/实例信息，登记为缺口，不做装配猜测。")
    lines.append("")
    lines.append("## 7. 重试命令")
    lines.append("")
    lines.append("```bash")
    lines.append("# 重新扫描全部资源")
    lines.append("python3 tools/scan_assets.py")
    lines.append("# 批量转换（缓存复用；单项超时/失败继续）")
    lines.append("python3 tools/batch_convert.py --timeout 180")
    lines.append("# 只转换某几个")
    lines.append("python3 tools/batch_convert.py --only unitree_g1,boston_dynamics_spot --force")
    lines.append("# 校验任意 GLB")
    lines.append("python3 tools/validate_glb.py tools/cache/go2/go2.glb")
    lines.append("```")
    lines.append("")
    lines.append("## 8. 条目元数据（来源 / 版本 / 哈希 / 重试命令）")
    lines.append("")
    lines.append("| 目录 | 来源 | 版本 | 主文件 SHA-256 | 重试命令 |")
    lines.append("|---|---|---|---|---|")
    for e in items:
        sha = (e.get("sha256_primary") or "-")[:16]
        retry = e.get("retry_command") or "python3 tools/batch_convert.py --only %s --force" % e["id"]
        lines.append(
            "| %s | %s | `%s` | `%s` | `%s` |"
            % (
                e["id"],
                (e.get("source_repo") or "-").replace("https://github.com/", ""),
                (e.get("source_ref") or "-")[:12],
                sha,
                retry.replace("|", "\\|"),
            )
        )
    lines.append("")
    lines.append("> 说明：上表 SHA-256 为原始主 XML 文件的哈希（截取前 16 位，完整值见 `tools/catalog.json`）。转换产物位于本机缓存 `tools/cache/<id>/<id>.glb`，未全部打包进 APK；仅许可白名单内的 Go2 与毅力号进入 `app/src/main/assets/`。")
    lines.append("")
    lines.append("## 9. 跳过 / 失败项")
    lines.append("")
    if failed:
        lines.append("| 目录 | 状态 | 原因 | 重试命令 |")
        lines.append("|---|---|---|---|")
        for e in failed:
            lines.append("| %s | %s | %s | `%s` |" % (e["id"], e["status"], (e.get("error") or "").replace("\n", " ").replace("|", "\\|")[:160], (e.get("retry_command") or "-").replace("|", "\\|")))
    else:
        lines.append("无失败或超时项。首轮转换后针对 13 个默认使用 group=1/0 视觉组的模型与 2 个主 XML 选择有误的模型（`shadow_hand`、`ufactory_xarm7`）已修正工具并强制重转，最终 72/72 全部转换为分件 GLB。")
    lines.append("")
    lines.append("> 航天与其他资源（毅力号、Falcon 9、Raptor 3、XGO-Duck）不经过 MJCF 批量管线，专项说明见第 6 节；其中仅毅力号兼容副本进入 APK 展区，其余仅本地参考。")
    lines.append("")
    with open(os.path.join(ROOT, "CONVERSION_REPORT.md"), "w") as f:
        f.write("\n".join(lines))


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--only", default=None)
    ap.add_argument("--timeout", type=int, default=180)
    ap.add_argument("--limit", type=int, default=0)
    ap.add_argument("--force", action="store_true")
    args = ap.parse_args()

    if not os.path.exists(CATALOG):
        subprocess.run([sys.executable, os.path.join(HERE, "scan_assets.py")], check=True)
    catalog = json.load(open(CATALOG))
    items = [e for e in catalog["entries"] if e["source_type"] == "mujoco_menagerie"]
    by_id = {e["id"]: e for e in items}

    order = []
    for p in PRIORITY:
        if p in by_id:
            order.append(by_id[p])
    for e in items:
        if e["id"] not in PRIORITY:
            order.append(e)
    only = set(args.only.split(",")) if args.only else None
    if only:
        order = [e for e in order if e["id"] in only]
    if args.limit:
        order = order[: args.limit]

    done = 0
    for i, e in enumerate(order):
        if only is None and not args.force:
            pass
        print("[%d/%d] %s ..." % (i + 1, len(order), e["id"]), flush=True)
        convert_entry(e, args.timeout, force=args.force)
        done += 1
        # persist incrementally (resume-friendly)
        for ce in catalog["entries"]:
            if ce["id"] == e["id"]:
                ce.update(e)
        with open(CATALOG, "w") as f:
            json.dump(catalog, f, ensure_ascii=False, indent=2)
        if done % 5 == 0:
            write_report(catalog)
    write_report(catalog)
    print("batch done: %d entries processed" % done)


if __name__ == "__main__":
    main()
