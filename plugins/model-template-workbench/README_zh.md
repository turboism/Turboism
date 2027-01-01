---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.model-template-workbench
version: 0.1.0
kind: feature
status: development
delivery: development-only
category: modeling
tags: template, rigging, artmesh, mapping, workflow
turboismApi: "[0.70.20,)"
requiresCubism: true
interface: swing
---

# 模型模板工作台

> **Turboism 官方插件** · **状态：开发中**

用于浏览 Cubism 模型模板、管理本地模板库、干跑预检 ArtMesh 映射、配置合并策略以及在 Cubism 5.0 中一键降级应用 `.cmo3` 模板的事件驱动型非模态工作台。

| 项目 | 值 |
|---|---|
| 版本 | `0.1.0` |
| 插件 ID | `dev.turboism.plugin.model-template-workbench` |
| 分类 | `modeling` |
| 标签 | template, rigging, artmesh, mapping, workflow |
| 需要 Cubism | 是 |
| 界面模式 | `swing` |
| 许可证 | Project License |

## 功能介绍

- **模板目录浏览：** 通过 `ModelTemplateService.list()` 展示 `LOCAL` 与 `OFFICIAL` 模板，支持按范围和关键字筛选，并展示作者、说明与附件数量。
- **模板库管理：** 支持从当前模型创建本地模板（`create`）、通过 `UserFileAccessService` 安全授权导入 `.cmo3`（`importTemplate`）以及带确认弹窗删除 `LOCAL` 模板（`OFFICIAL` 模板自动禁用删除并提示只读）。
- **干跑 ArtMesh 映射预检：** 调用只读 `preview(PreviewRequest)` 展示自动映射与变形器/参数数量统计，支持按全部/已匹配/仅未匹配筛选、行内调整目标 ArtMesh、清除映射、切换 `replaceAutoMappings` 及一键重置为原生自动匹配。
- **完整合并策略配置：** 支持选择 `IdMergeMode`（`OVERWRITE` / `ADD`）以及展开配置 `MergeOptions` 的全部 6 项细粒度规则，并支持一键恢复主机默认设置。
- **Cubism 5.0 兼容视图：** 在 Cubism 5.0.x 中自动切换至兼容引导视图，说明 5.1+ 能力边界，并支持通过 `EditorFileCommand.MODELING_TEMPLATE` 选择 `.cmo3` 文件直接应用（支持单步撤销）。
- **纯事件驱动同步：** 零定时器与零轮询，通过 `@SubscribeEvent` 订阅模板、文档、模型对象与历史生命周期事件自动刷新目录或提示重新预检。

## 要求与兼容性

- **SDK API 范围：** `[0.70.20,)`。
- **Cubism：** 需要 Cubism。仅基于公开 `dev.turboism.sdk` 契约实现，无新增硬编码宿主符号（具体版本见下方自动生成的兼容块）。
- **界面模式：** `swing`。
- **插件依赖：** 无。

<!-- compatibility:begin -->
**Cubism Editor 版本支持（自动生成）：** 全部审核版本（5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05，共 21 个精确版本）.
完整功能（审核版本）：5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05。
完整矩阵: [compatibility matrix](../../compatibility/cubism/plugins_zh.md)
<!-- compatibility:end -->

## 安装与启用

本插件当前为**仅限开发阶段**的源码仓库插件，尚未随标准发布包或官方插件市场分发。请在开发运行时构建加载后，于 **Turboism -> 插件管理** 中启用 **模型模板工作台**。

## 使用方法

1. 在 Cubism Editor 中打开模型文档。
2. 点击 **Turboism -> 模型模板工作台...**（或在命令面板触发对应动作）。
3. 在 Cubism 5.1+ 中筛选模板、预检并调整 ArtMesh 映射与合并选项，点击 **应用模板（单步撤销）**。
4. 在 Cubism 5.0.x 中点击 **选择 .cmo3 文件直接应用...** 通过原生兼容桥接完成应用。

## 能力声明（Capabilities）

- `cubism.editor-commands.execute`

## 权限

| 权限 | 范围 | 申请原因 |
|---|---|---|
| `turboism.event.subscribe` | `application` | 订阅模型模板、项目文档、模型对象与历史生命周期事件，无轮询刷新目录或标记预检过期。 |
| `turboism.action.register` | `application` | 注册可在命令面板触发并重绑的模型模板工作台动作。 |
| `turboism.ui.menu.contribute` | `application` | 在 Turboism 菜单下添加模型模板工作台入口。 |
| `turboism.ui.file-chooser.request` | `application` | 请求用户授权选择 `.cmo3` 文件，用于 5.1+ 导入模板和 5.0 直接应用模板。 |
| `turboism.file.read` | `application` | 在不暴露文件系统路径的前提下读取已授权的 `.cmo3` 字节负载。 |
| `turboism.cubism.model.read` | `application` | 列出原生模型模板并执行只读干跑 ArtMesh 映射预检。 |
| `turboism.cubism.model.write` | `application` | 创建、导入、删除本地模板，并在单步原生 Undo 组中应用模板。 |

## 隐私与数据

### 网络

不建立任何网络连接。

### 本地数据

不在磁盘保存插件私有文件，所有 `.cmo3` 读取均通过 `UserFileAccessService` 显式授权。

### 遥测

本插件不发送任何遥测数据。

## 状态与限制

- **状态：** 开发中。
- 模板库管理、干跑映射预检与细粒度合并配置需要 Cubism Editor 5.1.00 及以上版本。
- Cubism 5.0.x 自动降级为 `.cmo3` 文件直接应用模式。

## 故障排查

| 现象 | 排查方式 |
|---|---|
| 启动时显示 Cubism 5.0 兼容视图 | 当前版本为 Cubism 5.0.x 或模板服务不可用，请直接选择 `.cmo3` 应用或升级至 5.1.00+。 |
| 删除按钮不可用 | `OFFICIAL` 模板为只读，仅 `LOCAL` 模板允许删除。 |
| 顶部提示预检已过期 | 点击 **一键重新预检** 以同步最新模型状态。 |

## 更新日志

### 0.1.0

- 初始版本：提供事件驱动模板目录浏览、本地模板管理、干跑 ArtMesh 映射预检与编辑、完整 `MergeOptions` 配置及 Cubism 5.0 `.cmo3` 降级应用。

## 支持与许可

- **项目网站：** [https://turboism.dev](https://turboism.dev)
- **发布者：** Turboism Contributors
- **许可证：** Project License
- **插件 ID：** `dev.turboism.plugin.model-template-workbench`
