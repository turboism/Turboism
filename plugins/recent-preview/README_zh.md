---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.recent-preview
version: 0.68.15
kind: feature
status: preview
delivery: store-candidate
category: workflow
tags: recent-files, preview, navigation
turboismApi: "[0.70.4,)"
requiresCubism: true
interface: swing
---

# 最近预览插件

> **Turboism 官方插件** · **状态：预览**

捕获受限缩略图，并在 Cubism 的 Recent Files 悬停弹窗中显示它们。

| 详情 | 值 |
|---|---|
| 版本 | `0.68.15` |
| 插件 ID | `dev.turboism.plugin.recent-preview` |
| 类别 | `workflow` |
| 标签 | recent-files, preview, navigation |
| 需要 Cubism | 是 |
| 界面 | `swing` |
| 许可证 | 项目许可证 |

## 功能概述

- 在受支持的项目打开或保存活动后，捕获最大为 300×300 的建模画布预览，并在原有弹窗尺寸内显示。
- 对进行中的捕获和未变更的捕获进行去重，并将缓存内容贡献给 Recent Files 悬停 UI。
- 使用不透明的最近文件 ID 和不含路径的缓存索引。

## 要求与兼容性

- **SDK API 范围：** `[0.70.4,)`。
- **Cubism：**需要 Cubism。Turboism 当前允许下方兼容性说明中列出的经过审查的精确 Editor 构件；本插件仅在其声明的服务和功能能力可用时公开各项面向主机的功能。
- **界面模式：**`swing`。
- **插件依赖：**未声明。

<!-- compatibility:begin -->
**Cubism Editor 版本支持（自动生成）：** 全部审核版本（5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05，共 21 个精确版本）.
完整功能（审核版本）：5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05。
完整矩阵: [compatibility matrix](../../compatibility/cubism/plugins_zh.md)
<!-- compatibility:end -->

## 安装与启用

此官方插件随 Turboism 捆绑发布，也可通过**插件市场**获取。在**插件管理**中启用、禁用或卸载已安装的插件。

## 使用方法

1. 在插件启用期间打开或保存 Cubism 项目。
2. 打开 Cubism 的 Recent Files 界面，并将鼠标悬停在最近项目上。
3. 弹窗会显示缓存的缩略图和可用的显示元数据；过期或不可用的捕获会被安全地跳过。

## 插件间事件契约

本插件导出两个公共事件（契约版本均为 `1.0.0`）：

- `thumbnail.captured`：SDK 载荷 `RecentPreviewCapturedEvent` 包含不透明的最近文件 ID、显示名称、捕获的 `ScreenshotImage`，以及可直接使用的缩略图 `PanelView`。
- `thumbnail.deleted`：SDK 载荷 `RecentPreviewDeletedEvent` 只包含不透明的最近文件 ID，表示该缩略图已从缓存中删除。

消费方插件需要声明对 `dev.turboism.plugin.recent-preview` 的依赖（`ordering: after`）、导入该事件，并声明 `turboism.event.subscribe` 权限：

```json
"dependencies": [{
  "id": "dev.turboism.plugin.recent-preview",
  "version": "[0.68.0,1.0.0)",
  "type": "required",
  "ordering": "after",
  "reason": "消费已提交的最近文件预览。"
}],
"eventImports": [{
  "provider": "dev.turboism.plugin.recent-preview",
  "eventId": "thumbnail.captured",
  "contractVersion": "[1.0.0,2.0.0)",
  "eventType": "dev.turboism.sdk.cubism.recentpreview.RecentPreviewCapturedEvent",
  "required": true
}]
```

两个事件都可通过 `@SubscribeEvent` 或 `context.eventBus().subscribe(...)` 订阅。`event.image().png()` 获取图片流，`event.thumbnail()` 获取 `PanelView` 部件。新捕获会实时发布；提供方不仅会在启动后延迟重放一次现有磁盘缓存的有界快照，还会在依赖插件通过 `RecentPreviewCacheService.requestReplay()` 按需请求时立即重放现有缓存缩略图，使编辑器内实时安装或重新启用的看板插件无需重启即可显示已有预览图。

## 功能能力

插件清单中未声明任何功能能力。

## 缓存提供方

本插件通过运行时中介的 `RecentPreviewCacheService` 注册为预览缓存提供方：依赖插件可按不透明最近文件 ID 请求删除（由本插件执行删除并发布 `thumbnail.deleted`），也可按需请求重放现有缓存缩略图；缓存始终由写入它的插件持有。

## 权限

| 权限 | 范围 | 请求原因 |
|---|---|---|
| `turboism.cubism.model.observe` | `application` | 接收模型打开/保存生命周期回调以触发受限预览捕获；未声明时，生命周期注册表会将这些回调过滤掉。 |
| `turboism.cubism.recent-file.read` | `application` | 列出主机的 Recent Files 投影，以不透明文件 ID 作为预览缓存的键。 |
| `turboism.ui.viewport.read` | `application` | 为最近文件捕获受限的建模画布预览缩略图。 |
| `turboism.ui.recent-preview.contribute` | `application` | 向主机的 Recent Files 悬停桥接贡献缩略图弹窗内容，并注册本插件为预览缓存提供方。 |
| `turboism.file.read` | `application` | 从插件隔离的缓存存储中读取缓存的预览 PNG。 |
| `turboism.file.write` | `application` | 将预览 PNG 和不含路径的索引以原子方式写入插件隔离的缓存存储。 |
| `turboism.event.publish` | `application` | 向导入公共 `thumbnail.captured`/`thumbnail.deleted` 事件的依赖插件发布已提交的缩略图与删除结果。 |
| `turboism.event.subscribe` | `application` | 订阅触发预览捕获调度的文档变更事件。 |
| `turboism.cubism.project.read` | `application` | 从项目生命周期事件中读取当前活动文档标识。 |
| `turboism.plugin.lifecycle.observe` | `application` | 观察插件生命周期事件，以便在消费方插件加载时重新广播已缓存的预览缩略图。 |

## 隐私与数据

### 网络

不建立网络连接。

### 本地数据

在插件缓存路径 `recent-preview/images/` 和 `recent-preview/index/` 下存储受限的 PNG 缩略图和不含路径的索引条目。键是从不透明的最近文件 ID 派生的 SHA-256 值；索引条目有意不包含文件路径。磁盘缓存会在禁用后保留，直到从外部清除缓存数据为止。

### 遥测

本插件不会发送遥测数据。

带有插件 ID 的插件生命周期和故障记录可能会出现在 Turboism 的会话日志及 Cubism 的主机日志中。

## 状态与限制

- **状态：**预览。
- 需要最近文件、视口截图和最近预览贡献服务。
- 捕获是异步且受限的；项目变更、过期 ID、无效 PNG 或不可用的视口都会导致结果被跳过。

## 故障排除

| 症状 | 检查事项 |
|---|---|
| 悬停弹窗中没有缩略图 | 打开或保存项目，等待捕获完成，并确认视口/最近文件服务可用。 |
| 仍显示旧缩略图 | 重新打开或保存项目以触发协调；无效或过期的缓存条目会被忽略。 |
| 缓存增大 | 通过 Turboism 的存储管理清除此插件的缓存，或在 Turboism 停止时删除插件缓存。 |

## 更新日志

### 0.68.15

- 递增补丁版本号，使重新打包的插件产物与当前 SDK 发布保持一致。

### 0.68.14

- 更新“安装与启用”一节，改为描述当前的随包发布与插件市场获取方式。

### 0.68.13

- 修复本地化 README 并使 Cubism 兼容性文档与自动生成的兼容性矩阵保持一致。

### 0.68.1

- 由于重放契约（`RecentPreviewCacheService$ReplayHandler`、`requestReplay()`）自 `[0.70.4,)` 起才提供，将最低 Turboism API 提升到 `[0.70.4,)`。

### 0.1.0

- 初始版本发布。

## 支持与许可证

- **项目网站：**[https://turboism.dev](https://turboism.dev)
- **发布者：**Turboism Contributors
- **许可证：**项目许可证
- **插件 ID：**`dev.turboism.plugin.recent-preview`
