---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.physics-gif-recorder
version: 0.1.4
kind: feature
status: preview
delivery: store-candidate
category: modeling
tags: physics, simulation, recording
turboismApi: "[0.70.19,)"
requiresCubism: true
interface: swing
---

# 物理 GIF 录制器

> **官方 Turboism 插件** · **状态：预览版**

录制处于焦点状态的物理模拟器预览画面，录制期间采用无损 RGBA PNG 帧直存暂存，支持导出编号 PNG 序列、真彩色 RGBA APNG 或 GIF 动画，并提供可配置缩放、帧率、背景色选项及可选 Gifsicle 体积优化。

| 项目 | 值 |
|---|---|
| 版本 | `0.1.4` |
| 插件 ID | `dev.turboism.plugin.physics-gif-recorder` |
| 分类 | `modeling` |
| 标签 | physics, simulation, recording |
| 需要 Cubism | 是 |
| 界面模式 | `swing` |
| 许可证 | Project License |

## 功能说明

- **预览控制条：** 通过事件驱动的 `PreviewFrameService.subscribeFocusChanges` 在获得焦点的物理设置预览上方附加控制条，提供 **录制 / 暂停 / 继续**、**停止**、**丢弃**、**FPS** 选择器（1–50，默认 30）与状态指示器。
- **可配置快捷键：** 注册作用域限定在当前焦点物理预览的默认快捷键（**F7** 录制/暂停/继续，**Shift+F7** 暂停，**F8** 停止/导出，**F9** 丢弃）。
- **无损 RGBA PNG 异步暂存与按序并行导出：** 直接捕获模型帧缓冲，不包含 UI 叠层或控制条，通过 `captureRaw` 异步帧暂存管线（`AsyncFrameStagingPipeline`）以带可配置磁盘空间上限保护的无损 RGBA PNG 帧暂存到磁盘（并在导出帧中自动剔除暂停时段），导出时通过按序并行帧管线（`OrderedParallelFramePipeline`）加速处理。
- **PNG 序列、真彩色 APNG 与 GIF 导出：** 打开 **导出录制** 设置对话框，支持格式选择（编号 PNG 序列、无 256 色量化的真彩色 RGBA APNG 或 GIF）、透明或纯色背景选项、百分比缩放、像素宽高输入与宽高比锁定，并在控制条上以事件驱动方式实时显示 `编码 {0}/{1}` 与 `优化 {0}/{1}` 进度。
- **可选 Gifsicle 体积优化：** 支持使用本地 `gifsicle` 可执行文件执行 **优化至目标体积**（默认 20 MB，1 MB = 1,000,000 字节），在保留帧时序的同时按需压缩调色板或分辨率。
- **安全取消、放弃确认与重试：** 支持在导出期间安全取消，放弃已录制帧前弹出二次确认提示，导出失败或取消时保留已捕获帧以便重试，记忆上次导出目录，并在确认丢弃、关闭预览或停用插件时删除临时文件。

## 要求与兼容性

- **SDK API 范围：** `[0.70.19,)`。
- **Cubism：** 需要 Cubism。支持下方兼容性说明中列出的已审核 Editor 版本；需要 `PreviewFrameService` 及所声明的预览捕获能力。
- **界面模式：** `swing`。
- **外部工具（GIF 优化可选）：** 在本地 `PATH` 安装 **Gifsicle**，或在导出对话框中指定路径，或传入 `-Dturboism.gifsicle.path=<path>`。插件不会自动下载任何可执行文件。
- **插件依赖：** 未声明依赖。

<!-- compatibility:begin -->
**Cubism Editor 版本支持（自动生成）：** 全部审核版本（5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05，共 21 个精确版本）.
完整功能（审核版本）：5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05。
完整矩阵: [compatibility matrix](../../compatibility/cubism/plugins_zh.md)
<!-- compatibility:end -->

## 安装与启用

1. 通过 Turboism 官方发行包、**插件市场** 或 **插件管理** 安装此插件。
2. 在 **插件管理** 中启用 **Physics GIF Recorder**。
3. 打开 **建模 → 物理/场景混合设置** 并点击预览区域使其获得焦点。

## 使用方法

1. 在物理预览上方的控制条中设置目标 **FPS**（1–50，默认 30）。
2. 点击 **录制**（或按 **F7**）开始捕获；点击 **暂停**（**F7** 或 **Shift+F7**）暂停，点击 **继续**（**F7**）继续。录制期间请保持预览打开且不调整尺寸。
3. 点击 **停止**（**F8**）打开 **导出录制** 设置对话框，或点击 **丢弃**（**F9**）并在二次确认后删除录制内容。
4. 选择编号 PNG 序列、真彩色 RGBA APNG 或 GIF，设置透明或纯色背景、尺寸或缩放比例，按需开启 **优化至目标体积**（适用于 GIF），然后选择保存路径。导出期间可在控制条查看事件驱动的 `编码 {0}/{1}` 与 `优化 {0}/{1}` 进度提示，必要时可安全取消或确认放弃录制。

## 声明能力

| 能力 | 声明原因 |
|---|---|
| `cubism.preview.capture` | 从获得焦点的预览表面读取帧并在其上方放置录制控制条。 |

## 权限

| 权限 | 作用域 | 申请原因 |
|---|---|---|
| `turboism.action.register` | `application` | 注册带可配置快捷键的 GIF 录制、暂停、停止与丢弃动作。 |
| `turboism.file.read` | `application` | 检查记忆的 GIF 导出目录及导出文件大小。 |
| `turboism.file.write` | `application` | 写入无损 RGBA PNG 暂存帧、临时编码输出以及导出的编号 PNG 序列、APNG 或 GIF 文件。 |
| `turboism.ui.viewport.read` | `application` | 从焦点预览表面读取帧，使录制控制条跟随预览并捕获画面。 |
| `turboism.process.run` | `application` | 运行用户提供的 Gifsicle 可执行文件以将导出的 GIF 优化到目标大小。 |

## 隐私与数据

### 网络

不建立任何网络连接。

### 本地数据

录制期间在临时目录中写入无损 RGBA PNG 暂存帧（带可配置磁盘空间上限保护），将导出的编号 PNG 序列、真彩色 RGBA APNG 或 GIF 写入所选路径，并在本地用户偏好设置中记录上次成功导出目录。不会修改 `.cmo3` 项目文件。

### 遥测

本插件不发送遥测数据。插件生命周期与故障记录可能附带插件 ID 出现在 Turboism 会话日志和 Cubism 宿主日志中。

## 状态与限制

- **状态：** 预览版。
- 需要由 `PreviewFrameService` 提供的焦点预览表面。
- 录制期间调整预览窗口大小或关闭预览会停止捕获并清理临时缓冲。
- GIF 目标体积优化需要本地已安装 `gifsicle` 可执行文件。

## 故障排查

| 现象 | 检查项 |
|---|---|
| 控制条未显示 | 确认物理设置预览已获得焦点且插件已启用。检查会话日志确认 `PreviewFrameService` 可用。 |
| 快捷键无效 | 确认焦点位于物理设置预览窗口内，并在快捷键设置中检查是否存在按键冲突。 |
| GIF 优化失败 | 确认 `gifsicle` 位于 `PATH` 中，或在导出对话框中指定路径，或传入 `-Dturboism.gifsicle.path=<path>`。 |
| 因磁盘或权限错误导致导出失败 | 选择可写的输出目录；在丢弃或关闭预览前，已捕获帧会一直保留以便重试。 |

## 更新日志

### 0.1.4

- 录制期间改为带磁盘空间上限保护的无损 RGBA PNG 帧直存暂存，新增编号 PNG 序列导出、无 256 色量化的真彩色 RGBA APNG 编码，以及导出对话框中的透明/纯色背景选项。
- 恢复 `captureRaw` 异步帧暂存管线（`AsyncFrameStagingPipeline`），并为 PNG 序列、APNG 与 GIF 导出新增按序并行帧导出管线（`OrderedParallelFramePipeline`）。
- 新增导出期间安全取消流程、放弃已录制帧的二次确认提示（含导出过程中放弃）、事件驱动的编码与优化进度提示（`编码 {0}/{1}`、`优化 {0}/{1}`），并将导出设置对话框标题调整为 **导出录制**。

### 0.1.3

- 优化 `ApngEncoder`：复用每帧工作缓冲区，为索引色与打包整型帧新增直接光栅读取快速路径，并在不复制压缩帧缓冲区的情况下写入 `fdAT` 块。

### 0.1.2

- 在“安装与启用”一节中补充插件市场获取方式，与随包安装并列。

### 0.1.1

- 修复本地化 README 并使 Cubism 兼容性文档与自动生成的兼容性矩阵保持一致。

### 0.1.0

- 从 `physics-editor` 拆分的首个独立版本，采用事件驱动的 `PreviewFrameService.subscribeFocusChanges`，支持 GIF 与 APNG 导出及可选 Gifsicle 优化。

## 支持与许可

- **项目网站：** [https://turboism.dev](https://turboism.dev)
- **发布者：** Turboism Contributors
- **许可证：** Project License
- **插件 ID：** `dev.turboism.plugin.physics-gif-recorder`
