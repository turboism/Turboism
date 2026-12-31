---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.skinning-weight-tools
version: 0.1.0
kind: feature
status: development
delivery: development-only
category: modeling
tags: skinning, glue, weights, rigging, artmesh
turboismApi: "[0.70.20,)"
requiresCubism: true
interface: swing
---

# 蒙皮权重工作台

> **Turboism 官方插件** · **状态：开发中**

用于跨网格 Glue 蒙皮权重传递、干跑诊断、画布未匹配顶点预览与权重清理的独立非模态交互式工作台。

| 项目 | 值 |
|---|---|
| 版本 | `0.1.0` |
| 插件 ID | `dev.turboism.plugin.skinning-weight-tools` |
| 分类 | `modeling` |
| 标签 | skinning, glue, weights, rigging, artmesh |
| 需要 Cubism | 是 |
| 界面模式 | `swing` |
| 许可证 | Project License |

## 功能介绍

- **跨网格权重传递：** 支持 `INTERPOLATE`、`NEAREST`、`TOPOLOGY` 三种采样模式与 `SOURCE` / `CURRENT_KEYFORM` 几何空间，完整支持可选镜像轴 `mirrorAxis`、显式 `glueMapping`、目标 Glue 过滤、顶点索引子集、`createMissingGlues` 与传递后自动清理。
- **干跑诊断与画布叠加层预览：** 只读干跑预览展示匹配/未匹配顶点数、截断提示、受影响 Glue、预计新建 Glue 与变更权重数；在 `CanvasOverlaySurface` 就绪时高亮显示未匹配顶点，不可用时自动降级为纯文本索引。
- **权重清理与快捷预设：** 配置最大影响数、低权重阈值、Glue 白名单与空顶点策略（`KEEP_DOMINANT` / `REJECT`），支持干跑预览与一键快捷清理预设（仅归一化、剪枝 < 0.01、限制最大 4 影响），全部写入在单次原生 Undo 事务内提交。
- **纯事件驱动同步：** 通过 `@SubscribeEvent` 监听历史、项目文档、模型对象与几何变更事件，零定时器与轮询线程。

## 要求与兼容性

- **SDK API 范围：** `[0.70.20,)`。
- **Cubism：** 需要 Cubism。仅基于公开 `dev.turboism.sdk` 契约实现，无新增硬编码宿主符号，兼容全部 21 个已审查 Cubism Editor 5.0.00–5.3.05 版本。
- **界面模式：** `swing`。
- **插件依赖：** 无。

<!-- compatibility:begin -->
**Cubism Editor 版本支持（自动生成）：** 全部审核版本（5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05，共 21 个精确版本）.
完整功能（审核版本）：5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05。
完整矩阵: [compatibility matrix](../../compatibility/cubism/plugins_zh.md)
<!-- compatibility:end -->

## 安装与启用

本插件当前为**仅限开发阶段**的源码仓库插件，尚未随标准发布包或官方插件市场分发。请在开发运行时构建加载后，于 **Turboism -> 插件管理** 中启用 **蒙皮权重工作台**。

## 使用方法

1. 在 Cubism Editor 中打开模型文档。
2. 通过 **Turboism -> 蒙皮权重工作台...** 或 Command Palette 打开工作台或触发快捷清理动作。
3. 在**权重传递**页签选择源与目标 ArtMesh，先执行**干跑预览**确认统计与画布高亮，再点击**应用传递（单次撤销）**。
4. 在**权重清理**页签配置清理参数或选择快捷预设，先执行**干跑预览**，再点击**应用清理（单次撤销）**。

## 能力声明

插件清单未声明额外能力。

## 权限说明

| 权限 | 作用域 | 申请原因 |
|---|---|---|
| `turboism.event.subscribe` | `application` | 订阅历史、项目文档、模型对象与几何变更事件，无轮询地标记过期快照并清空画布预览。 |
| `turboism.action.register` | `application` | 注册可在 Command Palette 中调用的蒙皮权重工作台与快捷清理动作。 |
| `turboism.ui.menu.contribute` | `application` | 在 Turboism 菜单中提供蒙皮权重工作台与快捷清理入口。 |
| `turboism.ui.overlay.contribute` | `application` | 在权重传递干跑预览时于建模画布高亮未匹配目标顶点。 |
| `turboism.cubism.model.read` | `application` | 读取 ArtMesh 几何、Glue 绑定与当前选择，并执行无副作用干跑预览。 |
| `turboism.cubism.model.write` | `application` | 在单次原生 Undo 事务内提交跨网格权重传递与权重清理。 |

## 隐私与数据

### 网络

不发起任何网络连接。

### 本地数据

不在磁盘写入任何本地文件或用户数据。

### 遥测

不发送任何遥测数据。

## 状态与限制

- **状态：** 开发中。
- 遵循 SDK 空间求解预算上限（源/目标顶点各 100,000、源三角形 200,000、单次最多 256 个 Glue）。

## 故障排查

| 现象 | 检查项 |
|---|---|
| 无活动模型 | 请在 Cubism Editor 中打开模型文档并点击**刷新模型快照**。 |
| 宿主未返回选中 ArtMesh | 请直接使用可搜索下拉框手动检索选择。 |
| 空顶点导致清理被拒绝 | 请降低阈值、放宽 Glue 白名单，或切换为**保留主导影响**。 |

## 变更日志

### 0.1.0

- 初始版本：提供权重传递、权重清理、快捷清理预设与未匹配顶点画布叠加层预览。

## 支持与许可

- **项目网站：** [https://turboism.dev](https://turboism.dev)
- **发布者：** Turboism Contributors
- **许可证：** Project License
- **插件 ID：** `dev.turboism.plugin.skinning-weight-tools`
