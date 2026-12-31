---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.project-work-time
version: 0.68.6
kind: feature
status: preview
delivery: store-candidate
category: workflow
tags: time, project, status-bar
turboismApi: "[0.70.19,)"
requiresCubism: true
interface: swing
---

# 项目工时统计

> **官方 Turboism 插件** · **状态：预览版**

在 Cubism 底部状态栏显示编辑器会话时长以及当前活动项目的累计工作时长。

| 项目 | 值 |
|---|---|
| 版本 | `0.68.6` |
| 插件 ID | `dev.turboism.plugin.project-work-time` |
| 分类 | `workflow` |
| 标签 | time, project, status-bar |
| 需要 Cubism | 是 |
| 界面模式 | `swing` |
| 许可证 | Project License |

## 功能说明

- 在 Cubism 底部状态栏添加两项紧凑常驻指标：本次编辑器进程启动后的累计前台时长，以及当前活动项目的累计前台工作时长。
- 直接复用所有插件共享的运行时工时追踪器，不额外启动第二个计时器。
- 仅当 Cubism 进程处于桌面活动前台时计入当前项目标签页的时长，切换至其他应用时自动暂停。
- 订阅 `ProjectWorkTimeChangedEvent` 事件以事件驱动方式刷新状态栏指标，无需后台轮询，停用插件时干净移除状态栏标签。

## 要求与兼容性

- **SDK API 范围：** `[0.70.19,)`。
- **Cubism：** 需要 Cubism。支持下方兼容性说明中列出的已审核精确 Editor 构件；状态栏需要宿主界面支持紧凑状态指标。
- **界面模式：** `swing`。
- **插件依赖：** 未声明依赖。

<!-- compatibility:begin -->
**Cubism Editor 版本支持（自动生成）：** 全部审核版本（5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05，共 21 个精确版本）.
完整功能（审核版本）：5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05。
完整矩阵: [compatibility matrix](../../compatibility/cubism/plugins_zh.md)
<!-- compatibility:end -->

## 安装与启用

此官方插件随 Turboism 一同打包，也可通过 **插件市场** 获取。可在 **插件管理** 中启用、停用或卸载。

## 使用方法

1. 启用插件并打开一个或多个 Cubism 项目标签页。
2. 在 Cubism 窗口底部查看两项指标：
   - **会话（Session）**：本次编辑器进程启动以来 Cubism 处于前台的总时长。
   - **项目（Project）**：当前活动项目跨多次编辑器会话的累计前台时长。
3. 切换项目标签页或切换至其他应用程序，即可暂停当前计时段并开始下一段统计。
4. 停用插件会移除两项指标；已记录的累计数据保留在运行时工时存储中，重新启用后自动恢复显示。

## 声明能力

- `cubism.project.read`：识别当前活动项目标签页并提供其显示名称。

## 权限

| 权限 | 作用域 | 申请原因 |
|---|---|---|
| `turboism.cubism.project.read` | `application` | 读取运行时管理的当前活动项目工时统计数据。 |
| `turboism.event.subscribe` | `application` | 订阅 `ProjectWorkTimeChangedEvent` 以刷新状态栏工时指标。 |
| `turboism.ui.status.notify` | `application` | 在 Cubism 状态栏显示会话时长与当前项目工时。 |

## 隐私与数据

### 网络

不建立任何网络连接。

### 本地数据

仅读取运行时工时追踪器的持久化累计数据。追踪器在 Turboism 运行时状态目录中保存项目显示名与累计前台时长；插件自身不写入任何文件。

### 遥测

本插件不发送遥测数据。插件生命周期与故障记录可能附带插件 ID 出现在 Turboism 会话日志和 Cubism 宿主日志中。

## 状态与限制

- **状态：** 预览版。
- 前台检测为进程级：Cubism 所属对话框以及插件所属 Swing 窗口在激活时均视为前台。
- 计时精度以运行时工时追踪器上报的事件为准，切换项目时各项目累计时长可能存在轻微边界归属偏移。
- 项目依据显示名与报告的项目目录进行识别；两个同名且无区分目录的打开项目会共享同一累计值。
- 运行时追踪器将单次采样增量上限限制为 3 个周期，因此系统休眠或进程卡顿不会虚增数小时工时。
- 若状态栏或工时服务不可用，插件仅记录警告且不显示标签，不会阻塞宿主启动。

## 故障排查

| 现象 | 检查项 |
|---|---|
| 状态栏未显示标签 | 确认插件已启用、宿主支持紧凑状态指标，且插件日志未报告服务不可用。 |
| 时间不递增 | 确认 Cubism 窗口处于桌面活动前台，且当前存在活动项目标签页。 |
| 某项目未出现在统计视图中 | 运行时追踪器仅在项目曾处于前台被观测后才会开始记录。 |
| 累计时间略低于预期 | 首次采样用于建立基线，第一秒的前台时间不会被回溯计入。 |

## 更新日志

### 0.68.6

- 同步多语言 README，明确基于 `ProjectWorkTimeChangedEvent` 的事件驱动状态栏更新与运行时追踪器事件精度说明。

### 0.68.5

- 修复本地化 README 并使 Cubism 兼容性文档与自动生成的兼容性矩阵保持一致。

### 0.68.4

- 改为订阅 `ProjectWorkTimeChangedEvent`，移除 1 Hz 定时轮询任务。

### 0.68.3

- 更新 Cubism 5.3.05 兼容性声明。

### 0.68.1

- 首次发布。

## 支持与许可

- **项目网站：** [https://turboism.dev](https://turboism.dev)
- **发布者：** Turboism Contributors
- **许可证：** Project License
- **插件 ID：** `dev.turboism.plugin.project-work-time`
