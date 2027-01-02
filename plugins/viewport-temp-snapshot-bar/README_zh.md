---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.viewport-temp-snapshot-bar
version: 0.70.20
kind: feature
status: preview
delivery: store-candidate
category: workflow
tags: snapshot, ghosting, onion-skin, viewport, modeling
turboismApi: "[0.70.20,)"
requiresCubism: true
interface: none
---

# 视口临时快照栏

> **Turboism 官方插件** · **状态：预览版**

在 Live2D Cubism 建模画布顶部直接添加纯事件驱动的临时快照控制栏，支持 4 槽位姿势捕获、一键残影（洋葱皮）切换与即时隐藏，兼容全部 21 个经审核的 Cubism Editor 版本（`5.0.00`–`5.3.05`）。

| 详情 | 值 |
|---|---|
| 版本 | `0.70.20` |
| 插件 ID | `dev.turboism.plugin.viewport-temp-snapshot-bar` |
| 类别 | `workflow` |
| 标签 | snapshot, ghosting, onion-skin, viewport, modeling |
| 需要 Cubism | 是 |
| 界面 | `none` |
| 许可证 | 项目许可证 |

## 功能概述

- 在建模画布顶部挂载紧凑的声明式 `HorizontalStripView` 控制条，包含 4 个临时快照槽位按钮（`1`–`4`）、**隐藏**（`Hide`）按钮以及紧凑的 **快照**（`Snap`）操作菜单。
- 直观区分全部 4 种槽位状态：空置（`槽1 ○`）、已保存（`槽1`）、当前显示中（`槽1 ●`，高亮强调）以及等待下一帧渲染捕获（`槽1...`）。
- 点击空槽位捕获当前建模画布（`save(slotIndex)`），点击已保存槽位切换残影叠加显示（`toggle(slotIndex)`），按住 Shift+点击或右键任意槽位覆盖保存（`save(slotIndex)`），点击 **隐藏** 关闭当前残影叠加（`hide()`）。
- 注册可自定义绑定的全局命令与默认快捷键（`Ctrl+Alt+1`–`4` 切换槽位、`Ctrl+Alt+Shift+1`–`4` 保存槽位、`Ctrl+Alt+0` 隐藏、`Ctrl+Alt+R` 刷新状态），并自动被命令面板索引。
- 完全基于 `ModelingTempSnapshotLifecycleEvent.After`、`ProjectDocumentLifecycleEvent.After` 与宿主 UI 就绪事件刷新，不使用轮询定时器，并在离开建模视图时默认安全隐藏。

## 要求与兼容性

- Turboism API `[0.70.20,)`
- Live2D Cubism Editor `5.0.00` – `5.3.05`
- **分发与安装：** 仅通过官方 **Turboism 插件市场 / 插件目录**（`turboism-plugin-directory`）分发，不包含在标准 Turboism 发布包或安装包中。

<!-- compatibility:begin -->
**Cubism Editor 版本支持（自动生成）：** 全部审核版本（5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05，共 21 个精确版本）.
完整功能（审核版本）：5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05。
完整矩阵: [compatibility matrix](../../compatibility/cubism/plugins_zh.md)
<!-- compatibility:end -->

## 安装与启用

- 本插件**仅通过官方 Turboism 插件市场 / 插件目录分发**，未随标准 Turboism 发布包或安装包捆绑。
- 打开 **Turboism → 插件管理 → 插件市场**（或从官方插件目录下载），安装 **视口临时快照栏**（Viewport Temp Snapshot Bar）并启用，如提示请重启 Cubism Editor。

## 使用方法

1. 在 Live2D Cubism Editor 中打开任意建模文档。
2. 点击空槽位（`槽1 ○`–`槽4 ○`）或按下 `Ctrl+Alt+Shift+1`–`4`，将当前建模画布捕获到对应槽位。
3. 点击已保存槽位（`槽1`–`槽4`）或按下 `Ctrl+Alt+1`–`4`，切换临时快照残影叠加，用于姿势或对称对比。
4. 对任意槽位执行 Shift+点击或右键即可用当前画布覆盖保存；点击 **隐藏**（或按 `Ctrl+Alt+0`）可隐藏当前叠加残影。
5. 打开 **快照 ▾** 菜单可直接保存到指定槽位，或在通过 Cubism 原生菜单操作后手动执行 **刷新快照状态**（`Ctrl+Alt+R`）。

## 功能能力

- `cubism.model.read`：读取活动建模视图的临时快照槽位状态与可用性。
- `cubism.model.write`：保存、切换与隐藏原生建模视图临时快照槽位。
- `ui.toolbar.main.contribute`：在建模画布顶部挂载声明式临时快照控制条。

## 权限

- `turboism.action.register`（`application`）：注册全局临时快照槽位切换、保存、隐藏与刷新命令及快捷键。
- `turboism.ui.toolbar.main.contribute`（`application`）：在建模画布顶部挂载声明式临时快照控制条。
- `turboism.cubism.model.read`（`application`）：读取活动建模视图的临时快照槽位状态与可用性。
- `turboism.cubism.model.write`（`application`）：保存、切换与隐藏原生建模视图临时快照槽位。
- `turboism.cubism.project.read`（`application`）：监听文档切换与关闭事件以刷新或隐藏临时快照控制条。
- `turboism.event.subscribe`（`application`）：订阅临时快照与文档生命周期事件以实现纯事件驱动刷新。

## 隐私与数据

- 完全在 Cubism Editor 进程本地运行。
- 不收集、存储或传输任何用户数据、模型内容或遥测信息。

## 状态与限制

- 状态：预览版。
- 需要活动的 Cubism 建模视图；切换到动画时间轴或未打开文档时会自动隐藏。
- 不拦截 Cubism 原生临时快照菜单项或原生快捷键；如果通过原生菜单更改了快照状态，请使用 **刷新快照状态**（`Ctrl+Alt+R` 或通过 **快照 ▾** 菜单）手动同步。

## 故障排除

- 如果临时快照栏处于隐藏状态，请切换到活动的建模文档视图。
- 禁用插件后会立即卸载顶部画布控制条，并释放所有事件订阅与命令注册。

## 更新日志

### 0.70.20

- 首次发布视口临时快照栏，提供 4 槽位状态芯片、一键捕获/切换/隐藏、Shift+点击/右键覆盖、全局快捷键、事件驱动生命周期同步与 5 语言本地化支持。

## 支持与许可证

- 请在 [Turboism 问题跟踪器](https://github.com/turboism/Turboism/issues) 反馈问题或提交功能建议。
- 遵循 Turboism 项目许可证授权。
