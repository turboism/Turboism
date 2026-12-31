---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.deformer-batch-rename
version: 0.69.0
kind: feature
status: preview
delivery: store-candidate
category: modeling
tags: deformer, rename, batch-edit
turboismApi: "[0.70.20,)"
requiresCubism: true
interface: swing
---

# 批量重命名

> **Turboism 官方插件** · **状态：预览版**

通过可组合规则或变形器自动推导，预览并批量重命名部件、变形器、图形网格与参数。

| 项目 | 值 |
|---|---|
| 版本 | `0.69.0` |
| 插件 ID | `dev.turboism.plugin.deformer-batch-rename` |
| 分类 | `modeling` |
| 标签 | deformer, rename, batch-edit |
| 需要 Cubism | 是 |
| 界面模式 | `swing` |
| 许可证 | 项目许可证 |

## 功能概述

根据子物体名称与绑定参数，为当前模型的弯曲、旋转变形器生成名称建议。先预览、选择，再确认批量重命名。

## 要求与兼容性

需要 Turboism 0.70.20 及以上版本和已打开的 Cubism 模型。下方兼容性由 SDK 推导，不代表已完成真机验证。

<!-- compatibility:begin -->
**Cubism Editor 版本支持（自动生成）：** 全部审核版本（5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05，共 21 个精确版本）.
完整功能（审核版本）：5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05。
完整矩阵: [compatibility matrix](../../compatibility/cubism/plugins_zh.md)
<!-- compatibility:end -->

## 安装与启用

此官方插件随 Turboism 捆绑发布，也可通过**插件市场**获取。在**插件管理**中启用、禁用或卸载已安装的插件。

## 使用方法

1. 打开 Cubism 模型，选择 **Turboism → 插件 → 变形器批量重命名**。
2. 查看列表：第一列为 Cubism 原生弯曲／旋转图标，第二列为原名称，第三列为目标名称，第四列选择是否生效。
3. 勾选需要修改的行；点击第四列表头可全选或全不选。名称不变的行不可勾选。
4. 点击 **确认** 批量修改；点击 **取消**、关闭弹窗或按 Escape 均不修改。
5. 如需恢复，使用 Cubism 的撤销操作，可一次撤销整个批次。

目标名称由规则自动生成，不能在此弹窗中手动编辑。

递归收集末端子物体名称，取最长共同前缀；没有共同前缀时取最短名称，同长度按模型顺序取第一个。空子变形器以自身名称参与父级推导；没有子物体的变形器保留原名。追加自身绑定参数显示名称，无显示名称则用 ID；同组 X/Y/Z 后缀按绑定顺序合并。例如 `头发1`、`头发1 阴影` 加上 `头部X`、`头部Y` 得到 `头发1 头部XY`。其他参数以空格分隔。

### 命名示例

| 末端子物体名称 | 自身绑定参数 | 目标名称 |
| --- | --- | --- |
| `头发1`、`头发1 阴影` | 无 | `头发1` |
| `头发1`、`头发1 阴影` | `头部X`、`头部Y` | `头发1 头部XY` |
| `左眼`、`右眼阴影` | 无 | `左眼` |

重命名只修改显示名称，不修改物体 ID、层级或参数绑定，也不会自动处理同名冲突。

## 功能能力

- `cubism.model.read`
- `cubism.model.write`
- `ui.dialog.contribute`
- `ui.menu.contribute`
- `ui.status.notify`

## 权限

- `turboism.cubism.model.read`
- `turboism.cubism.model.write`
- `turboism.action.register`
- `turboism.ui.dialog.contribute`
- `turboism.ui.menu.contribute`
- `turboism.ui.status.notify`
- `turboism.event.subscribe`
- `turboism.cubism.model.observe`
- `turboism.cubism.project.read`

## 隐私与数据

全部在本地处理，不联网、不导出文件、不保存设置。

## 状态与限制

发布候选版本，已在 Cubism 5.3.03 实机验证预览及两种原生变形器图标（12 行原生图标，无文字回退）。各支持版本的完整重命名与撤销流程仍待实机验证。允许重复显示名，不修改 ID。所有选中修改通过一个原生事务提交，可一次撤销。名称不变的行不参与修改。

## 故障排除

请先打开模型。预览期间若切换模型或修改层级、名称、参数绑定，请取消并重新打开预览；确认时发现预览已过期会拒绝本次修改。失败时查看插件日志中的事务结果。

## 更新日志

### 0.69.0

- 升级为统一的多对象批量重命名工作台，支持对部件、变形器、图形网格与参数执行可组合规则重命名，并保留变形器自动推导模式。
- 将最低 Turboism API 提升到 `[0.70.20,)`，以匹配多对象批量重命名 SDK 与窗口工厂接口。

### 0.68.9

- 更新“安装与启用”一节，改为描述当前的随包发布与插件市场获取方式。

### 0.68.1

- 将最低 Turboism API 提升到 [0.70.20,)，与插件实际使用的 SDK 成员一致。

### 0.1.0

- 初始版本发布。

## 支持与许可证

[问题反馈](https://github.com/turboism/Turboism/issues)。遵循仓库许可证。
