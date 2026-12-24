---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.mirror-relation
version: 0.70.16
kind: feature
status: preview
delivery: store-candidate
category: modeling
tags: mirror, symmetry, deformer, artmesh, parts-tree
turboismApi: "[0.70.19,)"
requiresCubism: true
interface: swing
---

# 镜像关系

> **Turboism 官方插件** · **状态：预览版**

仿照 Live2D Cubism 原生胶水体验，为图形网格、弯曲变形器与旋转变形器提供双向近实时镜像关系、点-线拓扑一一对应校验、参数映射配置弹窗与部件树自定义物体节点。

## 核心能力

- **两种创建入口**：选中单个对象执行“镜像复制并创建镜像关系”，或选中两个同类型对象在通过点-线 1:1 拓扑校验后执行“创建镜像关系”。
- **弹窗参数配置**：支持绑定同一参数、映射已有对应参数、自动创建对应参数及逐参数反转键值。
- **近实时双向同步与单步撤销**：拖动任一侧对象即时镜像到另一侧，且单次 `Ctrl+Z` 同步撤销双方；同时编辑双方会自动拦截回滚并弹窗提醒。
- **部件树自定义物体、检视面板与无损解绑**：仅在 UI 层将镜像节点锚定在关联对象最近部件内，绝不污染 `.cmo3`；选中节点可在原生检视面板直接调整对称轴、操作位置反转（支持眼球同位置同向移动）、同步通道与快捷操作，解绑后双方完全独立。

<!-- compatibility:begin -->
**Cubism Editor 版本支持（自动生成）：** 全部审核版本（5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05，共 21 个精确版本）.
完整功能（审核版本）：5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05。
完整矩阵: [compatibility matrix](../../compatibility/cubism/plugins_zh.md)
<!-- compatibility:end -->
