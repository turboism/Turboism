---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.mirror-relation
version: 0.70.18
kind: feature
status: preview
delivery: store-candidate
category: modeling
tags: mirror, symmetry, deformer, artmesh, parts-tree
turboismApi: "[0.70.19,)"
requiresCubism: true
interface: swing
---

# 镜像关系（Mirror Relation）

> **官方 Turboism 插件** · **状态：预览版**

受胶水（Glue）启发的双向镜像关系插件，支持 ArtMesh、弯曲变形器与旋转变形器，具备近实时同步、拓扑校验、可配置参数映射以及部件树自定义节点。

| 项目 | 值 |
|---|---|
| 版本 | `0.70.18` |
| 插件 ID | `dev.turboism.plugin.mirror-relation` |
| 分类 | `modeling` |
| 标签 | mirror, symmetry, deformer, artmesh, parts-tree |
| 需要 Cubism | 是 |
| 界面模式 | `swing` |
| 许可证 | Project License |

## 功能说明

Mirror Relation 可将两个同类型的 Cubism 对象（两个 ArtMesh、两个弯曲变形器或两个旋转变形器）绑定为双向近实时镜像对。编辑任意一侧时，几何形状、参数绑定、不透明度、绘制顺序与 BlendShape 变形都会在单个原生 Cubism 撤销步骤中同步到另一侧。每条镜像关系还会作为合成自定义对象显示在 Cubism 部件面板树中，且不修改原生 `.cmo3` 对象图。

## 要求与兼容性

需要 Turboism 0.70.7 或更高版本以及已打开的 Cubism 模型。

<!-- compatibility:begin -->
**Cubism Editor 版本支持（自动生成）：** 全部审核版本（5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05，共 21 个精确版本）.
完整功能（审核版本）：5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05。
完整矩阵: [compatibility matrix](../../compatibility/cubism/plugins_zh.md)
<!-- compatibility:end -->

## 安装与启用

Mirror Relation 随标准 Turboism 发行包内置，也可在官方插件市场获取。请在 **Turboism -> 插件管理** 中启用（或在安装向导中勾选）。

## 使用方法

1. **镜像复制并建立关系（入口 1）：** 选中一个 ArtMesh、弯曲变形器或旋转变形器，在部件面板、变形器面板或工作区右键菜单中选择 **镜像复制并创建镜像关系...**。配置镜像轴、控制点位置翻转（同向眼球移动可取消勾选）、参数映射、数值反转与部件树位置后确认。
2. **关联两个已有对象（入口 2）：** 选中两个同类型对象并选择 **创建镜像关系...**。对话框默认使用两者的中点轴与最近所属部件，并在启用确认按钮前严格校验 1:1 顶点-边拓扑对应关系。
3. **实时编辑：** 正常编辑任意一侧即可看到对侧即时镜像（或同向）变形。单次撤销（`Ctrl+Z`）会同时回退两侧。若同时编辑两侧，插件会拦截并回退变更同时弹出警告对话框。
4. **检查器与部件树管理：** 在部件树中选中合成的镜像关系节点，即可直接在 Cubism 原生检查器面板中修改设置、暂停/恢复同步、切换镜像/同向位置模式、触发单次同步、同时选中两侧、拖拽调整父级或解除绑定。解除绑定仅移除关系元数据，两侧原生对象完全独立保留。

## 声明能力

- `ui.context-menu.contribute`
- `ui.dialog.contribute`
- `ui.status.notify`
- `cubism.model.read`
- `cubism.model.write`
- `cubism.model.observe`
- `file.read`
- `file.write`

## 权限

- `turboism.action.register`：注册镜像关系创建、配置与解绑动作。
- `turboism.ui.context-menu.contribute`：在部件、变形器与工作区对象右键菜单中添加镜像关系入口。
- `turboism.ui.panel.contribute`：在 Cubism 部件树中注册合成镜像关系自定义对象。
- `turboism.ui.dialog.contribute`：打开镜像关系配置对话框与双侧同时编辑冲突对话框。
- `turboism.ui.status.notify`：报告创建、同步与解绑状态反馈。
- `turboism.cubism.model.read`：读取对象几何、拓扑、部件层级与绑定参数。
- `turboism.cubism.model.write`：创建镜像副本、创建对应参数，并在原生撤销内应用实时镜像同步。
- `turboism.cubism.model.observe`：在打开模型时恢复已持久化的镜像关系，在关闭模型时清理状态。
- `turboism.event.subscribe`：订阅项目文档生命周期事件，实现打开、切换与关闭时的事件驱动加载。
- `turboism.cubism.project.read`：接收标识活动文档的项目文档生命周期状态。
- `turboism.file.read`：从插件存储加载按模型持久化的镜像关系配置。
- `turboism.file.write`：在插件存储中原子化持久化按模型的镜像关系配置。
- `turboism.cubism.archive.read`：在项目归档存在时读取内嵌的 `turboism/mirror-relation.json` 条目。
- `turboism.cubism.archive.write`：根据 Turboism 设置在项目归档中写入或移除 `turboism/mirror-relation.json` 条目。

## 隐私与数据

Mirror Relation 仅在插件沙箱数据目录中本地保存按模型的镜像关系定义。不会有任何模型数据或遥测离开本机，原生 `.cmo3` 文件保持 100% 标准 Cubism 格式。

## 状态与限制

本插件以预览版形式随发行包内置并上架官方插件市场。关联两个已有 ArtMesh 需要严格的 1:1 顶点、边与三角形同构。关系启用期间有意拦截对两端的同时编辑。

## 故障排查

- **关联对话框中“确认”按钮不可用：** 两个所选对象在所选镜像轴下不满足 1:1 点线拓扑对应。请检查顶点/边/网格数量，或切换镜像轴后点击 **重新检查拓扑**。
- **编辑时弹出冲突对话框：** 两侧镜像端点被同时选中或修改。请仅选中一侧再编辑，或在部件树点击眼睛图标暂停同步，或解除绑定。

## 更新日志


### 0.70.18

- 将插件内部重构为 `domain/`、`service/` 和 `ui/` 子包，并将 `MirrorRelationPlugin` 拆分为职责清晰的协作类。
### 0.70.17

- 修复本地化 README 并使 Cubism 兼容性文档与自动生成的兼容性矩阵保持一致。

### 0.70.16

- 将剩余生命周期监听从全局 AWT 钩子迁移至强类型 SDK 生命周期事件。

### 0.70.15

- 面向 Turboism 0.70.18 重新发布插件归档。

### 0.70.14

- 在对话框与检查器间实时持久化上次所选镜像轴，并在线轴不兼容时优先回退中点轴。

### 0.70.13

- 在打开创建对话框前先执行 1:1 拓扑校验，不兼容时立即弹窗提示。

### 0.70.12

- 阻止在已关联对象上创建重复或重叠镜像关系，并在加载时自动去重历史重复对。

### 0.70.11

- 仅在保存 Cubism 模型时持久化镜像关系，并按项目文件隔离存储避免模板衍生项目冲突。

### 0.70.10

- 用基于 `ProjectDocumentLifecycleEvent` 的事件驱动加载替换轮询式模型监控。

### 0.70.9

- 修复冷启动关系恢复、抑制绑定参数关键帧时的误报冲突，并记住上次镜像轴。

### 0.70.8

- 使用持久化模型 GUID 恢复已保存的镜像关系。

### 0.70.7

- 首次发布，支持 ArtMesh、弯曲变形器与旋转变形器镜像关系及原生检查器、拓扑校验、统一撤销与无损解绑。

## 支持与许可

本插件按 Turboism Project License 分发。请通过 Turboism 问题追踪系统反馈问题。
