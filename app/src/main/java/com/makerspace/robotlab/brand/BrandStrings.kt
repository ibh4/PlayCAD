package com.makerspace.robotlab.brand

/**
 * Centralised user-facing copy for the PlayCAD brand, intro experience,
 * settings/about sheets and workspace chrome. Feature-domain strings that
 * predate the rebrand stay in their original modules to keep behaviour stable.
 */
object BrandStrings {
    // ---------- brand identity
    const val APP_NAME_EN = "PlayCAD"
    const val APP_PLAY = "Play"
    const val APP_CAD = "CAD"
    const val APP_NAME_CN = "玩造CAD"
    const val APP_NAME_CN_PREFIX = "玩造"
    const val APP_NAME_FULL = "PlayCAD · 玩造CAD"
    const val SLOGAN_CN = "像玩游戏一样，成为工程师。"
    const val SLOGAN_CN_PART1 = "像玩游戏一样，"
    const val SLOGAN_CN_PART2 = "成为工程师。"
    const val SLOGAN_EN = "Play. Build. Become an Engineer."
    const val POSITIONING = "空间机械探索、工业设计、虚拟装配、机械运动教学与3D打印预览平台"
    const val HEADER_SUBTITLE = "玩造CAD · 空间机械实验室"
    const val HEADER_TAGLINE = "空间机械实验室"
    const val HEADER_TAG_MODEL = "真实模型 · MuJoCo Menagerie"
    const val HEADER_TAG_TEACHING = "教学演示模型 · 非官方"

    // ---------- intro
    const val INTRO_SKIP = "跳过开场"
    const val INTRO_START = "开始探索 →"
    const val INTRO_LOADING = "正在准备空间开场…"
    const val INTRO_LOAD_HINT = "真实 Go2 模型 · 单次加载复用"
    const val INTRO_LOAD_FAILED = "模型载入失败"
    const val INTRO_RETRY = "重试加载"
    const val INTRO_DEGRADE_ENTER = "跳过模型，进入工作台"
    const val INTRO_EASTER_HELLO = "你好，工程师！"
    const val INTRO_EASTER_HAPPY = "一起开始造物吧！"
    const val INTRO_STAGE_HINT = "真实三维实体 · 空间实时运动"
    const val INTRO_LOADING_ERROR = "未知错误"

    // ---------- settings / about
    const val SETTINGS_BUTTON = "设置"
    const val SETTINGS_TITLE = "设置与关于"
    const val SETTINGS_SECTION_ABOUT = "关于 PlayCAD"
    const val SETTINGS_ABOUT_BODY = "PlayCAD · 玩造CAD 是一个面向学生与工程师的空间机械探索平台：用真实工业模型学习结构、观察运动、动手装配，并把想法带向 3D 打印。"
    const val SETTINGS_ABOUT_CREDIT = "模型：MuJoCo Menagerie · Unitree、Spot、Panda、ANYmal、Shadow、Skydio｜ NASA/JPL-Caltech Perseverance（非官方示意）"
    const val SETTINGS_SECTION_INTRO = "开场动画"
    const val SETTINGS_REPLAY_INTRO = "重新播放开场"
    const val SETTINGS_SKIP_INTRO = "启动时跳过开场"
    const val SETTINGS_SKIP_INTRO_NOTE = "首次启动始终播放；开启后后续启动直接进入工作台"
    const val SETTINGS_SECTION_AUDIO = "音效"
    const val SETTINGS_MUTE = "静音开场音效"
    const val SETTINGS_MUTE_NOTE = "仅控制应用内原创机械音效，不修改系统音量"
    const val SETTINGS_CLOSE = "关闭"
    const val SETTINGS_VERSION = "v0.3.1 · PICO Space Program 2026"

    // ---------- workspace chrome
    const val LIBRARY_TITLE = "模型资源库"
    const val LIBRARY_SUBTITLE = "按需加载 · 首屏仅 Go2"
    const val LIBRARY_CURRENT_TITLE = "Go2 四足机器狗"
    const val LIBRARY_CURRENT_BADGE = "已加载"
    const val LIBRARY_CURRENT_DESC = "可拆解 · 可操控 · 可装配"
    const val LIBRARY_G1_TITLE = "G1 人形机器人"
    const val LIBRARY_SPOT_TITLE = "Spot 四足机器人"
    const val LIBRARY_PANDA_TITLE = "Franka Panda 机械臂"
    const val LIBRARY_PENDING = "已转换 · 待接入"
    const val LIBRARY_EXHIBIT_TITLE = "NASA 毅力号"
    const val LIBRARY_EXHIBIT_BADGE = "展区"
    const val LIBRARY_FOOTNOTE = "72 个 Menagerie 模型已转换缓存，仅按白名单加载。"
    const val WORKSPACE_MODEL_READY = "PlayCAD 工作台 · Go2 已就绪"
    const val INTRO_TRANSITION_TAG = "ENTERING WORKSPACE"
}
