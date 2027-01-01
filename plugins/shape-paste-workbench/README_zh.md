---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.shape-paste-workbench
version: 0.1.0
kind: feature
status: development
delivery: development-only
category: modeling
tags: shape, paste, mirror, keyform, rigging, workbench
turboismApi: "[0.70.20,)"
requiresCubism: true
interface: swing
---

# 形变粘贴工作台

> **Turboism 官方插件** · **状态：开发中**

事件驱动的非模态工作台，提供 11 项选择性属性过滤、水平/垂直镜像形变粘贴、权重混合、宿主混合设置同步与自定义预设管理。

| 项目 | 值 |
|---|---|
| 版本 | `0.1.0` |
| 插件 ID | `dev.turboism.plugin.shape-paste-workbench` |
| 分类 | `modeling` |
| 标签 | shape, paste, mirror, keyform, rigging, workbench |
| 需要 Cubism | 是 |
| 界面模式 | `swing` |
| 许可证 | Project License |

## 功能概览

- **非模态源快照工作流：** 通过 `ShapeCopyPasteService.copyShapes` 捕获当前插值形变快照，不污染系统剪贴板、不弹出原生模态弹窗（`PasteSettingDialog`、`MultiPasteDialog`），展示 `objectId`、`ShapeObjectKind`、`vertexCount` 与 `pointWeightCount`，并在重新捕获、切换/关闭文档或插件禁用/卸载时自动释放会话。
- **11 项选择性属性过滤（`5.2.00+`）：** 按通用几何与外观、旋转变形器、ArtPath 笔触分组勾选 11 项原生属性，附带全选、全不选与反选按钮。
- **镜像粘贴与权重混合：** 支持 `MirrorAxis`（`NONE`、`HORIZONTAL`、`VERTICAL`）、`axisPosition`、`adjustPointOrder` 与 `reflectAngle`（`5.2.00+`），提供 `[0.0, 1.0]` 权重滑块/微调框、`overwriteKeyform` 开关及宿主混合设置读取/同步（`5.0.00+`）。
- **预设管理与命令面板动作：** 内置 5 组只读高频预设，支持在 `StorageRoot.DATA` 下持久化自定义预设的保存、重命名与删除，并提供单次原子 Undo 的快捷动作。
- **纯事件驱动刷新：** 通过 `@SubscribeEvent` 订阅 `ProjectDocumentLifecycleEvent.After`、`HistoryLifecycleEvent.After`、`ModelObjectLifecycleEvent.After` 与 `ShapeCopyPasteLifecycleEvent.After`，零定时器与零轮询。

## 环境要求与兼容性

- **SDK API 范围：** `[0.70.20,)`。
- **Cubism：** 仅依赖公共 `dev.turboism.sdk` 契约，覆盖全部 21 个已审核 Cubism Editor `5.0.00`–`5.3.05` 版本。在 `5.0.00`–`5.1.03` 上自动降级为基础复制与全属性混合粘贴；`5.2.00+` 解锁 11 项属性过滤与镜像配置；`5.3.00+` 解锁 `PART` 与 `ALIAS` 对象选择。
- **界面模式：** `swing`。
- **插件依赖：** 无。

<!-- compatibility:begin -->
**Cubism Editor 版本支持（自动生成）：** 全部审核版本（5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05，共 21 个精确版本）.
完整功能（审核版本）：5.3.00–5.3.05。
完整矩阵: [compatibility matrix](../../compatibility/cubism/plugins_zh.md)
<!-- compatibility:end -->

## 参考

- **插件 ID：** `dev.turboism.plugin.shape-paste-workbench`
