---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.physics-runtime-parameter-monitor
version: 0.1.2
kind: feature
status: preview
delivery: store-candidate
category: modeling
tags: physics, simulation
turboismApi: "[0.70.19,)"
requiresCubism: true
interface: swing
---

# 物理运行时参数监视器

> **官方 Turboism 插件** · **状态：预览版**

在 Cubism 物理模拟器参数列表上方添加可折叠的原生输入/输出参数总览面板，并在重启编辑器后持久保留各区域的折叠状态。

| 项目 | 值 |
|---|---|
| 版本 | `0.1.2` |
| 插件 ID | `dev.turboism.plugin.physics-runtime-parameter-monitor` |
| 分类 | `modeling` |
| 标签 | physics, simulation |
| 需要 Cubism | 是 |
| 界面模式 | `swing` |
| 许可证 | Project License |

## 功能说明

- **实时参数总览：** 通过 `HostPanelSurfaceService` 在物理模拟器参数列表上方插入原生控件总览，以琥珀色、蓝色与绿色分区显示当前物理组名称、输入参数以及全部分组的实时输出参数。
- **复用原生参数行：** 直接复用 Cubism 原生参数行控件，滑块编辑直接写入宿主参数模型，实时输出持续刷新。
- **独立折叠区域：** 可独立折叠或展开输入区与输出区，节省纵向空间。
- **持久化折叠状态：** 将输入与输出区的折叠开关保存至用户偏好设置，并在下次启动编辑器时自动恢复。
- **干净的生命周期卸载：** 停用或热重载插件时干净移除注入的面板表面。

## 要求与兼容性

- **SDK API 范围：** `[0.70.19,)`。
- **Cubism：** 需要 Cubism。支持下方兼容性说明中列出的已审核 Editor 版本；仅在 `HostPanelSurfaceService` 可用时激活。
- **界面模式：** `swing`。
- **插件依赖：** 未声明依赖。

<!-- compatibility:begin -->
**Cubism Editor 版本支持（自动生成）：** 全部审核版本（5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05，共 21 个精确版本）.
完整功能（审核版本）：5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05。
完整矩阵: [compatibility matrix](../../compatibility/cubism/plugins_zh.md)
<!-- compatibility:end -->

## 安装与启用

1. 通过 Turboism 官方发行包、**插件市场** 或 **插件管理** 安装此插件。
2. 在 **插件管理** 中启用 **Physics Runtime Parameter Monitor**。
3. 在 Cubism Editor 中打开 **建模 → 物理/场景混合设置**。

## 使用方法

1. 为当前活动模型打开 **物理/场景混合设置** 窗口。
2. 查看模拟器参数列表上方的参数总览面板，浏览当前分组名称、其输入滑块以及全部分组的实时输出参数。
3. 拖动原生输入滑块直接驱动物理响应，同时实时观察输出数值变化。
4. 点击输入或输出区域标题以折叠或展开对应区域；折叠偏好会在重启后保留。

## 声明能力

插件清单未声明额外能力。

## 权限

| 权限 | 作用域 | 申请原因 |
|---|---|---|
| `turboism.cubism.model.write` | `application` | 显示原生物理模拟器输入与输出参数行，并将滑块编辑写回宿主模型。 |

## 隐私与数据

### 网络

不建立任何网络连接。

### 本地数据

仅在标准 Java 用户偏好设置（`turboism/plugin/physics-runtime-parameter-monitor`）中保存两个布尔折叠状态（`inputsCollapsed` 与 `outputsCollapsed`）。不会修改 `.cmo3` 项目文件。

### 遥测

本插件不发送遥测数据。插件生命周期与故障记录可能附带插件 ID 出现在 Turboism 会话日志和 Cubism 宿主日志中。

## 状态与限制

- **状态：** 预览版。
- 需要 Cubism 宿主上具备活动的 `HostPanelSurfaceService`。
- 通过 Cubism 原生参数行显示实时模拟状态并编辑参数，不替换或修改物理求解器本身。

## 故障排查

| 现象 | 检查项 |
|---|---|
| 总览面板未显示 | 确认在打开物理设置前已启用插件，或关闭并重新打开该窗口。检查会话日志确认 `HostPanelSurfaceService` 可用。 |
| 重启后折叠状态重置 | 确认操作系统用户偏好存储可写，并检查会话日志是否存在偏好后端警告。 |
| 输出参数未变化 | 确认当前物理组已启用且模拟器处于运行状态。 |

## 更新日志

### 0.1.2

- 在“安装与启用”一节中补充插件市场获取方式，与随包安装并列。

### 0.1.1

- 修复本地化 README 并使 Cubism 兼容性文档与自动生成的兼容性矩阵保持一致。

### 0.1.0

- 从 `physics-editor` 拆分的首个独立版本，基于 `HostPanelSurfaceService` 构建并支持持久化输入/输出区域折叠状态。

## 支持与许可

- **项目网站：** [https://turboism.dev](https://turboism.dev)
- **发布者：** Turboism Contributors
- **许可证：** Project License
- **插件 ID：** `dev.turboism.plugin.physics-runtime-parameter-monitor`
