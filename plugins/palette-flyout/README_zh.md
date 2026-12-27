---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.paletteflyout
version: 0.68.17
kind: feature
status: preview
delivery: store-candidate
category: workflow
tags: palette, flyout, workflow, floating-window
turboismApi: "[0.70.20,)"
requiresCubism: false
interface: embedded
---

# 侧边栏面板 (Sidebar Panels)

> **Turboism 官方插件** · **状态：预览版**

将 Cubism 原生面板（项目、部件、变形器、参数、检视面板、工具详情、日志等）与所有自定义 Turboism 标签页收录到画布右侧的竖向工具条，点击即可在复用的浮窗中实时展开。

| 项目 | 说明 |
|---|---|
| 版本 | `0.68.17` |
| 插件 ID | `dev.turboism.plugin.paletteflyout` |
| 分类 | `workflow` |
| 标签 | palette, flyout, workflow, floating-window |
| 依赖 Cubism | 否 |
| 界面类型 | `embedded` |
| 许可证 | Project License |

## 主要功能

- 自动发现当前工作区中的所有原生面板 tab 与自定义 Turboism tab。
- 在建模画布右侧竖向工具条按固定顺序排列原生高清图标按钮。
- 通过共享组件门户让主界面停靠面板与侧边栏浮窗中的原生面板（**参数**、**部件**、**变形器**等）同时共存并实时同步，默认各自独立维护滚动位置、选中状态、筛选框与展开状态，并可在插件设置的「视图同步」分区中按需勾选同步。
- 部件面板直接复用 Cubism 原生搜索过滤栏，参数面板筛选框置顶对齐变形器并优化清除按钮热区与光标稳定性。
- 关闭浮窗、切换其他面板或禁用插件时，自动无损归还原停靠区。

<!-- compatibility:begin -->
**Cubism Editor 版本支持（自动生成）：** 全部审核版本（5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05，共 21 个精确版本）.
完整功能（审核版本）：5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05。
完整矩阵: [compatibility matrix](../../compatibility/cubism/plugins_zh.md)
<!-- compatibility:end -->
