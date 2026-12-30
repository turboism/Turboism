---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.clipmask-viewer
version: 0.69.1
kind: feature
status: preview
delivery: store-candidate
category: analysis
tags: clip-mask, viewer, graph
turboismApi: "[0.70.19,)"
requiresCubism: true
interface: swing
---

# 裁剪蒙版查看器

> **Turboism 官方插件** · **状态：预览版**

检查裁剪蒙版关系、重复项、顺序冲突以及相关 ArtMesh，支持与 Cubism Editor 双向选择同步以及可撤销的裁剪蒙版归一化与清理操作。

| 详情 | 值 |
|---|---|
| 版本 | `0.69.1` |
| 插件 ID | `dev.turboism.plugin.clipmask-viewer` |
| 类别 | `analysis` |
| 标签 | clip-mask, viewer, graph |
| 需要 Cubism | 是 |
| 界面 | `swing` |
| 许可证 | 项目许可证 |

## 功能概述

- 在 Turboism 面板中添加一个区段，并添加用于打开查看器的 Turboism 菜单操作。
- 提供图形、以蒙版为主的表格和以用户为主的表格视图，支持筛选、缩放和刷新。
- 支持与 Cubism Editor 双向高亮与选择同步（可选聚焦视口），并可将所选 GUID 复制到系统剪贴板。
- 提供一键可撤销的顺序冲突归一化、内联单个蒙版移除、反转蒙版切换和清空全部蒙版等事务性编辑操作。

## 要求与兼容性

- **SDK API 范围：**`[0.70.19,)`。
- **Cubism：**需要 Cubism。Turboism 当前仅接受下方兼容性说明中列出的经过审查的精确 Editor 构件；本插件仅在其声明的服务和能力可用时公开相应的面向主机功能。
- **界面模式：**`swing`。
- **插件依赖项：**未声明。

<!-- compatibility:begin -->
**Cubism Editor 版本支持（自动生成）：** 全部审核版本（5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05，共 21 个精确版本）.
完整功能（审核版本）：5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05。
完整矩阵: [compatibility matrix](../../compatibility/cubism/plugins_zh.md)
<!-- compatibility:end -->

## 安装与启用

此官方插件随 Turboism 捆绑发布，也可通过**插件市场**获取。在**插件管理**中启用、禁用或卸载已安装的插件。

## 使用方法

1. 从 Turboism 面板区段或 Turboism 菜单打开裁剪蒙版查看器。
2. 选择图形或表格视图，然后使用筛选和无关节点切换开关缩小结果范围。
3. 选择某一行或节点以检查其关系并同步选择到 Cubism Editor（双击或开启聚焦视口可定位对象）；使用操作栏或右键菜单执行复制、批量选择、归一化与清理操作。

## 功能能力

| 声明的能力 | 对用户的影响 |
|---|---|
| `cubism.clipmask.read` | 读取裁剪蒙版和 ArtMesh 关系快照。 |
| `cubism.clipmask.replace-ordered-sources` | 执行有序裁剪蒙版替换以支持归一化和内联编辑。 |
| `cubism.transaction.real-write-undo` | 将裁剪蒙版编辑包装在可撤销的 Cubism Editor 事务中。 |
| `ui.embedded-panel.contribute` | 将启动器区段添加到 Turboism 面板。 |
| `ui.menu.contribute` | 将查看器命令添加到 Turboism 菜单。 |
| `ui.status.notify` | 通过主机状态通知报告剪贴板和查看器结果。 |

## 权限

| 权限 | 范围 | 请求原因 |
|---|---|---|
| `turboism.cubism.model.read` | `application` | 读取裁剪蒙版和 ArtMesh 快照，以及用于重复项检查器和查看器的编辑器选择内容。 |
| `turboism.cubism.model.write` | `application` | 在 Cubism Editor 中选择 ArtMesh，并提交可撤销的裁剪蒙版顺序归一化与清理编辑。 |
| `turboism.cubism.mesh.read` | `application` | 解析 ArtMesh 标识以支持双向选择同步与裁剪蒙版编辑。 |
| `turboism.ui.panel.contribute` | `application` | 将裁剪蒙版查看器的可折叠区段注入 Turboism 面板。 |
| `turboism.action.register` | `application` | 注册 Turboism 选项卡按钮和菜单项背后的 clipmask-viewer.open.viewer 操作。 |
| `turboism.ui.menu.contribute` | `application` | 通过 Turboism 菜单公开裁剪蒙版重复项检查器。 |
| `turboism.ui.status.notify` | `application` | 通知 GUID 复制结果。 |
| `turboism.event.subscribe` | `application` | 注册生成的选择观察订阅者。 |
| `turboism.cubism.selection.observe` | `application` | 将已打开的查看器与拉取检测到的选择变化同步。 |

## 隐私与数据

### 网络

不建立网络连接。

### 本地数据

不持久保存模型数据或插件设置。用户请求的复制操作会将所选 GUID 文本写入系统剪贴板。

### 遥测

本插件不会发送遥测数据。

插件生命周期和故障记录可显示在 Turboism 的会话日志和 Cubism 的主机日志中，并附有插件 ID。

## 状态与限制

- **状态：**预览版。
- 当选择或写入服务/权限不可用时，会自动降级为只读检查模式。
- 需要经审查的裁剪蒙版和编辑器选择服务；在无头 JVM 中，Swing 查看器不可用。

## 故障排除

| 症状 | 检查项 |
|---|---|
| 缺少查看器操作 | 确认插件已启用，且面板/菜单贡献服务可用。 |
| 查看器为空 | 打开包含 ArtMesh 和裁剪蒙版关系的模型，然后刷新。 |
| 窗口未打开 | 检查日志中是否存在无头环境或不可用的裁剪蒙版读取能力。 |

## 更新日志

### 0.69.1

- 支持 ArtPath、离屏 Part 与离屏 Alias 裁剪蒙版目标，新增类型列、图形节点徽章/提示以及目标类型筛选开关。

### 0.69.0

- 新增与 Cubism Editor 的双向选择同步（支持可选聚焦视口与回声循环防护）。
- 新增顺序冲突分组、一键可撤销裁剪蒙版顺序归一化，以及内联单个蒙版移除、反转切换和清空全部蒙版操作，并在缺少权限或服务时优雅降级为只读模式。

### 0.68.9

- 修复本地化 README 并使 Cubism 兼容性文档与自动生成的兼容性矩阵保持一致。

### 0.1.0

- 初始版本发布。

## 支持与许可证

- **项目网站：**[https://turboism.dev](https://turboism.dev)
- **发布者：**Turboism Contributors
- **许可证：**项目许可证
- **插件 ID：**`dev.turboism.plugin.clipmask-viewer`
