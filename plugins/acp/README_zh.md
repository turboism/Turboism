---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.acp
version: 0.68.42
kind: feature
status: preview
delivery: store-candidate
category: integration
tags: automation, acp, agent
turboismApi: "[0.70.20,)"
requiresCubism: true
interface: swing
---

# Turboism ACP

> **Turboism 官方插件** · **状态：预览版**

打开 Agent 对话窗口与 Agent 设置窗口，通过内置原生接入与 Agent Client Protocol (ACP) v1 驱动用户安装的 Agent，并通过免凭据 stdio 桥接接入本地 Turboism MCP 服务器。


| 项目 | 值 |
|---|---|
| 版本 | `0.68.42` |
| 插件 ID | `dev.turboism.plugin.acp` |
| 分类 | `integration` |
| 标签 | automation, acp, agent |
| 需要 Cubism | 是 |
| 界面模式 | `swing` |
| 许可证 | 项目许可证 |

### 原生接入与本地会话

- 参考 [Paseo 的 providers 设计](https://paseo.sh/docs/providers.md)，插件内置三种原生协议适配，不要求用户安装 Node SDK 或 ACP 包。Pi 的 Turboism MCP 桥接扩展随插件分发。
- 模型来自 CLI 的实际目录；权限模式等控件只在 harness 支持时显示。Pi 和不提供权限选项的 ACP Agent 不显示权限占位按钮。可操作控件使用正常前景色。
- 在输入框中切换 Agent，可以继续当前会话。点击 **新建** 可开始独立会话。
- ACP 按 Agent、启动命令、协议和工作目录分别记录原生会话 ID 和已同步的位置。切回原 Agent 时，优先恢复它自己的会话。
- 切换 Agent 后，ACP 会在下次发送时自动附上本会话中该 Agent 缺少的消息、工具结果和附件名称。
- 交接内容包括近期消息及较早的请求和工具结果摘录，长度有限。附件仅保留名称。
- 离线时也能浏览本地会话。首次连接各 Agent 时，插件导入它原来的本地索引。请先用原 Agent 打开旧会话，以便保存它能回放的历史。
- 自定义命令继续按 ACP 解释；原版 CLI 请从其对应 harness 入口选择。


## 功能概述

- 打开两个 Swing 窗口：**Agent**（对话）与 **Agent 设置**。
- 直接接入原版 `claude`、`codex`、`pi`，无需另装 ACP 适配器；Gemini CLI、OpenCode、Devin CLI 使用各自 ACP 模式，Antigravity 使用 `agy-acp`。已有 ACP 适配器和自定义 ACP 命令继续兼容。
- 按 ACP v1 契约驱动 `initialize`、`authenticate`、`session/new`、`session/load`、`session/resume`、`session/prompt`、`session/cancel`、`session/close`、`session/list`、`session/update`、`session/request_permission`、`session/set_config_option` 与 `logout`。
- 将 Turboism MCP 服务器作为 ACP stdio MCP 服务器接入，使 Agent 可以使用 Cubism 工具。HTTP 端点保留为只读回退，用于仅声明 HTTP MCP 支持的 Agent。
- 提供内嵌的可编辑快捷指令界面，包括 **创建新插件**、**安装并启用插件** 与 **提交插件**，覆盖 Java 插件、Python 插件和 Python 脚本，并链接官方插件文档、Python SDK、打包、本地启用及插件目录提交向导；编辑区支持未保存修改离开确认弹窗、按 `Esc` 键返回对话视图以及空列表创建引导。
- 在 PATH 与常见安装目录中检测 Agent 可执行文件，未配置时自动选择首个可用 ACP Agent；持久化插件自有状态（已选 Agent、自定义命令、持久会话 ID、初始指令）并保留用户自定义配置。
- 区分原生协议与 ACP：Claude Code 使用 stream-json、Codex 使用 app-server、Pi 使用 RPC；检测时检查原生模式或 ACP 握手，harness 选择菜单只显示可用项。
- 支持安全命令启动探测（验证 OS 级可执行性并兼容 Windows `.cmd`/`.bat` shim），并在窗口打开及连接失败时提供明确的不可用原因与日志输出。
- 以事件驱动方式按轮捕获原生撤销检查点（包含已取消或失败但产生部分写入的轮次），直观展示本轮新增的模型步数并支持一键回滚或重做整轮变更。检查点仅覆盖主文档的原生撤销栈（`CubismHistory.snapshot()`），不含独立子编辑器的 `UndoManager`；持久化会话日志仅保存只读步骤摘要。
- 提供覆盖 5 类 Cubism 模型实体（`ArtMesh` 图形网格、`Warp Deformer` 弯曲变形器、`Rotation Deformer` 旋转变形器、`Part` 部件与 `Parameter` 参数）的行内 `@` 提及补全，支持按显示名称、精确 ID 或父级分组进行不区分大小写的模糊匹配（最多展示 50 条候选，并与 `/` 斜杠补全互斥）；同时在输入框上方提供事件驱动、可点击开关的视口选区上下文标签（单轮提示词上下文最多序列化 20 个已选对象与 20 个已解析 `@` 实体）。

## 要求与兼容性

- SDK API 范围 `[0.70.20,)`。
- 用户安装并已配置登录／模型的原版 CLI，或 ACP v1 兼容 Agent 可执行文件，可从 PATH 访问或在 **管理 Agent…** 中配置为自定义命令。
- 需要 MCP 工具访问时，由捆绑的 `dev.turboism.plugin.mcp` 插件提供 Turboism MCP 服务器。
- 需要已安装的 Cubism Editor 宿主；插件不在独立预览中运行。

<!-- compatibility:begin -->
**Cubism Editor 版本支持（自动生成）：** 全部审核版本（5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05，共 21 个精确版本）.
完整功能（审核版本）：5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05。
完整矩阵: [compatibility matrix](../../compatibility/cubism/plugins_zh.md)
<!-- compatibility:end -->

## 安装与启用

- 插件随 Turboism 捆绑发布，默认启用，并同步上架**插件市场**。
- 在输入框中选择 Agent；自定义命令在 **管理 Agent…** 中配置。

## 使用方法

1. Open Agent from the main toolbar.
2. 在输入框中选择 Agent，选择后自动连接。下拉菜单中的 **管理 Agent…** 集中提供可执行文件检测、登录／退出、自定义命令与重新连接。
3. 在输入框中选择模型和思考程度。点击输入框左上角的按钮切换工程权限。绿色 **读** 会阻止通过 ACP 桥接修改工程，橙色 **写** 允许创建参数、绑定变形器等操作。新会话会沿用上次选择。
4. 点击 **＋** 选择文件或图片，也可用 Ctrl/Cmd+V 粘贴剪贴板图片与文件。普通文字复制、剪切与粘贴保持原有行为。附件先显示为可移除的草稿标签，也支持不输入文字、直接发送附件。
5. 在输入框中输入 `@` 可按名称、精确 ID 或父级分组模糊搜索并插入当前模型实体（`ArtMesh`、`Warp Deformer`、`Rotation Deformer`、`Part`、`Parameter`），最多展示 50 条候选，并与 `/` 斜杠补全互斥。在 Cubism Editor 中选中对象后，点击输入框上方的选区标签即可在“随下一轮发送附带选区上下文”与“暂停附加”之间切换（单轮最多附带 20 个已选对象与 20 个已解析 `@` 实体）。
6. 在读写按钮右侧的菜单中选择 Agent 审批方式。点击右上角齿轮可登录和设置初始提示词。首次打开 Agent 窗口时会显示新手教程。点击状态栏或设置页底部的 **新手教程** 可重新打开，第 2 页介绍界面操作与工程读写权限。
7. 使用 **快捷指令** 处理常见建模任务。**创建新插件** 会为 Java 插件、Python 插件或 Python 脚本发起 Turboism 扩展开发请求。**安装并启用插件** 负责打包并指导本地安装与启用。**提交插件** 运行提交前检查并准备上传到插件目录。快捷指令列表为空时，内嵌编辑器会引导点击 **添加指令** 创建；存在未保存编辑内容时离开会弹出确认对话框（**放弃未保存的更改？**），按 `Esc` 键可快速返回对话视图。

### Mistral Vibe

1. 使用 `uv tool install --python 3.14 mistral-vibe` 安装 Mistral Vibe。
2. 运行 `vibe-acp --setup` 配置访问权限。
3. 在 **管理 Agent…** 中刷新列表并选择 **Mistral Vibe**。

Turboism 会启动 `vibe-acp`，并通过 stdio 自动接入 MCP 桥接，无需编辑 Vibe 配置文件。

### 工具调用外观

Agent 设置默认启用 **工具调用使用卡片外观**。
取消勾选后，工具名称与状态将以纯文本显示，展开的详情保持可见。
窗口会立即保存该偏好。

### 插件编写、启用与上传

- **通过 ACP 编写**：使用 **创建新插件**，或直接向 Agent 描述需求。Agent 会阅读 `turboism://guides/plugin-development`，遵循官方文档与公开 SDK，并在本地项目文件夹中写入文件。Java 插件以 `compileOnly` 方式针对 `dev.turboism:sdk` 编译。Python 插件与脚本使用 Python 3.10+ 及生成的 `turboism-sdk`。
- **Python 清单**：Python 插件使用 `plugin.json`，其中默认包含 `"schemaVersion": 3`（兼容 `3` 至 `5`，仍接受旧版 `2` 并输出弃用警告）、`"language": "py"`，以及相对 `entry` 文件或 `entry: "file.py:Symbol"`。Python 脚本使用位于 `<turboism.home>/scripts/<script-dir>/` 的 `script.json`，其中包含 `"schemaVersion": 2`。
- **打包结果**：Java 插件通过模板 Gradle 构建生成 JAR。Python 插件生成 ZIP，`plugin.json` 位于根目录或唯一顶层文件夹内。运行时会在安装前校验清单、权限、API 范围与入口文件，并拒绝不安全的 ZIP 路径。
- **启用插件**：打开 **Turboism → 插件管理…**，选择 **安装** 并选中 JAR 或 ZIP 文件，确认本地／未验证来源提示。声明 `hotReload` 的插件可立即生效，其余插件需重启 Cubism。使用 **启用** 或 **禁用** 修改目标状态，并在重启后确认实际状态。经用户批准的手动 Python 备用方式：将完整插件文件夹复制到 `<turboism.home>/plugins/<plugin-dir>/`，确认 `disabledPlugins` 中没有该插件 ID，然后重启 Cubism。脚本无需启用操作，将脚本文件夹放入 `<turboism.home>/scripts/` 并通过 `ScriptService` 调用即可。
- **提交或上传插件**：使用 **提交插件** 对 ID、版本、清单、语言、权限、许可证、README、兼容性和测试证据进行提交前检查。通过[插件目录提交页面](https://turboism.dev/plugins/submit)的直接上传或 GitHub Release 导入提交包。向导会运行预检并打开审核 PR。插件目录采用审核制，提交不保证收录。
- **审批边界**：Agent 在项目外写入文件、启用本地插件或向外部服务上传包之前必须先征求用户确认。ACP 永远不会从浏览器登录中获取 GitHub 凭据。

### 图片与文件

- ACP 默认折叠工具结果。展开工具摘要后，点击具体工具即可查看输出和图片。收起详情后会释放缩略图。
- 消息里的图片和独占一行的 Markdown 本地图片引用仍会直接预览。远程图片和无法读取的图片保留为文字。
- 每次最多 8 个附件，总大小不超过 4 MiB。图片预览限制源图不超过 2000 万像素，并缩放至 560×320 范围。文件读取与图片解码在后台完成。
- 发送格式遵循 Agent 的 ACP `promptCapabilities`：支持图片时使用图片内容块，支持 `embeddedContext` 时使用嵌入资源，否则磁盘文件使用本地资源链接。剪贴板图片需要图片或嵌入资源能力；无法发送时保留草稿，便于更换 Agent 或附件。
- 所选内容会交给本地启动的 Agent；该 Agent 可能按自身配置发送至远程模型服务。附件不写入插件设置。

### MCP 接入方式

- 当 MCP 服务器发布 stdio 启动描述符时，会话以 `{name:"turboism", command, args, env:[]}` 接入，桥接进程自行携带持久化的 bearer token。Agent 可以使用读写工具。
- stdio 写入收到 HTTP 401 时，桥接会重新读取令牌，仅在令牌已变化时重试一次。认证仍失败时明确返回认证错误，不会降级为只读；无需手动把令牌交给 Agent。
- 当只有 HTTP 端点可用且 Agent 声明 HTTP MCP 支持时，会话以只读形式接入端点；写操作仍受 bearer token 限制，该 token 从不离开 MCP 状态目录。
- 当两种形式都不可用时，会话不带 MCP 工具运行。

### 已连接但没有回复

“已连接”只表示 ACP 握手成功。若 Agent 以 `end_turn` 结束本轮请求，却没有返回文字、思考、图片或工具事件，插件会显示空回复错误，而不再显示“已完成”。检查所选模型、服务商凭据和 Agent 日志后重试。

OpenCode 1.15.13 在模型接口返回鉴权错误时，可能只返回 `end_turn` 和零 token 用量，隐藏实际错误。使用本地模拟接口对照验证，1.18.4 会返回明确的鉴权错误；遇到此情况请更新 OpenCode 并重新连接，再根据错误检查模型配置。

## 功能能力

| 能力 | 用户效果 |
|---|---|
| `automation.agent.acp` | 通过 Agent Client Protocol v1 连接用户安装的 ACP 兼容 Agent。 |
| `cubism.editor-history.move` | 回滚或重做单轮检查点时，移动当前文档的原生撤销历史游标。 |
| `cubism.editor-history.read` | 读取当前文档的原生撤销历史快照，用于捕获与校验每轮检查点。 |
| `mcp.client` | 通过免凭据 stdio 桥接将本地 Turboism MCP 服务器接入 Agent 会话，HTTP 端点作为只读回退。 |
| `ui.window` | 打开 Agent 对话窗口与 Agent 设置窗口。 |

## 权限

| 权限 | 作用域 | 请求原因 |
|---|---|---|
| `turboism.action.register` | `application` | 注册打开 Agent 窗口的动作。 |
| `turboism.ui.toolbar.main.contribute` | `application` | 在主工具栏 Turboism Home 旁添加 Agent 按钮。 |
| `turboism.config.plugin.read` | `application` | 恢复已选 Agent ID、自定义命令、持久会话 ID 与初始指令。 |
| `turboism.config.plugin.write` | `application` | 持久化上述插件自有状态；不存储 Agent 凭据与 MCP 授权。 |
| `turboism.file.read` | `application` | 在 PATH 与常见安装目录检测用户安装的 Agent 可执行文件。 |
| `turboism.file.write` | `application` | 保存本地会话索引和原生 Pi 会话，创建临时 MCP 配置与扩展文件。 |
| `turboism.process.run` | `application` | 启动并管理所选 Agent 可执行文件。 |
| `turboism.mcp.connection.read` | `application` | 读取当前 MCP 连接快照（含免凭据 stdio 启动描述符）并订阅端点变化，使已接入会话重连。 |
| `turboism.event.subscribe` | `application` | 订阅当前工程、文档、选区变更及原生撤销历史生命周期事件，使 Agent 窗口顶部目标工程标题、输入框选区上下文标签、模型实体索引与单轮检查点保持实时更新。 |
| `turboism.cubism.project.read` | `application` | 读取当前 Cubism 工程与文档名称，用于在 Agent 窗口顶部显示目标工程。 |
| `turboism.cubism.selection.observe` | `application` | 以事件驱动方式监听编辑器选区变更事件，无需轮询即可刷新输入框选区上下文标签。 |
| `turboism.cubism.model.observe` | `application` | 监听已确认的模型设置变更与原生撤销历史生命周期事件，无需轮询即可刷新 ACP 目标 SDK 选择器与单轮检查点。 |
| `turboism.cubism.model.read` | `application` | 读取当前 Cubism 模型的目标 SDK 版本、宿主支持的版本列表及用于单轮检查点的原生撤销历史快照。 |
| `turboism.cubism.model.write` | `application` | 在 ACP 输入框切换目标 SDK 时写回当前 Cubism 模型的目标版本，并在回滚或重做单轮检查点时移动原生撤销游标。 |

## 隐私与数据

- ACP 在插件状态目录的 `conversations/<id>/` 中以明文保存会话。请像保护工程文件一样保护这个目录。
- `metadata.json` 记录各 Agent 的会话绑定和同步位置。`messages.jsonl` 记录请求、回复、工具结果、时间和附件名称。工具结果可能包含敏感信息。
- 插件直接读写本地文件，无需历史服务。它不会在这份记录中保存思考事件、原始工具输入或附件原件。
- MCP bearer token 从不进入 ACP 负载、命令行参数、环境变量、界面文本或日志；stdio 桥接在 MCP 插件状态目录内读取它。
- 仅在用户启用视口选区上下文或使用 `@` 提及时，插件才会将受上限约束的模型实体元数据（单轮最多 20 个已选对象与 20 个已解析 `@` 实体）附加到发送给本地 Agent 进程的提示词上下文中。
- 提示词与转录内容只发送到本地启动的 Agent 进程。

## 状态与限制

- 预览版插件：接口与持久化状态格式可能在版本间演进。
- Agent 端功能（持久会话、模型选择器、模式）取决于各 Agent 声明的能力。

## 故障排除

- **连接失败提示“找不到可执行文件”**：在 **管理 Agent…** 中设置自定义命令，或安装任一可检测的 Agent 使其位于 PATH。
- **“Agent 需要登录”**：点击 **登录…** 完成 Agent 的认证方式后重新连接。
- **会话中 Cubism 工具不可用**：Agent 转录会报告 MCP 以可写（stdio 桥接）、只读（HTTP）或未接入的形式挂载。检查 `dev.turboism.plugin.mcp` 插件是否已启用并启动。
- **无法加载会话**：保存的持久会话可能已失效；插件会自动回退到新会话。

## 更新日志

### 0.68.42

- 将内置 ACP Agent 目录外置到 `agent-profiles.json`，支持按配置注入环境变量与备用参数探测（包含 Gemini CLI `--acp` 及 `--experimental-acp` 回退），并将内置目录扩展至 31 个国内外 ACP Agent 及配套单色图标。

### 0.68.41

- 新增 Mistral Vibe ACP Agent，自动检测 `vibe-acp`，支持登录配置并自动挂载 MCP。
- Agent 设置新增 **工具调用使用卡片外观**；关闭后以纯文本显示工具调用并保留展开详情。
- 快捷指令嵌入 Agent 主窗口并提供 **返回 ACP** 按钮；插入或发送后自动返回对话。
- 为内嵌快捷指令编辑器新增未保存修改离开确认弹窗（**放弃未保存的更改？**）、按 `Esc` 键返回对话视图的键盘导航，以及列表为空时的创建引导（**添加指令**）。
- 修复多行工具卡片的边框与状态重复绘制，并移除提问窗口选项标题的白色背景。
- 新增选区监听权限，保持输入框的选区上下文最新。

### 0.68.40

- 增强行内 `/` 斜杠补全：在统一的 Agent、本地与快捷指令目录上支持不区分大小写的模糊匹配，保留 ACP 指令说明与输入提示，支持草稿中间局部替换及自动选中 `<...>` 占位符。
- 在快捷指令弹窗中新增实时搜索与 **插入** 按钮，保存或删除后立即刷新行内补全目录，并支持空闲时携带暂存附件发送快捷指令。
- 新增覆盖 `ArtMesh`、`Warp Deformer`、`Rotation Deformer`、`Part` 与 `Parameter` 5 类模型实体的行内 `@` 提及补全（支持按名称、精确 ID 或父级分组模糊匹配，最多 50 条候选，与 `/` 斜杠补全互斥）以及事件驱动的可开关视口选区上下文标签（单轮最多序列化 20 个已选对象与 20 个已解析 `@` 实体），并补齐清单中的选区监听权限声明。

### 0.68.39

- 从右键菜单或左滑操作删除会话前增加确认对话框，针对已置顶会话显示醒目警告并默认聚焦取消按钮。
- 将会话导出为 Markdown 时，若目标文件已存在则弹出覆盖确认对话框。
- 在侧边栏搜索空状态中新增 **清除搜索** 按钮，便于快速重置无匹配结果的搜索词。

### 0.68.38

- 将 `AcpProcessTransport` 中的后台子进程轮询与退出宽限轮询替换为 POSIX 进程组隔离和事件驱动终止。

### 0.68.37

- 在“安装与启用”一节中补充插件市场获取方式，与随包安装并列。

### 0.68.36

- 工具卡首行改用 MCP 工具的本地化简称，并在状态标签左侧保留原始的 `turboism.*` 工具 ID。
- 为全部 215 个 MCP 工具补齐英文、简体中文、繁体中文、日文与韩文简称。

### 0.68.35

- 修复本地化 README 并使 Cubism 兼容性文档与自动生成的兼容性矩阵保持一致。

### 0.68.4

- 将内置 Pi MCP 扩展脚本从 `native/` 迁至 `extensions/`，满足插件包内容安全校验规则。

### 0.68.1

- 使用框架调度器清理窗口，阻止停用或重新启用后的旧打开任务重建窗口。

### 0.1.0

- 初始版本发布。

## 支持与许可证

- 通过 Turboism 支持渠道报告问题。
- 与 Turboism 采用相同许可分发。

## 输入框控制项

- Agent 选择器使用所选 Agent 自身的图标；自定义 Agent 使用终端图标。
- 模型、思考程度和权限使用纯文字选择器，可选值来自 ACP `configOptions`。
- 快速模式（闪电）和计划模式（清单）仅显示图标，悬停提示和无障碍名称保留当前值。只显示当前 Agent 实际提供的控制项；支持情况可能随 Agent、适配器版本、模型或会话变化。未显示不代表安装异常。其他会话模式仍使用文字选择器。
- 思考和连续工具／命令调用使用纯文字折叠行，不添加装饰图标。

## UI 参考与致谢

本插件的部分聊天 UI 参考了 [Paseo](https://github.com/getpaseo/paseo)，包括紧凑输入框、Agent 身份图标、按能力显示的模式控制项，以及思考／工具活动的折叠展示。Swing 实现由 Turboism 维护。

图标来源、上游版本、修改说明及许可证见[Agent 图标署名说明](src/main/resources/META-INF/licenses/agent-icons.md)。插件随附 Paseo 的许可证及第三方声明，以及 Lobe Icons 的 MIT 许可证。Agent 名称和标识归各自权利人所有；本插件与 Paseo 或相关 Agent 提供方不存在隶属或背书关系。

### 初始提示词与参考资料

[Initial instructions and references](README.md#initial-instructions-and-references)

功能图标统一采用 Lucide v0.468.0，Agent 图标保持各自品牌。草稿中的图片显示裁切缩略图；文件卡片显示中间省略的文件名、文件类型，移除按钮的悬停提示保留完整文件名。

工具图片保持 image/resource 类型，并增加与 ACP 工具调用关联的有界缩略图标签。完整渲染结果可显示工具报告的 capture、文档/模型、revision、尺寸和合法裁剪偏移；pose-grid 按精确 imageContentIndex 匹配帧，包括元数据重排。索引歧义、信息缺失/超限或元数据单独到达时，只标明工具归属，不猜测 pose。标签先脱敏再截断，不表示图像新鲜度、视觉质量或模型已消费图片；普通 Agent 消息图片的显示保持原状。

内置 Pi MCP 桥接优先请求 2025-11-25，后续 HTTP 请求和通知使用 initialize 返回的受支持协议版本。初始化不预先发送版本头，配置里的旧版本头不能覆盖协商；兼容已知 2025-06-18/2025-03-26/2024-11-05 返回值，未知版本在目录发现前拒绝。这些通路已有离线假 provider/stdio/HTTP 和 Swing 组件证据，不属于真实 CLI 或 Cubism 完整验收。


ACP 工具更新没有非空 `content` 时，使用 `rawOutput` 展示原始结果；MCP 图片和嵌入资源保持类型，普通收据保持可读和脱敏。已有 `content` 时以其为准，不混入 rawOutput 图片；展示回退不会改变 Agent 报告的工具状态，也不证明宿主提交或模型看图。
