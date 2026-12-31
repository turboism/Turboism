---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.historypanel
version: 0.68.19
kind: feature
status: preview
delivery: store-candidate
category: workflow
tags: history, navigation, floating-window
turboismApi: "[0.70.4,)"
requiresCubism: false
interface: embedded
---

# 历史记录面板插件

> **Turboism 官方插件** · **状态：预览版**

把当前文档的原生撤销历史投影到浮动历史记录面板，并通过右侧垂直工具栏按钮切换显示；支持绑定快照的撤销/重做导航。

| 详情 | 值 |
|---|---|
| 版本 | `0.68.19` |
| 插件 ID | `dev.turboism.plugin.historypanel` |
| 类别 | `workflow` |
| 标签 | history, navigation, floating-window |
| 需要 Cubism | 否 |
| 界面 | `embedded` |
| 许可证 | 项目许可证 |

## 功能概述

- 在 Cubism 主窗口右侧垂直工具栏添加本地化的历史记录按钮。
- 显示当前文档的原生撤销记录，并区分已应用和已撤销项目。
- 订阅文档历史记录与选区生命周期事件，在历史标识或语义内容变更时按需刷新，无需后台轮询；点击记录时使用类型化撤销/重做 API 移动游标。
- 对可信的单目标 `SET`／`ADD`／`REMOVE` 记录，使用本地化动作/属性、类型化 Cubism 对象图标和已捕获的目标名称；未知事实、组、缺少目标名或图标信息时保留保守文本回退。值与上下文仍保存在结构化历史中，绝不将 `vertexPositions` 推断为 `MOVE`；颜色属性只识别 `multiplyColor` 和 `screenColor`。

## 要求与兼容性

- **SDK API 范围：**`[0.70.4,)`。
- **Cubism：**插件初始化本身不要求 Cubism；显示和操作记录需要受支持精确版本提供原生历史服务和宿主界面集成。
- **界面模式：**`embedded`。
- **插件依赖项：**未声明。

<!-- compatibility:begin -->
**Cubism Editor 版本支持（自动生成）：** 全部审核版本（5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05，共 21 个精确版本）.
完整功能（审核版本）：5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05。
完整矩阵: [compatibility matrix](../../compatibility/cubism/plugins_zh.md)
<!-- compatibility:end -->

## 安装与启用

本插件随 Turboism 捆绑发布，也可通过**插件市场**获取。安装 Full 包或市场版本后，可在**插件管理**中启用或禁用。原生历史操作仍取决于当前精确 Cubism 版本和活动文档是否提供面板显示的能力。

## 使用方法

1. 安装 Turboism Full 包，并在**插件管理**中启用本插件。
2. 点击右侧垂直工具栏的历史记录按钮打开浮动面板。
3. 查看当前原生撤销历史；取消勾选已应用记录可撤销到该位置，重新勾选已撤销记录可向前重做。
4. 再次点击历史记录按钮关闭面板。

## 功能能力

| 已声明能力 | 用户效果 |
|---|---|
| `cubism.editor-history.read` | 读取当前文档的原生撤销历史快照。 |
| `cubism.editor-history.move` | 请求在原生撤销历史记录之间移动。 |
| `ui.embedded-panel.contribute` | 提供历史记录面板。 |
| `ui.status.notify` | 提供历史记录状态通知。 |

## 权限

| 权限 | 范围 | 请求原因 |
|---|---|---|
| `turboism.cubism.model.read` | `application` | 读取当前文档的原生撤销历史快照。 |
| `turboism.cubism.model.write` | `application` | 从历史记录操作移动原生撤销游标。 |
| `turboism.ui.panel.contribute` | `application` | 提供历史记录嵌入式面板。 |
| `turboism.ui.toolbar.main.contribute` | `application` | 添加垂直历史记录工具栏按钮。 |
| `turboism.ui.status.notify` | `application` | 提供历史快照与移动尝试通知。 |
| `turboism.action.register` | `application` | 注册面板切换和逐项历史操作。 |
| `turboism.event.subscribe` | `application` | 订阅历史记录与选区变更事件。 |
| `turboism.cubism.model.observe` | `application` | 观察文档历史记录的变更。 |
| `turboism.cubism.selection.observe` | `application` | 观察当前活动文档与选区的变更。 |

## 隐私与数据

### 网络

本插件不进行网络连接。

### 本地数据

不持久化插件数据。插件只读取原生历史快照，并在内存中保存渲染后的面板状态和操作注册。

### 遥测

本插件不会发送遥测数据。

插件生命周期、刷新操作和错误记录可能显示在 Turboism 会话日志及 Cubism 主机日志中，并附有插件 ID。

## 状态与限制

- **状态：**预览发布插件。
- 原生历史不可用时，面板显示本地化的不可用状态。
- 面板刷新失败、过期导航或关闭失败会记录日志并按 fail-closed 方式处理。
- 历史读取和移动取决于经过审查的宿主集成及声明权限。

## 故障排除

| 症状 | 检查项 |
|---|---|
| 缺少历史记录按钮 | 确认本插件已启用，且垂直主工具栏贡献可用。 |
| 面板显示历史记录不可用 | 打开活动文档，并确认原生历史服务可用。 |
| 面板不刷新 | 确认面板打开期间文档历史记录与选区生命周期事件订阅处于活动状态，并检查 Turboism 与宿主日志中的刷新及事件诊断。 |
| 点击记录没有效果 | 确认快照可用、具备模型写入权限，并且原生撤销/重做集成可用。 |
| 面板无法正常关闭 | 检查插件日志中的宿主浮动窗口销毁诊断。 |

## 更新日志

### 0.68.19

- 同步插件发布包中的多语言文案与文档。

### 0.68.18

- 新增动画场景淡入/淡出历史记录项的本地化文案（`history.property.scene-fade` 与 `history.value.movie-scene.fade`）。

### 0.68.17

- 在“安装与启用”一节中补充插件市场获取方式，与随包安装并列。

### 0.68.16

- 修复本地化 README 并使 Cubism 兼容性文档与自动生成的兼容性矩阵保持一致。

### 0.68.15

- 以单一参数化 `history.panel.move` 动作替代逐项移动动作注册，使用 O(1) 结构面板指纹并缓存行展示以支持增量面板协调。

### 0.1.0

- 初始版本发布。

## 支持与许可证

- **项目网站：**[https://turboism.dev](https://turboism.dev)
- **发布者：**Turboism Contributors
- **许可证：**项目许可证
- **插件 ID：**`dev.turboism.plugin.historypanel`
