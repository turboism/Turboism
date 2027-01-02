---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.shape-paste-workbench
version: 0.1.0
kind: feature
status: development
delivery: development-only
category: modeling
tags: shape, paste, mirror, keyform, rigging, workbench
turboismApi: "[0.70.20,)"
requiresCubism: true
interface: swing
---

# 形状粘贴工作台 (Shape Paste Workbench)

> **Turboism 官方插件** · **状态：开发中**

事件驱动的非模态 Swing 形状粘贴工作台，支持 11 项原生属性选择性过滤、水平/垂直镜像粘贴、混合权重调节、宿主粘贴设置同步与自定义预设持久化。

| 信息 | 值 |
|---|---|
| 版本 | `0.1.0` |
| 插件 ID | `dev.turboism.plugin.shape-paste-workbench` |
| 分类 | `modeling` |
| 标签 | shape, paste, mirror, keyform, rigging, workbench |
| 需要 Cubism | 是 |
| 界面模式 | `swing` |
| 许可证 | Project License |

## 功能特性

- **非模态无头形状快照工作流：** 通过 `ShapeCopyPasteService.copyShapes` 捕获当前插值形状，不污染系统剪贴板、不弹出原生模态设置对话框，在界面中直接查看对象 ID、类型、顶点数与权重数，并在重新捕获、文档切换/关闭或插件停用时自动释放会话。
- **11 项原生属性选择性过滤（Cubism 5.2+）：** 分组切换几何与外观（顶点坐标、不透明度、绘制顺序、正片叠底色、滤色）、旋转变形器（角度、缩放）和艺术路径描边（线宽、颜色、不透明度、拐角），支持全选、全不选与反选。
- **镜像粘贴与混合权重控制：** 在 Cubism 5.2+ 配置 `MirrorAxis`（`NONE`、`HORIZONTAL`、`VERTICAL`）、镜像轴位置、曲面变形器点序调整与旋转角度反射；全版本支持 `[0.0, 1.0]` 混合权重滑块/微调框、覆盖关键帧开关以及读取/同步宿主设置。
- **可复用预设与命令面板快捷操作：** 内置 5 个只读预设，支持自定义预设另存为/重命名/删除并以 UTF-8 JSON 持久化到 `StorageRoot.DATA`；所有粘贴操作在单个原生撤销步内提交。
- **纯事件驱动、零轮询：** 订阅 `ProjectDocumentLifecycleEvent.After`、`HistoryLifecycleEvent.After`、`ModelObjectLifecycleEvent.After` 和 `ShapeCopyPasteLifecycleEvent.After`，无任何定时轮询线程。

## 运行要求与兼容性

- **SDK API 范围：** `[0.70.20,)`。
- **Cubism 要求：** 需要 Cubism，仅依赖公开的 `dev.turboism.sdk` 契约（详见下方自动生成的兼容性说明）。在 5.2 之前的版本中，选择性属性过滤与镜像控件会自动降级并提示版本限制，核心混合粘贴与宿主设置同步保持可用；Cubism 5.3+ 额外支持 `PART` 与 `ALIAS` 对象。
- **界面模式：** `swing`。
- **插件依赖：** 无。

<!-- compatibility:begin -->
**Cubism Editor 版本支持（自动生成）：** 全部审核版本（5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05，共 21 个精确版本）.
完整功能（审核版本）：5.3.00–5.3.05。
完整矩阵: [compatibility matrix](../../compatibility/cubism/plugins_zh.md)
<!-- compatibility:end -->

## 安装与启用

本插件当前为**仅限开发**的源码仓库插件，尚未包含在标准发布包或插件市场中。请从源码构建并在开发运行时加载后，于 **Turboism -> 插件管理** 中启用 **形状粘贴工作台**。

## 使用方法

1. 在 Cubism Editor 中打开模型文档。
2. 点击 **Turboism -> 形状粘贴工作台...**，或在 `Turboism` 菜单与命令面板中触发以下已注册命令：
   - `dev.turboism.plugin.shape-paste-workbench.open-workbench`：打开非模态形状粘贴工作台对话框。
   - `dev.turboism.plugin.shape-paste-workbench.capture-selection`：将当前选中对象捕获到无头形状复制会话中。
   - `dev.turboism.plugin.shape-paste-workbench.apply-last-preset`：将上次使用的预设应用到当前选中对象。
   - `dev.turboism.plugin.shape-paste-workbench.apply-mirror-positions`：对当前选中对象执行水平镜像仅位置粘贴。
3. 从当前选中对象或可搜索列表中捕获源形状快照。
4. 选择预设或自定义 11 项属性开关、镜像选项与混合权重。
5. 选择一个或多个目标对象，点击 **应用粘贴（单步撤销）**。

## 能力声明

无额外能力声明。

## 权限说明

| 权限 | 作用域 | 请求原因 |
|---|---|---|
| `turboism.event.subscribe` | `application` | 订阅项目文档、历史记录、模型对象与形状复制粘贴生命周期事件，在无轮询的情况下刷新能力并释放或失效过期快照。 |
| `turboism.action.register` | `application` | 在命令面板中注册工作台及一键捕获/粘贴动作。 |
| `turboism.ui.menu.contribute` | `application` | 在 Turboism 菜单下贡献工作台与快捷操作入口。 |
| `turboism.cubism.model.read` | `application` | 读取当前模型对象列表、编辑器选择状态、无头形状快照以及宿主混合粘贴设置。 |
| `turboism.cubism.model.write` | `application` | 在单个原生撤销组内执行选择性/镜像/混合权重粘贴，并更新宿主混合粘贴设置。 |
| `turboism.file.read` | `application` | 从插件数据存储读取自定义预设。 |
| `turboism.file.write` | `application` | 将自定义预设以 UTF-8 JSON 格式保存至插件数据存储。 |

## 隐私与数据

### 网络

本插件不发起任何网络连接。

### 本地数据

仅通过 `PluginStorage` 在 `StorageRoot.DATA`（`shape-paste-workbench/presets.json`）保存自定义预设与上次使用的预设 ID；形状快照仅驻留于 Cubism 内存会话缓存并在退出或切换文档时自动释放。

### 遥测

本插件不发送任何遥测数据。

## 状态与限制

- **状态：** 开发中。
- 11 项属性选择性过滤与镜像粘贴需要 Cubism Editor 5.2.00 及以上版本；更早版本会自动降级为全属性非镜像混合粘贴。
- `PART` 与 `ALIAS` 对象选择需要 Cubism Editor 5.3.00 及以上版本。

## 故障排查

| 现象 | 排查方式 |
|---|---|
| 属性复选框与镜像控件处于禁用状态 | 当前运行的是 5.2 之前的 Cubism 版本；核心混合粘贴与宿主设置仍可用，升级至 5.2+ 即可解锁完整功能。 |
| 粘贴提示类型不匹配或状态无效 | 请确认源快照对象与目标对象类型兼容且位于有效关键帧，当前过滤配置与快照会保留以便立即重试。 |
| 提示快照已过期 | 点击 **刷新快照** 或重新捕获源对象以同步最新模型状态。 |

## 更新日志

### 0.1.0

- 首个开发版本：支持非模态形状快照捕获、11 项原生属性选择性过滤、水平/垂直镜像粘贴、混合权重与宿主设置同步、5 个内置预设与自定义 JSON 预设持久化及命令面板快捷操作。

## 支持与许可

- **项目主页：** [https://turboism.dev](https://turboism.dev)
- **发布者：** Turboism Contributors
- **许可证：** Project License
- **插件 ID：** `dev.turboism.plugin.shape-paste-workbench`
