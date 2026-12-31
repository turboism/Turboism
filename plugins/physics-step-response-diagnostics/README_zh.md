---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.physics-step-response-diagnostics
version: 0.1.0
kind: feature
status: development
delivery: development-only
category: modeling
tags: physics, simulation
turboismApi: "[0.70.19,)"
requiresCubism: true
interface: swing
---

# 物理阶跃响应诊断

> **官方 Turboism 插件** · **状态：开发中**

在 Cubism 物理模拟器参数面板内渲染事件驱动的 60Hz 确定性阶跃响应诊断曲线，显示各输出通道的峰值饱和度、削波警告与稳定时间。

| 项目 | 值 |
|---|---|
| 版本 | `0.1.0` |
| 插件 ID | `dev.turboism.plugin.physics-step-response-diagnostics` |
| 分类 | `modeling` |
| 标签 | physics, simulation |
| 需要 Cubism | 是 |
| 界面模式 | `swing` |
| 许可证 | Project License |

## 功能说明

- **60Hz 确定性阶跃响应曲线：** 通过 `PhysicsSimulatorService#simulateTransientAsync` 执行只读的 1.0 秒保持并释放至 3.5 秒的阶跃响应仿真，在 `HostPanelSurfaceService` 中绘制输入波形与所选物理组的全部输出通道曲线。
- **峰值饱和度与削波警告：** 基于未钳位到达幅度显示各通道峰值饱和度百分比，并对超过 100%（`±1.0` 边界）的通道给出削波警告。
- **稳定时间诊断：** 在图例行中显示各输出通道的稳定时间（秒），辅助调节阻尼、摆长与输出缩放。
- **纯事件驱动、零轮询：** 仅在物理组切换、设置修订变化、展开区域或点击 **重新计算阶跃响应** 时触发仿真；折叠时跳过计算并立即取消进行中的任务。
- **持久化折叠状态与共存：** 在编辑器重启后自动恢复折叠偏好，并与 **Physics Runtime Parameter Monitor** 在同一面板槽位中和平共存。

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

这是一个仅限开发环境的源码仓库插件（**development-only**），当前未随标准 Turboism 发布包分发，也尚未上架官方插件市场。

1. 在本仓库的开发运行时中构建并加载此插件。
2. 在 **Turboism → 插件管理** 中启用 **Physics Step Response Diagnostics**。
3. 在 Cubism Editor 中打开 **建模 → 物理/场景混合设置**。

## 使用方法

1. 为当前活动模型打开 **物理/场景混合设置** 窗口并选择一个物理组。
2. 在参数列表上方的 **阶跃响应** 区域查看输入波形、输出曲线、`±1.0` 饱和边界、峰值饱和度与稳定时间。
3. 修改物理设置参数后，曲线会随设置变更事件自动重新计算。
4. 点击 **↻ 重新计算阶跃响应** 可手动触发重算，点击标题栏可折叠区域并暂停计算。

## 能力（Capabilities）

插件清单中未声明任何能力。

## 权限

插件清单中未声明任何权限。

## 隐私与数据

### 网络

不建立任何网络连接。

### 本地数据

仅在标准 Java 用户偏好设置（`turboism/plugin/physics-step-response-diagnostics`）中保存一个折叠状态布尔值（`collapsed`），不会修改 `.cmo3` 项目文件。

### 遥测

本插件不发送任何遥测数据。插件生命周期与故障记录可能会附带插件 ID 出现在 Turboism 会话日志和 Cubism 宿主日志中。

## 状态与限制

- **状态：** 开发中。
- 需要 Cubism 宿主提供 `HostPanelSurfaceService` 与 `PhysicsSimulatorService`。
- 仿真以只读模式运行并在每个切片后恢复实时模型姿态。

## 故障排查

| 现象 | 检查项 |
|---|---|
| 阶跃响应区域未显示 | 确认在打开物理设置前已启用插件，或关闭后重新打开窗口。 |
| 曲线未更新 | 点击 **阶跃响应** 标题展开区域；折叠状态下会刻意跳过仿真。 |
| 显示超过 100% 的削波警告 | 降低所选物理组的输出缩放或输入权重，使峰值到达幅度保持在 `±1.0` 以内。 |

## 更新日志

### 0.1.0

- 首次发布：在物理模拟器参数面板内提供事件驱动的 60Hz 确定性阶跃响应诊断曲线、峰值饱和度、削波警告、稳定时间与持久化折叠状态。

## 支持与许可

- **项目网站：** [https://turboism.dev](https://turboism.dev)
- **发布者：** Turboism Contributors
- **许可证：** Project License
- **插件 ID：** `dev.turboism.plugin.physics-step-response-diagnostics`
