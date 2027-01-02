---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.viewport-solo-bar
version: 0.70.20
kind: feature
status: development
delivery: development-only
category: workflow
tags: solo, isolate, viewport, canvas, modeling
turboismApi: "[0.70.20,)"
requiresCubism: true
interface: none
---

# 视口独显快捷条

> **Turboism 官方插件** · **状态：开发中**

在 Live2D Cubism 建模画布正上方添加纯事件驱动的独显切换条，提供一键无损隔离、实时目标计数以及跨版本的 `暗化` / `隐藏` 背景预设。

| 项目 | 值 |
|---|---|
| 版本 | `0.70.20` |
| 插件 ID | `dev.turboism.plugin.viewport-solo-bar` |
| 分类 | `workflow` |
| 标签 | solo, isolate, viewport, canvas, modeling |
| 需要 Cubism | 是 |
| 界面模式 | `none` |
| 许可证 | Project License |

## 功能介绍

- 在建模画布上方挂载紧凑的声明式 `HorizontalStripView`，包含主 `Solo` 芯片按钮（显示当前激活状态与目标数量）及 `暗化` / `隐藏` 预设菜单按钮。
- 通过单次原子 `ModelingSoloService#update` 调用切换非破坏性 Cubism 建模视图独显模式，不修改模型文件，也不写入撤销历史栈。
- 支持对独显按钮执行 Shift+点击或右键点击（或调用 `viewport-solo-bar.update-targets` 命令），直接用当前选区替换当前独显目标集合。
- 在全部 21 个已审核 Cubism Editor 版本（`5.0.00`–`5.3.05`）中即时提供 `暗化`（半透明遮罩）与 `隐藏`（零透明度遮罩）预设，并在 Cubism `5.3.00` 及更高版本额外提供 `应用不透明度` 与 `应用颜色` 开关。
- 注册全局命令（`viewport-solo-bar.toggle`，默认快捷键 `Alt+/` 且支持重新绑定；`viewport-solo-bar.update-targets`、`viewport-solo-bar.mode.dim`、`viewport-solo-bar.mode.hide`），并自动接入命令面板索引。
- 完全基于 `ModelingSoloStateChangedEvent`、`SelectionChangedEvent`、`ProjectDocumentLifecycleEvent.After` 与宿主 UI 就绪事件更新，零轮询定时器。

## 要求与兼容性

- Turboism API `[0.70.20,)`
- Live2D Cubism Editor `5.0.00` – `5.3.05`

<!-- compatibility:begin -->
**Cubism Editor 版本支持（自动生成）：** 全部审核版本（5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05，共 21 个精确版本）.
完整功能（审核版本）：5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05。
完整矩阵: [compatibility matrix](../../compatibility/cubism/plugins_zh.md)
<!-- compatibility:end -->

## 安装与启用

- 本插件为**仅限开发阶段**的源码仓库插件，当前未随标准 Turboism 发布包、安装包或官方插件市场 / 插件目录分发。
- 请从本仓库的开发运行时构建并加载后，在 **Turboism → 插件管理** 中启用 **视口独显快捷条**，如系统提示则重启 Cubism。

## 使用方法

1. 在 Live2D Cubism Editor 中打开任意建模文档，并选中一个或多个变形器或 ArtMesh。
2. 点击画布顶部快捷条中的 **独显**（或按下可在快捷键设置中重新绑定的 `Alt+/`）以隔离当前选区；再次点击即可恢复完整视图。
3. 对 **独显** 按钮执行 Shift+点击或右键点击，可在不退出独显模式的前提下用当前选区替换独显目标集合。
4. 点击预设下拉菜单（`暗化` / `隐藏`）切换非目标对象的暗化或隐藏效果，或在 Cubism `5.3.00+` 中切换 `应用不透明度` / `应用颜色`。

## 能力声明（Capabilities）

- `cubism.model.read`：读取当前建模视图的独显状态与显示控制可用性。
- `cubism.model.write`：更新建模视图的独显开关、目标对象集合、遮罩颜色与显示控制项。
- `ui.status.notify`：在未选中对象触发独显或操作失败时展示状态栏反馈。
- `ui.toolbar.main.contribute`：在建模画布上方挂载声明式视口独显快捷条。

## 权限说明（Permissions）

- `turboism.action.register`（`application`）：注册全局独显切换、目标更新以及暗化/隐藏预设动作与快捷键。
- `turboism.ui.toolbar.main.contribute`（`application`）：在建模画布上方挂载声明式视口独显快捷条。
- `turboism.ui.status.notify`（`application`）：在未选中对象触发独显或操作失败时展示状态栏反馈。
- `turboism.cubism.model.read`（`application`）：读取当前建模视图的独显状态与显示控制可用性。
- `turboism.cubism.model.write`（`application`）：更新建模视图的独显开关、目标对象集合、遮罩颜色与显示控制项，并应用临时 Rest Pose 预览值。
- `turboism.cubism.model.observe`（`application`）：监听参数值与结构变更，在不覆盖用户编辑的情况下自动退出临时 Rest Pose 预览。
- `turboism.cubism.selection.observe`（`application`）：监听选区变更并在进入或更新独显模式时读取选中模型对象 ID。
- `turboism.cubism.project.read`（`application`）：监听文档切换与关闭事件以刷新或隐藏视口独显快捷条。
- `turboism.event.subscribe`（`application`）：订阅独显状态、选区与文档生命周期事件以实现纯事件驱动刷新。

## 隐私与数据

- 完全在 Cubism Editor 进程本地运行。
- 不收集、存储或传输任何用户数据、模型内容或遥测信息。

## 状态与限制

- 状态：开发中。
- 需要处于活动状态的 Cubism 建模视图；在查看动画时间轴或未打开文档时会自动隐藏。
- 在低于 `5.3.00` 的 Cubism 版本（见上方自动生成的兼容块）中，菜单会省略 `应用不透明度` 与 `应用颜色` 开关，`暗化`/`隐藏` 预设仅通过 `maskColorRgba` 生效。

## 故障排查

- 如果独显条未显示，请切换到活动状态的建模文档视图。
- 禁用插件后会立即卸载画布顶部快捷条，并释放所有事件订阅与动作注册。

## 更新日志

### 0.70.20

- 首次发布视口独显快捷条，提供事件驱动独显切换、实时目标计数指示器、外置 `暗化` / `隐藏` 预设、Cubism `5.3.00+` 显示控制开关、全局命令面板动作与 5 语言本地化支持。

## 支持与许可证

- 请在 [Turboism 问题追踪器](https://github.com/turboism/Turboism/issues) 提交问题与功能建议。
- 依据 Turboism Project License 授权发布。
