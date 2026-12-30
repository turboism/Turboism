---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.main-view-ime-lock
version: 0.1.5
kind: feature
status: preview
delivery: store-candidate
category: workflow
tags: ime, input-method, shortcuts, viewport, workspace
turboismApi: "[0.68.1,)"
requiresCubism: true
interface: none
---

# 主视图输入法锁定

> **官方 Turboism 插件** · **状态：预览版**

在操作 Cubism 主视图时自动暂停输入法组合，避免单字母快捷键被输入法误截获，同时在文本框与其他窗口中保持输入法正常可用。

| 项目 | 值 |
|---|---|
| 版本 | `0.1.5` |
| 插件 ID | `dev.turboism.plugin.main-view-ime-lock` |
| 分类 | `workflow` |
| 标签 | ime, input-method, shortcuts, viewport, workspace |
| 需要 Cubism | 是 |
| 界面模式 | `none` |
| 许可证 | Project License |

## 功能说明

- 在 Cubism 主窗口内的非文本控件上暂停输入法组合，避免单字母建模快捷键与 `Shift` 组合键触发中日韩输入法候选框。
- 保持可编辑文本框（`JTextComponent` / `TextComponent`）、模态与非模态对话框、插件窗口及外部应用不受影响，输入文字时输入法正常工作。
- 对行标签以 `ID` 结尾的标识符输入框保持英文输入模式（Cubism 仅接受 ASCII 标识符）；普通可编辑文本框则自动恢复用户先前的输入模式。
- 在 **插件设置 -> Main View IME Lock** 中提供开关复选框与锁定范围选择器：
  - **Cubism 主窗口（非文本区域）** *（默认）*：在主窗口非编辑控件上锁定输入法，同时保持对话框及其他窗口不受影响。
  - **仅主视图画布（OpenGL 视口）**：仅当焦点位于 OpenGL 视口（`GLJPanel` / `GLCanvas`）时锁定输入法。
  - **全部 Cubism 窗口（非文本区域）**：在所有 Cubism 窗口与对话框的非编辑控件上锁定输入法，保持可编辑文本框与外部应用不受影响。
- 取消勾选、切换锁定范围或停用插件时，自动恢复所有已处理控件的输入法状态。

## 要求与兼容性

- **SDK API 范围：** `[0.68.1,)`。
- 需要通过 Turboism premain 代理启动的 Cubism Editor 5.x 会话。

<!-- compatibility:begin -->
**Cubism Editor 版本支持（自动生成）：** 全部审核版本（5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05，共 21 个精确版本）.
完整功能（审核版本）：5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05。
完整矩阵: [compatibility matrix](../../compatibility/cubism/plugins_zh.md)
<!-- compatibility:end -->

## 安装与启用

Turboism 在标准发行包中内置此插件，并同步发布至插件目录。
在 **插件管理** 中启用 **Main View IME Lock**，如提示请重启 Cubism Editor。

## 使用方法

1. 在 **插件管理** 中启用 **Main View IME Lock**。
2. 打开 **插件设置 -> Main View IME Lock**，配置 **锁定输入法为英文** 开关与所需的 **锁定范围**。
3. 正常操作 Cubism 主视图；焦点位于非文本控件时输入法会自动暂停，切换至可编辑文本框或其他窗口时自动恢复。

## 声明能力

插件清单未声明额外能力。

## 权限

- `turboism.config.plugin.read`
- `turboism.config.plugin.write`
- `turboism.ui.settings.contribute`

## 隐私与数据

仅在插件配置中保存布尔开关与所选锁定范围；不收集也不传输任何用户数据。

## 状态与限制

- 预览版。插件在不修改字符子集的情况下切换 AWT `InputContext` 组合状态，以在 Windows 上保留半角转换模式，并在回退路径上禁用组件输入法。忽略 AWT `InputContext` 组合状态变更的第三方 TSF 输入法可能不会同步更新自身状态指示器。

## 故障排查

- **工具栏或面板上仍触发输入法**：在 **插件设置 -> Main View IME Lock** 中将 **锁定范围** 切换为 **Cubism 主窗口（非文本区域）** 或 **全部 Cubism 窗口（非文本区域）**。
- **需要临时关闭**：取消勾选 **插件设置 -> Main View IME Lock** 中的 **锁定输入法为英文** 并点击 **应用** 或 **确定**，所有控件会立即恢复。

## 更新日志

### 0.1.5

- 为启用开关和作用域选择器声明默认值，使行内重置和页面重置控件可以恢复默认设置。
- 更新内置 `:plugins:shared:settings-binding` 辅助组件。

### 0.1.4

- 修复本地化 README 并使 Cubism 兼容性文档与自动生成的兼容性矩阵保持一致。

### 0.1.3

- 通过仅切换 AWT `InputContext` 组合状态而不设置字符子集，保留 Windows 下的半角字母数字与标点转换模式。

### 0.1.2

- 适配 Turboism 0.70.19 的事件驱动生命周期与运行时维护更新。

### 0.1.1

- 在焦点激活后通过 AWT `InputContext` 子集切换中英文输入模式，并将带 `ID` 后缀标签的标识符字段保持在英文输入模式。

### 0.1.0

- 首次发布，提供插件设置复选框开关及三种锁定范围（Cubism 主窗口、仅主视图画布、全部 Cubism 窗口）。

## 支持与许可

请在 [Turboism Issues](https://github.com/turboism/Turboism/issues) 反馈问题。本插件按 Project License 授权。
