---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.recent-project-board
version: 0.68.15
kind: feature
status: preview
delivery: store-candidate
category: workflow
tags: recent-files, preview, viewport, navigation
turboismApi: "[0.70.20,)"
requiresCubism: true
interface: swing
---

# 最近工程看板

> **Turboism 官方插件** · **状态：预览**

在未打开任何 Cubism 工程时，用最近工程的缩略图填充空白建模视口，双击卡片即可打开对应工程。

| 详情 | 值 |
|---|---|
| 版本 | `0.68.15` |
| 插件 ID | `dev.turboism.plugin.recent-project-board` |
| 类别 | `workflow` |
| 标签 | recent-files, preview, viewport, navigation |
| 需要 Cubism | 是 |
| 界面模式 | `swing` |
| 许可证 | 项目许可证 |

## 功能介绍

- 在没有打开任何文档时，在原生 OpenGL 视口上展示宿主“最近的文件”菜单的全部工程，数量超出视口时可滚动查看。标题栏右侧的 Lucide 纯图标按钮可在 6 列网格、3 列网格和单行列表之间切换，并记住选择；悬停可查看当前布局。空间越宽文字越大。
- 在布局切换按钮左侧提供两个纯图标创建按钮：`plus` 用于新建模型工程，`clapperboard` 用于新建动画工程。两者都走宿主原生路径，与**文件 → 新建 → 模型/动画**一致；宿主未开放对应命令时该按钮不显示。
- 使用官方 `recent-preview` 插件的公开 `thumbnail.captured` 事件获取缩略图，并在启用时通过 `RecentPreviewCacheService` 按需请求重放已有缓存缩略图，使插件市场实时安装或重新启用后无需重启编辑器即可显示现有预览图。
- 在打开任何文档时立即隐藏看板，最后一个文档关闭后自动恢复。
- 标题“最近的文件 / 双击工程即可打开”垂直居中并靠左，右侧为垂直居中的创建与布局切换图标。标题栏位于滚动区之外，因此竖向滚动条出现时按钮位置不会左右偏移。
- 按最近文件原有顺序显示每一条记录：不同文件夹中的同名工程各自保留一张卡片，与宿主最近文件菜单保持一致。
- 悬停卡片缩略图会显示该工程的完整路径，便于区分同名工程。
- 卡片名称和修改时间居中；暂无预览时在预览区内水平和垂直居中显示“暂无预览”。
- 每张卡片右上角带一个垃圾桶按钮，点击即清空该工程的缓存缩略图，无需等待提供方确认；卡片立即回到“暂无预览”状态，悬停弹窗也不再显示旧图。提供方删除失败时会恢复缩略图。
- 无最近文件时，居中显示“最近没有工程”，并提供蓝色的**创建新工程**与**创建新动画工程**链接。前者调用宿主类型化 `NEW_MODEL` 命令，后者打开 Cubism 原生的“动画的目标版本选择”对话框。
- 通过宿主自身的 Recent Files 动作打开工程；插件不读取工程文件内容，也不持有任何文件访问授权。

## 要求与兼容性

- **SDK API 范围：** `[0.70.20,)`。
- **Cubism：** 需要 Cubism。Turboism 目前只接纳已审核的精确版本 `5.0.00`–`5.3.04`；只有在声明的服务和能力可用时才会启用对应功能。
- **界面模式：** `swing`。
- **插件依赖：** `dev.turboism.plugin.recent-preview`（必需，排在提供方之后加载）。

<!-- compatibility:begin -->
**Cubism Editor 版本支持（自动生成）：** 全部审核版本（5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05，共 21 个精确版本）.
完整功能（审核版本）：5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05。
完整矩阵: [compatibility matrix](../../compatibility/cubism/plugins_zh.md)
<!-- compatibility:end -->

## 安装与启用

本官方插件随 Turboism 一起分发，并可通过**插件市场**安装。可在**插件管理**中启用、禁用或卸载。

## 使用方法

1. 同时启用 **Recent Preview** 与 **Recent Project Board**。
2. 打开一次工程，以便 Recent Preview 生成缩略图。
3. 关闭工程，看板即可在空白视口中显示。
4. 使用标题栏右侧的布局图标在 6 列网格、3 列网格和单行列表之间切换，选择会持久保存。
5. 使用标题栏 `plus` 按钮新建模型工程，或 `clapperboard` 按钮新建动画工程；两者都调用宿主自身的“新建”菜单命令，因此弹出的是原生对话框。
6. 双击卡片即可重新打开工程；点击卡片右上角的垃圾桶按钮可删除该工程的缓存缩略图。
7. 没有最近工程时，使用居中的**创建新工程**链接创建新模型，或使用**创建新动画工程**打开 Cubism 原生动画目标选择弹窗。

## 权限

| 权限 | 作用域 | 申请原因 |
|---|---|---|
| `turboism.cubism.recent-file.read` | `application` | 列出最近工程并派发打开选中的工程。 |
| `turboism.ui.panel.contribute` | `application` | 将看板安装到空白视口位置。 |
| `turboism.cubism.model.observe` | `application` | 在打开、创建或关闭工程后刷新最近工程列表。 |
| `turboism.cubism.model.write` | `application` | 点击标题栏创建按钮或空状态链接时，通过 `NEW_MODEL` 创建模型或调起原生新建动画。 |
| `turboism.event.subscribe` | `application` | 接收提供方实时派发与启动延迟重放的 `thumbnail.captured` 事件，以及 `thumbnail.deleted` 事件。 |
| `turboism.action.register` | `application` | 注册卡片双击打开动作、标题栏创建动作与每张卡片的删除动作。 |
| `turboism.file.read` | `application` | 读取插件受限存储中的布局偏好。 |
| `turboism.file.write` | `application` | 保存用户选择的布局偏好。 |
| `turboism.ui.recent-preview.manage` | `application` | 在启用时请求重放缓存缩略图，并在用户点击卡片垃圾桶按钮时删除对应的缓存预览。 |

## 图标归属

标题栏创建按钮使用 Lucide v0.468.0 的 `plus` 与 `clapperboard` 图标，布局按钮使用 `layout-grid`，卡片删除按钮使用 `trash-2`，均遵循 ISC 许可证（含上游 Feather 声明）。见 `META-INF/licenses/Lucide-LICENSE.txt` 与 `META-INF/licenses/Lucide-icons.md`。
