---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.physics-editor-group-batch
version: 0.1.2
kind: feature
status: preview
delivery: store-candidate
category: modeling
tags: physics, editing
turboismApi: "[0.70.19,)"
requiresCubism: true
interface: swing
---

# 物理分组批量控制

> **官方 Turboism 插件** · **状态：预览版**

为 Cubism 物理设置分组列表表头添加三态全选复选框。每个分组直接保留 Cubism 自身存储在模型中的启用标记，因此重新打开对话框时会原样呈现你上次留下的勾选状态，插件本身不额外记忆任何状态。

| 项目 | 值 |
|---|---|
| 版本 | `0.1.2` |
| 插件 ID | `dev.turboism.plugin.physics-editor-group-batch` |
| 分类 | `modeling` |
| 标签 | physics, editing |
| 需要 Cubism | 是 |
| 界面模式 | `swing` |
| 许可证 | Project License |

## 功能说明

- **表头全选复选框：** 通过 `HostTableSurfaceService` 在 Cubism 物理计算分组列表表头贡献原生风格的三态复选框。
- **聚合状态反馈：** 全部分组启用时显示选中、全部停用时显示未选中、部分启用时显示半选态。
- **一键批量切换：** 一键切换全部分组（全部未选或半选时全部启用；全部启用时全部停用）。
- **原子化宿主事务：** 通过 Cubism 已验证的编辑器事务路径应用批量切换，同时保留当前选中的表格行。
- **原生勾选处理：** 打开对话框时绝不改写分组标记，确保重新打开对话框时显示的状态与 Cubism 持久化在模型中的数据完全一致。
- **干净的生命周期卸载：** 停用或热重载插件时取消表格监听并恢复原生表头渲染器。

## 要求与兼容性

- **SDK API 范围：** `[0.70.19,)`。
- **Cubism：** 需要 Cubism。支持下方兼容性说明中列出的已审核 Editor 版本；仅在 `HostTableSurfaceService` 可用时激活。
- **界面模式：** `swing`。
- **插件依赖：** 未声明依赖。

<!-- compatibility:begin -->
**Cubism Editor 版本支持（自动生成）：** 全部审核版本（5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05，共 21 个精确版本）.
完整功能（审核版本）：5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05。
完整矩阵: [compatibility matrix](../../compatibility/cubism/plugins_zh.md)
<!-- compatibility:end -->

## 安装与启用

1. 通过 Turboism 官方发行包或 **插件管理** 安装此插件。
2. 在 **插件管理** 中启用 **Physics Group Batch Control**。
3. 在 Cubism Editor 中打开 **建模 → 物理/场景混合设置**。

## 使用方法

1. 为当前活动模型打开 **物理/场景混合设置** 对话框。
2. 在分组表格表头找到三态全选复选框。
3. 点击表头复选框以全部启用（当前全未选或部分选中时）或全部停用（当前全部启用时）。
4. 按需切换单个分组行，表头复选框会即时反映聚合状态。
5. 关闭并重新打开对话框后勾选状态保持一致，因为启用标记属于宿主保存并恢复的模型数据。

## 声明能力

插件清单未声明额外能力。

## 权限

| 权限 | 作用域 | 申请原因 |
|---|---|---|
| `turboism.cubism.model.write` | `application` | 通过已验证的编辑器事务路径原子化地启用或停用物理设置分组。 |

## 隐私与数据

### 网络

不建立任何网络连接。

### 本地数据

不保存任何自有状态。分组启用标记通过 Cubism 自身事务路径直接从当前打开的模型读取和写入，与手动逐行点击复选框完全一致。

### 遥测

本插件不发送遥测数据。插件生命周期与故障记录可能附带插件 ID 出现在 Turboism 会话日志和 Cubism 宿主日志中。

## 状态与限制

- **状态：** 预览版。
- 需要 Cubism 宿主上具备活动的 `HostTableSurfaceService`。
- 仅反映 Cubism 存储在模型中的分组启用标记，插件不单独保存选择状态也不会自行覆盖这些标记。
- 不会修改物理仿真方程、摆锤设置或动作同步参数。

## 故障排查

| 现象 | 检查项 |
|---|---|
| 缺少全选复选框 | 确认在打开物理设置前已启用插件；若对话框已打开，请关闭后重新打开。 |
| 点击表头无反应 | 检查是否有其他模态对话框阻塞编辑，并查看会话日志是否存在事务回滚消息。 |
| 重新打开后勾选重置 | 启用标记属于模型数据，重置说明编辑被撤销或未确认。请检查撤销历史以及确认后是否保存了项目。 |
| 表头显示短横线 | 半选标记表示部分分组启用、部分停用。点击一次即可全部启用。 |

## 更新日志

### 0.1.2

- 修复本地化 README 并使 Cubism 兼容性文档与自动生成的兼容性矩阵保持一致。

### 0.1.1

- 停止在对话框打开时重写分组勾选状态。每个分组的启用标记均为宿主在重新打开时自动恢复的原生 `CPhysicsSettingsSource` 模型数据，移除内存保留后不再将过时的全选基线推回模型。

### 0.1.0

- 从 `physics-editor` 拆分的首个独立版本，基于通用 `HostTableSurfaceService` SDK 契约构建。

## 支持与许可

- **项目网站：** [https://turboism.dev](https://turboism.dev)
- **发布者：** Turboism Contributors
- **许可证：** Project License
- **插件 ID：** `dev.turboism.plugin.physics-editor-group-batch`
