---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.mcp
version: 0.68.64
kind: feature
status: preview
delivery: store-candidate
category: integration
tags: mcp, automation, external-tools
turboismApi: "[0.70.20,)"
requiresCubism: true
interface: swing
---

# Turboism MCP 服务器

> **Turboism 官方插件** · **状态：预览**

在本地回环接口上运行令牌门控的 MCP Streamable HTTP 服务器；stdio 桥接器会自动携带令牌。

| 详情 | 值 |
|---|---|
| 版本 | `0.68.64` |
| 插件 ID | `dev.turboism.plugin.mcp` |
| 公开目录 | 248 个工具 · 27 个资源 · 2 个模板 · 11 个提示词 |
| 需要 Cubism | 是 |
| 接口 | `swing` |

## 功能概述

- 公开类型化、领域级的模型对象、参数、绑定、历史记录和 Editor 命令工具。
- 将活动文档、模型、工作区、Cubism Core 和经净化的运行时诊断公开为 JSON 资源，并将内置 Live2D 建模、进阶绑定、面部与头部精修、核心概念、Cubism 5 高级功能、动画制作与 Turboism 插件开发参考指南公开为 Markdown 资源。
- 为检查、诊断、编辑、恢复和有界的 Editor 自动化提供工作流提示词。
- 仅服务回环客户端，并强制实施来源、正文大小、协议、会话和速率限制。
- 通过运行时连接边界发布免凭据 stdio 启动描述符（当前 JVM 启动器、插件 classpath、桥接主类、状态目录），使 ACP 等捆绑消费方无需接触令牌即可将 Agent 挂接到预编译桥接。

## 要求与兼容性

- **SDK API 范围：** `[0.70.20,)`。
- **Cubism：** Turboism 当前仅接受下方兼容性说明中列出的经过审查的精确 Editor 构件。面向宿主的资源在其公开 SDK 能力不可用时会以关闭状态失败；它绝不会伪造空的成功结果。
- **传输：** 使用协议 `2025-11-25` 的 MCP Streamable HTTP，并为受支持的较早协议版本进行兼容性协商。
- **接口模式：** `swing`，提供本地 MCP 连接信息窗口。
- **插件依赖项：** 未声明。

<!-- compatibility:begin -->
**Cubism Editor 版本支持（自动生成）：** 全部审核版本（5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05，共 21 个精确版本）.
完整功能（审核版本）：5.3.05。
- Alpha 合成（混合模式） 仅 5.3.00–5.3.05（[Cubism 5.3.00 新增混合模式（RGB 与 Alpha 独立合成）](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/)）
- 可绘制对象 Alpha 合成写入 仅 5.3.00–5.3.05（[Cubism 5.3.00 新增混合模式（RGB 与 Alpha 独立合成）](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/)）
- 部件剪贴蒙版 ID 仅 5.3.00–5.3.05（[Cubism 5.3.00 新增部件离屏绘制（可设部件不透明度与剪贴蒙版）](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/)）
- 部件 Alpha 合成写入 仅 5.3.00–5.3.05（[Cubism 5.3.00 新增混合模式（RGB 与 Alpha 独立合成）](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/)）
- 部件剪贴蒙版写入 仅 5.3.00–5.3.05（[Cubism 5.3.00 新增部件离屏绘制（可设部件不透明度与剪贴蒙版）](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/)）
- 部件不透明度写入 仅 5.3.00–5.3.05（[Cubism 5.3.00 新增部件离屏绘制（可设部件不透明度与剪贴蒙版）](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/)）
- 自动摇动（摆锤） 不适用于 5.0.00–5.0.06（[Cubism 5.1.00 新增自动摇动（Auto Sway/Yure）生成](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-1/)）
- 自动摇动绑定 不适用于 5.0.00–5.0.06（[Cubism 5.1.00 新增自动摇动（Auto Sway/Yure）生成](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-1/)）
- 自动摇动配置 不适用于 5.0.00–5.0.06（[Cubism 5.1.00 新增自动摇动（Auto Sway/Yure）生成](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-1/)）
- 摇动变形配置 不适用于 5.0.00–5.0.06（[Cubism 5.1.00 新增自动摇动（Auto Sway/Yure）生成](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-1/)）
完整矩阵: [compatibility matrix](../../compatibility/cubism/plugins_zh.md)
<!-- compatibility:end -->

## 安装与启用

1. 通过 Turboism 的官方发布包、**插件市场**或**插件管理**安装并启用插件。
2. 打开 **Turboism → MCP 连接**。该窗口集中显示当前本地地址以及有界的进程内连接/请求历史。
3. 将 **stdio 客户端配置** 行复制到本地 MCP 客户端（推荐），将 HTTP **地址** 复制到直连 HTTP 客户端，或将 **给智能体的提示词** 复制给需要自行配置客户端的智能体。默认首选地址为 `http://127.0.0.1:43123/mcp`；若端口已被占用（例如同时运行多个 Cubism 实例），服务器会自动顺延至下一个空闲本地环回端口（可通过插件设置或 `-Dturboism.mcp.autoPortFallback=true|false`、`-Dturboism.mcp.maxPortProbeCount=64` 调整）。stdio 客户端无需感知令牌；直连 HTTP 客户端进行写操作工具调用或关闭会话时，必须携带 `Authorization: Bearer <令牌>`（即插件状态目录中 `mcp.token` 的内容）。
4. 排查连接时可保持窗口打开，并点击**刷新**读取最新历史记录。
5. 程序化本地使用者可读取每用户插件状态目录下的实例注册表 `instances/<instanceId>.json` 或受所有者权限保护的 `mcp-connection.json`。多实例并行时，`TurboismMcpBridge` 支持 `--list-instances`、`--instance <id|pid>`（`TURBOISM_MCP_INSTANCE`）、`--project <名称|路径|documentId>`（`TURBOISM_MCP_PROJECT`）与 `--endpoint <环回地址>`（`TURBOISM_MCP_ENDPOINT`），默认路由至最近活跃的存活实例。
6. 完成 `initialize`，保留 `MCP-Session-Id`，发送 `notifications/initialized`，并在后续请求中包含协商后的协议版本。

服务器只绑定回环接口，连接文件仍使用所有者权限保护。可见历史不会包含 MCP 会话 ID，并会在进程退出时丢弃。

## 使用方法

使用 **Turboism → MCP 连接** 中显示的配置连接本地客户端；经 stdio 桥接时无需额外认证配置。

### 常见编码智能体

**Claude Code**

```bash
claude mcp add --transport http turboism \
  http://127.0.0.1:43123/mcp
```

等价的 Claude Code JSON 配置：

```json
{
  "mcpServers": {
    "turboism": {
      "type": "http",
      "url": "http://127.0.0.1:43123/mcp"
    }
  }
}
```

**Visual Studio Code**

```json
{
  "servers": {
    "turboism": {
      "type": "http",
      "url": "http://127.0.0.1:43123/mcp"
    }
  }
}
```

**Codex CLI**

添加：

```toml
[mcp_servers.turboism]
url = "http://127.0.0.1:43123/mcp"
```

**Mistral Vibe CLI**

1. 打开 MCP 连接窗口并选择 **Mistral Vibe**。
2. 选择工具范围并复制 TOML 片段。
3. 将片段添加到 `~/.vibe/config.toml`，并替换已有的 `turboism` 服务器条目。
4. 在 `PATH` 包含 JDK 的环境中重启 Vibe。

stdio 桥接会在本地读取令牌，配置片段不包含凭据。
Turboism ACP 插件在启动 Vibe 时会自动挂载该桥接。

### 离线帮助与目录发现

插件启动时会在状态目录中 `TurboismMcpBridge.java` 同级位置原子发布 `help-catalog.json`。外部智能体可在未启动 Cubism、无需网络连接的情况下离线查询域、操作 Schema 与内置指南：

```bash
java <plugin-state-dir>/TurboismMcpBridge.java help domains --output json
java <plugin-state-dir>/TurboismMcpBridge.java help domain blend_shapes --output json
java <plugin-state-dir>/TurboismMcpBridge.java help operation turboism.blend_shapes.write --output json
java <plugin-state-dir>/TurboismMcpBridge.java help search "blend shape" --limit 10 --output json
java <plugin-state-dir>/TurboismMcpBridge.java help guide modeling-reference --section "Workflow" --output text
```

支持 `--output json|text`、`--scope read_only|modeling|animation|authoring|all`、`--type all|operation|guide`、`--domain <domain>`、`--limit <n>`、`--section <heading>`、`--start-line <n>`、`--end-line <n>`、`--state-dir <dir>` 与 `--catalog <path>` 参数；也可通过 `java -cp <mcp-plugin.jar> dev.turboism.plugin.mcp.support.McpHelpCli <子命令>` 直接读取插件 JAR 内置快照。

在线连接 `minimal` 或 `grouped` 工具形态时，同一套目录与搜索引擎会与 `turboism.catalog.call` 一并作为只读元发现工具暴露：

- `turboism.catalog.list_operations`：按作用域与关键词列出域与操作。
- `turboism.catalog.get_operation`：返回指定操作的完整 `inputSchema`、`outputSchema`、`scopes` 与 `relatedGuides`。
- `turboism.catalog.search`：跨操作与内置指南小节的多词加权检索并返回排序摘要。
- `turboism.catalog.get_guide_section`：列出内置指南、返回目录或按小节标题与可选 `startLine`/`endLine` 范围读取正文。

### 单次与批量命令行调用（`McpCallCli`）

插件启动时还会在同一状态目录（与 `TurboismMcpBridge.java` 和 `help-catalog.json` 同级）自动发布跨平台薄壳启动脚本（`turboism-mcp-call` 与 `turboism-mcp-call.cmd`）。终端 Coding Agent 与自动化脚本无需配置 MCP Host 即可直接单次或批量调用 MCP 工具，并在发包前通过本地 `McpJsonSchema` 完成参数校验，同时默认将 PNG/JPEG/WebP `ImageContent` 解码落盘至 `--out-dir`：

```bash
<plugin-state-dir>/turboism-mcp-call turboism.documents.read
<plugin-state-dir>/turboism-mcp-call turboism.render.pose --out-dir ./shots --width 512 --height 512
printf '{"tool":"turboism.documents.read","arguments":{}}\n' | <plugin-state-dir>/turboism-mcp-call --batch-stdin --out-dir ./shots
java -cp <mcp-plugin.jar> dev.turboism.plugin.mcp.support.McpCallCli turboism.documents.read --state-dir <plugin-state-dir>
```

支持 `--instance <id|pid>`、`--project <name|id|path>`、`--endpoint <url>`、`--state-dir <dir>`、`--body-json <json>`、`--stdin`、`--batch-stdin`、`--out-dir <dir>`、`--inline-images`、`--list-instances` 以及 Schema 驱动的 `--<param> <value>` 参数。退出码语义：`0` 成功、`1` 工具/业务错误、`2` 用法或 Schema 校验错误、`3` 连接或鉴权错误。

## 公开 MCP 目录

### 工具

| 工具 | 用途 |
|---|---|
| `turboism.model_objects.read` | 读取有界活动模型对象并返回带 CAS 版本的 `state`（`documentId`、`modelId`、`historyGeneration`、`historyRevision`）供受保护写入使用。 |
| `turboism.model_objects.write` | 带 `expectedState` CAS 校验地应用有序创建、重命名、重新设定父级和删除操作（`transactionEligible: true`；删除需 `confirmDelete: true`）。 |
| `turboism.parameters.write` | 带 `expectedState` CAS 校验地应用类型化参数值、创建、分组、原生 `labelColor` 及可选 `labelTextColor` 操作（`transactionEligible: true`）。 |
| `turboism.parameters.update_definition` | 带 `expectedState` CAS 校验更新已有参数定义（`transactionEligible: true`）。 |
| `turboism.parameters.structure.read` | 读取有界参数文件夹混合顺序、定义和显式 Combined 元数据。 |
| `turboism.documents.read` | 读取有界项目文档身份（包括空会话），不返回文件路径。 |
| `turboism.documents.activate` | 在 Cubism 5.3 中选择单视图模型标签页。 |
| `turboism.documents.close` | 仅关闭已存在文件且单视图的未修改活动模型。 |
| `turboism.documents.wait_ready` | 单次检查稳定的活动创作文档身份。 |
| `turboism.documents.set_reference` | 固定当前活动源模型并阻止对其执行 MCP 写入。 |
| `turboism.documents.clear_reference` | 释放当前会话的参考模型绑定。 |
| `turboism.reference.analyze` | 在不切换标签页的情况下读取已冻结的参考模型结构。 |
| `turboism.reference.match_parts` | 查找唯一精确匹配的部件名称并报告歧义。 |
| `turboism.reference.compare` | 将参考模型的名称和参数 ID 与当前活动模型进行比较。 |
| `turboism.reference.transfer_parameters` | 在目标模型中创建独立的普通参数定义。 |
| `turboism.reference.transfer_deformers` | 将曲面变形器网格或旋转变形器轴心拟合到单个目标部件。 |
| `turboism.reference.transfer_rigging` | 以 ADD 模式应用来自匹配原生模板的显式网格配对。 |
| `turboism.parameter_bindings.write` | 带 `expectedState` CAS 校验地应用类型化参数绑定操作和原生原子传输（`transactionEligible: true`）。 |
| `turboism.authoring.interpolation.read` | 读取 ArtMesh、ArtPath、WarpDeformer 与 RotationDeformer 的扩展参数插值配置。 |
| `turboism.authoring.interpolation.apply` | 向 ArtMesh、ArtPath、变形器和融合变形写入已验证的 `LINEAR`、`ELLIPSE` 与 `SNS_CURVE` 参数插值配置。 |
| `turboism.art_paths.read` | 读取 Cubism 5.1–5.3 ArtPath 元数据、控制点、曲线/画笔设置、剪贴蒙版与参数绑定。 |
| `turboism.art_paths.write` | 带 `expectedState` CAS 校验创建、重命名、编辑、更新几何/画笔或删除 Cubism 5.1–5.3 ArtPath（`transactionEligible: true`）。 |
| `turboism.drawables.read` | 读取活动 ArtMesh 的类型化 Drawable 元数据与 CAS `state`。 |
| `turboism.drawables.select` | 在活动模型中选中指定的 Drawable ID。 |
| `turboism.drawables.write` | 带 `expectedState` CAS 校验应用类型化 Drawable 写入（含 `create_hit_test`，`transactionEligible: true`）。 |
| `turboism.textures.psd.export` | 为现有原始图像启动授权的 PSD 导出。 |
| `turboism.textures.psd.status` | 查询异步 PSD 往返任务的保留状态。 |
| `turboism.textures.psd.replace` | 使用授权 PSD 句柄替换现有原始图像。 |
| `turboism.textures.psd.release` | 释放保留的 PSD 往返任务状态。 |
| `turboism.glues.read` | 列出或读取精确版本路由的 Glue 创作状态与顶点权重。 |
| `turboism.glues.write` | 应用一次带原生撤销能力的 Glue 修改（包括 `set_vertex_bindings`）。 |
| `turboism.textures.read` | 读取有数量上限的纹理库元数据和最新状态令牌。 |
| `turboism.textures.write` | 执行一次受状态校验保护、支持原生撤销的纹理库操作（含 `resize_texture_atlas`，`transactionEligible: true`）。 |
| `turboism.atlas.read` | 读取有界、会话保留的完整图集快照。 |
| `turboism.atlas.plan` | 在无写入的情况下生成确定性 shelf 布局计划、调用已注册的第三方打包算法（`ALGORITHM`）或修补摆放/页面（`EDIT`）。 |
| `turboism.atlas.apply` | 应用完整纹理图集布局（矩形或旋转/缩放多边形摆放），支持原生撤销（`transactionEligible: true`；事务内同步提交，独立调用时为异步任务）。 |
| `turboism.atlas.result` | 不访问宿主读取保留的图集任务结果。 |
| `turboism.atlas.cancel` | 请求在原生准入前取消。 |
| `turboism.atlas.window` | 检查实时纹理图集编辑器会话摘要、列出原生与第三方打包算法并选择活动自动布局算法。 |
| `turboism.export.moc.plan` | 检查导出设置与源元数据（Cubism 5.0.00–5.3.05，支持可选 `settings.targetFormat`、`settings.exportType`（`SDK`/`NIZIMA`）、`settings.nizimaModelName`、`settings.nizimaPreviewTextureScale`、`includePhysics`、`includeUserData`、`includeHitAreas`、`includePose`/`poseGroups`、`expressions` 与 `settings.includeArtMeshDisplayInfo`），在 `NIZIMA` 模式下校验已保存 `.cmo3` 可用性与统一双分辨率像素预算，并签发会话内不可变计划；不导出、不消费授权。 |
| `turboism.export.moc.execute` | 启动官方 MOC/Core 校验、ZIP 编码——默认 `SDK` 单包模式（`MOC_STATIC_PACKAGE`：PNG 与规范化原生 `model3.json`，含可选 `.cdi3.json`、`.physics3.json`、`.userdata3.json`、`.pose3.json`、`expressions/*.exp3.json` 与 `HitAreas`）或 `NIZIMA` 双分辨率三包模式（`MOC_NIZIMA_PACKAGE`：`export.zip`、`preview.zip`、`original.zip`、`export-fidelity-report.json` 与 `export-manifest.json`）——及授权原子落盘。 |
| `turboism.export.moc.result` | 零宿主访问核对保留的导出/文件结果与资产哈希。 |
| `turboism.export.moc.cancel` | 请求在文件写入准入前取消。 |
| `turboism.history.read` | 读取不可变的原生撤销历史快照。 |
| `turboism.history.undo` | 使用世代、修订版本及可选条目标识执行受保护的撤销。 |
| `turboism.history.redo` | 使用世代、修订版本及可选条目标识执行受保护的重做。 |
| `turboism.transaction.execute` | 将符合条件的读取和可撤销写入组合为一个创作事务。 |
| `turboism.transaction.read_batch` | 在单次 UI 线程快照中原子执行最多 32 个符合条件的只读工具，支持向后 `$ref` 引用与一致状态校验。 |
| `turboism.draft.create` | 打开一个固定到当前文档/模型/历史修订版本的会话独占暂存草稿，不修改模型。 |
| `turboism.draft.stage` | 校验并将有序的可入事务步骤暂存到已打开的草稿中，递增单调 `draftSequence`。 |
| `turboism.draft.preview` | 计算已暂存草稿的非破坏性候选差异（参数、模型对象、快照与目标摘要）以及过期状态。 |
| `turboism.draft.publish` | 重新核对固定的文档/模型/历史状态，并在单次原生 Undo 创作事务中原子提交全部暂存步骤（过期时以 `STALE_STATE` 拒绝）。 |
| `turboism.draft.cancel` | 丢弃已打开的草稿并释放会话本地暂存状态，不触碰 Cubism Undo 历史。 |
| `turboism.authoring.meshes.read` | 分页读取不可变 ArtMesh 源几何、GUID 轴/单元/形状与 Morph 身份。 |
| `turboism.authoring.warps.read` | 读取 Warp 存储控制网格及完整 GUID 轴/单元/形状与控制点。 |
| `turboism.authoring.rotations.read` | 读取 Rotation 基准角、每个存储形状及完整 GUID 轴/单元。 |
| `turboism.render.state` | 读取活动文档、历史、姿态绑定和渲染预算，不调用渲染器。 |
| `turboism.render.capture` | 按状态绑定捕获原生模型 PNG 并返回类型化 MCP 图像内容。 |
| `turboism.render.pose_grid` | 在独立的不可变快照上渲染最多 9 个显式姿态，不修改实时参数也不产生 Undo 记录。 |
| `turboism.render.interpolation` | 使用带标签 PNG 拼图、单张 PNG 或 GIF 预览检查关键区间、参数矩阵与路径。 |
| `turboism.authoring.masks.read` | 读取含源 GUID 的有界 ArtMesh 或 Cubism 5.3 Part（`kind: "art_mesh" \| "part"`）剪贴蒙版依赖快照。 |
| `turboism.authoring.masks.write` | 在一个 SDK 事务中条件替换 ArtMesh 或 Cubism 5.3 Part 的剪贴蒙版列表与 `replacements[].inverted`。 |
| `turboism.authoring.mirror.warp` | 沿显式轴镜像曲面变形器几何，不修改已存储的模型状态。 |
| `turboism.authoring.mirror.inspect` | 检查活动模型对象的对称镜像配对与对应诊断信息。 |
| `turboism.authoring.mirror.apply` | 向曲面变形器及配对对象应用已验证的对称镜像更新。 |
| `turboism.authoring.mirror.art_mesh.read` | 读取 ArtMesh 镜像对应候选与对称元数据。 |
| `turboism.authoring.mirror.art_mesh.control` | 在配对顶点间应用有界 ArtMesh 镜像对称控制。 |
| `turboism.authoring.deform_paths.inspect` | 检查 ArtMesh 或曲面变形器上的原生变形路径曲线与控制点（支持可选 `coordinates` 查看关键形曲线）。 |
| `turboism.authoring.deform_paths.apply` | 在创作事务内创建、更新、变形或删除 ArtMesh 或曲面变形器上的原生变形路径（`transactionEligible: true`）。 |
| `turboism.authoring.properties.read` | 读取源可见性、锁定、剔除、颜色、Cubism 5.3 `alphaComposition` 与 Part 合成属性（`maskIds`、`defaultOrder`、`shortName`、`editColor`、`sketch`）、原生 `labelColor` 及可选 `labelTextColor`。 |
| `turboism.authoring.properties.write` | 批量更新最多 64 个对象的源属性（含 Cubism 5.3 `alphaComposition` 与 Part 属性）、原生 `labelColor` 及可选调色板 `labelTextColor`。 |
| `turboism.files.request_grant` | 异步请求用户选择的会话文件授权（支持 `bundleScoped: true` 用于多文件嵌入式导出）。 |
| `turboism.files.grant_status` | 轮询授权状态，不等待原生文件选择器。 |
| `turboism.files.revoke_grant` | 撤销授权并丢弃任何迟到的原生授权句柄。 |
| `turboism.documents.open` | 使用一次性 READ 授权打开 `.cmo3`、`.can3` 或 `.psd` 文件。 |
| `turboism.documents.import_psd` | 将已授权 PSD 导入为新的建模文档（可选 `blendModePolicy`：默认 `FOLLOW_TARGET_VERSION`，或在 Cubism `5.3.01+` 上使用 `FORCE_5_2_EARLIER`；可选 `previewReductionRatio`：`1`、`2`、`4` 或 `8`）。 |
| `turboism.documents.reimport_psd` | 在原生 Undo 保护下将已授权 PSD 重新导入活动建模文档（`REPLACE_RAW_IMAGES` 或 `ADD_AS_NEW_LAYERED_IMAGE`；可选 `blendModePolicy`：`FOLLOW_TARGET_VERSION`，或 `ADD_AS_NEW_LAYERED_IMAGE` 在 Cubism `5.3.01+` 上使用 `FORCE_5_2_EARLIER`）。 |
| `turboism.documents.save` | 带 CAS 校验原地保存预期的活动模型。 |
| `turboism.documents.save_as` | 将预期的活动模型另存到用户授权的目标（`REJECT_EXISTING` 或 `REPLACE_EXISTING`）。 |
| `turboism.documents.csv_import_model_ids` | 通过授权 READ 句柄从 CSV 导入模型对象 ID。 |
| `turboism.documents.csv_import_parameters` | 通过授权 READ 句柄从 CSV 导入参数定义。 |
| `turboism.documents.csv_export_model_ids` | 通过授权 WRITE 句柄将模型对象 ID 导出为 CSV。 |
| `turboism.documents.csv_export_parameters` | 通过授权 WRITE 句柄将参数定义导出为 CSV。 |
| `turboism.documents.import_scene_from_animation` | 通过授权 `READ` 句柄从 `.can3` 动画文件导入场景（可选 `sceneNames`、`sceneGuids`、`tagSuffix`、`openImportedScenes`），并在单个动画文档 Undo 组内完成。 |
| `turboism.documents.export_as_template` | 通过授权 WRITE 句柄将活动模型导出为 `.cmo3` 模板。 |
| `turboism.documents.export_embedded_model` | 通过包范围 WRITE 授权和类型化导出选项导出嵌入式 MOC3 模型产物。 |
| `turboism.documents.export_motion` | 通过授权 WRITE 句柄和类型化导出选项导出 `.motion3.json` 动作文件。 |
| `turboism.documents.import_motion` | 通过授权 READ 句柄和类型化导入选项将 `.motion3.json` 或旧版 `.mtn` 动作文件导入 Live2D 模型轨道。 |
| `turboism.documents.export_physics_settings` | 通过授权 WRITE 句柄导出 `.physics3.json` 物理设置（支持可选 `ignorePhysicsFps`）。 |
| `turboism.documents.export_model_as_png` | 通过授权 WRITE 句柄将当前模型导出为 PNG 图像（需 `widthPixels`、`heightPixels`，支持可选 `backgroundColor`）。 |
| `turboism.documents.export_model_as_psd` | 通过授权 WRITE 句柄将当前模型导出为分层 PSD 图像（需 `widthPixels`、`heightPixels`，支持可选 `backgroundColor`）。 |
| `turboism.documents.apply_modeling_template` | 通过授权 READ 句柄应用 `.cmo3` 建模模板。 |
| `turboism.documents.replace_model` | 通过授权 READ 句柄替换动画轨道中的模型引用。 |
| `turboism.documents.replace_model_resource` | 通过授权 READ 句柄替换模型资源。 |
| `turboism.documents.inspect_part_package` | 通过授权 READ 句柄检查 `.cmp3` Cubism 部件包的头部与元数据，不修改活动模型。 |
| `turboism.documents.export_part_package` | 通过授权 WRITE 句柄将选定模型部件导出为可复用的 `.cmp3` 部件包。 |
| `turboism.documents.import_part_package` | 通过授权 READ 句柄将 `.cmp3` Cubism 部件包导入活动建模文档。 |
| `turboism.documents.file_result` | 不等待 UI，读取保留的原生文件命令结果。 |
| `turboism.capabilities.read` | 读取操作效果、版本支持、事务资格和 SDK 覆盖账本。 |
| `turboism.editor_commands.execute` | 执行可发现的直接与已验证类型化非文件 Editor 命令（如 `canvas_settings`、`external_app_settings`、`grid_settings`、`resize_model`、`modeling_reflection`、`new_animation` 及已验证的 Wave 1/2 建模与动画命令，动态列于 `turboism://host/editor-commands`）。 |
| `turboism.physics.presets` | 列出、编辑、应用和重置物理预设，并导入或导出预设 XML。 |
| `turboism.physics.simulate` | 模拟物理扫描、执行 60Hz 瞬态与释放响应审计（`audit_transient`、`audit_release_response`）、校准输出倍率并交换 `.physics3.json`。 |
| `turboism.physics.window` | 控制物理模拟器窗口、光标追踪、播放列表与场景分组。 |
| `turboism.animation.read` | 在 Cubism 5.0.00–5.3.05 中读取活动 `.can3` 动画场景、轨道、属性、关键帧、标记与用户数据事件。 |
| `turboism.animation.scene.write` | 修改动画场景与轨道，包括 `addTrack`、`addChildTrack`、`setTrackUserDataEvent` 与 `removeTrackUserDataEvent`。 |
| `turboism.animation.keyframe.write` | 编辑动画关键帧、曲线类型、贝塞尔手柄以及 `setAttributeProperties`（`active`/`editable`）。 |
| `turboism.animation.playback` | 在 Cubism 5.0.00–5.3.05 中控制动画时间轴播放头、播放状态与预览范围。 |
| `turboism.animation.bake` | 运行原生动画烘焙工作流：`mode: "evaluated"`（默认，5.2.00–5.3.05）用于单属性求值曲线烘焙，或 `mode: "physics"`（5.0.00–5.3.05）用于无弹窗多输出物理转动画烘焙（含双循环稳定化、`OPTIMAL_CURVE`/`EVERY_FRAME` 拟合、`ParamBreath` 排除、可选 `_COPY` 场景备份与单次原生 Undo）。 |
| `turboism.animation.form.read` | 读取 Live2D 模型动画轨道上的形状动画对象轨道与关键帧（`GLOBAL` / `LOCAL` 作用域）。 |
| `turboism.animation.form.write` | 在 Live2D 模型动画轨道上创建、更新或移除形状动画关键帧，支持原生 Undo。 |
| `turboism.animation.frame.evaluate` | 基于不可变快照离线求值动画时间轴帧（参数、部件不透明度、可选形状动画、无副作用 `onlyTrackGuids` / `excludeTrackGuids` 轨道过滤与嵌套场景轨道）并可选通过软件光栅化渲染 PNG，不修改实时播放头、`soloSwitch`、模型参数或 Undo 历史（Cubism 5.0.00–5.3.05）。 |
| `turboism.animation.frame.trace` | 基于不可变快照离线追踪指定帧上的有序通道写入与覆盖原因（`applied`、`overridden`、`muted`、`hidden`、`filtered_out`、`zero_weight`、`inactive_attribute`、`out_of_range`、`unsupported_dynamic_effect`），对编辑器无任何实时副作用（Cubism 5.0.00–5.3.05）。 |
| `turboism.effect_parameter_groups.read` | 在 Cubism 5.0.00–5.3.05 中读取眼部闪烁与口型同步效果参数组。 |
| `turboism.effect_parameter_groups.apply` | 带 CAS 校验与原生 Undo 替换眼部闪烁与口型同步效果参数组。 |
| `turboism.motion_sync.read` | 在 Cubism 5.0.00–5.3.05 中读取活动模型的 MotionSync 设置。 |
| `turboism.motion_sync.apply` | 替换 MotionSync 设置或通过授权音频句柄执行无弹窗 WAV MotionSync 烘焙。 |
| `turboism.rotate_3d.read` | 在 Cubism 5.1.00–5.3.05 中读取原生 3D 旋转表现（`CRotate3DExtension`）绑定并返回最新 CAS 状态令牌。 |
| `turboism.rotate_3d.apply` | 带 `expectedState` CAS 校验与独立原生 Undo 在变形器、ArtMesh 或 ArtPath 上应用或移除 3D 旋转绑定（`5.1.00–5.3.05`）。 |
| `turboism.parameter_controller.read` | 读取活动模型轨道上的 Cubism 5.2.00–5.3.05 动画参数控制器，可选导出 `.paramctrl3.json`，并通过 `previewCacheFrame` 或 `previewCacheRange` 查询无损 `PreviewSceneCache` 预览缓存状态。 |
| `turboism.parameter_controller.apply` | 带 `expectedState` CAS 校验与独立原生 Undo 创建、更新、移除或导入 `.paramctrl3.json` 参数控制器，执行永久无头烘焙 `bake`（支持 `headControllerGuids` 过滤；`preview_bake` 为永久烘焙的弃用兼容别名），或管理无损 `PreviewSceneCache` 预览缓存（`refresh_preview_cache`、`clear_preview_cache`）（`5.2.00–5.3.05`）。 |
| `turboism.auto_face.status` | 在 Cubism 5.0.00–5.3.05 中离线检查本地面部动作自动生成 ONNX 模型就绪状态，返回 7 区域动作滑杆状态（`motionSliders`）及最新 CAS 状态令牌。 |
| `turboism.auto_face.apply` | 在验证本地 ONNX 模型后，于独立原生 Undo 内无头生成面部变形器（支持按部件网格分割覆写 `divisionOverrides`）、生成 XY/四角面部动作关键形或调整 7 区域动作滑杆（`adjust_motion_sliders`）（`5.0.00–5.3.05`）。 |
| `turboism.export.animation.plan` | 在 Cubism 5.0.00–5.3.05 中规划与 `RuntimeAnimationExporter` 对齐的有界 `.motion3.json` 和 `.userdata3.json` 导出。 |
| `turboism.export.animation.execute` | 将已规划的动画导出执行到授权的 WRITE 句柄。 |
| `turboism.export.animation.result` | 不读取宿主地查询保留的动画导出结果与产物哈希。 |
| `turboism.export.animation.cancel` | 在文件写入准入前请求协作式取消。 |
| `turboism.export.media.plan` | 在不写入文件的情况下规划授权的场景媒体导出（`VIDEO`、`ANIMATED_GIF` 或 `PNG_SEQUENCE`）。 |
| `turboism.export.media.execute` | 异步执行已规划的场景媒体导出（`PNG_SEQUENCE` 需 `bundleScoped: true` WRITE 授权；`VIDEO` 通过 `ffmpeg` 在非 EDT 线程编码，并在 `includeAudio: true` 时混音未静音活动音频轨道）。 |
| `turboism.export.media.result` | 不读取宿主地查询保留的场景媒体导出结果。 |
| `turboism.export.media.cancel` | 在写入准入前请求协作式取消场景媒体导出。 |
| `turboism.export.collected.plan` | 在不写入文件的情况下规划运行时收集导出包（`.moc3`、纹理、动作、表情、姿态、物理与 `model3.json`）。 |
| `turboism.export.collected.execute` | 通过授权的包范围 WRITE 句柄异步执行已规划的运行时收集导出包。 |
| `turboism.export.collected.result` | 不读取宿主地查询保留的运行时收集导出结果与产物哈希。 |
| `turboism.export.collected.cancel` | 在文件写入准入前请求协作式取消运行时收集导出。 |
| `turboism.export.preflight` | 执行零副作用的多阶段 Cubism 运行时导出预检（覆盖 `moc3`、纹理、`motion3`、`exp3`、`pose3`、`userdata3`、`fade`、`cdi3`、`model3` 与 `physics3`）。 |
| `turboism.templates.list` | 列出宿主库中可用的本地与官方 Cubism 模型模板（需 Cubism `5.1.00+`）。 |
| `turboism.templates.create` | 无弹窗将当前建模文档保存为本地 Cubism 模型模板（需 Cubism `5.1.00+`）。 |
| `turboism.templates.import` | 通过用户授权的 `.cmo3` 文件句柄导入到本地模型模板库（需 Cubism `5.1.00+`）。 |
| `turboism.templates.delete` | 按 `templateId` 删除本地用户模型模板；官方模板只读（需 Cubism `5.1.00+`）。 |
| `turboism.templates.preview` | 预览模板的 ArtMesh、变形器与参数并计算与当前模型的原生自动配对，不修改模型（需 Cubism `5.1.00+`）。 |
| `turboism.templates.apply` | 在独立原生 Undo 组中将 Cubism 模型模板应用到当前建模文档（需 Cubism `5.1.00+`）。 |
| `turboism.external_app.read` | 读取 Cubism `5.1.00+` 外部应用 WebSocket 服务器状态、活动会话与已授权客户端摘要（令牌脱敏）。 |
| `turboism.external_app.write` | 启停或重启 Cubism `5.1.00+` 外部应用 WebSocket 服务器并管理客户端授权条目（`set_auth`、`revoke_auth`、`save_auth`、`clear_old_auth`、`reset_auth`）。 |
| `turboism.modeling.solo.read` | 读取当前 Cubism 建模视图的独显（Solo）状态、目标对象 ID、遮罩颜色、临时锁定摘要及 Cubism `5.3.00+` 显示控制开关（`applyOpacity`、`applyColor`）。 |
| `turboism.modeling.solo.write` | 在 Swing EDT 上更新当前 Cubism 建模视图的独显（Solo）状态、目标对象 ID、遮罩颜色及 Cubism `5.3.00+` 显示控制开关，不修改模型文件或撤销历史。 |
| `turboism.plugins.list` | 列出已安装插件的运行状态、活动世代、`hotReloadSafe` 标志及路径脱敏的诊断信息。 |
| `turboism.plugins.details` | 读取指定 `pluginId` 的完整元数据、权限、能力、依赖及脱敏诊断。 |
| `turboism.plugins.dev_contract` | 返回机器可读的宿主插件开发契约（SDK/宿主版本、权限 ID、服务类型、热重载前置条件）。 |
| `turboism.plugins.inspect_package` | 通过 `turboism.files.request_grant` 签发的 `READ` `grantId` 执行零执行离线 JAR/ZIP 包预检（不落盘解压）。 |
| `turboism.plugins.hot_reload` | 对用户授权的 `.jar`/`.zip` 包执行受控热重载（`EXTERNAL_SIDE_EFFECT`，需 Bearer 且只读模式禁止，拒绝核心/自身/不安全插件）。 |
| `turboism.plugins.set_enabled` | 在运行时切换非核心、非自身插件的启用状态（`EXTERNAL_SIDE_EFFECT`，需 Bearer 且只读模式禁止）。 |
| `turboism.ow.hit_areas` | 在 OWViewer 中列出、检查、创建、重命名、重绑与删除绑定到模型 Drawable ID 的原生 HitArea 条目。 |
| `turboism.ow.motions` | 在 OWViewer 中管理、导入（经文件授权）、分组、配置淡入淡出/循环/音频设置、删除与预览 `.motion3.json` 动作及 UserData 事件。 |
| `turboism.ow.user_data` | 在 OWViewer 中列出已加载的 `.userdata3.json` 条目、经授权导入或卸载 UserData。 |
| `turboism.ow.model_settings` | 在 OWViewer 中查询能力、读写模型/部件与纹理设置并单步评估实时物理。 |
| `turboism.ow.preview` | 查询预览能力并控制 OWViewer 相机缩放、取景、居中、鼠标重置、背景色、半透明模式与目标 FPS。 |
| `turboism.ow.project` | 查询与更新 `OWData_Project` 状态，并执行无弹窗 `save_project` 或经授权 `save_project_as`。 |
| `turboism.ow.diagnostics` | 查询诊断能力并从 OWViewer 读取模型统计信息与 Cubism `5.3.00+` 渲染顺序快照。 |
| `turboism.expression_pose.expressions` | 在活动 Cubism Original Workflow 项目中列出、读取、创建、导入、更新、保存、授权另存与删除原生 `.exp3.json` 表情。 |
| `turboism.expression_pose.pose` | 在活动 Cubism Original Workflow 项目中读取、创建、导入、更新、保存、授权另存与删除原生 `.pose3.json` 配置。 |
| `turboism.expression_pose.window` | 读取、打开和关闭 OWViewer，通过授权文件句柄打开或保存 `.model3.json` 项目并触发实时表情/姿态预览。 |
| `turboism.animation.keyframe.batch_write` | 在单次原生 Undo 中跨轨道批量写入动画关键帧、曲线更新与属性编辑。 |
| `turboism.animation.selection.retime` | 在单次原生 Undo 中围绕 `EARLIEST` 或 `LATEST` 锚点对跨轨道显式关键帧选区、场景标记与用户数据事件执行局部仿射重定时，支持 `dryRun` 预检。 |
| `turboism.animation.keyframe.paste` | 在单次原生 Undo 中按时间偏移粘贴带入向贝塞尔曲线段或缓动预设的关键帧，按策略自动创建或激活缺失参数轨道，支持 `dryRun` 预检。 |
| `turboism.animation.loop.phase_offset` | 在单次原生 Undo 中通过解析 de Casteljau 贝塞尔分割对 `[loopStartFrame, loopEndFrame]` 内的循环动画曲线执行巡回相位偏移并支持多属性级联延迟，支持 `dryRun` 预检。 |
| `turboism.animation.effects.read` | 读取 `.can3` 场景上活动的动画轨道效果（眼部闪烁、口型同步与 MotionSync 播放绑定）。 |
| `turboism.animation.effects.write` | 带原生 Undo 更新 `.can3` 场景的动画轨道效果设置。 |
| `turboism.animation.bookmark.read` | 读取活动 `.can3` 动画场景上的时间轴书签与标记。 |
| `turboism.animation.bookmark.write` | 带原生 Undo 在活动 `.can3` 动画场景上创建、更新或删除时间轴书签。 |
| `turboism.animation.template.read` | 读取活动 `.can3` 场景可用的动画模板与轨道映射元数据。 |
| `turboism.animation.template.apply` | 带原生 Undo 将动画模板应用到活动 `.can3` 场景。 |
| `turboism.animation.resource.read` | 读取活动 `.can3` 文档中的动画资源树条目（模型、音频、图像与引用）。 |
| `turboism.animation.resource.write` | 带原生 Undo 更新或整理活动 `.can3` 文档中的动画资源条目。 |
| `turboism.physics.read` | 读取活动 Cubism 物理设置、摆锤顶点、输入与输出倍率。 |
| `turboism.physics.apply` | 在单次原生写入中维护 Cubism 物理分组（`upsert`、`replace`、`delete`、`duplicate`、`reorder`、`set_enabled`、`separate_groups`、`clean_invalid`、`reset_fps`、`reset_parameters`）。 |
| `turboism.motion_sync.presets` | 列出、读取、应用与管理原生 Cubism MotionSync 预设。 |
| `turboism.motion_sync.io` | 通过用户授权的文件句柄导入与导出 `.motionsync3.json` 配置。 |
| `turboism.motion_sync.ow_preview` | 在 OWViewer 中控制实时 MotionSync 预览播放与诊断。 |
| `turboism.motion_sync.analyze_headless` | 查询原生 CRI MotionSync 引擎信息，并在不打开 OWViewer 的情况下从 WAV 文件授权或单声道 PCM 采样在非 EDT 线程执行无状态无头音频分析。 |
| `turboism.auto_yure.read` | 读取原生 Cubism 自动摇动（`AutoYure`）绑定与变形配置（Cubism `5.1.00+`）。 |
| `turboism.auto_yure.apply` | 带 `expectedState` CAS 校验与独立原生 Undo 应用或移除原生 Cubism 自动摇动（`AutoYure`）绑定（Cubism `5.1.00+`）。 |
| `turboism.deformer.auto_create` | 在单次原生 Undo 步骤中按选定或指定子对象尺寸自动创建曲面或旋转变形器。 |
| `turboism.deformer.smart_expand` | 带原生 Undo 扩展曲面变形器边界以包裹其子 ArtMesh 和变形器。 |
| `turboism.deformer.reshape` | 带原生 Undo 重塑曲面变形器的贝塞尔/转换分割网格并保持子对象形变。 |
| `turboism.deformer.original_shape` | 带原生 Undo 重置或恢复变形器的原始未变形形态。 |
| `turboism.deformer.add_rotation_parameter` | 带原生 Undo 为旋转变形器创建并绑定旋转参数。 |
| `turboism.rig.rotation_chain.solve_preview` | 以零 Undo 污染的试运行模式求解 2D 旋转变形器链的 IK（1 骨/2 骨）或父级优先 FK 姿态，并返回求解后的角度、画布坐标与残差。 |
| `turboism.rig.rotation_chain.apply_pose` | 在单个原生 Undo 分组（或加入外层事务/草稿）中原子应用 2D 旋转变形器链的 IK/FK 姿态，并支持可选的 CAS 快照校验。 |
| `turboism.deformer.validate_containment` | 检查子 ArtMesh 和变形器是否完全位于其父级曲面变形器边界之内。 |
| `turboism.deformer.delete_and_reflect` | 在单次原生 Undo 步骤中删除变形器并将其当前形变反映到子对象上。 |
| `turboism.draft.reset_from_baseline` | 将已打开的会话独占草稿的所有暂存步骤清空或原子替换回其固定的 `baseState`，不修改 Cubism 状态或 Undo 历史。 |
| `turboism.authoring.aliases.read` | 从创作快照读取已存储的 ArtMesh/变形器别名条目。 |
| `turboism.authoring.art_paths.read` | 从创作快照读取已存储的 ArtPath 几何与关键形。 |
| `turboism.authoring.glues.read` | 从创作快照读取已存储的 Glue 条目与顶点绑定。 |
| `turboism.authoring.parts.read` | 从创作快照读取已存储的 Part 层级与属性。 |
| `turboism.authoring.spatial_summary.read` | 返回有界的活动模型空间边界与对象计数，支持可选 `partIds` 与 `nameContains` 过滤。 |
| `turboism.authoring.blend_shapes.read` | 从创作快照读取融合变形参数定义、权重与存储形状。 |
| `turboism.authoring.blend_shapes.apply` | 带原生 Undo 应用类型化融合变形参数权重与形状更新。 |
| `turboism.authoring.head3d.load` | 通过一次性 READ 授权将用户批准的 `.glb` 或 `.obj` 3D 头部参考网格加载到当前 MCP 会话。 |
| `turboism.authoring.intent.compile` | 将声明式 `axis` 或 `physics` 创作意图只读编译为经 Schema 校验的标准事务 `steps`，支持可选 `expectedState` 校验且不修改模型或 Undo 历史。 |
| `turboism.authoring.intent.apply` | 在单个命名 Undo 事务内编译并原子应用声明式 `axis` 或 `physics` 创作意图，支持 `expectedState` CAS 校验与 `geometrySafety`（`enforce` 或 `warn_only`）几何安全门禁。 |
| `turboism.authoring.keyforms.manage` | 带原生 Undo 在 ArtMesh、曲面变形器和旋转变形器上添加、移除、复制、反转或规范化普通关键形条目。 |
| `turboism.authoring.masks.import_psd` | 预览（`dryRun: true`）或带原生 Undo 从授权 PSD 将剪贴蒙版关系导入活动模型。 |
| `turboism.authoring.meshes.inspect_texture` | 返回 ArtMesh 的裁剪 PNG 纹理（可选线框叠加）、坐标仿射矩阵与 Alpha 轮廓。 |
| `turboism.authoring.meshes.inspect_silhouette` | 检查一个或多个 ArtMesh 轮廓与固有几何，用于声明式布线。 |
| `turboism.authoring.meshes.apply_declarative` | 在单次原生 Undo 步骤中将声明式语义 ArtMesh 拓扑应用到单个网格、选区、批次或全部网格。 |
| `turboism.authoring.meshes.replace_geometry` | 在单次原生 Undo 步骤中替换现有 ArtMesh 的顶点位置、UV 与三角形拓扑。 |
| `turboism.authoring.meshes.auto_mesh` | 批量运行 Cubism 原生纹理轮廓自动生成网格工具或已注册的 AutoMesh 算法。 |
| `turboism.authoring.meshes.resize_with_scale` | 在单次原生 Undo 步骤中围绕锚点缩放 ArtMesh 的源几何与所有存储关键形。 |
| `turboism.authoring.meshes.shift_draw_orders` | 跨指定网格、部件或全部 ArtMesh 批量偏移绘制顺序（相对增量或绝对值，钳制到 `[0, 1000]`）。 |
| `turboism.authoring.meshes.topology_op` | 无需 UI 选中即可按目标执行 ArtMesh 拓扑操作（`fit_contour`、`auto_connect` 或 `reset`）。 |
| `turboism.authoring.meshes.get_extensions` | 读取 ArtMesh 扩展（平滑细分设置、网格拓扑锁状态与持久化的自动网格选项）。 |
| `turboism.authoring.meshes.set_smoothing` | 在单次原生 Undo 步骤中更新 ArtMesh 的 `CSubdivisionExtension` 平滑设置（`enabled`、`divisions`、`useEdgeRefine`）。 |
| `turboism.authoring.meshes.set_mesh_lock` | 在单次原生 Undo 步骤中独立于对象级锁定更新 `CEditableMeshExtension` 网格拓扑锁定状态。 |
| `turboism.authoring.meshes.set_auto_mesh_options` | 在单次原生 Undo 步骤中向 ArtMesh 持久化 `MeshGenerateSetting` 自动网格选项而不触发 `updateMesh`。 |
| `turboism.authoring.meshes.list_auto_mesh_presets` | 列出内置默认与用户保存的原生 Cubism `MeshGeneratePreset` 条目。 |
| `turboism.authoring.meshes.apply_auto_mesh_preset` | 在单次原生 Undo 步骤中将命名原生 `MeshGeneratePreset` 应用到 ArtMesh 持久化的 `MeshGenerateSetting`。 |
| `turboism.authoring.meshes.algorithms_inspect` | 列出 `AutoMeshAlgorithmRegistry` 中已注册的 AutoMesh 算法及其参数、预设与当前选定项。 |
| `turboism.authoring.meshes.algorithms_configure` | 在会话中选择已注册的 AutoMesh 算法、选择预设或更新算法参数值。 |
| `turboism.authoring.meshes.edit_snapshot` | 读取显式 `artMeshId` 的点边拓扑或分页的 `vertices`/`triangles`/`outline` 分段及乐观并发 `state` 令牌，或在省略 `artMeshId` 时读取活动 `MeshEditService` 会话。 |
| `turboism.authoring.meshes.edit_points_edges` | 带原生 Undo 向 ArtMesh 或活动网格编辑会话应用 `add_points`、`move_points`、`delete_points`、`add_edges` 或 `delete_edges`。 |
| `turboism.authoring.meshes.topology_edit` | 在单次原生 Undo 事务中对 ArtMesh 应用保绑定局部网格拓扑编辑（`knife`、`subdivide`、`merge`、`connect`、`delete_with_fill`、`local_retriangulate`），支持乐观并发 `expectedState`、`dryRun` 预览、跨静息/普通/形态关键形的凸性校验及 Glue 绑定迁移。 |
| `turboism.authoring.skinning.inspect` | 列出用于蒙皮工作流的 ArtMesh 身份、父级优先的相连旋转变形器链候选与现有 Glue 身份。 |
| `turboism.authoring.skinning.apply` | 带原生 Undo 沿相连旋转变形器链对单个 ArtMesh 应用原生蒙皮。 |
| `turboism.authoring.skinning.apply_from_deform_path` | 带原生 Undo 根据 ArtMesh 变形路径生成旋转变形器链并应用原生蒙皮。 |
| `turboism.authoring.skinning.apply_multi` | 在单次原生 Undo 步骤中对共享相连旋转变形器链的多个 ArtMesh 应用原生蒙皮。 |
| `turboism.authoring.skinning.transfer_weights.preview` | 以只读方式预览跨 ArtMesh 的 Glue 蒙皮权重传递（支持 INTERPOLATE、NEAREST 与 TOPOLOGY），不写入模型或 Undo 历史。 |
| `turboism.authoring.skinning.transfer_weights.apply` | 在校验 `expectedState` 后于单次原生 Undo 组内将源 ArtMesh 的 Glue 蒙皮权重传递到目标 ArtMesh。 |
| `turboism.authoring.skinning.cleanup_weights` | 裁剪 ArtMesh 上的低权重与超限 Glue 影响并确定性归一化剩余权重，支持 `dryRun` 只读预览。 |
| `turboism.render.art_mesh` | 渲染单个 ArtMesh 的隔离只读视觉检查 PNG（支持可选线框与 UV/边界叠加层）。 |
| `turboism.render.texture_atlas` | 渲染带网格 UV 轮廓与标签的纹理图集页面只读视觉检查 PNG。 |
| `turboism.render.deformer` | 渲染当前姿态下变形器子树及其网格/轴心叠加层的只读视觉检查 PNG。 |
| `turboism.render.inspect` | 渲染活动模型的只读诊断合成 PNG（支持可选包围框、轴心与标签）。 |
| `turboism.render.compare` | 在精确配准校验下对比同一会话中保留的两张渲染捕获，输出 RGB/Alpha/区域差异统计与可选差异高亮 PNG。 |
| `turboism.render.release_capture` | 释放当前 MCP 会话捕获存储中的一个、多个或全部已保留捕获。 |
| `turboism.render.pick` | 在显式画布坐标点或矩形区域（支持可选离线姿态参数覆盖）上对可见 ArtMesh 和变形器执行命中测试，不修改选区、参数或撤销历史。 |
| `turboism.validation.check` | 无需预先获取快照令牌，直接对最多 64 个活动模型对象执行曲面雅可比折叠检查、ArtMesh 拓扑/重叠检查与关键形斜率连续性检查。 |
| `turboism.validation.interval_scan` | 只读无光栅化自适应区间扫描工具，沿参数路径或动画时间轴检测中间姿态的 ArtMesh 翻转、退化、边拉伸与追踪顶点轨迹偏差。 |
| `turboism.validation.vts_audit` | 只读确定性 60Hz VTube Studio（`.vtube.json`）闭环面捕审计工具，检查点头口型泄漏、16 种极端单眼闭合姿态的眼白溢出、视线极性、快速眨眼与说话响应及俯仰/眉毛增益（G-VTS1..G-VTS5）。 |
| `turboism.deform_brush.get` | 读取原生 Cubism Editor 变形笔刷能力与当前设置快照（支持单个或全部已支持类型：`DEFORM`、`RESHAPE_WARP_DEFORMER`、`5.3.00+` `EXPANSION`、`5.3.04+` `MESH_EDITOR_DEFORM`，含 `5.3.00+` 笔刷形状与旋转角度）。 |
| `turboism.deform_brush.update` | 部分更新指定原生变形笔刷设置（`size`、`hardness`、`level`、`pressureAdjustsSize` 以及 `5.3.00+` `shape`/`rotationDegrees`）；当 `kind` 为 `MESH_EDITOR_DEFORM` 且 `activateTool=true` 时同时激活网格编辑变形笔刷工具。 |
| `turboism.temp_snapshot.get` | 读取原生 Cubism Editor 建模视图 4 个临时快照槽位（`0..3`）的已保存、当前显示及待保存状态；非建模视图下 fail-closed。 |
| `turboism.temp_snapshot.control` | 对建模视图临时快照（槽位 `0..3`）执行 `SAVE`、`SHOW`、`TOGGLE` 或 `HIDE` 操作；非建模视图下 fail-closed。 |
| `turboism.shape.copy` | 不打开对话框也不修改系统剪贴板，将显式指定模型对象 ID 的当前插值形状复制到无头会话快照中。 |
| `turboism.shape.blend_paste` | 在单次原子原生 Undo 事务中，将已复制的形状会话以混合粘贴方式应用到单个或多个目标对象。 |
| `turboism.shape.mapped_paste` | 在单次原子原生 Undo 事务中执行显式源到目标的多对象映射形状粘贴（Cubism `5.2.00+`；`5.3.00+` 支持 `CPart` 与 `CAlias`）。 |
| `turboism.shape.constraint_paste` | 在单次原子原生 Undo 事务中将单个源对象的变形目标混合权重约束复制到目标对象（Cubism `5.3.00+`）。 |
| `turboism.shape.paste_blend_settings` | 在 Cubism `5.0.00–5.3.05` 范围内读取或更新宿主粘贴混合设置（`overwriteKeyform`、`blendWeight`），并在失败时执行回读校验与回滚。 |

整个批次会在首次写入前完成输入 Schema 检查。后面的条目存在格式错误时，前面的条目也不会执行。格式正确的批次仍可能因运行时失败而部分成功；已完成结果会保留，`stopOnError` 决定是否继续执行。单个原生子操作的原子性不代表整个 MCP 批次具有事务性。

##### 批量帮助与参数创建

单独发送 `{"operations":[{"operation":"help"}]}` 可在不访问模型的情况下请求操作签名和示例。
模型对象、参数、绑定、混合形状和关键形批处理工具均支持该请求。

下面的示例调用 `turboism.parameters.write`，使用 `expectedState`、组别名和扁平参数定义：

```json
{
  "expectedState": {
    "documentId": "...",
    "modelId": "...",
    "historyGeneration": 1,
    "historyRevision": 0
  },
  "operations": [
    {"operation":"create_group","groupId":"RigHead","name":"Head","labelColor":"#697CE4"},
    {"operation":"create","groupId":"RigHead","parameterId":"ParamPendant","name":"Pendant","minimumValue":-1,"defaultValue":0,"maximumValue":1}
  ],
  "stopOnError": true
}
```

组 ID 由 Cubism 分配。请在 `create_group` 中使用 `tempId` 或 `groupId` 声明唯一别名，以供同一批次的后续操作引用。
在后续请求中请使用返回的 `results[0].result.groupId`。

创建字段既可直接顶层提供，也可放在 `definition` 下。标识符字段在 `id` 与 `parameterId` 中二选一。
对于 `create_many`，请在 `definitions` 中传入这些定义的数组。
创建时默认 `type: "normal"` 且 `repeat: false`。调用 `update_definition` 时请提供完整字段。
服务器会在写入前校验创建范围。运行时失败可能保留先前的修改；重试前请先检查回执。

##### 写入结果与反转操作迁移

已确认的参数写入会保留 `outcome`、`retryable: false` 和对象身份，不会被后续回读失败覆盖。详情回读失败返回 `APPLIED_WITH_READBACK_WARNING`；可选的最终参数快照失败时，`parameters` 为 `null`，并附带 `parameterSnapshotWarning`，已完成的 `results` 不会丢失。不要因为回读不可用而重试已确认的写入。

**协议级写入幂等性与响应重放（replay）：** 在调用任意非只读工具（`McpOperationEffect != READ`）期间，如果 HTTP 连接断开、stdio 桥接报告传输中断（`OUTCOME_UNKNOWN` 且 `retryWithSameId: true`）或客户端读取超时，请**不要**生成新的 JSON-RPC `id` 并盲目重发变更请求。请在同一 MCP 会话内重发**完全一致的原始 JSON-RPC `tools/call` 封包**（相同的 `MCP-Session-Id`、`id`、工具 `name` 与 `arguments`）：

- **已完成的写入：** 当规范化请求摘要匹配时（会归一化对象键顺序以及 `1` 与 `1.0` 等价 JSON 数值表示），服务器会以规范化 JSON-RPC `id` 重放已缓存的响应封包（无论成功还是结构化业务失败），不会重复执行宿主写入或新增重复的 Undo 记录。
- **执行中的写入：** 当原始调用仍在执行时，重复请求会从宿主工作通道卸载，并在有界超时内等待原调用完成，最终收到相同结果；即使等待方超时或断线也不会中止主写入（若仍在运行，则返回 JSON-RPC `-32000` 及 `REQUEST_IN_FLIGHT`、`retryWithSameId: true`）。
- **冲突复用：** 在同一会话中将先前用过的 `id` 用于不同工具或不同 `arguments` 时，会在执行前被 JSON-RPC `-32602`（`IDEMPOTENCY_CONFLICT`）拒绝；请为不同的写入操作生成新的唯一 `id`。
- **范围与边界：** 只读工具（`McpOperationEffect.READ`）以及执行前拒绝（HTTP `401`/`403`/`429`/`503`、Schema 校验失败、提交宿主前的严格预提交取消）不会被缓存。提交宿主后的取消（或无预提交保证的取消）会返回缓存的不可重试 `OUTCOME_UNKNOWN` 回执，防止重试重复执行结果不明的写入。过大的写入响应会降级为紧凑的不可重放回执（`REPLAY_PAYLOAD_TOO_LARGE`、`replayable: false`）以约束单会话内存。重放缓存为会话作用域（受条目数、字节预算与空闲 TTL 限制），在 `DELETE /mcp` 或会话空闲过期时立即清空（所有等待中的在途等待方会收到 `SESSION_CLOSED` 失败），且不会跨 Cubism 进程重启持久化。

含义不明确的参数绑定操作 `invert` 已被禁止，且会在写入前拒绝。显式反转目标对象的**全部普通关键形绑定**应使用：

```json
{
  "operations": [{
    "operation": "invert_all_bindings",
    "scope": "all_target_bindings",
    "targets": [{"type": "art_mesh", "id": "ArtMesh1"}]
  }]
}
```

该操作不是单参数反转，也不反转混合形状绑定。结果包含操作范围和受影响的参数 ID；回读成功时还包含全部受影响的普通绑定。不接受 `parameterId` 字段。单参数反转需要独立的、已验证的 Provider 契约。

类型化的 `turboism.model_objects.write`、`turboism.parameters.write`、`turboism.parameters.update_definition` 与 `turboism.parameter_bindings.write` 已取代旧版 `.apply` 端点，四者均强制校验 `expectedState` 且 `transactionEligible: true`，可直接加入 `turboism.transaction.execute` 分组创作事务。各工具的效果、事务资格与覆盖账本均可通过 `turboism.capabilities.read` 查询。

### 纹理库创作

先调用 `turboism.textures.read`，参数为 `{"operation":"list"}`，再把返回的 **`state` 对象** 原样放入写入请求的 `expectedState`。另一个 `stateToken` 字符串仅用于关联本次读取，不是写入前置条件或授权令牌。写入或撤销／重做后应重新读取状态；原生历史不可用时拒绝写入。

适配范围见下方兼容性说明中列出的对应已审核版本，操作包括 `add_model_image_group`（`name`）、`remove_model_image`（`id`）、`add_texture_atlas`（`name`、`widthPixels`、`heightPixels`）、`remove_texture_atlas`（`id`）和 `remove_raw_image`（`id`）。所有删除都必须显式传入 `confirmDelete: true`。模型图像组使用名称，不伪造 GUID；重名创建会在修改前拒绝。

名称和 ID 上限为 256 个 Unicode 码点，图集每边尺寸为 1–16384 像素。读取时，每个顶层集合最多 1024 项，嵌套模型图像总数最多 1024；超限返回错误而非静默截断。成功写入后的回读失败保留结果标识，返回 `APPLIED_WITH_READBACK_WARNING` 和 `postState: null`。无法证明结果的原生异常返回 `OUTCOME_UNKNOWN`，不会误称 `NOT_APPLIED`，也不会建议自动重试或泄露宿主异常中的路径。

这些操作支持原生 Undo 且 `transactionEligible` 为 `true`（`MCP_WRITE_UNDOABLE`），可直接加入 `turboism.transaction.execute` 分组创作事务。删除原始图像仅处理指定原始图像及其输入连接，保留模型图像、ArtMesh 和图集；5.2 的实现组合原生 Undo 操作，不调用删除对话框。

这是纹理库增删，不是像素上传、任意文件导入导出或通过 MCP 应用图集布局。版本元数据说明运行时适配与测试范围；实机验收单独记录，不能由接口注解或单元测试推断已通过实机验证。

### 检查参数插值

使用参数 ID 调用 `turboism.render.interpolation`。该工具会在 UI 线程捕获一份不可变模型快照，并在后台线程使用 `software.pose_evaluator` 求值姿态，从不修改实时参数或创建 Undo 记录。
该工具为只读操作，兼容 `X-Turboism-Read-Only` 客户端。每次扫描请使用新的操作 ID。
工具在返回预览像素后会释放图像缓存；重放操作 ID 无法重新生成已释放的图像。
请检查响应中的 `outcome`、`renderer`、`diagnostics` 和 `evidence`。

```json
{
  "parameterId": "ParamMouthForm",
  "secondaryParameterId": "ParamMouthOpenY",
  "sampling": {"mode": "matrix", "count": 5},
  "fixedParameters": {"ParamAngleX": -30},
  "output": ["contact_sheet"]
}
```

| 采样模式 | 输入说明 |
|---|---|
| `between_keys`（默认） | 按升序合并绑定键；若绑定未提供键，则使用声明键。包含两端点并共享公共端点。设置 `samplesPerInterval` 为 3–49（默认 5）。将 `from` 和 `to` 限制为实际键。 |
| `uniform` | 设置 `count` 为 2–49。省略 `from` 和 `to` 表示覆盖整个参数范围。 |
| `matrix` | 提供 `secondaryParameterId`。每边使用 2–7 个采样点。第一轴沿列展开，第二轴沿行展开。 |
| `path` | 提供 `secondaryParameterId`，同时沿两轴移动。两种双轴模式均接受 `secondaryFrom` 与 `secondaryTo`。 |

默认采样数为 5。设置 `sampling.refine` 可在变化最大的区间内额外插入最多 8 个中点，每个原始区间最多插入 1 个中点。`matrix` 扫描不支持细分。
按显示顺序读取 `samples`。`intervals` 报告相邻帧之间的变化像素数，但不能据此判断遮挡或视觉质量。
包含 `fixedParameters` 在内最多可固定 24 个轴；未指定的轴保持基线值。

默认 `region.mode` 为 `affected_region`（别名 `affected_objects`），以每边 15% 边距框选所有可见像素变化。
将 `region.paddingRatio` 设为 0 到 1 之间；若无可见变化则返回完整图像。
使用 `full_model` 可查看原生上下文，或以源像素传入固定 `crop`（裁剪保持原生分辨率）。
使用 `changed_pixels` 会清除所有帧中的静态像素，同时在每个变化位置保留原生合成效果。
无变化的序列生成透明 PNG 帧；完全隐藏的对象不贡献可见像素。

在 `output` 中可任意组合请求 `contact_sheet`、`frames` 和 `gif`，默认返回联系表。
PNG 帧保留透明通道；联系表与 GIF 使用深色背景；GIF 每 120 ms 前进一帧且不模拟物理。
使用 `attachments[].imageContentIndex` 定位每张图像。空间不足时，联系表标签会从轴数值回退为样本索引。
扫描上限为 49 个样本、9 张独立 PNG、单边 1024 像素及总计 4,194,304 源像素。
显式尺寸包含细分预算；对密集网格，工具会自动选择更小的默认尺寸。
附件总预算为 3 MiB；超限时请减小尺寸或输出格式后再重新扫描。

### 资源

| 资源 URI | 用途 |
|---|---|
| `turboism://active/document` | 活动项目、文档、模型、选择状态、工作区和主题快照。 |
| `turboism://active/canvas/hints` | 活动 Cubism 画布右下角的叠加警告与提示。 |
| `turboism://active/model/overview` | 紧凑的活动模型和选择状态概览。 |
| `turboism://active/model/hierarchy` | 活动模型对象层级结构。 |
| `turboism://active/model/clip-masks` | 活动模型 ArtMesh 剪切蒙版记录。 |
| `turboism://active/model/parameters` | 实际的活动模型参数状态。 |
| `turboism://active/model/statistics` | 结构、几何体、纹理、蒙版和可选离屏计数。 |
| `turboism://active/model/textures` | 不含路径或字节的原始图像、模型图像组和纹理图集元数据。 |
| `turboism://active/model/parameter-bindings` | 活动模型的聚合参数绑定状态。 |
| `turboism://active/document/history` | 原生撤销可用性、条目、世代、修订版本和位置。 |
| `turboism://environment/cubism-core` | 已接受的 Cubism Core 版本和公开能力标志。 |
| `turboism://environment/workspace` | 当前和可用工作区及其类型化可用性。 |
| `turboism://environment/workspace/layout` | 具有类型化可用性的有序只读停靠布局树。 |
| `turboism://environment/diagnostics` | 有界且路径已脱敏的 Turboism 启动诊断问题。 |
| `turboism://environment/runtime-diagnostics` | 最近的、有界且已净化的 MCP 运行时结果。 |
| `turboism://host/editor-commands` | 当前可用的受支持 Editor 命令和类型化请求架构。 |
| `turboism://external-app/status` | Cubism 5.1.00+ 外部应用程序 WebSocket 服务器实时状态、活动会话与已授权客户端摘要（令牌已脱敏）。 |
| `turboism://active/modeling/solo` | 当前 Cubism 建模视图的实时独显状态、目标对象 ID、遮罩颜色、临时锁定摘要与 Cubism 5.3.00+ 显示控制开关。 |
| `turboism://plugins/catalog` | 已安装插件目录实时快照（路径脱敏，由 `PluginLifecycleEvent` 事件驱动推送更新）。 |
| `turboism://plugins/dev-contract` | 机器可读的宿主插件开发契约（SDK/宿主版本、权限 ID、服务类型与热重载前置条件）。 |
| `turboism://guides/modeling-reference` | 内置 Live2D Cubism 建模层级、命名规范、五官/头体绑定、物理模拟与 MCP 执行指南（`text/markdown`）。 |
| `turboism://guides/advanced-rigging-reference` | 内置 Live2D 进阶绑定指南，涵盖变形器规划、反转蒙版、头部精修、胸部与衣物物理、胶水辅助、面部微动与验证（`text/markdown`）。 |
| `turboism://guides/face-head-refinement-reference` | 内置面部与头部精修指南，涵盖原画图层栈、下巴线反转蒙版、姿态阴影交接、鼻梁对齐、四角纠偏、闭眼检查、高密度口型网格与眼部件镜像（`text/markdown`）。 |
| `turboism://guides/live2d-concepts` | 内置 Live2D Cubism 核心概念参考，涵盖文件、模型对象、变形器、参数、融合变形、插值、物理、动画与 SDK 契约（`text/markdown`）。 |
| `turboism://guides/cubism5-advanced-features` | 内置 Cubism 5 高级功能指南，涵盖胶水、蒙皮、应用 3D 旋转表现、AI 生成器、5.2 形状工具、5.3 笔刷、离屏绘制、混合模式与 VTuber SDK 5.0 限制（`text/markdown`）。 |
| `turboism://guides/live2d-animation-reference` | 内置 Live2D 动画指南，涵盖输出路线、场景设置、关键帧、洋葱皮、曲线编辑器、跟随动作、无缝循环、物理与口型烘焙及导出（`text/markdown`）。 |
| `turboism://guides/plugin-development` | 内置 Turboism 插件开发指南，涵盖 Java 插件、Python 插件与 Python 脚本、Python SDK、清单、生命周期、打包、安装、启用、插件目录提交和官方文档链接（`text/markdown`）。 |

资源是某一时刻的快照。服务器声明 `resources.subscribe: true` 与 `resources.listChanged: true`，支持通过 `GET /mcp` SSE 推送 `notifications/resources/updated` 与 `notifications/resources/list_changed`（以及基于 `Last-Event-ID` 的回放与 `EVENT_GAP` 恢复）。

工作区和布局资源可能成功返回 `availability: "UNAVAILABLE"`，并附带诊断代码。这是一种类型化的宿主状态，不同于针对权限拒绝（`-32001`）、资源不存在（`-32002`）、不受支持的能力（`-32003`）、超时（`-32004`）或取消（`-32800`）的 JSON-RPC 错误。

### 资源模板

- `turboism://active/model/parameters/{parameterId}`
- `turboism://active/model/parameters/{parameterId}/bindings`

### 提示词

- `inspect_active_document`
- `edit_model_structure`
- `normalize_parameters`
- `repair_parameter_bindings`
- `recover_document_history`
- `run_editor_command`
- `diagnose_environment`
- `inspect_model_diagnostics`
- `rig_live2d_model`
- `animate_live2d_model`
- `develop_turboism_plugin`

提示词不接受参数。两个诊断提示词明确禁止变更操作。

## 功能能力

| 能力 | 对用户的作用 |
|---|---|
| `mcp.streamable-http` | 在数字回环接口上提供令牌门控的 MCP Streamable HTTP 服务（写操作需 Bearer）。 |
| `mcp.tools` | 发布 248 个类型化工具工作流。 |
| `mcp.resources` | 发布静态和模板化 JSON 资源。 |
| `mcp.prompts` | 发布由用户控制的工作流提示词。 |
| `cubism.workspace.read` | 读取类型化工作区状态和停靠布局快照。 |
| `cubism.model.objects.read` | 检查受支持的模型对象。 |
| `cubism.model.objects.write` | 创建、重命名、重新设定父级和删除受支持的模型对象。 |
| `cubism.parameter.read` | 读取活动模型参数。 |
| `cubism.parameter.write` | 应用类型化的参数值和定义操作。 |
| `cubism.parameter-bindings.read` | 读取参数绑定。 |
| `cubism.parameter-bindings.write` | 应用类型化的绑定操作和原生原子传输。 |
| `cubism.editor-history.read` | 读取原生撤销历史。 |
| `cubism.editor-history.move` | 使用世代和修订版本防护移动原生撤销历史。 |
| `cubism.editor-commands.execute` | 执行有界的受支持 Editor 命令界面。 |
| `cubism.mesh.automesh-algorithms` | 检查、选择、配置并调用已注册的自动生成网格（AutoMesh）算法。 |
| `ui.appearance.modify` | 为 ArtMesh、变形器、部件、参数组和参数应用可选的面板标签文字颜色覆盖。 |

## 权限

| 权限 | 作用域 | 请求原因 |
|---|---|---|
| `turboism.cubism.model.read` | `application` | 读取活动模型对象、Core 元数据、统计信息和纹理元数据。 |
| `turboism.cubism.parameter.read` | `application` | 为工具面声明参数读取意图；实际参数读取在运行时由上方的模型读取权限强制执行。 |
| `turboism.cubism.project.read` | `application` | 读取活动项目、工作区、布局和主题状态。 |
| `turboism.cubism.model.write` | `application` | 应用类型化的模型、参数、绑定、历史记录和模型设置写入。 |
| `turboism.cubism.edit` | `application` | 执行通过 MCP 请求的原生 Undo 封装变形路径与蒙皮编辑写入。 |
| `turboism.cubism.mesh.automesh.contribute` | `application` | 通过 `AutoMeshAlgorithmRegistry` 检查、选择、配置并执行已注册的 AutoMesh 算法。 |
| `turboism.ui.file-chooser.request` | `application` | 在签发会话内文件授权前，通过文件选择器请求用户批准。 |
| `turboism.file.read` | `application` | 在发布 loopback 端点前校验 MCP 连接文件元数据（存在性、所有者、符号链接检查）。 |
| `turboism.file.write` | `application` | 允许直接 Editor `SAVE` 命令，并向 MCP 状态目录写入仅属主可读的 loopback 连接文件。 |
| `turboism.network.fetch` | `application` | 允许类型化的外部应用程序设置命令，并绑定受 Origin 防护的 loopback HTTP 传输。 |
| `turboism.process.run` | `application` | 允许类型化的外部应用程序设置命令。 |
| `turboism.mcp.connection.publish` | `application` | 通过进程内运行时交换，将当前回环端点发布给已获权限批准的自动化插件。 |
| `turboism.action.register` | `application` | 注册打开本地 MCP 连接窗口的操作。 |
| `turboism.plugin.lifecycle.observe` | `application` | 订阅 `PluginLifecycleEvent`，在无轮询的情况下推送 `turboism://plugins/catalog` 的 `notifications/resources/updated` 更新通知。 |
| `turboism.plugin.catalog.read` | `application` | 读取已安装插件目录、插件详细元数据与机器可读的宿主插件开发契约（不暴露宿主路径）。 |
| `turboism.plugin.package.inspect` | `application` | 通过用户授权文件句柄执行零执行离线 JAR/ZIP 插件包预检。 |
| `turboism.plugin.dev.reload` | `application` | 通过用户授权文件句柄对非核心、非自身开发插件执行受控热重载与启停切换。 |
| `turboism.config.plugin.read` | `application` | 读取 MCP 服务器偏好设置。 |
| `turboism.config.plugin.write` | `application` | 保存 MCP 服务器偏好设置变更。 |
| `turboism.ui.settings.contribute` | `application` | 向插件设置添加 MCP 服务器控制项。 |
| `turboism.ui.menu.contribute` | `application` | 在 Turboism 菜单中添加 **MCP 连接**。 |
| `turboism.ui.appearance.modify` | `application` | 通过 Cubism UI 面板 API 应用可选的面板标签文字颜色覆盖。 |
| `turboism.event.subscribe` | `application` | 订阅 Cubism 文档、历史、模型更新、选择与纹理图集生命周期事件，无需轮询即可通过 SSE 推送 MCP 资源订阅通知并在模型或当前文档变更时失效已打开的 MCP 草稿会话。 |
| `turboism.cubism.model.observe` | `application` | 观察 Cubism 历史、模型更新、选择与纹理图集生命周期事件，无需轮询即可通过 SSE 推送 MCP 资源订阅通知并在撤销、重做或模型编辑时失效已打开的 MCP 草稿会话。 |
| `turboism.cubism.selection.observe` | `application` | 观察 Cubism 选择变更，无需轮询即可通过 SSE 推送 MCP 资源订阅通知。 |

诊断扩展不会新增 `host.unsafe`、性能、文件读取、配置、事件或 UI 变更权限。

## 隐私与数据

### 网络

服务器仅监听 `127.0.0.1`。请求的 `Host` 头必须是回环地址（`127.0.0.1`、`localhost` 或 `[::1]`，可带 `:port`），并满足回环来源、MCP 协议与会话、1 MiB 正文上限和速率限制；写操作工具调用与会话关闭还要求 `Authorization: Bearer <令牌>`（即 `mcp.token` 的内容），只读方法无需凭据。设置系统属性 `turboism.mcp.requireAuthForRead=true` 可将 Bearer 要求扩展到所有 `tools/call`、`resources/read` 以及初始化后的发现方法（`resources/list`、`resources/templates/list`、`tools/list`、`prompts/list` 和 `prompts/get`）。它并非为远程访问而设计。

### 本地数据

插件仅将连接元数据、每用户 Bearer 令牌和 stdio 桥接源文件写入插件状态存储，均以仅所有者权限发布。在 POSIX 系统上，它会尝试设置仅所有者权限。诊断和模型资源不会公开原始文件系统路径、原生宿主对象或图像字节。

`turboism://environment/diagnostics` 会省略 `DiagnosticReport.Problem.path()`，限制问题列表，将消息转换为单行，限制消息长度，并脱敏 Unix 路径、Windows 路径和 `file:` URI。

### 遥测

本插件不会发送遥测数据。插件生命周期和失败记录可能会出现在 Turboism 的会话日志和 Cubism 的宿主日志中，并附带插件 ID。

## 状态与限制

- **状态：** 预览。
- 稳定默认端口为 `43123`。仅在显式设置 `turboism.mcp.port=0` 时选择临时端口。`turboism.mcp.requestsPerMinute` 是高级速率限制系统属性。`turboism.mcp.requireAuthForRead`（`true`/`false`，默认 `false`）使读操作 `tools/call`、`resources/read` 以及发现方法（`resources/list`、`resources/templates/list`、`tools/list`、`prompts/list` 和 `prompts/get`）同样需要 Bearer 令牌。
- 已支持 `GET /mcp` SSE 流、`resources/subscribe` / `resources/unsubscribe`、`notifications/resources/updated`、`notifications/resources/list_changed`、`Last-Event-ID` 回放（`EVENT_GAP`）以及异步任务 `notifications/turboism/job_completed` / `awaitTimeoutMs`；进度通知、`tools`/`prompts` 列表变更通知和 MCP Tasks 尚未实现。
- 由于 MCP 插件未声明 `turboism.ui.workspace.modify`，工作区切换和默认布局变更在 MCP 中被有意设为不可用。
- 基于句柄的 `EditorFileCommandRequest` 工作流（打开 `.cmo3`/`.can3`、导入 PSD、另存为、CSV 导入/导出、模板导入/导出、物理设置导出、通过包范围写入授权导出嵌入式 MOC3、导入动画场景、导出动作和替换模型）通过专用的 `turboism.documents.*` 工具公开，使用 `turboism.files.request_grant` 颁发的一次性 `UserFileHandle` 授权而不接受原始文件路径；其中 `turboism.documents.import_scene_from_animation` 会包裹在单个动画文档 Undo 组内，而外部文件副作用不可撤销（Undo），且原生 `EXECUTED` 不构成磁盘持久化或重新打开验证的证明。
- 不公开通用 SDK 调用、反射、任意原生成员、shell 执行、原始路径、对话框自动化和生命周期注册 API。
- 性能采样、画布/配置文件、纹理像素导入、屏幕截图和二进制资源仍是独立的未来能力，具有各自的权限和精确宿主证据要求。纹理库增删、物理模拟/预设、动画编辑/导出和图集布局规划/应用已由上述类型化工具提供。
- 删除操作具有破坏性。默认会拒绝被引用的对象；必须显式请求级联。

## 故障排除

| 症状 | 检查事项 |
|---|---|
| MCP 客户端无法连接 | 打开 **Turboism → MCP 连接**，确认进程正在运行，并使用窗口显示的精确回环地址。如果端口 `43123` 被占用，请停止冲突进程或设置显式高级端口覆盖项。 |
| 请求在分派前被拒绝 | 检查方法、来源、会话、MCP 协议版本、正文大小、内容类型和速率限制。 |
| 资源返回 `UNAVAILABLE` | 检查活动文档/模型状态和精确宿主能力准入；不要将其视为空的成功值。 |
| 资源返回权限被拒绝 | 检查插件描述符授权以及上文命名的特定运行时权限。 |

## 更新日志

### 0.68.64

- 针对 `DeformPathLifecycleEvent`、`ModelExtensionLifecycleEvent` 与 `BlendShapeLifecycleEvent` 生命周期事件家族及其拦截权限（98 个规范 `PermissionIds`）更新内置插件开发指南、MCP 帮助目录与 SDK 覆盖台账。

### 0.68.63

- 针对 `PhysicsSimulatorLifecycleEvent` 生命周期事件家族及其拦截权限（95 个规范 `PermissionIds`）更新内置插件开发指南、MCP 帮助目录与 SDK 覆盖台账。

### 0.68.62

- 将 MCP 连接窗口的客户端配置预设扩展至 11 种（新增 WorkBuddy / CodeBuddy、Cursor、VS Code / Copilot、OpenCode、Gemini CLI 和 TRAE / Qoder / Cline / Kiro），并将客户端切换控件从标签页升级为带逐项配置提示的下拉选择器。

### 0.68.61

- 针对 `ModelingCommandLifecycleEvent` 生命周期事件家族及其拦截权限（93 个规范 `PermissionIds`）更新内置插件开发指南、MCP 帮助目录与 SDK 覆盖台账。

### 0.68.60

- 针对 `ImportLifecycleEvent` 生命周期事件家族及其观测/拦截权限（92 个规范 `PermissionIds`）更新内置插件开发指南、MCP 帮助目录与 SDK 覆盖台账。

### 0.68.59

- 针对 `ModelingTempSnapshotLifecycleEvent` 与 `ModelingSoloLifecycleEvent` 生命周期事件家族及其拦截权限（96 个规范 `PermissionIds`）更新内置插件开发指南、MCP 帮助目录与 SDK 覆盖台账。

### 0.68.58

- 为 `turboism.ow.model_settings` 新增 `extend_texture_edge_color` 动作（Cubism 5.0.03–5.3.05，默认 8 px），支持原子 PNG 回写与同步 GPU 贴图重载；修复 `update_texture_settings` 的相对路径写入与同步 GPU 贴图重载。

### 0.68.57

- 针对 `DeformBrushLifecycleEvent`、`ModelingGuideLifecycleEvent` 与 `ArtMeshMirrorLifecycleEvent` 生命周期事件家族及其拦截权限（88 个规范 `PermissionIds`）更新内置插件开发指南、MCP 帮助目录与 SDK 覆盖台账。
- 为 `generate_mesh_in_modeling_mode` 与 `generate_mesh_in_mesh_editor_mode` 参数化编辑器命令补齐可选预设 `preset`（`light`、`standard`、`heavy`、`deformation`）及全部 5 项原生 `MeshGenerateSetting` 参数（`innerMargin`、`minMargin`、`densityScale`、`minBoundsPt`、`thresholdAlpha`），并将 `innerDensity` 下限放宽至 `0`。

### 0.68.55

- 在 `turboism.export.moc.plan` / `execute` 中补齐原生 `NIZIMA` 双分辨率三包导出链路（`export.zip`、`preview.zip`、`original.zip`），支持 `settings.nizimaModelName` 与 `settings.nizimaPreviewTextureScale`、已保存 `.cmo3` 可用性校验、统一双分辨率像素预算及 `MOC_NIZIMA_PACKAGE` 清单输出，并保持 `SDK` 模式完全兼容。

### 0.68.54

- 为 `turboism.documents.export_physics_settings` 新增可选 `ignorePhysicsFps` 参数，并新增支持可选 `backgroundColor`（`#RRGGBB`/`#RRGGBBAA` 十六进制或归一化 RGBA 对象）的 `turboism.documents.export_model_as_png` 与 `turboism.documents.export_model_as_psd` 导出工具。

### 0.68.53

- 扩展类型化 `texture_atlas` Editor 命令契约（`turboism.editor_commands.execute`），新增可选的 `autoInsertType`（`VISIBLE`、`ALL`、`NONE`）与 `autoLayout`（`enabled`、`margin`、`allowRotation`、`useModelImageBounds`、`scale`）参数，支持首次创建纹理图集时同步执行原生自动排布。

### 0.68.52

- 新增 **Mistral Vibe** TOML 配置输出，使用免凭据 stdio 桥接并遵循当前工具形态与范围设置。
- 为参数化 `lipsync` 命令契约公开可选的 `fitCurve`（默认 `true`）及烘焙参数，支持原生贝塞尔曲线拟合与逐帧原始烘焙模式。

### 0.68.51

- 新增建模视图临时快照状态查询工具（`turboism.temp_snapshot.get`）与槽位控制工具（`turboism.temp_snapshot.control`），支持在全部 21 个审核版本 Cubism Editor（`5.0.00`–`5.3.05`）中对 4 个原生临时快照槽位执行保存、显示、切换和隐藏操作（`save`、`show`、`toggle`、`hide`）。

### 0.68.50

- 在 `turboism.motion_sync.apply`（`operation="bake"`）输入模式中显式定义 `options`（`makingCurve`、`adjustTrackLength`、`audioLevelLimit`、`audioLevelEffectRatio`）与 `target`（`animationName`、`sceneGuid`、`trackGuid`），与原生曲线拟合、线性简化及轨道／场景／工作区边界同步语义保持一致。

### 0.68.49

- 新增建模视图独显模式工具（`turboism.modeling.solo.read`、`turboism.modeling.solo.write`）与只读资源 `turboism://active/modeling/solo`，支持 Cubism 5.3.00+ 独显不透明度与颜色显示控制。
- 新增原子批量只读工具（`turboism.transaction.read_batch`），支持在单次 UI 线程快照中执行最多 32 个符合条件的只读工具与向后 `$ref` 引用解析，并扩展 `turboism.render.pick` 以支持矩形区域拾取与可选离线姿态覆盖。

### 0.68.48

- 新增无状态原生 MotionSync 无头音频分析工具（`turboism.motion_sync.analyze_headless`），支持查询原生 CRI 引擎信息，并在不打开 OWViewer 的情况下从 WAV 文件授权或单声道 PCM 采样在非 EDT 线程执行音频分析。

### 0.68.47

- 新增声明式创作意图只读编译工具（`turboism.authoring.intent.compile`）与单事务原子执行工具（`turboism.authoring.intent.apply`），支持 `axis` 与 `physics` 意图、`expectedState` CAS 校验与 `geometrySafety` 几何安全门禁。

### 0.68.46

- 针对 `turboism.ui.workspace.modify` 权限（83 个规范 `PermissionIds`）更新内置插件开发指南与 MCP 帮助目录。

### 0.68.45

- 为 `turboism.model_objects.read` 与 `turboism.drawables.read` 新增只读且绑定修订状态的删除影响预览（`preview_delete`、`preview_remove`）与双向对象引用图（`relations`）操作。

### 0.68.44

- 面向 Cubism 5.3.00+ 扩展 `fade_setting`（支持 `-1` 继承时长和可选 `scope`）与 `reflect_fade`（支持可选 `sourceModelTrackName` 和 `targetSceneNames`）的 MCP 参数化命令契约。
- 通过 `EditorSceneExportScope` 在 MCP 动作、视频、GIF 动图和 PNG 序列导出选项中支持可选的 `sceneScope`（`ACTIVE_SCENE`、`EXPORT_FLAGGED_SCENES`、`EXPLICIT_SCENES`）。

### 0.68.43

- 在“安装与启用”一节中补充插件市场获取方式，与随包安装并列。

### 0.68.42

- 新增自动连续回环端口回退（`autoPortFallback`，默认 `true`）和位于 `instances/<instanceId>.json` 的按实例发现注册表（带所有权校验清理），支持多个 Cubism Editor 实例同时运行 MCP 服务。
- 扩展 `TurboismMcpBridge`，支持 `--list-instances`、`--instance`、`--project` 与 `--endpoint` 目标选择（及 `TURBOISM_MCP_*` 环境变量）、双目录 `WatchService` 发现以及 ACP 实例自动固定。

### 0.68.41

- 新增由 `PartPackageService` 与 `UserFileAccessService` 文件授权支持的无弹窗 `.cmp3` Cubism 部件包检查、导出和导入工具（`turboism.documents.inspect_part_package`、`turboism.documents.export_part_package`、`turboism.documents.import_part_package`）。
- 与 `ExternalAppLinkStateChangedEvent` 一同订阅 `ExternalAppLinkLifecycleEvent.After`，在外部应用程序链接生命周期变更时推送 MCP 资源更新通知。

### 0.68.40

- 修复本地化 README 并使 Cubism 兼容性文档与自动生成的兼容性矩阵保持一致。

### 0.68.39

- 扩展 `turboism.parameter_controller.read` 与 `turboism.parameter_controller.apply`，支持全部四种评估模式（`SINGLE_POINT_POSITION`、`DIRECTION`、`AIM`、`AREA_POSITION`）、接触钳制标志（`enablePreStartContact`、`enablePostEndContact`）、跨轨道 `targetTrackGuid`、标记 `pointColor` 以及 Cubism 5.3+ 的 `selectLock`。

### 0.68.38

- 新增动画资源树检查与带撤销保护的资源编辑工具（`turboism.animation.resource.read`、`turboism.animation.resource.write`），以及支持目录包与确定性 ZIP 归档的两阶段无弹窗动画资源收集导出工具（`turboism.export.collected.plan`、`turboism.export.collected.execute`、`turboism.export.collected.result`、`turboism.export.collected.cancel`）。

### 0.68.37

- 新增由 `MotionSyncService` 与 `UserFileAccessService` 文件授权支持的 MotionSync 预设管理（`turboism.motion_sync.presets`）、独立 `.motionsync3.json` 导出/导入（`turboism.motion_sync.io`）以及事件驱动的 Original Workflow Viewer 音频预览与分析工具（`turboism.motion_sync.ow_preview`）。

### 0.68.36

- 新增会话独占的事件驱动 MCP 草稿会话工具（`turboism.draft.create`、`turboism.draft.stage`、`turboism.draft.preview`、`turboism.draft.publish`、`turboism.draft.cancel`），支持非破坏性候选预览差异、乐观修订锁定（`STALE_STATE`）与单次 Undo 步骤原子发布。

### 0.68.35

- 将 `turboism.render.pose_grid` 与 `turboism.render.interpolation` 中基于 UI 线程的实时参数修改与编辑事务替换为独立的只读软件姿态求值器（`software.pose_evaluator`），将两个工具重新归类为只读（兼容 `X-Turboism-Read-Only`），不产生撤销记录或实时滑块副作用。

### 0.68.34

- 新增只读全模型软件诊断检查工具（`turboism.render.inspect`），支持显式 ROI / 目标自动取景、精确可逆 `modelToPixelTransform` 以及可切换的线框、形变应变热力图、变形器层级、包围框、目标隔离与背景压暗叠加层，并新增只读 CPU 命中拾取工具（`turboism.render.pick`）。

### 0.68.33

- 新增基于独立有界执行器的事件驱动 MCP Streamable HTTP SSE 流（`GET /mcp`）、由 Turboism SDK `EventBus` 直接驱动的 `resources/subscribe` 与 `resources/unsubscribe` 资源订阅、支持 `Last-Event-ID` 重放与确定性 `EVENT_GAP`（`409 Conflict`）检测的有界会话重放游标、覆盖全部七个异步作业域的 `notifications/turboism/job_completed` 通知与有界 `awaitTimeoutMs` 等待，以及 `TurboismMcpBridge` 自动伴随 SSE 读取器。

### 0.68.32

- 在 `McpAutoFaceDomain` 中恢复显式 `AutoFace` 类型绑定，使 SDK 插件消费者守卫能够识别 MCP 对 `AutoFace` 的第一方调用。

### 0.68.31

- 在 MCP SDK 覆盖账本（`mcp-sdk-coverage.json`）中登记新增的 `NativeExpressionPoseService` `UserFileHandle` 另存为重载（`saveExpressionTo`、`savePoseTo`）。
- 统一 BlendShape、Parameter Interpolation、Rotate3D、AutoYure、AutoFace 与 Parameter Controller 等 MCP 工具域的共享基础原语与 Wave 1 原生扩展工具骨架，并对齐 `McpParameterInterpolationDomain` 的错误码映射，使无活动模型和超预算错误分别返回 `NO_ACTIVE_MODEL` 与 `BUDGET_EXCEEDED`。

### 0.68.30

- 新增原生 3D 旋转（`turboism.rotate_3d.read`、`turboism.rotate_3d.apply`，Cubism 5.1.00–5.3.05）、参数控制器（`turboism.parameter_controller.read`、`turboism.parameter_controller.apply`，Cubism 5.2.00–5.3.05）与面部动作自动生成（`turboism.auto_face.status`、`turboism.auto_face.apply`，Cubism 5.0.00–5.3.05）工具域，支持 `expectedState` 乐观并发令牌与独立原生撤销回读封包。

### 0.68.29

- 新增眼部闪烁与口型同步效果参数组工具（`turboism.effect_parameter_groups.read`、`turboism.effect_parameter_groups.apply`），覆盖 Cubism Editor 5.0.00–5.3.05，并与 UI 面板参数文件夹严格区分。
- 新增 MotionSync 设置读取、可撤销替换及免对话框编程式 WAV 烘焙工具（`turboism.motion_sync.read`、`turboism.motion_sync.apply`），覆盖 Cubism Editor 5.1.00–5.3.05。
- 新增胶水（Glue）顶点权重编辑（`turboism.glues.read` 权重读取与 `turboism.glues.write` 的 `set_vertex_bindings`）以及 `turboism.parameter_bindings.write` 的事务型 `GLUE` 参数绑定目标。
- 扩展 `turboism.authoring.blend_shapes.read`/`.apply`，补齐 `delete_key`、`unbind`、`move_key`、`drawOrder`、`multiplyColor` 与 `screenColor` 融合变形编辑。
- 为 `turboism.authoring.properties.read`/`.write` 补齐 Cubism 5.3 部件（Part）属性读写（`alphaComposition`、`multiplyColor`、`screenColor`、`maskIds`、`defaultOrder`、`shortName`、`editColor`、`sketch`）以及可绘制对象 `Drawable#setAlphaComposition` 支持。
- 为 `turboism.authoring.masks.read`/`.write` 新增可选 `kind` 选择器（默认 `art_mesh`，支持 `part`），提供部件剪贴蒙版与 `invertClippingMask` 批量更新、预检校验及 5.3 以下宿主的 fail-closed 回滚。
- 新增无状态 `turboism.authoring.mirror.*` 工具域（`warp`、`inspect`、`apply`、`art_mesh.read`、`art_mesh.control`），并将 `McpSdkCoverageGuardTest` 升级为自动扫描完整 `dev.turboism.sdk.cubism` 公开接口面。
- 将 `turboism.export.moc.*` 扩展至 Cubism 5.0.00–5.3.05，支持 `settings.targetFormat` 与规范化原生 `model3.json` 输出，并强制 `McpRegisteredTool` 能力/事务注册一致性。
- 新增 12 个基于授权句柄的 `turboism.documents.*` 工作流工具（CSV 导入/导出、模板、物理/动作/嵌入式 MOC3 导出、动画场景导入、模型替换），支持 `turboism.documents.open` 打开 `.can3` 与 `turboism.files.request_grant` 的 `bundleScoped` 包级写入授权。
- 将 `turboism.animation.*` 与 `turboism.export.animation.*` 门控统一至 Cubism 5.0.00–5.3.05，补齐 `RuntimeAnimationExporter` 导出一致性并新增时间轴写动作（`addTrack`、`addChildTrack`、`setTrackUserDataEvent`、`removeTrackUserDataEvent`、`setAttributeProperties`）。

### 0.68.28

- 新增原生自动摇摆（`AutoYure`）检查工具（`turboism.auto_yure.read`）与独立原生 Undo 创作工具（`turboism.auto_yure.apply`），覆盖 Cubism Editor 5.1.00–5.3.05。
- 跨 MCP 工具域新增已验证的胶水（Glue）创建以及 Cubism 5.3 部件（Part）合成设置器（`useOffscreen`、`invertClippingMask`、`enableDrawOrderGroup`），并将 SDK API 下限提升至 `[0.70.20,)`。
- 通过 `turboism.authoring.interpolation.read`/`.apply` 将参数插值推广至 ArtMesh/Warp/Rotation（`LINEAR`、`ELLIPSE`、`SNS_CURVE`），以支持 CAS 校验与事务资格的 `.write` 工具（`model_objects.write`、`parameters.write`、`parameter_bindings.write` 以及 `parameters.update_definition`）取代旧版 `.apply` 端点，并新增 `drawables.*` 与 `textures.psd.*` 工具域。

### 0.68.27

- 新增 Cubism 5 ArtPath 检查与编辑工具（`turboism.art_paths.read`、`turboism.art_paths.write`），并在各 MCP 模型工具中支持 `art_path` 对象类型。
- 将 MCP ArtMesh 纹理轮廓提取委托给共享的 `ContourTracer`（含自相交回退保护）。
- 统一共享的 MCP 域错误码映射、`parent_space` 快照校验以及地标绑定输入解析辅助逻辑，不改变线协议契约或运行时行为。

### 0.68.26

- 启用 `requireAuthForRead` 时对读操作与发现方法强制执行 Bearer 认证。
- 为 `McpConnectionWindow` 增加内联反馈、空状态与刷新状态提示。
- 解锁 ArtMesh、Warp 与 Rotation 变形器的默认、非默认轴、共享形与不透明度关键形写入。

### 0.68.25

- 发布内置 Live2D 动画、Cubism 5 高级功能以及面部与头部精修指南资源，新增 `animate_live2d_model` 工作流提示词，并在 `rig_live2d_model` 提示词中引导至上述指南。
- 公开语义化声明式 ArtMesh 工具（`inspect_silhouette` 与 `apply_declarative`），支持选区、批量、全模型及可撤销事务。
- 将 ArtMesh 几何工具对齐至 0.70.17 源基础自动生成网格契约，并在插件开发指南中补充 Python 脚本插件说明。

### 0.68.24

- 发布内置进阶绑定与 Live2D 核心概念指南资源，并在 `rig_live2d_model` 提示词中引导至上述指南。
- 发布内置插件开发指南资源，并新增附带官方文档与公开 SDK 链接的 `develop_turboism_plugin` 工作流提示词。
- 在插件开发指南与提示词中扩展 Python SDK、Python 插件、Python 脚本、打包、Manage Plugins 启用及插件目录提交流程。

### 0.68.23

- 将批处理 `operations` 声明为标准数组 Schema 并补充可选嵌套字段文档，确保 MCP 客户端保留嵌套属性 Schema。
- 在单次回复中报告全部 Schema 问题，并接受 `translate.x`/`translate.y`、`scale.x`/`scale.y` 与 `bounds` 别名（同时拒绝冲突重复项）。
- 新增 `turboism.authoring.deform_paths.inspect` 与 `turboism.authoring.deform_paths.apply` 用于原生 Cubism 变形路径。
- 通过 `turboism://active/canvas/hints` 与活动文档资源公开活动画布提示警告。
- 在内置 Live2D 建模参考中扩展连通性、头发、睫毛、口型、参数与图集规则。

### 0.68.22

- 在内置建模参考中明确 Live2D 眨眼、微笑与呼吸物理指导。

### 0.68.21

- 支持在插件设置中配置服务器限制，每个会话现在独立保存其结果。

### 0.68.20

- 更新图像组与进度对话框的 SDK 覆盖记录。

### 0.68.19

- 扩展内置 `turboism://guides/modeling-reference` 资源，补充眼白蒙版眨眼/微笑联动、口型分层/剪贴与口腔透视、4 参数眉毛分离、眼部/胸部/衣物 Blend Shape 物理、呼吸缩放及可拆卸服装开关。

### 0.68.18

- 改善 Antigravity 的工具访问并验证 Cubism 撤销操作。

### 0.68.17

- 支持检查原生绑定插值并以更少请求读取建模数据。

### 0.68.16

- 支持切换模型标签页、保护参考模型、迁移参数与变形器以及编辑 Warp 和 Rotation 检查器属性。

### 0.68.15

- 在服务器指令中补充资源发现与修订版本校验说明。

### 0.68.14

- 增强纹理图集窗口控制、占用率指标以及 16384px 纹理支持（`#513`）。

### 0.68.13

- 新增 ArtMesh 纹理检查与约束边/环网格划分（`#499`）。
- 新增 ArtMesh、纹理图集与变形器可视化检查以及检查器名称/ID 编辑（`#501`）。
- 完善项目保存、运行时导出打包以及纹理图集编辑/算法控制（`#500`）。

### 0.68.12

- 将 API 下限提升至 `0.70.7`，公开 Cubism 原生模型模板管理与应用，并精简 MCP 建模接口面。
- 新增 3D 动漫头部 9 轴参考求解器、`pose_grid` 叠加、2.5D 雕刻变换、嵌套变形器补偿、波浪物理校准、无损曲面细分及整体 3D 头发穹顶运动学。
- 公开摆锤段长、输出倍率与权重、预设优先物理创作、输出倍率校准、`.physics3.json` 交换、光标追踪、播放列表以及实时物理模拟器窗口控制。
- 为 ParameterGroup、Parameter、Part、Deformer 与 ArtMesh 公开原生 `labelColor` 及可选调色板 `labelTextColor` 样式。
- 为独立 MCP 客户端公开内置只读 Live2D 建模指南资源（`turboism://guides/modeling-reference`）与 `rig_live2d_model` 工作流提示词。

### 0.68.11

- 将 API 下限提升至 0.70.6，将自动网格切换为原生拓扑写入，修复拓扑同步，支持单侧参数轴与部分关键形写入，并新增 503 宽限等待。

### 0.68.10

- 将 API 下限提升至 0.70.5，新增画布空间求值 Warp 变形器读写工具，并在管理员所有的 Windows 私有状态 ACL 上保留当前用户访问权限。

### 0.68.9

- 将 API 下限提升至 0.70.4，因为插件链接了自 0.70.4 首次提供的 SDK 蒙皮与混合形状类型。

### 0.68.8

- 新增 PSD 导入、剪贴蒙版、自动网格、混合形状与蒙皮工具。

### 0.68.7

- 对工具 Schema 强制要求对象根类型，使 DeepSeek 等外部客户端能够顺畅挂载。

### 0.68.6

- 在三行输入框中展示完整智能体提示词并统一 SHA-256 处理逻辑。

### 0.68.5

- 扩展 Cubism 5.3.05 支持并更新 SDK 覆盖清单。

### 0.68.2

- 使用框架调度器清理窗口，阻止停用或重新启用后的旧打开任务重建窗口。

### 0.68.1

- 将最低 Turboism API 提升到 [0.70.20,)，与插件实际使用的 SDK 成员一致。

### 0.1.0

- 初始版本发布。

## 支持与许可证

- **项目网站：** [https://turboism.dev](https://turboism.dev)
- **发布者：** Turboism Contributors
- **许可证：** Project License
- **插件 ID：** `dev.turboism.plugin.mcp`

## 模型原生渲染

先调用 `turboism.render.state({})`，再将返回的完整 `state` 作为 `expectedState`，连同显式 `width`、`height` 传给 `turboism.render.capture`。读取当前姿态，不移动参数或选择。Runtime 在调用时校验精确宿主准入和 GPU 就绪；失败不返回缓存图或文件缩略图。状态读取成功不证明渲染器可用。

上限为单边 1024、1,048,576 像素、3MiB PNG、2048 条参数元数据。图片可能超过事务单步结果预算，因此两个工具均不参与 authoring transaction。文档、历史或姿态在渲染前后改变时丢弃图片。元数据包含 captureId、时间、pose、history、尺寸和 SHA-256；图片坐标原点在左上角。SDK 未提供模型到图片的矩阵，`modelToPixelTransform` 明确为 null。裁剪、pose grid 与限定检查见下文；真实宿主验收仍未完成。

## 存储关键形读取

`turboism.authoring.meshes.read`、`warps.read`、`rotations.read` 必须传入已发现的 `documentId`、`modelId`、`objectId`。首次省略 `snapshotId`，从 offset 0 开始；后续用同一 `snapshotId` 和 `nextOffset` 翻页。每页是同一个不可变 SDK 快照的 typed rows，不移动参数、选择或触发求值。这里提供 source/stored 数据，尚不提供 evaluated 几何。

ArtMesh 的 `mesh_form` 行还返回 `opacity`：已准入的原生存储有限数值；selector 不可用或旧 SDK 实现未观察时为 `null`，未知不能当作 1。Morph 原始值不钳制，也不解释为普通形绝对透明度。该观察参与不可变快照相等性/CAS，顶点/绘制顺序写入与锚点计划保留原值；读取不写入透明度、不移动参数；普通关键形管理使用 `turboism.authoring.keyforms.manage`。Warp/Rotation 透明度和存储颜色仍须独立契约。

`ordinary_write_support` 行现包含闭合的 `operationSelectors`：按对象类型返回 ART_MESH_POSITIONS、ART_MESH_DRAW_ORDERS、ART_MESH_VALUES（顶点/顺序）、ART_MESH_VALUES_WITH_OPACITY、WARP_CONTROL_POINTS 或 ROTATION_FORMS。透明度单独核对原生 selector 扩展，几何 PRESENT 可以与透明度 ABSENT 并存。缺失条目表示 UNKNOWN；旧 provider 返回空 map。这是快照时的 selector 观察，与 reviewedHost、historySelectors、transactionCoordinator、writePermission 和逐 form 资格分开；PRESENT 不授予写权限，也不绕过默认/共享/Morph/编辑状态/CAS/预算/事务检查。状态改变后重新发现，writer 仍实时核对。动态会话视图保留这些观察，并在通用 deformers.find/all 中保留实际 Warp/Rotation 类型和代际保护。

rows 保留 source/form/parameter GUID、完整 axes/cells、共享引用、轴默认值及父级身份。不得根据第一个 key 推断默认形，不得把显示参数 ID 当成 GUID。坐标保留原生 SDK 值，不伪造父级变换或画布/像素转换。快照绑定 MCP 会话，5 分钟过期；最多 16 份，每份序列化 rows 4MiB、总计 16MiB、100,000 行，每页最多 512 行/240KiB。文档或历史改变后重新读取。缓存保留完整 SDK expected state 供后续 CAS，token 不授予写权限。普通关键形管理使用 `turboism.authoring.keyforms.manage`；真实宿主验收仍待完成。

### 多姿态渲染与裁剪

先读取 `render.state`，再将完整 `state` 作为 `render.pose_grid` 的 `expectedState`，明确指定 `width`/`height`、`poses` 与 `timeBudgetMs`。每个 pose 包含唯一 `label` 与 `values:[{parameterId,value}]`，在独立的不可变快照上以只读软件姿态求值器（`software.pose_evaluator`）求值，不修改实时参数也不产生 Undo 记录。上限为 9 个姿态、6 个目标轴、合计 1,048,576 像素、3 MiB PNG、240 KiB 结果元数据。

`render.capture` 与 `render.pose_grid` 支持可选 `crop:{x,y,width,height}`，坐标为原生渲染像素（左上原点、x 向右、y 向下）。输入 `width`/`height` 仍是完整原生画布尺寸（各不超过 1024），`crop` 必须为完全位于画布内的正尺寸矩形。PNG/帧 `width`/`height` 表示裁剪结果尺寸，`renderWidth`/`renderHeight` 表示来源画布，来源像素 = 结果像素 + crop 原点。

## ArtMesh 剪切蒙版

调用 `authoring.masks.read`，传 `documentId`/`modelId` 和 `objectIds`，包含拟修改目标及拟使用的蒙版源。读取自动展开当前蒙版传递依赖，最多 64 对象，返回 GUID/父级/蒙版/反向标志/历史状态及会话 `snapshotId`；TTL 5 分钟，最多保留 16 快照，每份 64 KiB。不改变选择或参数。

`authoring.masks.write` 输入 `documentId`/`modelId` 及 `replacements:[{objectId,maskIds,inverted}]`；在单个 SDK 事务内条件替换 ArtMesh 或 Cubism 5.3 Part 的剪贴蒙版列表与 `replacements[].inverted`，拒绝自引用、重复源和新引入的循环。

## 对象源级属性

`authoring.properties.read` 读取对象自身可见性、锁定、剔除、颜色、Cubism 5.3 `alphaComposition` 与 Part 合成属性、原生 `labelColor` 及可选 `labelTextColor`。`authoring.properties.write` 在单个 SDK 事务内批量更新最多 64 个对象的显式源属性。

## 会话文件授权

`files.request_grant({operationId,mode,purpose,allowedExtensions})` 为需要 Bearer 的外部副作用请求。`mode` 仅 `READ`/`WRITE`，`purpose` 为最多 200 字符的可见用途，扩展名过滤器为 1–8 项（支持 `bundleScoped: true` 用于多文件嵌入式导出）。SDK 负责原生文件选择和权限校验；不接收或返回路径、原生句柄或文件内容。通过 `files.grant_status({operationId})` 轮询，`GRANTED` 返回仅当前会话/进程有效的 opaque `grantId`。

请求和授权自准入起 5 分钟过期，不续期。`files.revoke_grant({operationId})`、删除会话和停止服务器会撤销桥接能力、释放句柄；迟到的授权也会释放。全服务器最多一个仍待原生完成的选择窗口，保留最多 128 个请求身份，不淘汰后允许重放，满额拒绝新请求。

## 授权另存模型

`documents.save_as` 输入 `operationId`、同会话且 `allowedExtensions=["cmo3"]` 的 `WRITE` `grantId`、`expectedState` 和 `overwritePolicy`（`REJECT_EXISTING` 或 `REPLACE_EXISTING`）。消费授权前及原生调用前再次核对 document/model/history。文件副作用不可 Undo，也不可嵌套 `transaction.execute`。响应丢失时查询 `documents.file_result({operationId})`。

## 完整矩形图集任务

`turboism.atlas.read` 接收发现的 `documentId`/`modelId` 和显式 `maxTotalPixels`（1..67108864），将原生 opaque target 留在服务器五分钟（最多 16 快照），绑定会话和完整文档/模型/历史/原生规划状态；不接受路径或客户端 target。

`turboism.atlas.plan` 使用 `snapshotId`、`operationId` 与策略（`SHELF_HEIGHT_DESCENDING`、第三方打包算法 `ALGORITHM` 或 `EDIT`）返回可审阅后提交 `turboism.atlas.apply` 的 `applyRequest`；不写入、不预留 `operationId`。`turboism.atlas.apply` 支持矩形及旋转/缩放多边形摆放，可在 `turboism.transaction.execute` 内同步提交（`transactionEligible: true`），独立调用时为异步任务并通过 `turboism.atlas.result` / `turboism.atlas.cancel` 管理。`turboism.atlas.window` 同时支持交互式 `add_page`、`delete_page`、`resize_page`。上限 512 图像、32 页、单边 8192、总轮廓 8192 顶点、投影/请求 240 KiB。

## 授权 MOC 导出包

`turboism.export.moc.plan` 接收 `documentId`/`modelId`、`operationId`、同会话 `WRITE` `grantId`（过滤器 `["zip"]`）、显式 `writePolicy=REPLACE_AUTHORIZED_FILE`、原生导出设置（含可选 `settings.targetFormat`、`settings.textureScale`、`settings.exportType`（默认 `SDK` 或 `NIZIMA`）、`settings.nizimaModelName`（默认 `model`）与 `settings.nizimaPreviewTextureScale`）以及预算；在 `NIZIMA` 模式下校验已保存 `.cmo3` 可用性与统一双分辨率像素预算，并返回可原样提交 `turboism.export.moc.execute` 的不可变计划（不导出、不消费授权）。`turboism.export.moc.execute` 在 Cubism 5.0.00–5.3.05 中执行官方 MOC/Core 校验、ZIP 编码及授权原子落盘，并通过 `turboism.export.moc.result` 与 `turboism.export.moc.cancel` 管理：默认 `SDK` 单包模式保持不变（`export-manifest.json` 格式为 `MOC_STATIC_PACKAGE`，包含 `model.moc3`、`textures/texture_NN.png`、规范化原生 `model.model3.json`、可选附属文件、`export-fidelity-report.json` 与 `export-manifest.json`）；当 `settings.exportType` 为 `NIZIMA` 时，使用 `settings.nizimaModelName`（默认 `model`）生成确定性三包压缩包（`export-manifest.json` 格式为 `MOC_NIZIMA_PACKAGE`），包含 `export.zip`（主 `textureScale`）、`preview.zip`（`settings.nizimaPreviewTextureScale`）、`original.zip`（已保存 `.cmo3`）、`export-fidelity-report.json` 与 `export-manifest.json`。

### 参数结构读取

`parameters.structure.read` 要求显式 `documentId`/`modelId`，读取完整但有界的文件夹树、文件夹/参数混合子项顺序、参数定义、原生 `guid` 和 Combined 标记/双向伙伴。上限 128 文件夹、512 参数、192 KiB 结构数据；不读取参数当前值、绑定或几何，不改变姿态或选区。

### 跨标签页参考建模

以下每个工具均需使用 `turboism.` 前缀。请在整个任务期间保持同一个已认证的 MCP 会话。

1. 打开源模型。调用 `documents.read({})` 并与用户确认其身份。
2. 如需原生绑定迁移，在使用 `templates.create` 创建持久化本地模板前请先征求用户确认，且不要覆盖现有模板。
3. 使用当前源模型身份调用 `documents.set_reference({documentId,modelId,snapshotId})`，保留返回的 `referenceId`。
4. 请求 `allowedExtensions:["psd"]` 的 `READ` 授权，让用户选择目标 PSD。
5. 轮询 `files.grant_status`，将授权与最新的文档清单快照传给 `documents.import_psd({operationId,grantId,documentSnapshotId})`。
6. 重新发现新的文档与模型 ID。轮询 `documents.wait_ready({documentId,modelId})` 直至 `ready:true`，并在有界超时后停止。
7. 检查 `reference.analyze({referenceId})`。针对当前活动目标调用 `reference.match_parts` 或 `reference.compare`（传入 `referenceId`、`documentId` 与 `modelId`）。
8. 审阅候选项，选择原生模板迁移或逐项结构编辑；每次变更后均需检查目标模型。
9. 将目标模型另存为新文件，验证完成后调用 `documents.clear_reference({referenceId})`。

每次迁移都需要 `referenceId`、目标 `documentId`、目标 `modelId` 以及最新的目标 `documents.read` `snapshotId`。

| 迁移工具 | 额外参数 | 限制 |
| --- | --- | --- |
| `reference.transfer_parameters` | `parameterIds` | 最多 128 个唯一且缺失的普通参数；不迁移文件夹或组合对。 |
| `reference.transfer_deformers` | `sourceDeformerId`, `targetPartId` | 创建单个变形器；不复制关键形、不重设网格父级、不重建树。 |
| `reference.transfer_rigging` | `templateId`, `artMeshMappings:[{templateArtMeshId,targetArtMeshId}]` | 先预览模板；提供最多 128 组显式一对一映射。 |

绑定迁移工具会校验模板网格与变形器 ID；当参考快照包含参数结构时也会校验参数 ID。
ID 匹配并不证明模板来源或变形质量；请在 Cubism 中确认模板并检查结果。
原生写入器返回常规工具结果；在未检查目标状态与 Undo 历史前切勿重放不确定的写入。

每个会话可固定一个源模型；服务器最多接受 8 份参考，每份上限 2 MiB。
快照包含空间摘要、可用绑定和可选参数结构，不含实时关键形、像素与物理。
解读缺失数据前请检查 `artMeshesTruncated` 与 `incomplete`；源模型更改后需释放并重新捕获。
服务器会跨 MCP 会话阻止对已固定文档的模型写入，会话清理时释放该会话的保护。
该保护不阻止手动编辑、其他插件或先前已准入的原生工作。

使用 `documents.activate({snapshotId,expectedActiveDocumentId,documentId})` 进行实时切换检查，每次切换后刷新清单。
`documents.close` 接受相同参数；请先激活目标。宿主会拒绝存在歧义的视图与未保存的更改。
若确认失败，请先检查清单再采取后续操作；切勿从就绪状态推断文件已持久化。

### 文档身份

`documents.read({})` 在空项目/无文档会话下也可使用，返回有界且不含路径的项目/文档/内容身份元数据与活动文档；当活动模型不可用时，模型创作/历史绑定为 `null`。名称仅为用户可见名称，不含路径、资源像素或原生句柄。上限为 128 文档、128 内容、256 关联、192 KiB，最多 16 份会话快照且 5 分钟过期。

### 授权打开 CMO3 与 PSD

`documents.open({operationId,grantId,documentSnapshotId})` 消费同会话一次性 `READ` 授权（限定 `["cmo3"]`、`["can3"]` 或 `["psd"]`）以及最新的 `documents.read` 快照。`EXECUTED` / `NATIVE_OPEN_DISPATCHED_REDISCOVER_DOCUMENTS` 只表示原生调用已返回（包括聚焦已有标签页），随后请调用 `documents.read` 重新发现活动文档；结果不确定时查询 `documents.file_result`。

`documents.read.state.hostObserved=false` 可能仅表示当前未观察到项目/文档，Editor 命令服务仍可用，不能据此拒绝授权 OPEN。

### Server-Sent Events (SSE)、资源订阅与任务等待

- **SSE 流（`GET /mcp`）**：完成 `initialize` 与 `notifications/initialized` 后，客户端可携带 `Accept: text/event-stream`、`MCP-Session-Id` 与 `MCP-Protocol-Version`（启用 `requireAuthForRead` 时还需 `Authorization: Bearer <token>`）打开 `GET /mcp` 流。流运行在独立的有界执行器上，与 4 线程 POST 请求池隔离，避免长连接饿死工具调用或资源读取。
- **资源订阅**：`initialize` 声明 `resources.subscribe: true` 与 `resources.listChanged: true`。使用任意受支持的资源 URI 调用 `resources/subscribe` 与 `resources/unsubscribe`（未知 URI 返回 JSON-RPC `-32002`）。服务器直接订阅 Turboism SDK `EventBus`（`ProjectDocumentLifecycleEvent.After`、`HistoryLifecycleEvent.After`、`ModelUpdateEvent.After`、`SelectionChangedEvent`、`TextureAtlasLifecycleEvent` 与 `PluginLifecycleEvent`），无需轮询即可推送 `notifications/resources/updated` 与 `notifications/resources/list_changed`。
- **重放游标与 `EVENT_GAP`**：每个会话维护带单调递增序号的有界环形缓冲区。使用 `Last-Event-ID: <seq>` 重连时会按顺序重放遗漏事件；若 `<seq>` 落后于保留下限游标，服务器返回 HTTP `409 Conflict` 与 `code: "EVENT_GAP"`，提示客户端从最新资源快照重新同步。
- **异步任务完成与 `awaitTimeoutMs`**：所有异步任务域在终态转换时都会推送 `notifications/turboism/job_completed`，并接受可选的有界 `awaitTimeoutMs`（`0..60000`）参数，通过 `CompletableFuture` 或请求取消立即唤醒，不阻塞 Cubism UI 线程或 `McpHostWorkLane`。
- **Stdio 桥接**：`TurboismMcpBridge` 在 `notifications/initialized` 成功后会自动打开伴随 `GET /mcp` SSE 读取器，将推送的 JSON-RPC 通知与 POST 响应一并转发至 stdout（可通过 `-Dturboism.mcp.bridge.sse=false` 禁用）。会话销毁（`DELETE /mcp` 或空闲过期）时会自动清理订阅、环形缓冲区与打开的 SSE 流。
