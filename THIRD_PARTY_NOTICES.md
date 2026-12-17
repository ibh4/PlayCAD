# PlayCAD · 玩造CAD 第三方资产与许可声明（THIRD_PARTY_NOTICES）

本文件记录 PlayCAD · 玩造CAD（原 MakerSpace / 造物工坊）APK 中实际打包的第三方三维资产、来源、许可、署名与修改说明。
未列入「已打包」清单的 `references/` 资产均未进入 APK，仅在本机作研究/转换缓存。

## 1. 已打包进 APK 的资产

### 1.1 Unitree Go2（`app/src/main/assets/models/go2/go2.glb`、`assembly.json`）

- **来源**：MuJoCo Menagerie · `unitree_go2`（`https://github.com/google-deepmind/mujoco_menagerie`，固定提交 `c78175e250ba36b0c131b8886bdce64eb77bb22a`），原始目录 `references/menagerie/unitree_go2/`（主文件 `go2.xml`、`scene.xml`）。
- **许可**：BSD-3-Clause。原始版权声明（`references/menagerie/unitree_go2/LICENSE`）：

  > Copyright (c) 2016-2022 HangZhou YuShu TECHNOLOGY CO.,LTD. ("Unitree Robotics")
  > All rights reserved.
  > Redistribution and use in source and binary forms, with or without modification, are permitted provided that the following conditions are met: (1) Redistributions of source code must retain the above copyright notice, this list of conditions and the following disclaimer. (2) Redistributions in binary form must reproduce the above copyright notice, this list of conditions and the following disclaimer in the documentation and/or other materials provided with the distribution. (3) Neither the name of the copyright holder nor the names of its contributors may be used to endorse or promote products derived from this software without specific prior written permission. THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND ANY EXPRESS OR IMPLIED WARRANTIES... ARE DISCLAIMED.

  完整条款见 `references/menagerie/unitree_go2/LICENSE`（上游仓库同时包含 Menagerie 级 `LICENSE`）。
- **修改说明**：仅做格式与坐标系转换，未改动几何、比例与材质颜色逻辑：
  - 使用官方 `mujoco` 3.3.7 编译 MJCF（处理 include/defaults/mesh scale/home 姿态），提取 `<geom group="2">` 视觉网格（排除纯碰撞体），使用编译后 `mesh_vert/mesh_face/mesh_normal` 与 geom 局部位姿在 body 局部坐标系重建网格；
  - 通过 Blender 4.2.23 LTS 后台导出 GLB，MuJoCo Z-up → glTF Y-up 单次轴向转换（`(x,y,z) → (x,z,-y)`）；
  - 保留 body 父子层级（`go2_root` + 13 个 body 空节点 + 33 个网格节点），生成 `assembly.json` 记录稳定零件 ID、局部矩阵、包围盒、关节轴/限位/home 初值；
  - 将 MJCF 材质颜色映射为 glTF 基础 PBR 材质（无贴图，Go2 源模型不含纹理）。
- **应用内使用**：真实模型展示、零件拆解/爆炸、装配挑战、教学步态动画（应用内基于真实关节限位做解析逆解，界面标注「步态示意」，非官方步态数据）。
- **非官方声明**：本项目与 Unitree Robotics 无关联，不使用其品牌标识暗示背书。

### 1.1.1 多模型总览展台（`app/src/main/assets/models/gallery/`）

以下 3 个真实模型由 MuJoCo Menagerie 原始 MJCF 经同一工具链转换（未改动几何/比例/材质逻辑），仅用于「模型总览」多模型同屏外观展示及旋转预览；详细修改说明与管线见 `CONVERSION_REPORT.md` 第 2 节。

| 文件 | 模型 | 来源（MuJoCo Menagerie） | 许可 / 版权 |
|---|---|---|---|
| `gallery/g1.glb` | Unitree G1 人形机器人 | `unitree_g1/g1.xml` | BSD-3-Clause · Copyright (c) 2016-2023 HangZhou YuShu TECHNOLOGY CO.,LTD. ("Unitree Robotics") |
| `gallery/spot.glb` | Boston Dynamics Spot 四足机器人 | `boston_dynamics_spot/spot.xml` | BSD-3-Clause · Copyright (c) 2021, Clearpath Robotics Inc. |
| `gallery/panda.glb` | Franka Emika Panda 机械臂 | `franka_emika_panda/panda.xml` | Apache-2.0 · Franka Emika GmbH（Apache License 2.0） |

- 完整许可原文分别见 `references/menagerie/unitree_g1/LICENSE`、`references/menagerie/boston_dynamics_spot/LICENSE`、`references/menagerie/franka_emika_panda/LICENSE`。
- 与本项目及上述厂商无隶属或背书关系；不使用品牌标识暗示官方认可。
- 应用内仅作静态外观预览与整体旋转/缩放查看，未开放拆解/关节操控（Go2 保留完整工坊交互）。

### 1.2 NASA 毅力号 Mars 2020 Perseverance（`app/src/main/assets/models/exhibits/perseverance.glb`）

- **来源**：NASA 3D Resources · Mars 2020 Perseverance Rover（`https://science.nasa.gov/3d-resources/mars-2020-perseverance-rover/`），本地原始文件 `references/nasa/perseverance.glb` 与 `perseverance.zip`。
- **署名**：NASA/JPL-Caltech。模型由 NASA/JPL-Caltech 提供，本项目仅作航天科普外观展示，与 NASA/JPL 无隶属或背书关系，不使用 NASA 标志暗示官方认可。
- **许可/使用**：NASA 媒体使用规范（`https://www.nasa.gov/nasa-brand-center/images-and-media/`）：允许教育/信息用途，需署名且不得暗示 NASA 背书；不得使用 NASA 徽标/标识。若后续商业发行需再次核查第三方模型作者条款。
- **修改说明**：
  - 原生 GLB 含 `KHR_draco_mesh_compression`（required）与 `EXT_texture_webp`，PICO 运行时不支持；使用 Blender 4.2.23 LTS 后台导入重存为 plain GLB（关闭 Draco、保留 88 节点/68 网格节点/23 条动画/层级/蒙皮）；
  - 使用脚本剥离 glTF 材质中的 `KHR_materials_*` 扩展与 `extensionsUsed/Required`（不改变几何、层级、动画轨道与颜色贴图数据），使 PICO 运行时可加载；
  - 应用内仅作静态外观科普展示（旋转、缩放、复位），未播放其动画轨道。

## 2. 未打包、仅本地参考的资产

| 资产 | 本地路径 | 许可/状态 | 处理方式 |
|---|---|---|---|
| Falcon 9 Block 4 | `references/pyrotechnique/assets/.../spacex_falcon_9_block_4.5.glb` | 仓库代码 Apache-2.0；第三方模型本身授权待单独核实 | **不打包**；展区界面列出「Falcon 9 · 授权未清 · 仅本地参考」，不提供模型加载/参数/制造图 |
| Raptor 3 | `references/raptor3-viewer/viewer/raptor3.glb` | 仓库未见明确模型许可；艺术化示意外观 | **不打包**；展区界面列出「Raptor 3 · 授权未清 · 仅本地参考」，不与 Falcon 9 拼接 |
| XGO-Duck（机器人鸭） | `references/xgoduck/` | CC-BY-NC-SA-4.0 + 上游 Microduck 条款（见 `LICENSING.md` / `UPSTREAM.md`） | **隔离参考**；非商业且需署名相同方式共享，禁止进入参赛公开包；仅解析 3MF/STL 元数据，未转换/未展示 |
| 未列入 0.3.0 资源清单的 MuJoCo Menagerie 模型 | `references/menagerie/*` | 逐目录 MIT / BSD-3-Clause / Apache-2.0 / BSD-2/4 等（见 `references/CATALOG.md` 与 `tools/catalog.json`） | 仅转换为 `tools/cache/` 本机缓存；**未打包进 APK**；接入应用前需逐项复核许可、署名与模型条款 |

## 2.1 开场音效（原创资源）

`app/src/main/assets/sounds/` 下的 `intro_boot.wav`、`intro_step_a.wav`、`intro_step_b.wav`、`intro_servo_loop.wav`、`intro_confirm.wav`、`intro_brand_chime.wav`、`intro_greet.wav` 均为本项目使用 Python 波形合成脚本生成的**原创机械音效**（低频启动嗡鸣、脚步重击、伺服循环、确认提示音、品牌提示音、问候提示音），不包含任何第三方采样、录音或版权素材，可随项目自由分发。运行时通过 PICO Spatial SDK AudioResource 绑定到 Go2 实体播放（失败降级为 Android SoundPool，仅应用内音量，不修改系统音量）。

## 3. 软件与工具链许可

- **MuJoCo**（DeepMind）：Apache-2.0，用于离线编译 MJCF（工具脚本，不随 APK 分发）。
- **Blender 4.2.23 LTS**（Blender Foundation）：GPL，仅作为离线转换工具，不随 APK 分发。
- **PICO Spatial SDK**：按 PICO 开发者协议使用。
- **AndroidX / Jetpack Compose / Kotlin**：Apache-2.0 / 各自开源许可。
- **DeepSeek/TRAE 生成代码**：本项目应用代码为本次任务编写，未包含第三方受版权保护的源代码片段。

## 4. 修改与再分发注意事项

1. 本 APK 当前为参赛/本地验证构建（debug），再分发时需保留本文件与本项目 `HANDOFF.md` 中的署名说明。
2. 若将 Falcon 9、Raptor 3 或 XGO-Duck 纳入公开版本，必须先取得/核实模型本身许可并更新本节与 `CONVERSION_REPORT.md` 白名单。
3. 所有 Menagerie 模型作者版权归各原始版权方所有；本项目对转换产物的修改说明见 `CONVERSION_REPORT.md`。

## 0.3.0 模型清单补充（优先于旧版清单）

本版除 Go2、G1、Spot、Panda、毅力号外，另含 MuJoCo Menagerie 固定提交 c78175e250ba36b0c131b8886bdce64eb77bb22a 下的 unitree_h1、anybotics_anymal_c（BSD-3-Clause）、robotiq_2f85_v4（BSD-2-Clause）和 shadow_hand（Apache-2.0），均从本地缓存的转换模型制作。各机器人 LICENSE 原文随包收录在 assets/licenses/。Go2、Spot、ANYmal、Panda、Shadow 手和 2F-85 双指夹爪（重配色及空载开合演示） 经 PlayCAD 修改，添加了用于视觉增强的反向描边壳；模型库使用这些模型的渲染缩略图。描边壳不参与零件测量或物理计算。

### V8 联动实验

上游 https://github.com/heliosv24/v8-engine ，提交 5475fc778d75b1a14286827c795d82bb0da2103b，Copyright (c) 2026 Harry Vellios，MIT。保留曲柄连杆、缸体等结构，烘焙运动轨迹、合批、重配色并转换为 GLB。原始授权随 APK 位于 assets/licenses/v8.txt。转换使用 Three.js r169（MIT，assets/licenses/three.txt）。

### 右臂模拟试戴

MakeHuman base.obj，CC0 1.0，https://github.com/makehumancommunity/makehuman/blob/master/makehuman/data/3dobjs/base.obj 。截取右前臂及手部，调整坐标、细分、分件并添加腕带和袖口。其余人体网格未打包。
