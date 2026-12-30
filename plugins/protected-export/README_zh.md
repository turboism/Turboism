---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.protected-export
version: 0.68.10
kind: feature
status: preview
delivery: store-candidate
category: workflow
tags: export, protected, candidate
turboismApi: "[0.70.20,)"
requiresCubism: true
interface: swing
---

# Protected Export

> **Turboism 官方插件** · **状态：预览版**

在任务专有的模型副本上运行受保护的运行时模型导出：展平变形器、零兼容性损失地深度混淆运行时标识与几何/图集结构、嵌入双通道不可见取证水印，并在原子发布前完成完整行为与一致性校验。

| 项目 | 值 |
|---|---|
| 版本 | `0.68.10` |
| 插件 ID | `dev.turboism.plugin.protected-export` |
| 分类 | `workflow` |
| 标签 | export, protected, candidate |
| 需要 Cubism | 是 |
| 界面模式 | `swing` |
| 许可证 | 项目许可证 |

## 功能概述

- 在任务专有的模型副本上运行受保护的运行时模型导出：永不写回创作文档。
- 将 Warp 与 Rotation 变形器的状态展平到 staged 副本（或在混合模式下对超预算变形器转为混淆），并混淆 ArtMesh、非保留 Part、仅物理输出的内部参数与 Glue 标识，同时保持外部追踪参数与 Cubism Core 完全兼容。
- 对暂存运行时产物执行深度抗逆向加固：拍平纯文件夹 Part 层级、移除或过滤 `.cdi3.json`、安全合并连续绘制顺序兼容的 ArtMesh、以及 90° 无损旋转重排贴图图集区块。
- 可选在贴图各 ArtMesh 布点轮廓外侧留有安全边距（10 px）的透明空隙中填充自适应字号的显式文字水印（**默认关闭**，支持自定义文字与占位符、十六进制颜色 `#RRGGBB` 与 `1-100%` 透明度），绝不侵入任何网格渲染区域。
- 可选在 `.moc3` 几何坐标（空间网格 QIM）与贴图 `.png` 像素（分块蓝色通道 LSB）双通道嵌入 96 位认证不可见取证水印（**默认关闭**，需在插件设置中手动启用）。默认载荷为 `%time%-%guid%`（导出 UTC 时间与模型 GUID），支持结构化字段（作者、分发对象、备注）与自定义占位符模板（`%time%`、`%date%`、`%guid%`、`%model%`、`%author%`、`%recipient%`、`%note%`），并可在插件设置中勾选导出时弹窗临时填写本次分发水印。
- 成功发布后仅向插件私有数据目录的本地台账（`watermark-ledger.jsonl`，不含密钥且绝不写入导出目录）追加一条记录，供离线 **检测受保护导出水印** 动作反查导出时间、模型与分发信息。
- 以确定性的参数采样捕获源模型行为，在发布前校验 `hasMocConsistency`、行为一致性（含合并网格溯源分片）、物理/表情引用及水印回读，通过后原子发布。

## 要求与兼容性

- **SDK API 范围：**`[0.70.20,)`。
- **Cubism：**需要 Cubism。按精确评审版本（见下方兼容性说明）记录准入；不支持或未评审的宿主在预检时失败关闭。
- **模型：**仅允许符合条件的模型。包含不支持家族、非存储关键帧、退化几何或缺失配对的模型会收到阻塞原因，而不是部分导出。
- **界面模式：**`swing` —— 插件通过框架动作与事件驱动的 Swing 导出预检窗口提供交互，并经对话框、通知与日志报告结果。

<!-- compatibility:begin -->
**Cubism Editor 版本支持（自动生成）：** 全部审核版本（5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05，共 21 个精确版本）.
完整功能（审核版本）：5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05。
完整矩阵: [compatibility matrix](../../compatibility/cubism/plugins_zh.md)
<!-- compatibility:end -->

## 安装与启用

此官方插件随 Turboism 捆绑发布，也可通过**插件市场**获取。在**插件管理**中启用、禁用或卸载已安装的插件。

## 使用方法

1. 在已评审的精确 Cubism 宿主上启用插件。
2. 可选地在 **插件设置 -> 受保护导出** 中，或直接在 Cubism 原生导出设置窗口内 **受保护导出** 复选框下方的 **编辑受保护导出设置...** 按钮中配置加固选项、显式贴图空隙水印（文字内容、颜色 `#RRGGBB`、透明度）以及不可见水印默认值（作者、分发对象、备注、载荷模板如 `%time%-%guid%` 或 `%author%-%time%`、可选密钥，以及是否勾选 **导出时弹窗临时填写本次分发水印**）。
3. 打开模型，在导出设置对话框中勾选 **受保护导出**；若启用了导出弹窗，先确认本次水印信息，随后等待流水线完成：副本绑定、源行为捕获、展平、混淆、后置加固/水印与校验。
4. 确认发布产物；流水线失败关闭时，阅读报告的阻塞/否决原因。
5. 需要核验运行档时，点击顶部菜单 **Turboism -> 检测受保护导出水印...**，任选导出的 `.moc3`、贴图 `.png` 或打包后的运行档 `.zip`，即可离线检测双通道水印并自动匹配本地水印台账。

## 功能能力

| Capability | Effect |
|---|---|
| `cubism.export.protected` | 将声明该能力的插件准入为唯一所有者，由其自身导出设置选项驱动运行时的受保护导出流水线。 |

## 权限

| 权限 | 作用域 | 申请原因 |
|---|---|---|
| `turboism.cubism.model.read` | `application` | 读取活动 Cubism 模型，用于受保护导出的预检与运行时编排的模型普查；绝不写回创作文档。 |
| `turboism.config.plugin.read` | `application` | 读取已保存的受保护导出加固与取证水印配置。 |
| `turboism.config.plugin.write` | `application` | 持久化用户配置的受保护导出加固与取证水印选项。 |
| `turboism.ui.settings.contribute` | `application` | 在插件设置中提供加固开关、变形器模式、保留白名单与水印配置界面。 |
| `turboism.action.register` | `application` | 注册只读的离线取证水印检测动作。 |
| `turboism.ui.menu.contribute` | `application` | 在 Turboism 顶部菜单中提供离线取证水印检测入口。 |
| `turboism.ui.file-chooser.request` | `application` | 提示用户选择要检测的 `.moc3`、`.png` 或 `.zip` 文件。 |
| `turboism.file.read` | `application` | 读取用户所选 `.moc3`、`.png` 或 `.zip` 文件以检测嵌入的不可见取证水印。 |
| `turboism.ui.dialog.contribute` | `application` | 展示离线取证水印检测结果对话框。 |

## 隐私与数据

插件在内存中读取活动模型，导出产物只写入你确认的任务专有输出位置。身份混淆在发布前作用于 staged 副本。发布成功后的水印元信息（不包含密钥）仅追加保存在本机插件私有数据目录（`watermark-ledger.jsonl`），绝不写入模型导出目录。任何模型内容、身份映射或诊断轨迹都不会离开本机；日志保存在本地 Turboism 日志目录。

## 状态与限制

- **状态：**预览。流水线仅在评审过的精确 Cubism 版本与符合条件的模型上准入，并对所有未准入输入失败关闭。
- 展平覆盖 Warp 与 Rotation 变形器；其他家族按准入记录原样透传或否决导出。
- 行为校验受确定性采样矩阵约束；未被观测的参数组合不在覆盖范围内。

## 故障排除

- **预检被拒：**宿主或模型未准入；查看报告的阻塞原因与精确版本准入记录。
- **行为不一致：**staged 产物与捕获的源行为出现分歧；产物会被丢弃，不会发布。
- **恢复失败与否决**会连同所处阶段一起记录；在失败点附近查看插件日志即可定位阶段。

## 更新日志

### 0.68.10

- 通过共享设置绑定暴露类型化配置键的默认值，使行内重置和页面重置控件可以恢复插件默认设置。
- 将插件内部重构为 `service/` 和 `ui/` 子包，并更新内置 `:plugins:shared:settings-binding` 辅助组件。

### 0.68.9

- 更新“安装与启用”一节，改为描述当前的随包发布与插件市场获取方式。

### 0.68.8

- 修复本地化 README 并使 Cubism 兼容性文档与自动生成的兼容性矩阵保持一致。

### 0.1.0

- 初始版本发布。

## 支持与许可证

| 项目 | 值 |
|---|---|
| 许可证 | Project License |
| 网站 | https://turboism.dev |
| 问题反馈 | https://github.com/turboism/Turboism/issues |

这是官方第一方插件。分发条款见项目 [EULA](https://github.com/turboism/Turboism/blob/main/EULA.md) 与仓库许可证。
