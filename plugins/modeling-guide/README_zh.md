---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.modeling-guide
version: 0.1.1
kind: feature
status: preview
delivery: store-candidate
category: modeling
tags: guide, modeling, angle, constraint
turboismApi: "[0.70.17,)"
requiresCubism: true
interface: none
---

# 建模参考线

> **Turboism 官方插件** · **状态：预览**

为原生 Cubism 建模参考线增加自由角度，按模型持久化角度，并在建模视图工具条提供沿参考线方向的移动约束。

| 详情 | 值 |
|---|---|
| 版本 | `0.1.1` |
| 插件 ID | `dev.turboism.plugin.modeling-guide` |
| 类别 | `modeling` |
| 标签 | guide, modeling, angle, constraint |
| 需要 Cubism | 是 |
| 接口 | `none` |
| 许可证 | 项目许可证 |

## 功能概述

- 保留通过画布右键 **参考线** 子菜单创建原生参考线的入口。
- 在原生参考线设置中为每条参考线增加可编辑的角度列，支持运行时渲染与原生吸附。
- 通过插件存储按模型持久化参考线角度：项目打开时加载，在创建、删除、调整参考线和编辑角度时写入。
- 在建模视图工具条中增加方向约束开关。开启后，拖拽位移会投影到最接近的参考线方向上。
- 不新增侧边面板标签或主工具栏图标按钮。

## 要求与兼容性

- **SDK API 范围：** `[0.70.17,)`。
- **Cubism：** 所有已审核的编辑器版本。原生参考线钩子使用精确审核选择器。
- **接口模式：** `none`。
- **插件依赖：** 无声明依赖。

<!-- compatibility:begin -->
**Cubism Editor 版本支持（自动生成）：** 全部审核版本（5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05，共 21 个精确版本）.
完整功能（审核版本）：5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05。
完整矩阵: [compatibility matrix](../../compatibility/cubism/plugins_zh.md)
<!-- compatibility:end -->

## 安装与启用

此预览插件随 Turboism 安装器提供，并通过 **Plugin Market**（插件市场）发布。在**插件管理**中启用 **建模参考线**，如有提示请重启 Cubism 编辑器。

## 使用方法

1. 打开模型，像往常一样通过画布右键 **参考线** 子菜单添加参考线。
2. 通过画布右键 **参考线** 子菜单打开参考线设置。在**角度 (°)** 列输入数值，或在单元格中按住并左右拖动来调整角度。每条参考线拥有独立角度。
3. 切换画布顶部建模视图工具条中的方向约束按钮，将拖拽对象约束到最接近的参考线方向。
4. 参考线角度按模型持久化，并在项目重新打开时加载。

## 功能能力

| 声明的能力 | 对用户的作用 |
|---|---|
| `cubism.model.read` | 读取活动模型标识与原生参考线。 |
| `cubism.model.write` | 应用运行时参考线角度与方向约束。 |
| `ui.view-context-menu.contribute` | 将方向约束开关添加到画布顶部控件条。 |

## 权限

| 权限 | 范围 | 请求原因 |
|---|---|---|
| `turboism.action.register` | `application` | 注册用于重置建模参考线角度的显式用户操作。 |
| `turboism.event.subscribe` | `application` | 订阅历史与文档生命周期事件以持久化参考线。 |
| `turboism.cubism.project.read` | `application` | 读取活动文档生命周期，使参考线角度随项目加载。 |
| `turboism.cubism.model.read` | `application` | 读取活动模型标识与原生参考线快照。 |
| `turboism.cubism.model.write` | `application` | 更新运行时参考线角度并切换移动方向约束。 |
| `turboism.cubism.model.observe` | `application` | 观察原生历史提交以持久化参考线的创建、删除与调整。 |
| `turboism.file.read` | `application` | 在项目打开时从插件存储读取按模型保存的参考线角度。 |
| `turboism.file.write` | `application` | 在参考线变更后把按模型保存的参考线角度写入插件存储。 |
| `turboism.ui.toolbar.contribute` | `application` | 将方向约束开关添加到画布顶部控件条。 |
| `turboism.ui.toolbar.main.contribute` | `application` | 为画布顶部控件条启用共享视图上下文工具条挂载点。 |

## 隐私与数据

### 网络

不发起任何网络连接。

### 本地数据

在插件数据存储根目录下保存按模型的参考线角度。

### 遥测

本插件不发送任何遥测数据。

## 状态与限制

- 在代表性 Cubism 版本上的真实宿主验证尚待完成。
- 角度采用半开区间 `[0, 180)` 内的度数。修改参考线类型时仍保留原生类型语义。
- 原生参考线颜色和备注仍由 Cubism 管理，本插件不会修改它们。

## 故障排除

- 若插件报告原生参考线服务不可用，请确认 Cubism 版本位于已审核版本集合中，并重启 Cubism。
- 若缺少方向约束按钮，请确认插件已启用且当前文档处于建模视图。

## 更新日志

### 0.1.1

- 插件现在仅打包摘要计算工具，移除了未使用的文件操作代码。

### 0.1.0

- 新增自由角度原生建模参考线，并在原生参考线设置中提供可编辑、可拖动调整的角度列。
- 新增按模型的参考线角度持久化与原生参考线吸附支持。
- 新增建模工具条方向约束开关。

## 支持与许可证

报告问题请前往 Turboism 仓库问题追踪器。基于项目许可证授权。
