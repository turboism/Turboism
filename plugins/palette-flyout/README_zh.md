---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.paletteflyout
version: 0.68.8
kind: feature
status: preview
delivery: store-candidate
category: workflow
tags: palette, flyout, workflow, floating-window
turboismApi: "[0.70.4,)"
requiresCubism: false
interface: embedded
---

# 面板侧边栏浮窗插件 (Palette Flyout Plugin)

> **Turboism 官方插件** · **状态：预览版**

将 Cubism 原生面板（项目、部件、变形器、参数、检视面板、工具详情、日志等）与所有自定义 Turboism 标签页收录到画布右侧的竖向工具条，点击即可在复用的浮窗中实时展开。

| 项目 | 说明 |
|---|---|
| 版本 | `0.68.8` |
| 插件 ID | `dev.turboism.plugin.paletteflyout` |
| 分类 | `workflow` |
| 标签 | palette, flyout, workflow, floating-window |
| 依赖 Cubism | 否 |
| 界面类型 | `embedded` |
| 许可证 | Project License |

## 主要功能

- 自动发现当前工作区中的所有原生面板 tab 与自定义 Turboism tab。
- 在建模画布右侧竖向工具条按固定顺序排列原生高清图标按钮。
- 复用同一个浮窗借调活体面板组件，完整保留并实时同步原生控件与 Turboism 扩展（如筛选框）。
- 关闭浮窗、切换其他面板或禁用插件时，自动无损归还回原停靠区。

<!-- compatibility:begin -->
**Cubism Editor 版本支持（自动生成）：** 全部审核版本（5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05，共 21 个精确版本）.
完整功能（审核版本）：5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05。
完整矩阵: [compatibility matrix](../../compatibility/cubism/plugins_zh.md)
<!-- compatibility:end -->
