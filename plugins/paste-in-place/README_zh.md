---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.paste-in-place
version: 0.1.5
kind: feature
status: preview
delivery: store-candidate
category: workflow
tags: paste, duplicate, parts, layers
turboismApi: "[0.70.20,)"
requiresCubism: true
interface: none
---

# 原位粘贴

> **Turboism 官方插件** · **状态：预览版**

原位复制选中的部件、变形器与艺术网格，使每个副本保留在原有父节点下及原有面板顺序位置。

| 项目 | 值 |
|---|---|
| 版本 | `0.1.5` |
| 插件 ID | `dev.turboism.plugin.paste-in-place` |
| 分类 | `workflow` |
| 标签 | paste, duplicate, parts, layers |
| 需要 Cubism | 是 |
| 界面 | `none` |
| 许可证 | 项目许可证 |

## 功能

- 在部件、变形器与工作区对象的右键菜单中添加 **原位粘贴（复制所选）** 操作。
- 在原生复制/粘贴前后读取有序部件面板结构，将每个粘贴出的对象移回其源对象所在父节点及面板位置。
- 保留嵌套结构：选择部件或变形器会复制整个子树，只移动复制出的子树根节点。
- 拦截同一模型内的原生多选粘贴，使每个粘贴出的根节点直接落在原位，而不是堆叠到某个父节点顶部。
- 提供 **定向粘贴** 对话框，可为每个副本选择目标父节点、名称和 ID。

## 要求与兼容性

- **SDK API 范围：** `[0.70.20,)`。
- **Cubism：** 5.1.02 至 5.3.05。本插件需要有序的 `GetPartStructure` 面板读取、原生复制/粘贴编辑器命令以及模型对象重设父级能力。
- **界面模式：** `none`。
- **插件依赖：** 未声明。

<!-- compatibility:begin -->
**Cubism Editor 版本支持（自动生成）：** 全部审核版本（5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05，共 21 个精确版本）.
完整功能（审核版本）：5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05。
完整矩阵: [compatibility matrix](../../compatibility/cubism/plugins_zh.md)
<!-- compatibility:end -->

## 安装与启用

Turboism 标准发行包已内置本插件，并同步发布于插件市场。在插件管理中启用 **原位粘贴**，如提示则重启 Cubism Editor。

## 使用方法

1. 在建模工作区中打开模型。
2. 选择一个或多个部件、变形器或艺术网格。只能选择最上层对象，不能同时选择父节点及其子节点。
3. 右键所选对象，选择 **原位粘贴（复制所选）**。
4. 每个副本直接出现在其源对象上方且位于同一父节点下；嵌套子节点会随其复制出的父节点一起复制。
5. 执行一次 Cubism 撤销即可同时还原粘贴与位置调整。
6. 也可以在同一模型内复制多选对象后按普通方式粘贴；粘贴出的副本会回到各自原位。
7. 在右键菜单中选择 **定向粘贴**，可在应用粘贴前为每个副本选择目标父节点、名称和 ID。

## 能力

| 已声明能力 | 用户效果 |
|---|---|
| `ui.context-menu.contribute` | 在对象右键菜单中添加原位粘贴入口。 |
| `ui.status.notify` | 报告成功、拒绝与失败结果。 |
| `cubism.model.read` | 读取所选对象与粘贴出的对象。 |
| `cubism.model.write` | 运行原生复制/粘贴命令并将每个副本移动到其源位置。 |

## 权限

| 权限 | 作用域 | 请求原因 |
|---|---|---|
| `turboism.action.register` | `application` | 注册原位粘贴操作。 |
| `turboism.ui.context-menu.contribute` | `application` | 在部件、变形器与工作区对象右键菜单中添加入口。 |
| `turboism.ui.status.notify` | `application` | 报告每次运行的结果。 |
| `turboism.cubism.model.read` | `application` | 读取当前模型与粘贴出的对象。 |
| `turboism.event.subscribe` | `application` | 订阅原生粘贴后的 Cubism 历史完成事件。 |
| `turboism.cubism.model.observe` | `application` | 观察原生撤销历史提交，在原生粘贴完成后立即重新定位副本。 |
| `turboism.cubism.model.write` | `application` | 执行原生复制与粘贴命令并重设每个副本的父节点。 |
| `turboism.cubism.edit` | `application` | 读取粘贴前后的有序部件面板结构。 |

## 隐私与数据

### 网络

不建立网络连接。

### 本地数据

不读取文件，也不持久化插件数据。它读取当前模型的面板结构与选择，运行 Cubism 自带的复制与粘贴命令并移动新粘贴出的对象。取消或被拒绝的方案不会执行任何移动。

### 遥测

本模块不发送遥测数据。生命周期与安全失败记录可能出现在 Turboism 会话日志中，并附带插件 ID。

## 状态与限制

- 嵌套选择会被拒绝而非猜测：请只选择最上层对象。
- 胶合对象无法重新定位，会被拒绝；自 0.1.3 起已支持 Cubism 5 ArtPath 对象的解析与自定义 ID 分配，但直接顶层重新定位仍仅限部件、变形器与艺术网格。
- 每次运行会合并为一个原生撤销步骤，因此撤销一次即可同时取消粘贴与位置调整。
- 每次运行都会用同一所选对象覆盖 Cubism 剪贴板。

## 故障排除

- **缺少该入口：** 所选对象中没有受支持的类型，或当前模型不可用。
- **提示“无法匹配”：** 粘贴创建的对象数量或类型与所选对象不一致；未执行任何移动，使用撤销可移除未变动的副本。
- **副本存在但未移动：** 源对象的父节点是模型根节点，目前无法寻址；请先撤销，再在部件内部复制。

## 更新日志


### 0.1.5

- 将插件内部重构为 `model/`、`service/` 和 `ui/` 子包，并将服务逻辑与 UI 对话框解耦。
### 0.1.0

- 首次发布：支持对部件、变形器与艺术网格的多选执行保留结构的原位复制，包括原生粘贴拦截与定向粘贴。

## 支持与许可证

通过 Turboism 仓库报告问题。本插件依据项目许可证发布；参见仓库 `LICENSE` 与 `EULA.md`。
