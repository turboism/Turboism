---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.scene-palette-enhancer
version: 0.68.7
kind: feature
status: preview
delivery: store-candidate
category: appearance
tags: scene, palette, enhancement, animation, loop
turboismApi: "[0.70.20,)"
requiresCubism: true
interface: swing
---

# 场景面板增强器

> **Turboism 官方插件** · **状态：预览**

为 Cubism 的 Scene 面板添加自然排序和持久化的手动行排序。

| 详情 | 值 |
|---|---|
| 版本 | `0.68.7` |
| 插件 ID | `dev.turboism.plugin.scene-palette-enhancer` |
| 类别 | `appearance` |
| 标签 | scene, palette, enhancement, animation, loop |
| 需要 Cubism | 是 |
| 界面 | `swing` |
| 许可证 | 项目许可证 |

## 功能概述

- 使 Scene 面板的排序在升序、降序和手动顺序间循环切换。
- 支持手动拖动行，并显示标题排序标记。
- 按不透明的场景范围持久化手动顺序，并将其与新发现的实时行合并。

## 要求与兼容性

- **SDK API 范围：** `[0.70.20,)`。
- **Cubism：**需要 Cubism。Scene 面板桥接允许全部下方兼容性说明中列出的精确审核 Editor 构件；其余构件一律失败关闭。全部 23 个 Scene 私有 UI selector 已在每个精确审核构件上完成结构化验证（成员名、descriptor 与访问标志逐 jar 一致），绑定时还会对已加载宿主再次复核。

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

1. 打开 Cubism 的 Scene 面板，并使用列标题循环切换排序模式。
2. 切换到手动顺序，并将行拖动到所需的序列。
3. 返回相同的场景范围，以恢复持久化的手动顺序。

## 功能能力

插件清单中未声明任何功能能力。

## 权限

| 权限 | 范围 | 请求原因 |
|---|---|---|
| `turboism.file.read` | `application` | 恢复按项目保存的 Scene 面板手动顺序。 |
| `turboism.file.write` | `application` | 持久化按项目保存的 Scene 面板手动顺序。 |
| `turboism.event.subscribe` | `application` | 注册生成的注解订阅者。 |
| `turboism.ui.scene-table.observe` | `application` | 观察由 Runtime 拥有的 Scene 面板快照、标题点击和重新排序变化。 |
| `turboism.action.register` | `application` | 注册循环相位偏移操作。 |
| `turboism.ui.menu.contribute` | `application` | 在 Turboism 菜单下添加循环相位偏移菜单项。 |
| `turboism.cubism.model.read` | `application` | 读取当前活动动画场景并执行试运行（dry-run）预览。 |
| `turboism.cubism.model.write` | `application` | 在单个原生撤销（Undo）步骤中对活动动画场景应用循环相位偏移。 |

## 隐私与数据

### 网络

不建立网络连接。

### 本地数据

以原子方式在名为 `manual-order-<scopeId>.txt` 的插件状态文件中写入版本头 `# turboism.scene.manual-order v1`，随后保存以换行分隔的项目 ID。无版本头的旧文件仍可读取；截断内容或未知未来格式会失败关闭。范围 ID 必须是一个不透明的 64 字符小写十六进制值；本插件不存储项目路径。

### 遥测

本插件不会发送遥测数据。

带有插件 ID 的插件生命周期和故障记录可能会出现在 Turboism 的会话日志及 Cubism 的主机日志中。

## 状态与限制

- **状态：**预览。
- 需要受支持的 Scene 表格服务。如果存储不可用，排序仍可继续，但手动顺序无法持久化。
- 存储的 ID 会与当前行进行协调：缺失的行会被移除，新行会被追加。

## 故障排除

| 症状 | 检查事项 |
|---|---|
| 排序控件不存在 | 确认插件已启用，且当前主机公开了 Scene 表格服务。 |
| 未恢复手动顺序 | 确认相同的场景范围处于活动状态，并检查状态存储诊断信息。 |
| 新行出现在末尾 | 当存储的手动顺序与新创建的场景项目合并时，这是预期行为。 |

## 更新日志

### 0.68.7

- 新增交互式循环相位偏移对话框，支持解析贝塞尔曲线分割、多属性级联偏移、试运行预览和单步 Undo 提交。

### 0.68.6

- 更新“安装与启用”一节，改为描述当前的随包发布与插件市场获取方式。

### 0.68.5

- 修复本地化 README 并使 Cubism 兼容性文档与自动生成的兼容性矩阵保持一致。

### 0.1.0

- 初始版本发布。

## 支持与许可证

- **项目网站：**[https://turboism.dev](https://turboism.dev)
- **发布者：**Turboism Contributors
- **许可证：**项目许可证
- **插件 ID：**`dev.turboism.plugin.scene-palette-enhancer`
