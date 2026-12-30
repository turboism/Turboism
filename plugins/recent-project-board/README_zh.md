---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.recent-project-board
version: 0.68.17
kind: feature
status: preview
delivery: store-candidate
category: workflow
tags: recent-files, preview, viewport, navigation
turboismApi: "[0.70.20,)"
requiresCubism: true
interface: swing
---

# 最近项目看板

> **官方 Turboism 插件** · **状态：预览版**

在没有打开文档时将空白 Cubism 建模视口替换为最近项目缩略图看板，双击卡片即可快速打开对应项目。

| 项目 | 值 |
|---|---|
| 版本 | `0.68.17` |
| 插件 ID | `dev.turboism.plugin.recent-project-board` |
| 分类 | `workflow` |
| 标签 | recent-files, preview, viewport, navigation |
| 需要 Cubism | 是 |
| 界面模式 | `swing` |
| 许可证 | Project License |

## 功能说明

- 当没有打开文档时，在原生 OpenGL 视口上方以紧凑且可配置的布局展示原生“最近打开的文件”列表中的每一项，列表超出视口时自动滚动。顶部布局按钮可在每行 1、3、6 个项目之间循环切换并记住选择，悬停显示当前布局，文字随布局宽松程度自适应缩放。
- 在布局按钮左侧放置两个纯图标新建控件：`plus` 用于新建模型项目，`clapperboard` 用于新建动画项目。两者走与 **文件 > 新建 > 模型** 和 **文件 > 新建 > 动画** 相同的宿主路径；若宿主命令不可用则不显示对应控件。
- 复用官方 `recent-preview` 插件公开的 `thumbnail.captured` 事件获取缩略图，并在启用时立即请求回放已缓存预览，因此实时从市场安装或重新启用后无需重启编辑器即可显示已有缩略图。
- 打开任意文档时立即隐藏看板，最后一个文档关闭后自动恢复。
- 标题与副标题居左对齐，新建与布局控件居右且垂直居中，顶栏位于滚动区域之外，出现纵向滚动条时控件不会移位。
- 按原生顺序保留每条最近文件记录，不同目录下同名的项目各自保留独立卡片；悬停缩略图可查看完整路径以区分同名项目。
- 卡片名称与时间戳居中显示，无缓存缩略图时占位文字水平垂直居中。
- 每张卡片均带有删除（垃圾桶）按钮，点击后立即清除该卡片预览回到占位状态并停止悬停旧图；若提供方拒绝删除则自动还原缩略图。
- 无最近文件时居中显示空状态提示，并提供蓝色的 **新建模型项目** 与 **新建动画项目** 链接，分别调用宿主 `NEW_MODEL` 命令与原生新建动画目标对话框。
- 通过宿主自身的最近文件动作打开项目；插件不读取项目文件内容，也不持有本地文件读取授权。

## 要求与兼容性

- **SDK API 范围：** `[0.70.20,)`。
- **Cubism：** 需要 Cubism。支持下方兼容性说明中列出的已审核精确 Editor 构件；仅当声明的服务与能力可用时暴露对应宿主功能。
- **界面模式：** `swing`。
- **插件依赖：** `dev.turboism.plugin.recent-preview`（必需，加载顺序位于提供方之后）。

<!-- compatibility:begin -->
**Cubism Editor 版本支持（自动生成）：** 全部审核版本（5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05，共 21 个精确版本）.
完整功能（审核版本）：5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05。
完整矩阵: [compatibility matrix](../../compatibility/cubism/plugins_zh.md)
<!-- compatibility:end -->

## 安装与启用

此官方插件随 Turboism 一同打包，也可通过 **插件市场** 获取。可在 **插件管理** 中启用、停用或卸载。

## 使用方法

1. 同时启用 **Recent Preview** 与 **Recent Project Board**。
2. 先打开一次项目以便 Recent Preview 生成缩略图。
3. 关闭项目后，空白视口上会自动显示最近项目看板。
4. 点击顶栏布局按钮在每行 1、3、6 个项目之间循环切换。
5. 点击顶栏 `plus` 图标新建模型项目，或点击 `clapperboard` 图标新建动画项目。
6. 双击卡片重新打开项目，或悬停缩略图查看完整路径。
7. 尚无最近文件时，点击居中的 **Create New Project** 或 **Create New Animation Project** 链接快速创建。

尚未缓存缩略图的项目仍会以占位卡片显示，首次成功打开或保存后会自动补齐缩略图。

## 声明能力

| 能力 | 作用域 | 声明原因 |
|---|---|---|
| `ui.embedded-panel.contribute` | `application` | 向建模视口贡献最近项目看板叠层。 |

## 权限

| 权限 | 作用域 | 申请原因 |
|---|---|---|
| `turboism.cubism.recent-file.read` | `application` | 列出最近项目并分派打开所选最近文件。 |
| `turboism.ui.panel.contribute` | `application` | 将看板注入空白视口占位区域。 |
| `turboism.cubism.model.observe` | `application` | 在项目打开、创建或关闭后刷新最近项目列表。 |
| `turboism.cubism.project.read` | `application` | 接收项目文档生命周期事件，使打开、保存或关闭动画项目时同步刷新看板。 |
| `turboism.cubism.model.write` | `application` | 点击顶栏新建按钮或空状态链接时通过 `NEW_MODEL` 新建模型并打开原生新建动画流程。 |
| `turboism.event.subscribe` | `application` | 接收提供方发出的实时与回放 `thumbnail.captured` 与 `thumbnail.deleted` 事件。 |
| `turboism.action.register` | `application` | 注册双击打开、顶栏新建以及卡片删除动作。 |
| `turboism.file.read` | `application` | 读取插件沙箱内保存的布局偏好。 |
| `turboism.file.write` | `application` | 持久化所选布局偏好。 |
| `turboism.ui.recent-preview.manage` | `application` | 启用时请求回放已缓存预览，并在点击卡片垃圾桶按钮时删除单个缓存预览。 |

## 隐私与数据

### 网络

不建立任何网络连接。

### 本地数据

仅在插件数据存储 `recent-project-board/layout.txt` 中保存用户的布局偏好。不存储项目文件路径、模型内容或用户凭据。

### 遥测

本插件不发送遥测数据。

## 状态与限制

- **状态：** 预览版。
- 项目缩略图依赖 `recent-preview` 插件；尚未捕获缩略图时显示占位卡片。
- 仅通过原生宿主动作打开项目，不申请本地文件系统读取权限。

## 故障排查

| 现象 | 检查项 |
|---|---|
| 看不到看板 | 确认当前没有打开任何 Cubism 模型或动画文档；存在活动文档时看板会自动隐藏。 |
| 缩略图显示占位文字 | 确认已启用 `recent-preview`，并打开一次该项目以捕获缩略图。 |
| 双击无法打开项目 | 确认该项目文件仍在磁盘原始路径上存在。 |

## 更新日志


### 0.68.17

- 将插件内部重构为 `service/` 和 `ui/` 子包。
### 0.68.16

- 修复本地化 README 并使 Cubism 兼容性文档与自动生成的兼容性矩阵保持一致。

### 0.68.15

- 新增持久化项目置顶与专属置顶分区、失效置顶清理，以及跨全部布局的事件驱动搜索与项目类型（`.cmo3` / `.can3`）过滤。

### 0.68.14

- 使用事件驱动的 `UiHostCapabilityService.onUiHostReady` 替代延迟启动 Swing 定时器。

### 0.68.13

- 同步最新运行时事件代理生命周期兼容性并重新发布归档。

### 0.68.12

- 适配 Turboism 0.70.19 的事件驱动生命周期与运行时维护更新。

### 0.68.11

- 面向 Turboism 0.70.18 重新发布插件归档。

### 0.68.10

- 点击删除时立即清空缩略图，若提供方拒绝删除则自动恢复。

### 0.68.9

- 展示全部最近项目记录，不再截断为前 8 项（`#520`）。

### 0.68.8

- 保留重复的最近文件记录并在缩略图悬停时显示完整路径（`#511`）。

### 0.68.7

- 移除卡片边框、使用原生图标支持动画项目，并将 API 下限提升至 `0.70.7`。

### 0.68.6

- 在 Cubism 5.0 上启用完整看板功能。

### 0.68.5

- 循环切换预览布局并保持行高；更新 Cubism 5.3.05 兼容性声明。

### 0.68.2

- 将最低 Turboism API 提升至 `[0.70.20,)` 以调用 `RecentPreviewCacheService.requestReplay()`。

### 0.68.1

- 首次作为官方预览插件发布，支持 6 列/3 列/单行布局、顶栏新建控件与空状态快捷入口。

## 支持与许可

- **项目网站：** [https://turboism.dev](https://turboism.dev)
- **发布者：** Turboism Contributors
- **许可证：** Project License
- **插件 ID：** `dev.turboism.plugin.recent-project-board`

### 图标署名

顶栏新建控件使用 Lucide v0.468.0 的 `plus` 与 `clapperboard` 图标，布局控件使用 `layout-grid`，卡片删除控件使用 `trash-2`，均按 ISC 许可证授权（含上游 Feather 声明）。详见 `META-INF/licenses/Lucide-LICENSE.txt` 与 `META-INF/licenses/Lucide-icons.md`。
