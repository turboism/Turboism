---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.paletteflyout
version: 0.68.18
kind: feature
status: preview
delivery: store-candidate
category: workflow
tags: palette, flyout, workflow, floating-window
turboismApi: "[0.70.20,)"
requiresCubism: false
interface: embedded
---

# 侧边栏面板（Sidebar Panels）

> **官方 Turboism 插件** · **状态：预览版**

为原生 Cubism 面板与自定义 Turboism 标签页添加类似 Photoshop 的右侧竖条飞出开关，共用一个可复用的飞出窗口并实时同步面板内容。

| 项目 | 值 |
|---|---|
| 版本 | `0.68.18` |
| 插件 ID | `dev.turboism.plugin.paletteflyout` |
| 分类 | `workflow` |
| 标签 | palette, flyout, workflow, floating-window |
| 需要 Cubism | 否 |
| 界面模式 | `embedded` |
| 许可证 | Project License |

## 功能说明

- 自动发现当前工作区中的所有原生面板 tab 与自定义 Turboism tab。
- 在建模画布右侧竖向工具条按固定顺序排列原生高清图标按钮。
- 通过共享组件门户让主界面停靠面板与侧边栏浮窗中的原生面板（**参数**、**部件**、**变形器**等）同时共存并实时同步，默认各自独立维护滚动位置、选中状态、筛选框与展开状态，并可在插件设置的「视图同步」分区中按需勾选同步。
- 部件面板直接复用 Cubism 原生搜索过滤栏，参数面板筛选框置顶对齐变形器并优化清除按钮热区与光标稳定性。
- 关闭浮窗、切换其他面板或禁用插件时，自动无损归还原停靠区。

## 要求与兼容性

- Turboism API `[0.70.20,)`
- Live2D Cubism Editor `5.2.00` – `5.3.05`（完整功能支持）

<!-- compatibility:begin -->
**Cubism Editor 版本支持（自动生成）：** 全部审核版本（5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05，共 21 个精确版本）.
完整功能（审核版本）：5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05。
完整矩阵: [compatibility matrix](../../compatibility/cubism/plugins_zh.md)
<!-- compatibility:end -->

## 安装与启用

- 已随 Turboism 安装包内置，也可在 Turboism 插件目录中获取。
- 在 **Turboism → 插件管理** 中启用 **Sidebar Panels**，如提示请重启 Cubism。

## 使用方法

1. 在 Live2D Cubism Editor 中打开任意建模或动画文档。
2. 点击右侧竖直工具条上的任意图标（项目、部件、变形器、参数、检查器、工具详情、日志或自定义 Turboism 标签页），在共享飞出窗口中展开对应面板。
3. 点击其他图标可切换共享飞出窗口显示的内容；再次点击当前激活图标即可关闭飞出窗口并将实时标签页归还原停靠位置。

## 声明能力

- `ui.embedded-panel.contribute`：发现工作区面板标签页并将实时面板内容借用到共享竖条工具栏飞出窗口中。

## 权限

- `turboism.ui.panel.contribute`（`application`）：发现实时工作区面板标签页并将其借用到共享竖条飞出窗口。
- `turboism.ui.toolbar.main.contribute`（`application`）：向竖直工具条附加面板飞出图标按钮。
- `turboism.action.register`（`application`）：为竖直工具条按钮注册逐面板切换动作。
- `turboism.config.plugin.read`（`application`）：读取右侧边栏持久化的逐面板可见性偏好。
- `turboism.config.plugin.write`（`application`）：保存右侧边栏的逐面板可见性偏好。
- `turboism.ui.settings.contribute`（`application`）：在插件设置中提供逐面板可见性开关。
- `turboism.event.subscribe`（`application`）：订阅编辑器启动、插件变更与文档变更事件。
- `turboism.plugin.lifecycle.observe`（`application`）：在其他插件加载或卸载自定义面板时同步侧边栏按钮。
- `turboism.cubism.project.read`（`application`）：在工作区文档打开或切换时同步侧边栏按钮。
- `turboism.cubism.model.observe`（`application`）：在 Cubism Editor 完成启动后同步侧边栏按钮。

## 隐私与数据

- 完全在 Cubism Editor 进程本地运行。
- 不收集、存储或传输任何用户数据、模型内容或遥测信息。

## 状态与限制

- 状态：预览版。
- 右侧竖直工具条需要处于活动状态的 Cubism 建模画布容器。

## 故障排查

- 插件加载/卸载以及文档打开/切换时，Sidebar Panels 会自动刷新图标。
- 停用插件后会立即关闭任何活动飞出窗口，并将借用的标签页还原到原停靠框。

## 更新日志

### 0.68.18

- 为同步开关和面板分组分配声明默认值，使行内重置和页面重置控件可以恢复默认设置。
- 更新内置 `:plugins:shared:settings-binding` 辅助组件。

### 0.68.17

- 修复本地化 README 并使 Cubism 兼容性文档与自动生成的兼容性矩阵保持一致。
- 通过共享实时门户让停靠面板与侧边栏浮窗视图共存，并独立隔离滚动位置、选中状态、筛选框与展开状态（可在插件设置的「视图同步」中配置，默认全部不勾选）。
- 在部件面板复用 Cubism 原生搜索控件，将参数面板筛选框置于顶部工具栏上方，并改进筛选清除按钮的点击区域与光标稳定性。

### 0.68.16

- 用事件驱动的文档、操作与插件生命周期钩子替换周期性停靠轮询。

### 0.68.15

- 面向 Turboism 0.70.18 重新发布插件归档。

### 0.68.14

- 声明事件订阅权限以便加载器注册侧边栏更新；挂载失败时每 2 秒重试最多 15 次；采用深度画布查找支持复杂停靠布局。

### 0.68.13

- 支持在插件设置及展开模式标签拖拽中将侧边栏面板组织为最多 3 个自定义分组，持久化展开宽度与分割比例，并用纯事件订阅替换 2 秒同步定时器。

### 0.68.12

- 在插件设置中新增逐面板可见性开关。

### 0.68.11

- 折叠图标条模式支持同时打开多个独立可拖拽浮动面板窗口，展开停靠模式保留单窗格多行标签切换。

### 0.68.10

- 为参数检查器、资源与库面板使用专用 `CubismIcon.PARAMETER_INSPECTOR` 与 `CubismIcon.RESOURCE` 图标。

### 0.68.9

- 新增性能统计专用图标，并将 Turboism 主面板固定排在其他自定义插件标签之前。

### 0.68.8

- 首次发布，支持在共享竖条飞出窗口中使用原生 Cubism 面板与自定义 Turboism 标签页。

## 支持与许可

- 网站：<https://turboism.dev>
- 许可证：Project License
