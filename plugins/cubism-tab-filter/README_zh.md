---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.cubism-tab-filter
version: 0.68.5
kind: feature
status: preview
delivery: store-candidate
category: workflow
tags: tab-filter, workspace
turboismApi: "[0.67.0,)"
requiresCubism: true
interface: none
---

# Cubism 选项卡筛选器

> **Turboism 官方插件** · **状态：预览版**

向 Cubism 的参数、变形器、场景和日志面板选项卡添加关键字筛选框。

| 详情 | 值 |
|---|---|
| 版本 | `0.68.5` |
| 插件 ID | `dev.turboism.plugin.cubism-tab-filter` |
| 类别 | `workflow` |
| 标签 | tab-filter, workspace |
| 需要 Cubism | 是 |
| 界面 | `none` |
| 许可证 | 项目许可证 |

## 功能概述

- 为常用的 Cubism 面板声明四个本地化筛选框贡献。
- 让运行时负责原生小部件附加和行筛选，而不是直接操作主机小部件。
- 插件被禁用时移除每一项贡献。

## 要求与兼容性

- **SDK API 范围：**`[0.67.0,)`。
- **Cubism：**需要 Cubism。Turboism 当前仅接受下方兼容性说明中列出的经过审查的精确 Editor 构件；本插件仅在其声明的服务和能力可用时公开相应的面向主机功能。
- **界面模式：**`none`。
- **插件依赖项：**未声明。

<!-- compatibility:begin -->
**Cubism Editor 版本支持（自动生成）：** 全部审核版本（5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05，共 21 个精确版本）.
完整功能（审核版本）：5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05。
完整矩阵: [compatibility matrix](../../compatibility/cubism/plugins_zh.md)
<!-- compatibility:end -->

## 安装与启用

此官方插件随 Turboism 捆绑发布，也可通过**插件市场**获取。在**插件管理**中启用、禁用或卸载已安装的插件。

## 使用方法

1. 打开参数、变形器、场景或日志面板选项卡。
2. 在添加到该选项卡的筛选框中输入关键字。
3. 清空字段以恢复未筛选的行集合。

## 功能能力

插件清单中未声明任何能力。

## 权限

| 权限 | 范围 | 请求原因 |
|---|---|---|
| `turboism.ui.toolbar.palette.contribute` | `application` | 向面板选项卡工具栏添加关键字筛选框。 |

## 隐私与数据

### 网络

不建立网络连接。

### 本地数据

不持久保存筛选文本或其他插件数据。

### 遥测

本插件不会发送遥测数据。

插件生命周期和故障记录可显示在 Turboism 的会话日志和 Cubism 的主机日志中，并附有插件 ID。

## 状态与限制

- **状态：**预览版。
- 需要运行时调色板筛选器注册表和受支持的调色板表面。
- 如果注册表不可用，插件会记录警告且不安装任何筛选框。

## 故障排除

| 症状 | 检查项 |
|---|---|
| 缺少筛选框 | 确认插件已启用，且当前调色板是参数、变形器、场景或日志。 |
| 行未发生变化 | 清空后重新输入关键字，然后检查日志中是否有调色板筛选器附加警告。 |

## 更新日志

### 0.68.5

- 修复本地化 README 并使 Cubism 兼容性文档与自动生成的兼容性矩阵保持一致。

### 0.1.0

- 初始版本发布。

## 支持与许可证

- **项目网站：**[https://turboism.dev](https://turboism.dev)
- **发布者：**Turboism Contributors
- **许可证：**项目许可证
- **插件 ID：**`dev.turboism.plugin.cubism-tab-filter`
