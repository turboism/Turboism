---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.warp-row-column-deform
version: 0.1.3
kind: feature
status: preview
delivery: store-candidate
category: modeling
tags: deformer, warp, editing, temporary-deform
turboismApi: "[0.70.4,)"
requiresCubism: true
interface: none
---

# 弯曲变形器整行/整列变形

> **官方 Turboism 插件** · **状态：预览版**

新增自定义临时变形工具，可通过外侧边缘手柄或直接拾取网格点/线段，整行或整列移动弯曲变形器（Warp Deformer）的控制点。

| 项目 | 值 |
|---|---|
| 版本 | `0.1.3` |
| 插件 ID | `dev.turboism.plugin.warp-row-column-deform` |
| 分类 | `modeling` |
| 标签 | deformer, warp, editing, temporary-deform |
| 需要 Cubism | 是 |
| 界面模式 | `none` |
| 许可证 | Project License |

## 功能说明

- 注册自定义临时变形工具，可通过 **建模 -> 临时变形工具** 以及 **工具详情** 中的变形方法下拉框进入。
- 在左右边缘绘制整行外侧手柄、在上下边缘绘制整列外侧手柄，同时支持通过 **轴模式（Axis Mode）**（`Auto`、`Row Only`、`Column Only`）直接在网格上拾取拖动。
- 在编辑层级 2 自动作用于贝塞尔锚点手柄，在编辑层级 3 自动作用于转换分割点，也可通过 **控制网格（Control Grid）**（`Auto`、`Bezier`、`Conversion`）手动覆盖。
- 每次拖拽操作均记录到 Cubism 原生撤销/重做栈中，并在画布上高亮当前悬停或正在拖动的行/列。

## 要求与兼容性

- **SDK API 范围：** `[0.70.4,)`。
- 需要通过 Turboism premain 代理启动的 Cubism Editor 5.x 会话。

<!-- compatibility:begin -->
**Cubism Editor 版本支持（自动生成）：** 全部审核版本（5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05，共 21 个精确版本）.
完整功能（审核版本）：5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05。
完整矩阵: [compatibility matrix](../../compatibility/cubism/plugins_zh.md)
<!-- compatibility:end -->

## 安装与启用

Turboism 自 0.70.3-beta.4 起内置此插件。
若兼容版本中尚未安装，可从插件市场安装。
较早版本的 Turboism 需先升级以获取所需的临时变形 SDK。
启用后即可在 **建模** 菜单和 **工具详情** 下拉框中看到该工具。

## 使用方法

1. 在建模视图中选中一个或多个弯曲变形器（Warp Deformer）。
2. 通过 **建模 -> 临时变形工具** 或 **工具详情 -> 变形方法** 下拉框进入 **Temporary Row / Column Deform**。
3. 拖动外侧行/列手柄（或在工具详情中将 **轴模式** 切换为 `Row Only` / `Column Only` 后直接拖动网格点或线段）。按住 `Shift` 可正交约束移动方向。
4. 点击 **解除绑定（Unbind）** 或切换至其他工具即可干净退出。

## 声明能力

插件清单未声明额外能力。

## 权限

- `turboism.cubism.model.read`
- `turboism.cubism.model.write`
- `turboism.ui.menu.contribute`

## 隐私与数据

仅在本地画布读取所选弯曲变形器网格；不保存也不向外部发送任何数据。

## 状态与限制

- 预览版。该工具仅针对当前选中的弯曲变形器。

## 故障排查

- **工具入口无法激活**：确认已选中至少一个可编辑的弯曲变形器，且 Turboism premain 代理已正常附加。
- **贝塞尔网格不可用**：在工具详情中将 **控制网格** 切换为 `Conversion Division`，或切换到编辑层级 2。

## 更新日志

### 0.1.3

- 修复本地化 README 并使 Cubism 兼容性文档与自动生成的兼容性矩阵保持一致。

### 0.1.2

- 适配 Turboism 0.70.19 的兼容性与运行时维护更新。

### 0.1.1

- 将最低 API 要求提升至 0.70.4，因为插件链接了 0.70.4 首次提供的 SDK 临时变形类型。

### 0.1.0

- 首次发布，实现弯曲变形器整行与整列临时编辑。

## 支持与许可

本插件按 Project License 授权。请通过标准 Turboism 支持渠道反馈问题。
