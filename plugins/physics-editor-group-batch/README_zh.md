---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.physics-editor-group-batch
version: 0.1.3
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

为 Cubism「物理运算/场景混合设定」对话框的物理组列表新增表头三态全选复选框，并在同一模型会话内重新打开窗口时保留各组启用状态。

| 项目 | 值 |
|---|---|
| 版本 | `0.1.3` |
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
- **会话重开保留：** 在物理设置关闭时 Cubism 重置各分组标记前捕获已确认的启用状态，并在同一模型会话内再次打开物理设置时恢复（模型关闭或插件停用时清除）。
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

1. 通过 Turboism 官方发行包、**插件市场** 或 **插件管理** 安装此插件。
2. 在 **插件管理** 中启用 **Physics Group Batch Control**。
3. 在 Cubism Editor 中打开 **建模 → 物理/场景混合设置**。

## 使用方法

1. 为当前活动模型打开 **物理/场景混合设置** 对话框。
2. 在分组表格表头找到三态全选复选框。
3. 点击表头复选框以全部启用（当前全未选或部分选中时）或全部停用（当前全部启用时）。
4. 按需切换单个分组行，表头复选框会即时反映聚合状态。
5. 在同一模型会话内关闭并重新打开物理设置窗口，各组已确认的启用或停用状态将保持不变。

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

仅在内存中按当前打开的模型会话保留已确认的各分组启用标记；模型关闭、插件停用或 Cubism 退出时自动清除，不向磁盘写入任何文件。

### 遥测

本插件不发送遥测数据。插件生命周期与故障记录可能附带插件 ID 出现在 Turboism 会话日志和 Cubism 宿主日志中。

## 状态与限制

- **状态：** 预览版。
- 需要 Cubism 宿主上具备活动的 `HostTableSurfaceService`。
- 保留的分组启用标记仅限当前模型会话的内存范围；关闭模型或重启 Cubism 后，所有分组将恢复为 Cubism 默认的启用状态。
- 不会修改物理仿真方程、摆锤设置或动作同步参数。

## 故障排查

| 现象 | 检查项 |
|---|---|
| 缺少全选复选框 | 确认在打开物理设置前已启用插件；若对话框已打开，请关闭后重新打开。 |
| 点击表头无反应 | 检查是否有其他模态对话框阻塞编辑，并查看会话日志是否存在事务回滚消息。 |
| 重新打开后勾选重置 | 确认关闭物理设置前插件保持启用、在分组列表对话框中点击了 **确定**（而非 **取消**），且未关闭并从磁盘重新打开模型。 |
| 表头显示短横线 | 半选标记表示部分分组启用、部分停用。点击一次即可全部启用。 |

## 更新日志

### 0.1.3

- 在“安装与启用”一节中补充插件市场获取方式，与随包安装并列。

### 0.1.2

- 修复本地化 README 并使 Cubism 兼容性文档与自动生成的兼容性矩阵保持一致。
- 恢复关闭并重新打开物理设置时对模型会话内分组启用状态的保留。Cubism 将 `CPhysicsSettingsSource.enable` 标记为 `@DontSerialize`，并在物理设置关闭时把所有分组重置为 `true`，因此运行时协调器在模拟器对话框释放时捕获已确认标记，并在重新打开、物理设置初始化前恢复它们。
- 修复原生行点击、拖动与表格模型重载时的表头复选框实时反映（`CSimpleTableModel.setValueAt` 不会发出 `TableModelEvent`），在撤销/复制操作间使用稳定的 `Guid.getUuidString()` 标识，并在批量事务回滚时把表头复选框同步为实际行状态。

### 0.1.1

- 停止在对话框打开时重写分组勾选状态。每个分组的启用标记均为宿主在重新打开时自动恢复的原生 `CPhysicsSettingsSource` 模型数据，移除内存保留后不再将过时的全选基线推回模型。

### 0.1.0

- 从 `physics-editor` 拆分的首个独立版本，基于通用 `HostTableSurfaceService` SDK 契约构建。

## 支持与许可

- **项目网站：** [https://turboism.dev](https://turboism.dev)
- **发布者：** Turboism Contributors
- **许可证：** Project License
- **插件 ID：** `dev.turboism.plugin.physics-editor-group-batch`
