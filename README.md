# Pull Up · Android

一款由 AI 辅助开发的轻量 Android 音乐播放器；播放与搜索由配置的音乐 API 提供，可选择使用自建 MeTing 搜索网关。

当前测试发行版：**1.1.0**（`versionCode 2`，包名 `com.pullup.player.test`）。

> 原为 Godot 4.7 概念版（Pulse），现 100% 重构为原生 Android 工程：Kotlin + Jetpack Compose + Media3，零 XML 布局、零 Godot 依赖。APK 约 12.8 MB（R8 压缩 + v2 签名）。

## 功能特性

- 🎵 在线搜索 / 播放（网易云音乐源 + QQ 音乐源，可在设置中切换）
- 🔎 MeTing 搜索可通过 Gradle 参数切换到自建 HTTPS 服务；部署文件与限速配置见 [server/meting-search](server/meting-search/README.md)
- 🔌 播放 API 可切换（自动、MeTing、vkeys、网易云官方、AWUP）；自动模式优先使用能确认实际音质的 AWUP
- 📃 歌词同步（原文 + 译文，居中沉浸式）
- 🔊 音质列表按音源能力收敛：网易云/AWUP 显示实测标准 / 较高 / exhigh；QQ 匿名源未完成 320K 验证前只显示标准，严格区分所选档位与服务端实际档位
- 🖼 播放页背景取封面主色 + 模糊
- ❤️ 收藏 / 播放历史 / 歌单 / 私密歌单
- 🌓 深色 / 浅色主题（默认深色）
- 📱 系统媒体控制中心（MediaSession + 通知栏控制）
- 🎚 播放速度 / 循环模式 / 定时关闭
- 🎛 口味偏好连续滑块、快捷方案、自定义标签与语言偏好
- 🔎 搜索防抖、取消旧请求、失败重试与搜索历史本地保存
- 📂 SAF 本地音乐导入（MP3 / OGG / WAV / FLAC），按文件路径识别播放项，清空导入副本前确认
- 🔄 首页刷新防重复请求，失败时保留上次推荐并支持重试
- 📃 长按歌曲添加到自建歌单，支持创建后添加、私密歌单解锁及移出歌曲
- 📱 播放器适配小屏和大字体，内容避开系统栏、刘海与软键盘
- 💾 歌单、偏好与历史保存在本地（DataStore），无账号系统与遥测

## 技术栈

| 项 | 选型 |
| --- | --- |
| 语言 | Kotlin 2.1.21 |
| UI | Jetpack Compose（BOM 2025.06.00），Material3 动态主题 token |
| 播放 | Media3 / ExoPlayer 1.5.1 + ResolvingDataSource 伪协议解析 |
| 网络 | OkHttp |
| 图片 | Coil |
| 持久化 | DataStore（Preferences） |
| 构建 | AGP 8.9.3 / Gradle 8.11.1 / JDK 21 / compileSdk 36 / minSdk 29 |

## 第三方资源

- UI 图标采用从 Google Fonts 官方 Android XML 导出的 Material Symbols Rounded，按 Apache License 2.0 许可使用。应用只打包使用中的 VectorDrawable 资源，不依赖完整图标库；语义映射见 `IconSet.kt`，来源和逐项许可记录见 [图标资源声明](third_party/material_symbols/NOTICE.md)。
- 中文 UI 字体使用 Dream Han Sans CN W19，遵循 SIL Open Font License 1.1；完整许可与来源见 [第三方资源声明](THIRD_PARTY_NOTICES.md)。

## 构建

```bash
git clone https://github.com/ZYX-XFZC/pull-up-android.git
cd pull-up-android
./gradlew :app:assembleRelease
# 产物: app/build/outputs/apk/release/app-release.apk
```

单元测试与界面回归（JVM / Robolectric）：

```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:lintDebug
```

## 已知缺口

- 第三方音源可用性不稳定，部分 VIP 音乐只能试听；未返回实际音质的音源会显示“音源未提供”。本轮 API 探测记录见 [docs/api-quality-probe-2026-11-28.md](docs/api-quality-probe-2026-11-28.md)
- 小屏、大字体与横屏已覆盖播放器和主要歌单流程；后台重建恢复与真实音频链路仍需结合实体设备继续验证
- QQ 音乐匿名接口依赖已部署的 HTTPS 网关；当前不配置账号、Cookie 或登录会话，未通过 320K 验收前不作为正式高音质来源
- 部分机型曾报告播放页异常或播放闪退，仍需结合真机 logcat 验证；JVM 回归不替代真机音频与视觉验证

## 许可证

本项目采用 [CC BY-NC 4.0](https://creativecommons.org/licenses/by-nc/4.0/)（署名 - 非商业性使用）许可证。

- ✅ 允许：学习、修改、分发（需署名）
- ❌ 禁止：商业用途

## 声明

- 本项目仅供学习交流，在线音源来自第三方接口，请勿用于商业用途。
- 本项目由 AI 辅助开发。
