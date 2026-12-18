![PlayCAD 封面，机械夹爪与四足机器狗](docs/showcase/cover.png)

# PlayCAD · 玩造CAD

**像玩游戏一样，成为工程师。** PlayCAD 是一款面向机械启蒙的 VR CAD 学习应用。跟着机器狗学看爆炸图，找到左前腿的关节，再亲手把它拼回去。换上第一视角机械夹爪，看看两根夹指如何平行合拢。

![PlayCAD 在 PICO 模拟器中的完整视野，展示机器狗拆装、室内放置、V8 发动机和第一视角夹爪试戴](docs/showcase/playcad-pico.gif)

**v0.3.1** · [60 秒中文演示](docs/showcase/playcad.mp4) · [快速运行](#快速运行) · [技术架构](#技术架构) · [模型来源与授权](THIRD_PARTY_NOTICES.md)

**跟着视频做三次小实验**　[下载中文字幕](docs/showcase/playcad.zh.srt)

| 时间 | 先猜一猜 | 动手验证 |
| --- | --- | --- |
| 00:10 | 左前脚抬起时，哪只脚也离开了地面？ | 开慢动作，找另一只蓝色的脚。 |
| 00:15 | 大腿的两端分别装在哪里？ | 在爆炸图里找到左前大腿，放大旋转，点「看位置」对照髋关节和膝关节。00:31 跟着试拼。 |
| 00:40 | 活塞直上直下，为什么轴会转？ | 拆下 V8 外壳，观察连杆两端的轨迹。再试试夹爪，看看两根夹指怎么一起动。 |

### 01　哪条腿在支撑身体？

![模型库和 Go2 对角步态](docs/showcase/explore.jpg)

左图是九宫格模型库，V8 发动机有独立入口。右图是 Go2 的慢动作。打开「受力示意」，红色代表支撑，蓝色代表腾空。试着在下一次落脚前猜出哪对腿会交换颜色。

### 02　从整机运动追到一个关节

![V8 活塞和曲轴联动、Panda 肘部四轴](docs/showcase/mechanics.jpg)

左图中橙色活塞上下移动，蓝色连杆带动曲轴旋转。右图中 Panda 的肘部已经从机械臂上单独取出，按住拖动可从不同角度观察连接面。

### 03　如果右手是一副机械夹爪

![侧面观察完整右臂和第一视角模拟试戴](docs/showcase/arm.jpg)

「桌面试戴」展示肩、肘、腕之间的运动关系。「模拟试戴」把同一条右臂放到视野右下方。伸臂、夹紧、收回、松开，随时可以切回人手。

> 封面参考应用内的 Go2 和第一视角夹爪截图生成。以上六张画面和演示视频均来自 PICO 模拟器。夹爪演示为空载运动，步态着色表示接触阶段，不能用于测量载荷或预测结构强度。

## 体验路线

| 想做什么 | 操作 |
| --- | --- |
| 看机器人走路 | Go2 机器狗 → 机器人动作 → 受力示意或定格挑战 |
| 了解装配顺序 | Go2 机器狗 → 拆解 → 整机展开，再到拼装挑战装回左前腿 |
| 观察零件 | 拖动整机改变角度，轻点可选零件查看讲解，再点独立零件切换自动旋转 |
| 把机器人摆进房间 | 放到室内 → 按住模型拖动 → 松手。可切换地面或 55 厘米床面预设，手动校准高度 |
| 不用头显体验夹爪 | 双指夹爪 → 模拟试戴。用屈肘、伸直和夹紧按钮分解动作 |
| 在设备上试戴 | 双指夹爪 → 室内试戴 → 右手试戴。授权手部追踪后，拇指和食指的间距控制开合 |

## 快速运行

工程使用 Kotlin、Jetpack Compose 和 PICO Spatial SDK 6.3.4。准备 JDK 17、Android SDK 35、PICO Spatial 开发环境，以及运行 PICO OS 6 的模拟器或设备。项目自带 Gradle 8.13 Wrapper、运行模型和讲解数据，首次构建需要联网获取依赖。

```bash
./gradlew :app:assembleDebug
adb devices
# 将 PICO_SERIAL 设为上一步列出的 PICO 设备序列号
adb -s "$PICO_SERIAL" install -r app/build/outputs/apk/debug/app-debug.apk
adb -s "$PICO_SERIAL" shell am start -n com.makerspace.robotlab/.platform.LaunchActivity
```

首次启动时 Go2 走近用户并缩入左上角卡片。可在设置中重播开场。执行 `./gradlew assembleRelease` 生成发布构建。开发者的签名文件、登录状态和发布素材均不随源码分发。

## 技术架构

### 窗口与空间舞台

```mermaid
flowchart LR
    A[SpatialApplication] --> B[mainApp]
    B --> C[立体工作台]
    B --> D[混合现实舞台]
    C --> E[StudioController]
    E --> F[模型库与零件讲解]
    E --> G[步态与装配]
    D --> H[RoomStage]
    H --> I[室内摆放]
    H --> J[ReachStage 与 WristGrip]
    classDef boot fill:#142C49,color:#FFFFFF,stroke:#5E92B7
    classDef work fill:#D6EDFF,color:#133D63,stroke:#2583BE
    classDef stage fill:#D1F6E8,color:#154E41,stroke:#159374
    classDef lab fill:#FFE4CB,color:#7B350A,stroke:#EC7A2F
    class A,B boot
    class C,E work
    class D,H,I,J stage
    class F,G lab
```

### 从射线点选到独立零件

```mermaid
flowchart LR
    A[手柄射线] --> B{手势}
    B -->|拖动| C[更新偏航与俯仰]
    B -->|轻点| D[碰撞体与零件 ID]
    D --> E[复制直属网格]
    D --> F[匹配中文讲解]
    E --> G[独立观察页]
    F --> G
    G -->|返回| H[恢复整机]
    classDef input fill:#49398E,color:#FFFFFF,stroke:#A59BE5
    classDef action fill:#E8E3FF,color:#3D276F,stroke:#9684E4
    classDef part fill:#CFF1F6,color:#123E52,stroke:#2097A9
    classDef result fill:#FFE6BA,color:#64350E,stroke:#D98020
    class A,B input
    class C,D action
    class E,F part
    class G,H result
```

### 夹爪如何跟随手臂

```mermaid
flowchart LR
    A[模拟器视点] --> B[ReachStage]
    B --> C[肩肘腕运动周期]
    D[手部追踪授权] --> E[右手关节坐标]
    E --> F[掌面朝向与指尖间距]
    C --> G[腕部位置与开合量]
    F --> G
    G --> H[Gripper 六轴联动]
    H --> I[双指平行开合]
    classDef sim fill:#DBEAFE,color:#153F80,stroke:#3A82DD
    classDef hand fill:#FCE1EC,color:#882D52,stroke:#D96893
    classDef control fill:#153450,color:#FFFFFF,stroke:#5484A1
    classDef output fill:#CEF7DD,color:#185C3C,stroke:#249A61
    class A,B,C sim
    class D,E,F hand
    class G control
    class H,I output
```

## 代码与资源

- [空间入口](app/src/main/java/com/makerspace/robotlab/Main.kt) 注册工作台和室内舞台。
- [机械教学模块](app/src/main/java/com/makerspace/robotlab/gallery) 管理展品、分件、V8 和机械夹爪。
- [机器人模块](app/src/main/java/com/makerspace/robotlab/robot) 处理运动学、变换和零件选取。
- [室内交互](app/src/main/java/com/makerspace/robotlab/room) 实现定高拖放、第一视角与手部追踪。
- [离线工具](tools) 用于资产转换、描边和缩略图渲染。重建模型需要另行取得上游文件和 Blender，运行应用无需这些工具。

## 验证范围与许可

模拟器验证覆盖模型展示、开场、动作、拆解、零件旋转、手臂模拟和室内拖放。手部追踪的真机贴合度、真实房间遮挡和尺寸精度尚未验证。当前版本不扫描床面，也不生成可直接制造的 CAD 文件。

第三方模型、素材和工具分别适用原作者许可。详见[第三方声明](THIRD_PARTY_NOTICES.md)和[随应用分发的许可原文](app/src/main/assets/licenses)。
