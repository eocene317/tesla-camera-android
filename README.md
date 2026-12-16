# Tesla Camera Android

参考 [Mario34/tesla-camera](https://github.com/Mario34/tesla-camera) 实现的原生 Android 特斯拉行车记录仪四路播放器（Kotlin + Jetpack Compose + AndroidX Media3）。

## 已实现的核心逻辑对照

| 原项目能力 (`Mario34/tesla-camera`) | Android 原生实现 |
| :--- | :--- |
| 选择 `TeslaCam` 目录 (`fs-system.tsx` / `directory-access.tsx`) | 基于 SAF (`OpenDocumentTree`) + `DocumentsContract` 游标递归扫描，支持 USB OTG 外接车载 U 盘与本地目录，并持久化目录授权 |
| 按目录分类（所有 / 事件 / 哨兵 / 记录仪）与文件分组 (`model.ts`) | `TeslaCamParser` 解析 `YYYY-MM-DD_HH-mm-ss-*.mp4` 四路视频，按 `SavedClips` / `SentryClips` / `RecentClips` 分类并倒序展示 |
| `event.json` 解析与事件红点标记 | 解析 `event.json`（时间戳、城市、触发原因、经纬度），自动关联对应视频片段，在列表展示红点并在播放器支持一键跳转事件点 |
| 主视角 + 四角小窗四路同步播放 (`player.tsx` / `mini-player.tsx`) | `MultiCameraPlayerController` 驱动 4 个静音 `Media3 ExoPlayer` 实例，支持防抖 seek、漂移校准、倍速切换、键盘快捷键 (`Space` / `W` `A` `S` `D`)，并支持 **主视图+四角小窗** 与 **2×2 四宫格** 两种布局切换 |
| 带时间码水印导出与任务队列 (`ffmpeg-export.tsx` / `export-task.tsx`) | 使用原生 `Media3 Transformer` + 动态 `TextOverlay` 硬件编码烧录实时时间水印，支持**单片段区间裁剪**、**跨视频 A/B 设起点终点任意两段拼接**与**同事件连续多段拼接**，支持导出到系统相册 `Movies/TeslaCamera` 或自定义 SAF 目录，带实时进度、任务列表弹窗与系统通知 |
| FFmpeg 快捷导出命令 (`ffmpeg-terminal.tsx`) | 导出弹窗内置「FFmpeg 命令」标签页，自动生成对应视角命令并一键复制到剪贴板 |

## 构建与测试

```bash
# 运行单元测试
./gradlew testDebugUnitTest

# 构建 Debug APK
./gradlew assembleDebug
```
