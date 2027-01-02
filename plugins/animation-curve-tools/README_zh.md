---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.animation-curve-tools
version: 0.1.0
kind: feature
status: development
delivery: development-only
category: workflow
tags: animation, curve, easing, retime, timeline
turboismApi: "[0.70.20,)"
requiresCubism: true
interface: swing
---

# 动画曲线工具

> **Turboism 官方插件** · **状态：开发中**

提供交互式动画曲线缓动预设、收藏夹、贝塞尔手柄整理、步进烘焙（拍二/拍三）、保留曲线的跨轨道粘贴、多轨道选区重定时、口型/眨眼效果烘焙以及参数书签管理工作台。

| 详情 | 值 |
|---|---|
| 版本 | `0.1.0` |
| 插件 ID | `dev.turboism.plugin.animation-curve-tools` |
| 类别 | `workflow` |
| 标签 | animation, curve, easing, retime, timeline |
| 需要 Cubism | 是 |
| 界面 | `swing` |
| 许可证 | 项目许可证 |

## 功能概述

- **缓动预设与曲线精修：** 浏览全部 8 大缓动家族共 25 个 `AnimationEasingPreset` 曲线（附静态 Java2D 三次贝塞尔缩略图、分类/搜索筛选与持久化 `★` 收藏），支持在单个原生 Undo 步骤中应用缓动预设、整理越界手柄或执行步进烘焙（`stepFrames >= 2`）。
- **跨轨道曲线粘贴：** 捕获带完整贝塞尔手柄元数据的源浮点参数关键帧范围，通过无副作用的试运行计划检查冲突与缺失参数策略（`FAIL_ON_MISSING`、`SKIP_MISSING`、`AUTO_CREATE_OR_ACTIVATE`），再原子化粘贴曲线。
- **多轨道选区重定时：** 按固定锚点（`EARLIEST`、`LATEST`、`ORIGIN`、`CUSTOM`）、缩放倍率与可选区间缓动预设同步重定时所选属性、场景标记和轨道用户数据事件，支持试运行验证与单步 Undo 提交。
- **效果烘焙（口型同步 LipSync 与自动眨眼 EyeBlink）：** 检查 Live2D 模型与 MOC3 轨道上的 LipSync 与 EyeBlink 效果状态及目标参数，并在单个原生 Undo 步骤中将其烘焙为可编辑的浮点参数关键帧，支持可选清除源效果。
- **参数书签管理：** 在不触发 Cubism 原生弹窗的情况下，浏览、筛选、创建、重命名、编辑包含参数、排序、删除以及跨载体模型轨道批量复制动画器参数书签，支持冲突策略（`SKIP_DUPLICATE_PARAMETERS`、`OVERWRITE_SAME_TITLE`、`APPEND_COPY`）与单步 Undo 提交。
- **事件驱动的场景同步：** 不使用轮询定时器，监听撤销/重做、动画资源变更与参数书签生命周期事件（`AnimationParameterBookmarkLifecycleEvent.After`）自动标记过期预览，并在切换活动文档时自动重新绑定。

## 要求与兼容性

- **SDK API 范围：** `[0.70.20,)`。
- **Cubism：** 需要 Cubism。仅使用公开的 `dev.turboism.sdk` 动画时间轴 API，不新增任何硬编码宿主符号，兼容全部 21 个经审核的 Cubism Editor 5.0.00–5.3.05 精确版本。
- **界面模式：** `swing`。
- **插件依赖：** 未声明。

<!-- compatibility:begin -->
**Cubism Editor 版本支持（自动生成）：** 全部审核版本（5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05，共 21 个精确版本）.
完整功能（审核版本）：5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05。
完整矩阵: [compatibility matrix](../../compatibility/cubism/plugins_zh.md)
<!-- compatibility:end -->

## 安装与启用

这是一个仅限开发环境的源码仓库插件（**development-only**），当前未随标准 Turboism 发布包分发，也尚未上架官方插件市场。请在本仓库的开发运行时中构建并加载后，在 **Turboism -> 插件管理** 中启用 **动画曲线工具**。

## 使用方法

1. 在 Cubism Editor 中打开动画文档。
2. 通过 **Turboism -> 动画曲线工具...**（或通过 **Turboism -> 动画曲线工具** 子菜单与命令面板中的以下已注册命令直接打开对应标签页）：
   - `dev.turboism.plugin.animation-curve-tools.open-workbench`：打开 **缓动预设与曲线精修** 工作台。
   - `dev.turboism.plugin.animation-curve-tools.open-bezier-paste`：打开 **跨轨道曲线粘贴** 标签页。
   - `dev.turboism.plugin.animation-curve-tools.open-selection-retime`：打开 **多轨道选区重定时** 标签页。
   - `dev.turboism.plugin.animation-curve-tools.quick-tidy-handles`：打开 **缓动预设与曲线精修** 并定位到手柄整理模式。
   - `dev.turboism.plugin.animation-curve-tools.open-effect-bake`：打开 **效果烘焙**（口型与眨眼）标签页。
   - `dev.turboism.plugin.animation-curve-tools.open-parameter-bookmarks`：打开 **参数书签** 标签页。
3. 在 5 个工作台标签页（**缓动预设与曲线精修**、**跨轨道曲线粘贴**、**多轨道选区重定时**、**效果烘焙**、**参数书签**）中完成操作：
   - 在曲线精修、粘贴和重定时标签页中，先执行 **试运行预览** 检查变更数量与冲突，再点击 **应用（单步 Undo）** 提交。
   - 在 **效果烘焙** 标签页中选择 Live2D 模型或 MOC3 轨道，按需勾选 **烘焙后清除源效果**，点击 **烘焙 LipSync（单次撤销）** 或 **烘焙 EyeBlink（单次撤销）**。
   - 在 **参数书签** 标签页中选择载体模型轨道，创建、编辑、排序、删除书签，或按冲突策略无弹窗跨轨批量复制到目标轨道。

## 功能能力

插件清单中未声明任何功能能力。

## 权限

| 权限 | 范围 | 请求原因 |
|---|---|---|
| `turboism.event.subscribe` | `application` | 订阅历史记录、项目文档、动画资源与参数书签生命周期事件，在无轮询的情况下保持工作台同步。 |
| `turboism.action.register` | `application` | 注册可在命令面板中搜索的动画曲线工具工作台操作。 |
| `turboism.ui.menu.contribute` | `application` | 在 Turboism 菜单下添加动画曲线工具工作台菜单项。 |
| `turboism.cubism.model.read` | `application` | 读取当前活动动画场景、轨道、关键帧、标记、LipSync/EyeBlink 效果与参数书签，并执行无副作用的粘贴与重定时试运行计划。 |
| `turboism.cubism.model.write` | `application` | 在单个原生撤销（Undo）步骤中提交缓动预设、手柄整理、步进烘焙、曲线粘贴、多轨道选区重定时、口型/眨眼效果烘焙与参数书签修改。 |
| `turboism.file.read` | `application` | 从插件状态存储加载收藏的缓动预设。 |
| `turboism.file.write` | `application` | 将收藏的缓动预设持久化到插件状态存储。 |

## 隐私与数据

### 网络

不建立网络连接。

### 本地数据

以原子方式在插件状态文件 `favorite-easing-presets.txt` 中写入版本头 `# turboism.animation-curve-tools.favorites v1` 及按行分隔的 `AnimationEasingPreset` 名称。若状态存储不可用，收藏功能将在当前会话内于内存中继续工作。本插件不存储项目路径或用户动画内容。

### 遥测

本插件不会发送遥测数据。

带有插件 ID 的插件生命周期和故障记录可能会出现在 Turboism 的会话日志及 Cubism 的主机日志中。

## 状态与限制

- **状态：** 开发中。
- 批量精修操作受 `AnimationScene.MAX_KEYFRAME_BATCH_OPERATIONS`（单次提交上限 4096 次操作）约束。
- 步进烘焙会破坏性地替换区间内的贝塞尔曲线，提交前会显示警告。
- 当宿主契约不支持某项写入操作或 `AnimationParameterBookmarkService` 不可用时，工作台会优雅降级并保持写入操作禁用。

## 故障排除

| 症状 | 检查事项 |
|---|---|
| 没有活动动画场景 | 请在 Cubism Editor 中打开动画（`.can3`）文档并点击 **刷新场景**。 |
| 应用按钮被禁用 | 请先运行 **试运行预览**，并解决报告的校验问题或帧冲突。 |
| 重启后收藏未保留 | 请检查插件状态存储诊断信息；当前会话内的内存收藏仍可正常使用。 |

## 更新日志

### 0.1.0

- 首次发布，提供缓动预设与曲线精修、跨轨道曲线粘贴、多轨道选区重定时、效果烘焙（LipSync & EyeBlink）与参数书签 5 个工作台标签页，支持 `open-effect-bake`、`open-parameter-bookmarks` 等命令入口及事件驱动的参数书签生命周期同步。

## 支持与许可证

- **项目网站：** [https://turboism.dev](https://turboism.dev)
- **发布者：** Turboism Contributors
- **许可证：** 项目许可证
- **插件 ID：** `dev.turboism.plugin.animation-curve-tools`
