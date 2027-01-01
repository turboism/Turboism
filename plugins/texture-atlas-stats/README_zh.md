---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.texture-atlas-stats
version: 0.68.12
kind: feature
status: preview
delivery: store-candidate
category: analysis
tags: texture-atlas, metrics, inspection
turboismApi: "[0.70.20,)"
requiresCubism: true
interface: swing
---

# 纹理图集统计

> **Turboism 官方插件** · **状态：预览**

在 Cubism 的原生纹理图集编辑器中显示模型图像数量、页面占用率、RGBA VRAM 预算告警及逐 ArtMesh 纹素密度诊断，并支持页面切换与快捷缩放控制。

| 详情 | 值 |
|---|---|
| 版本 | `0.68.12` |
| 插件 ID | `dev.turboism.plugin.texture-atlas-stats` |
| 类别 | `analysis` |
| 标签 | texture-atlas, metrics, inspection |
| 需要 Cubism | 是 |
| 界面 | `swing` |
| 许可证 | 项目许可证 |

## 功能概述

- 通过框架宿主视图面板能力，将一行包含 RGBA VRAM 估算与预算状态的本地化统计信息附加到活动纹理图集编辑器 UI。
- 通过纹理图集生命周期事件与插件配置变更事件驱动刷新模型图像数量、单页占用率、RGBA VRAM 用量与纹素密度统计，无需后台轮询。
- 提供可配置的 VRAM、页数与占用率预算阈值（通过 `PluginConfigStore` 持久化），支持语义化告警/错误高亮、一键重置，并通过独立的摘要面板（`TextureAtlasSummaryPanel`）隔离展示摘要与 VRAM 预算状态。
- 支持直接从统计窗口执行页面切换、ArtMesh 视口聚焦以及快捷图集项缩放（`0.5x`、`1.0x`、`2.0x`），并在独立的纹素密度状态行中实时显示快捷缩放应用反馈、超出安全范围时的缩放钳制提示以及搜索无匹配图形网格时的空状态提示。
- 显示不可用状态，而非将读取失败传播至主机 UI。

## 要求与兼容性

- **SDK API 范围：** `[0.70.20,)`。
- **Cubism：**需要 Cubism。Turboism 当前允许下方兼容性说明中列出的经过审查的精确 Editor 构件；本插件仅在其声明的服务和功能能力可用时公开各项面向主机的功能。
- **界面模式：**`swing`。
- **插件依赖：**未声明。

<!-- compatibility:begin -->
**Cubism Editor 版本支持（自动生成）：** 全部审核版本（5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05，共 21 个精确版本）.
完整功能（审核版本）：5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05。
完整矩阵: [compatibility matrix](../../compatibility/cubism/plugins_zh.md)
<!-- compatibility:end -->

## 安装与启用

此官方插件随 Turboism 捆绑发布，也可通过**插件市场**获取。在**插件管理**中启用、禁用或卸载已安装的插件。

## 使用方法

1. 打开模型并启动 Cubism 的纹理图集编辑器。
2. 在原生编辑器窗口中找到附加的统计信息行（显示模型图像数量、RGBA VRAM 估算与预算状态），或通过已注册动作打开独立纹理图集统计窗口。
3. 按需配置 VRAM、页数与占用率预算阈值（支持语义告警高亮、一键重置以及摘要面板中的独立 VRAM 预算状态展示），并在统计窗口中切换图集页面、筛选或搜索图形网格、在建模视口中聚焦 ArtMesh 目标或执行快捷缩放（`0.5x`、`1.0x`、`2.0x`）。
4. 在独立的纹素密度状态行中查看快捷缩放应用反馈、超出安全范围时的缩放钳制提示，以及搜索无匹配图形网格时的空状态提示。
5. 统计指标通过纹理图集生命周期与插件配置变更事件自动刷新，无需后台轮询。

## 功能能力

| 声明的功能能力 | 对用户的影响 |
|---|---|
| `cubism.texture-atlas.statistics` | 从活动纹理图集编辑器会话读取模型图像数量。 |
| `ui.host-view-panel.contribute` | 将统计行渲染到原生纹理图集编辑器窗口。 |

## 权限

| 权限 | 范围 | 请求原因 |
|---|---|---|
| `turboism.cubism.model.read` | `application` | 从活动纹理图集编辑器会话读取模型图像数量和密度统计。 |
| `turboism.cubism.model.write` | `application` | 从统计窗口切换图集页面、聚焦 ArtMesh 以及执行快捷缩放。 |
| `turboism.cubism.mesh.read` | `application` | 在视口中聚焦异常 ArtMesh 时解析网格目标。 |
| `turboism.ui.panel.contribute` | `application` | 将统计行附加到原生纹理图集编辑器窗口。 |
| `turboism.action.register` | `application` | 注册用于打开独立纹理图集统计窗口的动作。 |
| `turboism.event.subscribe` | `application` | 订阅纹理图集和插件配置变更事件。 |
| `turboism.cubism.model.observe` | `application` | 观察用于更新统计数量的纹理图集生命周期事件。 |
| `turboism.config.plugin.read` | `application` | 读取已持久化的 VRAM、页数与占用率预算阈值。 |
| `turboism.config.plugin.write` | `application` | 持久化用户配置的 VRAM、页数与占用率预算阈值。 |

## 隐私与数据

### 网络

不建立网络连接。

### 本地数据

仅在插件范围配置（`texture-atlas-budget.properties`）中持久化本插件的 VRAM、页数与占用率预算阈值。本插件不会向磁盘写入任何模型内容。

### 遥测

本插件不会发送遥测数据。

带有插件 ID 的插件生命周期和故障记录可能会出现在 Turboism 的会话日志及 Cubism 的主机日志中。

## 状态与限制

- **状态：**预览。
- 需要经过审核的纹理图集会话和编辑器 UI 服务。
- 当编辑器或所需服务不可用时，交互写操作会按 fail-closed 方式拒绝，面板会显示本地化的不可用状态。

## 故障排除

| 症状 | 检查事项 |
|---|---|
| 缺少统计信息行 | 打开原生纹理图集编辑器，并确认插件已在审核过的主机上启用。 |
| 计数始终为零 | 确认模型和纹理处于活动状态且面板可见，触发一次图集变更或重新打开编辑器，并检查 Turboism 日志中的纹理图集生命周期事件投递。 |
| 显示不可用文本 | 检查 Turboism 日志中是否存在纹理图集会话读取失败。 |

## 更新日志


### 0.68.12

- 新增 RGBA VRAM 估算、可配置的预算告警、页面切换、ArtMesh 视口聚焦以及快捷缩放（0.5x / 1.0x / 2.0x）。
- 提取 `TextureAtlasSummaryPanel` 隔离摘要面板与 VRAM 预算状态，新增独立纹素密度状态行，并补充快捷缩放应用反馈、超出安全范围的缩放钳制提示以及搜索无匹配图形网格时的空状态提示。

### 0.68.11

- 同步插件发布包中的多语言文档。
### 0.68.10

- 更新“安装与启用”一节，改为描述当前的随包发布与插件市场获取方式。

### 0.68.9

- 修复本地化 README 并使 Cubism 兼容性文档与自动生成的兼容性矩阵保持一致。

### 0.1.0

- 初始版本发布。

## 支持与许可证

- **项目网站：**[https://turboism.dev](https://turboism.dev)
- **发布者：**Turboism Contributors
- **许可证：**项目许可证
- **插件 ID：**`dev.turboism.plugin.texture-atlas-stats`
