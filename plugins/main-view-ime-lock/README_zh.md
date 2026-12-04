# 主视图输入法锁定（Main View IME Lock）

> **Turboism 官方插件** · **状态：预览版**

在操作 Cubism 主视图时自动暂停输入法组合，避免单字母快捷键与 `Shift` 修饰键误触中文/日文/韩文输入法；当焦点进入任意可编辑输入框或拉起其他窗口时正常恢复输入法。

## 功能

- 在 Cubism 主窗口的非文本操作区域自动禁用输入法组合，确保单字母快捷键稳定触发。
- 对所有可编辑输入框（`JTextComponent` / `TextComponent`）、弹窗、插件窗口和外部应用保持正常输入法行为。
- 在 **插件设置 -> 主视图输入法锁定** 中提供总开关复选框与判定策略下拉框，支持三种策略并即时生效：
  - **仅 Cubism 主窗口（非输入区域）**（默认）：锁定主窗口内画布与非文本控件，弹窗与其他窗口保持原样；
  - **仅主视图画布（OpenGL 视口）**：仅在 OpenGL 画布获焦时锁定输入法；
  - **所有 Cubism 窗口（非输入区域）**：对所有 Cubism 窗口及对话框的非文本区域锁定输入法，仍保留所有可编辑输入框与外部窗口正常输入。
- 取消勾选、切换策略或禁用插件时自动恢复已修改组件的输入法状态。

## 权限

- `turboism.config.plugin.read`
- `turboism.config.plugin.write`
- `turboism.ui.settings.contribute`

<!-- compatibility:begin -->
**Cubism Editor 版本支持（自动生成）：** 全部审核版本（5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05，共 21 个精确版本）.
完整功能（审核版本）：5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05。
完整矩阵: [compatibility matrix](../../compatibility/cubism/plugins_zh.md)
<!-- compatibility:end -->
