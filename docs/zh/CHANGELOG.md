[English](../en/CHANGELOG.md) / [简体中文](../zh/CHANGELOG.md) / [日本語](../ja/CHANGELOG.md) / [한국어](../ko/CHANGELOG.md)

# 更新日志

Turboism 的所有重要变更都记录在本文件中。

格式遵循 [Keep a Changelog](https://keepachangelog.com/zh-CN/1.1.0/)，版本号遵循语义化版本规范。

## [Unreleased]

## [0.70.20] - 2027-01-01

### 新增

- 新增官方内置插件：**建模辅助线（Modeling Guide）** 与 **参数锁（Parameter Lock）**，并将 **Turbo Mesh** 正式上架插件市场；新增仅源码开发态（`development-only`）插件：**虚拟骨骼变形器（Virtual Bone Deformer）**（支持 Spine 2D FK/IK、4 自由度物理、LBS/DQS 烘焙、画布空间批量曲面关键帧写入与隔离导出）与 **旋转链 IK/FK（Rotation Chain IK/FK）**。
- 新增宿主画布覆盖层渲染与指针/取消分发桥接、原生 CAFF 文档归档扩展 API 与生命周期钩子、`ModelSelectionService`（支持全部对象类型、多选与清空选择）、单 ArtMesh 纹素密度指标与独立**纹理图集统计**窗口，以及绑定图像替换与 PSD 重载 UV Alpha 覆盖诊断。
- 扩展 SDK、时间轴与 MCP 能力：新增二维点关键帧空间拐角、纯选区变速与贝塞尔段偏移粘贴、无缝循环闭合与 `exactLoop` 导出、`AnimationParameterGroup` 投影与无损 `attrFrameStep`、跨版本 MOC3 能力矩阵与保真度损失报告、跨 ArtMesh 蒙皮与 Glue 权重迁移、保留绑定的局部网格拓扑编辑、60 Hz 物理/VTS 面捕审计、无光栅区间扫描（`turboism.validation.interval_scan`）、事件驱动草稿会话、SSE 流与离线静态 MCP 帮助目录。
- 将参数控制器（Parameter Controller）的永久时间轴烘焙与非破坏性 `PreviewSceneCache` 预览缓存彻底分离：`bake()` 与 `bakeParameterControllers()` 以可选的 `headControllerGuids` 计算组过滤执行显式永久烘焙，`refreshPreviewCache()`、`hasPreviewCacheForFrame()`、`countPreviewCachedFrames()` 与 `clearPreviewCache()` 在不改动永久关键帧的前提下检查与管理预览状态，并提供对应的 MCP 工具 `bake`、`refresh_preview_cache`、`clear_preview_cache` 以及 `preview_cache_frame`/`preview_cache_range` 读取查询。
- 新增仅源码开发态（`development-only`）插件：**模型模板工作台（Model Template Workbench）**（事件驱动的模板浏览与管理、试运行 ArtMesh 映射检查与合并配置）、**视口单显栏（Viewport Solo Bar）**（建模画布上方的单显切换栏，实时显示目标计数并提供变暗/隐藏预设）与 **蒙皮权重工具（Skinning Weight Tools）**（跨 ArtMesh 的 Glue 蒙皮权重迁移、试运行未匹配顶点画布预览与权重清理预设）；AutoFace 支持按部件的变形器分割与 7 区域动作滑杆；口型（LipSync）与眨眼（EyeBlink）特效可烘焙为可编辑参数曲线；新增与 `AnimationTrack.setStartFrame` 对齐的原生整轨平移 API；新增 11 列参数 CSV 导出与预检导入，支持 `replaceExisting` 导入与 `emptyGuid` 模板导出（Cubism 5.0.00–5.3.05）；实现无头选择性与镜像形状粘贴选项描述符（Cubism 5.2+）。
- 新增启动器**安全模式**（崩溃恢复与批量禁用插件）、无损**受限模式**、`turboism://` URI 深链拉起、便携配置导出/导入、插件市场回滚/批量更新/变更日志预览、WebDAV 远程快照浏览器、**ACP** 会话搜索/重命名/置顶/Markdown 导出、**设置**默认值契约与跨页签搜索、**快捷键**按键搜索与 JSON 方案，以及**命令面板** `@` 实体提示与快捷键同步。
- 新增对称四阶段 `ImportLifecycleEvent`（`BeforeVeto`、`Before`、`On`、`After`）与纯事件驱动的导入生命周期协调器，覆盖全部会修改文档的导入命令（CSV 模型与参数导入、模型部件包导入、从动画导入场景、动作导入以及 `PartPackageService.importParts`），使导入与 `ExportLifecycleEvent` 对齐，并为插件新增 `turboism.cubism.import.observe`/`intercept` 权限。
- 支持从多条音轨烘焙口型关键帧并拟合贝塞尔曲线。新增阶跃响应图，方便查看物理效果。
- 支持导出两种分辨率的 NIZIMA 资源包，并可为 PNG 和 PSD 导出指定背景色。
- ACP 新增 Mistral Vibe 支持。MCP 支持设置工具访问权限和轮换访问令牌。

### 变更

- **破坏性变更（Python SDK）**：将 50 个 Python SDK 接口族中与 `@dataclass(frozen=True)` `SdkRecord` 字段同名的零参数实例访问器统一为只读 `@property` 属性（共涉及 113 个接口属性、32 个非记录代理类如 `BeforeVeto`/`Before`，以及 3 个记录非组件覆写），使接口、非记录代理与记录变体具备一致的多态属性访问方式，并彻底移除生成的 `# pyright: ignore[reportIncompatibleMethodOverride]` 抑制注释（例如 `event.kind()` -> `event.kind`）。完整受影响符号清单与迁移示例请参阅 [Python SDK 接口属性迁移指南](../python-sdk-property-migration.md)。
- 将运行时反射热路径迁移至声明式预绑定调用点表，引入加载会话代际隔离与统一模型打开内存预算，并优化物理瞬态热路径、渲染通道拓扑纪元、软引用图集 LRU 缓存、纯内存解析 `DRY_RUN` 姿势求解以及 PSD/PNG 加载性能。
- 对齐 `EDIT_MULTIKEY`、`EDIT_MULTIKEY_FOR_ARTPATH`、网格绘制顺序命令与 `EditorMotionExportOptions` 的原生 Cubism Editor 语义，并在插件管理中展示结构化失败诊断与过滤日志跳转。
- 批量重命名现支持多种对象类型，自动生成网格时可选用预设。
- 永久参数控制器烘焙在 Cubism Editor 5.2.00–5.3.05 上改为严格无头同步执行，不再触发 Swing 模态对话框或计时器；`headControllerGuids` 输入经校验去重并保持宿主执行顺序；烘焙入口前新增 JSON 外置化的 `CFrame` 预检，以带诊断信息的 `IllegalStateException` 取代静默返回 `false`；21 JAR 静态宿主校验现已覆盖全部已审核 Cubism Editor 版本（5.0.00–5.3.05）中新增的烘焙与预览缓存选择器。
- 整合本批性能优化：拖拽安全的物理编辑与原地图表更新、异步暂存且按序并行的 GIF 导出（支持安全取消/放弃与事件驱动进度）、更快的 PSD/PNG 加载与 MOC/NIZIMA 导出、网格镜像与建模笔刷热路径缓存、按窗口状态触发的 ACP 选区刷新，以及延迟启动织入与宿主类加载。

### 已弃用

- `previewBake()` 与 `previewBakeParameterControllers()`（以及 MCP 的 `preview_bake` 工具）已弃用，作为 `bake()` / `bakeParameterControllers()` 的二进制兼容别名保留；请改用显式永久烘焙或非破坏性预览缓存 API。

### 修复

- 恢复 `main` 分支的 21-JAR 静态宿主表校验基线，打通文档格式检查引导与 CAFF 宿主映射，并在 SDK 写入服务上统一强制语义生命周期与否决护栏。
- 修复 Python SDK 网关编解码（`OptionalLong`、`BigDecimal`/`BigInteger`、`SdkWritableStream`、重载关键字参数绑定）、每所有者 FIFO 回调派发、ZIP 扩展守卫以及 Python AST 扫描规则。
- 修复动作导入 Undo 与无损叠加合并、历史面板 Swing 宿主 ID 解包与本地化目标词元，并统一全部 44 个官方内置插件的安装与分发说明文案。
- 更新纹理时会重新加载 GPU 纹理，并以相对路径保存纹理引用。
- 整合本批数十项较小修复：曲面变形器（Warp Deformer）分割重采样、物理烘焙步进采样与稀疏回写、关键帧形状移动保留与 BlendShape 关键帧路由、动作淡入淡出时间合并、部件面板重新挂载、NIZIMA 导出原子性、纹理图集统计状态、视口单显设置、蒙皮权重工具反馈、历史面板解码与分组合并、ACP 快捷命令编辑守卫，以及 Python SDK EDT 亲和守卫。

## [0.70.19-beta.1] - 2026-12-25

### 新增

- 新增 Cubism 5.3 创作能力：支持 Part 混合/合成模式、模型别名（Model Alias）管理、ArtPath 属性与自定义笔刷纹理、形态动画（FormAnimation）编辑，以及 Cubism 5.0–5.1 纹理图集支持。
- 扩展 SDK 与 MCP 创作工具：新增 Wave 1–3 参数化 `EditorCommand` 命令、变形器包含关系校验（`validateContainment`）、ArtMesh 拓扑编辑与绘制顺序平移（`shiftDrawOrders`）、统一插值与 BlendShape 烘焙、参数控制器（Parameter Controller）、异步物理与 MotionSync 烘焙、动画特效与模板以及表情/姿势服务。
- 统一历史面板词汇体系，完整覆盖 46 类原生 `ACUndoable` 解码器、17 种 `SimpleUndo` 载荷、结构化曲面变形归因以及二层 Swing `UndoManager` 接入（`TURBOISM_SWING_UNDO_HOOK`）。
- 升级 Python SDK v3，提供参数名、枚举与流式辅助接口、预检机制、EDT 只读回调，以及加固的每工作进程 Windows Job Object 与 PEP 578 沙箱。

### 变更

- 将 FlatLaf 启动（`EarlyThemeAppearanceBootstrap`）、`RecentPreview`、`ExternalPsdEdit`、`PasteInPlace`、设置界面及运行时监视器全面改为事件驱动并结合 O(1) 前缀路由，消除轮询开销。
- 优化视口渲染、编辑响应与存档性能：引入 `ClipMaskScissorBridge`、`GlDeleteQueue` VBO 快速路径、`EditableMeshRenderOptimizer`、`SkippedFrameMeshSetupElisionBridge`、`WarpDeformEditBridge`、`ANIMATION_BAKING` 脏参数缓存、`FastPngEncoder` 压缩器池、流式 XML 存档以及 `TURBOISM_MEMORY_LEAK_MITIGATION`。
- 扩展 21 类宿主静态校验体系（Cubism 5.3.04 共 `1,952` 项选择器全部静态通过）并引入成员绑定 sidecar。
- 调整自动网格参数滑块行为：拖动过程仅在内存中实时生效，仅在手动点击保存预设时写入磁盘。

### 修复

- 修复 `EditorSwingHistorySliceLoader`（`TURBOISM_SWING_UNDO_HOOK`）与 `DeformerLifecycleSliceLoader` 在真实 Cubism 宿主 Bootstrap `ClassLoader` 环境下因 `getClassLoader()` 为 `null` 导致的空指针异常。
- 为 `external-psd-edit` 与 `recent-preview` 补全 `turboism.event.subscribe` 与 `turboism.plugin.lifecycle.observe` 权限声明，确保全部 42 个内置插件（含 `recent-project-board`）正常加载启用。
- 修复历史面板日文假名残留、`invertClippingMask` 契约对齐问题，并同步递增已变更内置插件的版本号。

## [0.70.18] - 2026-12-22

### 新增

- 全生命周期 Python 插件现在运行于独立的每插件 CPython 工作进程，支持目录热重载与替换、操作系统与 PEP 578 审计钩子分层沙箱、隔离的 `vendor/` 纯 Python 依赖目录、v2 桥接协议（透读事务、`SdkFuture`、类型化 Map、`CubismPlugin` 钩子、Java 继承体系与静态常量）、独立 `turboism_sdk` wheel 分发包、官方启动模板，以及插件市场与自动更新对 `.zip` Python 插件包的完整支持。
- 新增**动画烘焙加速**优化项（`TURBOISM_ANIMATION_BAKING`）及烘焙后视口刷新，并新增经过精选的**重度编辑**性能预设及优化目录冲突约束。
- 扩展 SDK 与 MCP 创作能力：新增 Part、Glue 与 TemporaryDeform API，解锁默认/非默认轴/共享形态/不透明度关键帧写入，统一支持层次感知的旋转与弯曲变形器形变，支持原生 Undo 封装的变形路径编辑、时间轴动画读写与导出、统一物理创作事务、`EditorFileCommand` 命令以及带版本信息的 MOC3 导出包。
- 新增独立的 **WebDAV 备份**状态与凭据窗口、插件自有的 Swing **主题管理器**对话框（`ui-theme`），以及 SDK `Password` 与 `Action` 设置控件。
- **命令面板**现支持展示 Turboism 壳层动作、快捷键徽章、固定命令、分类历史、清空操作以及内联错误提示条。

### 变更

- 使用共享壳层主题令牌与组件重构**插件市场**界面，并为 **MCP 连接**、**插件管理**、**日志**、**更新**与**设置**（含 GraalVM 回退提示文案）补充内联反馈、选择保护、空态/活跃态及本地化细节优化。
- 在启用读取鉴权时强制对 MCP 资源读取与发现接口执行 Bearer 认证，并在发布流程中引入构建期插件产物签名证明与晋升校验。
- 提升渲染、打包与运行时效率：移除 `NativeShaderUniformBridge` 全局锁、优化 `ConstrainedDelaunay` 自动网格与 `MaxRects-BSSF`/`Dalsoo` 纹理图集排布（支持最高 64 MiB 直接 RGBA 预打包缓冲）、实现单次遍历选择观察、为框架更新加入有界并发下载与 HTTP keep-alive 复用、将壳层插件调用移出 EDT，并引入 stat 校验配置缓存、编译式 SDK 代理分发与类转换器多路复用。
- 在不新增字节码钩子的前提下扩展了原生 Cubism 历史记录分类、解码器与生产者。
- **ACP**（`0.68.31`）对齐了 Markdown 表格网格并优化单元格换行排版。

### 修复

- 修复裁剪蒙版缓存身份与视口边界校验、滚轮缩放静止后的清晰重建、`WeaveDeferral` 着色器缝隙竞态、`EditableMeshTopologyOptimizer` 上边界计算、PNG/XML 写异常隔离以及纹理图集事务中的变换保留问题。
- 修复 Windows 自更新缓存与回执因严格文件系统私有 ACL 校验导致的失败问题。
- 为 Windows PowerShell 5.1 启动与配置脚本（`cubism-launch-common.ps1`、`configure_turboism.ps1`）恢复 UTF-8 BOM，避免中文、日文、韩文 Windows 系统启动解析失败。
- 修复 `TURBOISM_ANIMATION_BAKING` 在真实 Cubism 5.1–5.3.04 宿主上的安装校验（强校验真实必选类并跳过不存在的可选夹具类），并为 `dev.turboism.plugin.mcp` 补全 `turboism.cubism.edit` 权限声明，使 MCP 变形路径与蒙皮编辑正常生效。

## [0.70.17] - 2026-12-21

### 新增

- 自动网格 SDK 新增 `AutoMeshCompute.computeBatch`，算法可在单次运行中协调所有选中目标。
- `AutoMeshAlgorithmRegistry` 新增参数与预设控制方法：`parameterValues`、`presets`、`selectedPresetName`、`selectPreset`、`setParameterValue` 与 `setParameterValues`。
- 自动网格 SDK 新增 `AlgorithmParameterDescriptor.ObjectParameter`、`ArrayParameter` 与 `MapParameter`，支持严格规范的 JSON 值、组合默认值、受限集合大小以及类型化嵌套 XML 持久化。
- 插件市场现在显示与 Turboism 网页插件目录共享的下载量和点赞数。桌面端安装与更新插件时会异步上报下载量，点击爱心按钮可为当前安装切换持久点赞状态。

### 变更

- 自动网格请求与结果现在共享 ArtMesh 源基础位置空间，非默认关键帧不再使生成网格偏移。运行时直接应用返回的位置与 UV，拒绝无顶点、无三角形、退化三角形或存在未引用顶点的几何，并从返回布局推导全部存储关键帧。
- 自动网格计算超时现在会取消计算令牌，长时间运行会停止并释放共享计算通道。
- Turbo Mesh 0.1.5 现在要求 Turboism API 0.70.17，新增语义声明式 ArtMesh 求解器，并使其适配源基础位置的自动网格契约。
- 自动网格现在会在运行时无法读取目标源基础几何时拒绝该目标，生成网格不再回退到当前关键帧。
- 被拒绝、被驳回或失败的自动网格运行现在会在状态栏通知之外显示非模态的本地化错误对话框，并复用同一个可见对话框而非叠开新窗口；已应用和已取消的运行仍只在状态栏提示。
- 官方 Cubism BAT 集成现在承受第三方改写：注入块逐字节不变时，块后正文被收编为新的原文，旧备份改名为 `<备份>.<sha8>.previous` 保留；替换 JAR 的工具不再使安装升级失败。
- 注入块新增存在性守卫：Turboism 目录被删除或移动后，官方 BAT 跳过委托并运行原始正文。
- 官方 BAT 已无注入块、旁边却残留无法归属的 `.turboism-original.bak` 时不再跳过该 BAT：备份归档为 `.previous`，当前文件成为新基线，安装继续。
- BAT 集成不再因单个文件失败而中断安装：逐文件记录 `BAT_INTEGRATION_ISSUE` 与 `BAT_INTEGRATION_HINT`（含修复步骤）后继续，退出码 6 只提示、不判失败；手工改坏的注入块先归档再剥离；安装路径含 `&` 等字符不再被拒绝。
- 旧版注入块在升级时统一迁移为带守卫的委托块：无守卫委托块、`JAVA_TOOL_OPTIONS` 形式、最早的 `rem TURBOISM BEGIN/END` 形式均可识别；保留的原始备份丢失时从注入块重建基线，升级不再失败。
- 卸载只移除 Turboism 自己的注入块。正文被外部改动时不再中止卸载；无法证明归属的文件与备份保持原样。
- 未带归属记录的旧版注入块在关闭 BAT 集成或卸载时会被识别并移除，避免升级后卸载留下指向已删除目录的启动块。
- 托管启动不再清空继承的 `JAVA_TOOL_OPTIONS`、`_JAVA_OPTIONS`、`JDK_JAVA_OPTIONS`，只剔除 Turboism 自有项，用户自装的 agent 保持生效。
- 官方 BAT 结构无法识别时，Turboism 原样运行该 BAT 并经 `JAVA_TOOL_OPTIONS` 注入选项，编辑器不会因集成而无法启动。
- 自动网格预设现在以原生风格的类型化 XML 持久化到 `automesh-presets.xml`，使用 `SerializeFormatVersion:2`、`xs.n` 成员名以及按参数描述符生成的 `<i>`、`<d>`、`<b>`、`<s>` 值类型。现有 `automesh-presets.properties` 会自动迁移；预设菜单的“打开设置文件的保存位置”操作会先写入文件，再打开所在文件夹。
- 启动加载窗口的进度文案现在按解析出的语言显示：日语、韩语与繁体中文各有自己的措辞，并与编辑器遵循同一套语言来源（含 `turboism.locale` 属性）。
- 自动网格现在原样写回算法返回的几何，不再拒绝退化三角形或未被引用的顶点。只有缺少顶点或缺少三角形的布局会停止写回，因此生成网格的形状、覆盖范围与变形质量由算法自己负责。

### 移除

- 预览版自动网格 SDK 移除 `AutoMeshRequest.vertexTarget`、`AutoMeshRequest.hasVertexTarget`、`AutoMeshRequest.UNSPECIFIED_VERTEX_TARGET` 与 `AutoMeshAlgorithm.supportsMultiKeyform`。该破坏性变更发生在 1.0 之前。

### 修复

- 修复外部工具改写官方 BAT 后安装升级报错、卸载被 `ShortcutCleanupFailure` 中止的问题。
- 卸载在状态文件损坏时仍能完成：宽松读取取回安装根目录并清理可识别的注入块；快捷方式无法还原时只告警，不再中止卸载。README 新增「最终保底：卸载并重装」步骤。
- 自动网格预设现在只列出真实预设，不再显示“自定义”占位项。编辑参数会更新并持久化当前所选预设且保持选中；编辑器启动时会加载持久化的预设列表、选中项和值；选择器行的预设按钮保持原生顺序与操作，覆盖和删除前会弹出指明预设名称的确认框。
- ACP 声明式 ArtMesh 布点现在基于 ArtMesh 源基础位置空间求解，并通过原生源更新路径写入求解器 UV，使替换后的网格在变形与多关键帧部件上保持纹理。
- 镜像姿态求值与非参数镜像同步现在会在模型实例刷新后恢复 `CParameterSet.updateVersion`，使活动包围盒不再归位。部件面板指纹现包含部件、ArtMesh、ArtPath 与别名的实时绘制顺序，修改绘制顺序后无需重启即可刷新。

## [0.70.16] - 2026-12-18

### 新增

- **原位粘贴（Paste in Place）** 是新的官方插件：可原位复制选中的部件、变形器与艺术网格，每个副本保留在各自原有父节点下和原有图层顺序位置，并保留嵌套子树；原生多选粘贴也会在原位完成。**定向粘贴（Paste to Targets）** 对话框可为每个副本选择目标父节点、名称和 ID。标准安装包现已内置该插件，并同步发布至插件市场。

### 变更

- 本地构建现在会在启动窗口显示深红色 **Local** 徽标，并可自升级到已签名的框架发行版。

### 修复

- **主视图输入法锁定（Main View IME Lock）** 现在会在焦点激活后通过 AWT `InputContext` 子集在中英文输入模式间切换，并让标签以 `ID` 结尾的标识符字段保持英文输入模式。
- 启动更新后，更新窗口现在会显示所跳过 beta 版本的增量更新说明。
- 多选 Inspector 编辑（如剪裁 ID）现在首次确认时就会应用到所有选中对象；拖动选色器会实时在画布上预览颜色。
- **参数批量转移（Parameter Batch Transfer）** 现在按参数面板树顺序排列参数，并在批量转移及撤销/重做后保留扩展插值设置。
- **原位粘贴（Paste in Place）** 现在会在原位粘贴与定向粘贴结果中保留复制的变形器子树，清理 Cubism 生成的临时变形器，为副本名称添加连字符，并扩展可选的目标父节点。
- 修复镜像操作评估临时姿态后包围盒弹回原始位置的问题。

## [0.70.15] - 2026-12-17

### 变更

- MCP 批量调用的 `operations` 改为标准数组 schema，并补充可选字段与嵌套子字段说明，客户端不再丢失属性结构。
- MCP schema 校验一次返回全部问题，并接受 `translate.x`/`translate.y`、`scale.x`/`scale.y` 与 `bounds` 别名。
- MCP 新增 `turboism.authoring.deform_paths.inspect` 与 `turboism.authoring.deform_paths.apply`，可创建、删除并变形原生 Cubism 形变路径，并配套新的 SDK 形变路径服务。
- 活动文档资源新增 Cubism 画布提示告警，`turboism://active/canvas/hints` 单独列出这些提示。
- Codex 智能体现在可以提出交互式问题：回合会等待你的回复，问题带标题，并且默认接受自由文本。
- 内附的 Live2D 建模参考补充了图层连接、头发、睫毛、嘴部、参数与图集规则。
- 设置中的 ZGC 开关改为垃圾回收器选择，供下次启动编辑器时选择 G1（默认）、ZGC 或 Shenandoah。现有 `launcher.zgc` 设置会迁移为 `launcher.gc`，安装器配置也会保留所选回收器。
- ArtMesh Mirror 的镜像轴现在以锁定状态打开，每次锁定切换都会保存并在重启后恢复。重置后轴回到锁定的默认状态。

### 修复

- **参数批量转移（Parameter Batch Transfer）** 现在按模型参数顺序排列传输行和目标参数，与参数面板顺序一致。

## [0.70.14] - 2026-12-15

### 变更

- 优化启动耗时：按需读取原生图标、解除工具 hook 与快捷键安装器的启动期 EDT 阻塞、缓存插件摘要，并合并 Shell 与插件的 UI 刷新。
- 重设计启动加载窗口，采用蓝白配色并更清晰地展示通道标签。
- 侧边栏面板支持在插件设置中勾选可见面板，悬浮面板窗口会记住各自的位置和大小。
- 优化逐帧导入弹窗并持久化偏好设置，新增打开主目录按钮，改进日志查看器的滚动与着色体验。
- ACP 新增可编辑的快捷指令预设、斜杠命令的键盘补全（补全浮层停靠在权限标签旁），并为兼容的 Codex 模型提供持续模式。
- 内附的 Live2D 绑定指南更清晰地说明眨眼与微笑的形状，并把胸部呼吸与同步的手臂物理分开讲解。

### 修复

- 无打开文档时自动收起右侧停靠区并关闭悬浮面板。
- ACP 支持预览本地历史并在多轮对话中保留 Cubism 上下文。
- 选色时实时预览颜色，停靠面板的筛选框不再遮挡工具栏图标。
- 镜像两侧同步绑定融合变形参数，隐藏镜像关系时部件面板保留原有字体。
- 参数处于非默认值时移动红框不再导致形变回退。更改分裂数时，即使子变形器排在父级上方也不会跳位。
- 拖动在面板外的其他窗口结束时，不再残留过期的 Cubism 调色板预览。
- 就地修改弯曲变形器的权重或强度时，胶合其上的网格会立即刷新。

## [0.70.13] - 2026-12-15

### 变更

- 逐帧导入并行处理 PNG，每帧在项目组内保留为独立图像。
- 镜像关系会记住对称轴偏好。上次的轴不可用时，优先使用两个对象之间的中线。
- 侧边栏支持同时展开多个互不遮挡的面板。ACP 回复会逐字淡入。

### 修复

- 修复部件树反复重绘导致物理编辑器等窗口卡顿的问题。
- 修复重复创建镜像关系的问题，减少大量镜像关系下的拖动延迟。
- 修复插件更新和卸载冲突，已禁用的插件更新后保持禁用。
- 修复 Windows 下切换管理员和普通权限启动后无法访问配置的问题。

## [0.70.12] - 2026-12-14

### 变更

- **侧边栏面板**在原生面板（含场景、时间轴等）或自定义标签页关闭后仍保留右侧工具栏按钮，并为参数检视、资源和库接入专属原生图标。

### 修复

- 检视面板改用 Cubism 原生浅色/深色透明底图标，修复深色主题下的白色底块问题。
- 默认继承系统代理设置，并在检查更新拉取插件目录失败时明确报错，不再静默回退到旧缓存。

## [0.70.11] - 2026-12-13

### 变更

- 新增**侧边栏面板**插件，可从竖向工具栏打开 Cubism 原生面板和自定义标签页，共用一个浮窗。
- **ACP** 支持会话交接和中断，改进了 Antigravity 的工具访问。

### 修复

- 重新打开模型时可恢复镜像关系。同时选中镜像双方时，可进行不涉及变形的编辑。
- 修复加速绘制时弯曲变形器网格未应用主题颜色的问题。

## [0.70.10] - 2026-12-12

### 变更

- 更新窗口仅在下载和验证时显示进度条，与更新频道同排。标题栏显示当前状态。
- **ACP** 会记住每个项目的读写模式。**MCP** 支持查看原生绑定的插值信息。
- **MCP** 支持预览 PSD 蒙版。Cubism 和 MCP 均可从多个 PSD 文件导入剪贴蒙版。
- **界面主题**支持实时预览变形器颜色和不透明度。**ACP** 支持在用户消息间跳转和复用提示词。

### 修复

- 镜像操作会保留可编辑的 ArtMesh 数据，并正确匹配重叠副本。修复了 MCP 读取依赖和设置 ArtMesh 混合模式的问题。
- 修复 Bitmask 和 Dalsoo 图集排版时丢失模型图像轮廓的问题。

## [0.70.9] - 2026-12-12

### 变更

- **MCP** 支持切换模型工程、保护参考模型、迁移参数和变形器，并可编辑弯曲与旋转变形器的检查器属性。**ACP** 新增参考模型与 PSD 导入指引。

### 修复

- 跳帧时画布提示仍然可见，网格镜像手柄与镜像轴对齐。

## [0.70.8] - 2026-12-11

### 变更

- 增强 **MCP** 及 SDK/运行时的贴图集窗口控制、占用率指标与 16384px 贴图支持，并优化 **Turbo Mesh** 在色彩过渡与阴影表面的区域接缝布线。
- 优化 **历史记录面板** 条目优先显示对象名称、移除弹出面板多余窗框装饰，并支持识别弯曲变形器平移操作。
- **ACP** 每个会话仅发送一次建模指引，**MCP** 补充模型资源查找说明。更新窗口在版本号旁显示更新通道。

### 修复

- 修复 **最近项目看板** 重复最近条目被过滤的问题并在缩略图悬停时显示完整路径；保持 **历史记录面板** 跳转期间编辑器响应流畅；修复弯曲变形器一键镜像对称误受层级锁定状态影响的问题。
- 修复 **最近项目看板** 仅显示前 8 条最近记录而非全部条目的问题，并修复框架更新器以准确展示重试状态与已确认的下载总大小。
- 多边形排布遵循贴图集布局目标。其他面板更改可见性或锁定状态后，部件面板会同步刷新图标。
- 优化模块等待 Cubism 选定设置目录后再读取配置。PNG 和 MOTION3 导出会记住目录。**最近项目看板** 在删除缩略图后立即清空预览。

## [0.70.7] - 2026-12-09

### 新增

- 新增双向 **镜像关系（Mirror Relations）** 插件及 SDK/运行时 API（`ObjectMirrorRelationService`），并支持部件树自定义对象（`PartsTreeCustomObjectRegistry`）。
- 新增可复用 SDK 卡片窗口（`TurboismCardWindow`）、三页式 **ACP** 引导指南、扩展的 Live2D 绑定/VBridger/眨眼/偏好提取技能，以及 MCP 建模参考资源。
- **受保护导出（Protected Export）** 新增零兼容性损失的 `.moc3` 运行时加固、默认混合变形器保护与本地化失败引导、可选双通道不可见取证水印（支持载荷模板、本地台账查询及从 **Turboism** 顶部菜单离线检测 `.moc3`/`.png`/`.zip`）、可选显式贴图空隙水印、按控件类型折叠分组的设置界面，以及 Cubism 导出设置对话框内的快捷设置按钮。
- 在 **MCP** 中开放 Cubism 原生模型模板管理与应用、完整物理模拟器 API（含预设增删改查与输出校准）、3D 动漫头部九轴参考求解器、`pose_grid` 叠加预览、2.5D 雕刻变换、嵌套弯曲补偿、无损弯曲细分、整体 3D 头发穹顶运动学，以及原生 `labelColor` 与面板 `labelTextColor` 样式。
- 在 **MCP** 中新增 ArtMesh 贴图检测与约束边/环形布线、ArtMesh/贴图集/变形器可视化检查及检查器名称/ID 编辑，以及完整的工程保存、运行时导出打包与贴图集编辑/排版算法控制。
- **参数批量转移（Parameter Batch Transfer）** 新增原生风格的相似参数自动替换确认、多对象选择、归属范围筛选与进度反馈。
- Windows 安装器新增自动集成新安装 Cubism 版本、启动器界面，以及 Cubism BAT 路径可写时的免 UAC 提权安装。

### 变更

- 精简 MCP 与 ACP 建模接口，将网格三角化与细化统一至 `dev.turboism.sdk.geometry`，并扩展 `0.70.7` 的 SDK 物理、混合变形、镜像关系与卡片窗口 API。
- 移除 **最近项目看板（Recent Project Board）** 的卡片边框，并为 **最近项目看板** 与 **最近预览（Recent Preview）** 新增动画项目与原生图标支持。

### 修复

- 修复 Cubism 5.3 之前版本复用面板时变形器与部件选择不同步、Cubism 5.2 高亮切换与部件面板拖拽异常，并组合 `DerivedCacheSerializationPatch` 与 `StreamingXmlArchivePatcher`。
- 修复 **参数批量转移** 的对话框对齐、重名配对保护，并将批量转移合并为单一撤销事务。
- 修复 Windows 安装器因 NSIS 1024 字节字符串上限截断插件 ID 列表导致安装中止（`BundledPluginIds contains an invalid plugin id`）的问题，改为通过临时文件传递插件 ID 列表。
- 修复 Windows UAC 拆分令牌下，管理员拥有的安装根目录与普通用户新建的 `state`、收据及缓存路径所有者不一致导致初始化或校验失败的问题。
- 修复 Windows 安装器在 `PSModulePath` 被污染时 `Get-FileHash` 失败的问题，补充静默模式 `/SD IDOK` 回退并正确遵循 `/D=` 自定义安装路径。
- 修复网格编辑中的镜像开关与镜像面板按钮获取键盘焦点导致按住空格键拖动画布时误切换镜像编辑的问题。
- 修复剪辑蒙版选择器复选框点击命中区域，并支持再次点击触发按钮时切换关闭弹窗。

## [0.70.6] - 2026-12-08

### 新增

- ACP 支持在 Agent 运行过程中动态切换模型、思考等级与权限模式。

### 变更

- MCP 自动网格改用原生 ArtMesh 拓扑写入，修复拓扑同步，支持单侧参数轴与部分关键帧写入、503 缓冲等待，并将 SDK API 下限提升至 `[0.70.6,)`。

### 修复

- 自更新启动准备在确认无存活 Cubism JVM 占用安装目录后会自动回收超过保护窗口的残留 `LAUNCHING` 租约，且 Windows 启动器在启动失败时会弹出错误提示框。
- 修复弯曲变形器双线性四边形求逆容差，与 Cubism 原生精确零值及 `1e-6f` 容差保持一致。

## [0.70.5] - 2026-12-07

### 新增

- SDK 与 MCP 新增对画布空间求值后弯曲变形器控制点的读取与写入支持。

### 变更

- `launcher.zgc` 现默认关闭；手动启用时，启动器 ZGC 调优在保持最大堆不封顶的同时，在未显式指定堆参数时按物理内存的 20%（限制在 512m–4096m）设置 `SoftMaxHeapSize`，并启用 `ZCollectionInterval=30` 与 `ZUncommitDelay=15`。
- MCP 插件因引用新增的弯曲变形器求值 SDK 接口，将 SDK API 下限提升至 `[0.70.5,)`。
- 更新窗口将版本选择下拉框右对齐，并将版本切换箭头居中显示。

### 修复

- 修复 Windows 管理员拥有的私有状态目录与文件 ACL 仅保留 `BUILTIN\Administrators` 导致 UAC 拆分令牌下当前活跃用户被锁定的问题。

## [0.70.4] - 2026-12-03

相比上一个正式版本 **0.70.2** 的变化。

### 新增

- 新手引导与更新说明卡片新增支持作者入口。
- 「关于」窗口新增 Turboism 赞助页面链接。
- SDK 支持插件注册自定义临时变形工具。
- Turboism 随包提供弯曲行列整体变形插件，可整行或整列移动弯曲变形器的控制点。兼容版本缺少该插件时，可从插件市场补装。
- 画布可通过手柄移动镜像轴。ArtMesh Mirror 增加轴锁定和重置控件，并用空心圆显示枢轴。
- 更新完成后，Turboism 会以所选语言显示发布说明。
- ACP 支持识别 agy CLI。
- 设置 -> 性能新增「弯曲变形器与笔刷编辑加速」「交互式网格编辑加速」「纹理图集画布交互加速」与「Cubism 内存与 OpenGL 资源泄漏缓解」四个开关。Windows 安装器配置合并接受这四个新字段，优化预设会同时启用它们。

- 插件市场会显示加载失败的插件与失败原因，并保留卸载与启用/禁用操作。
### 变更

- 模型打开与画布纹理载入进一步提速：引入混合流式 XML 反序列化与高频值类型零 JDOM 直解、有界归档预取与缓冲 ZIP 读取、反序列化与建模文档打开控制器 GC 省略、模式感知的活跃画布纹理 PNG 预解码与后台 RGBA 预打包及 GL3 直通上传、均摊 O(1) 图像缓存列表维护、并行 RGBA 纹理打包以及扩展插值并行预计算优化。
- 工程保存与自动备份（`.cmo3` 与 `.can3`）、大型模型打开、`8192×8192` OpenGL 纹理上传、PSD 导入与重导、多页纹理图集重建、动画时间线与曲线编辑器重绘以及物理模拟运行更快，显著降低内存分配，并消除图集缓存复用检查造成的界面线程停顿。
- 设置 -> 性能 将全部 Cubism 性能优化模块统一收敛管理，并更新文件读取与保存加速说明，涵盖工程保存、PSD 导入、模型打开与导出。
- 新手引导入口迁入 设置 -> 维护，同时更新检查支持按通道与版本区间查询发布说明。
- 通过零分配索引部位遍历、变形目标键缓存、O(1) 未修改网格纪元跳过、Cubism 5.3+ 原生类型贝塞尔加速、编译期排序访问器及着色器材质参数对缓存，进一步提升建模拖动、贝塞尔曲面变形求值、部位遍历与参数面板重绘性能。
- 设置 -> 性能精简为 5 个清晰分区：32 项默认开启的优化合并为 11 个三态复选框，默认关闭或冲突的 11 项收纳到默认折叠的「过时与实验性选项」分区，并重写全部 6 种语言的通俗说明；从 0.70.3 beta.3 升级（优化默认版本 v1 -> v2）时会自动启用帧末延迟 GL 错误检查，同时保留其他显式关闭项与全部关闭预设。
- 通过零分配渲染矩阵与材质通道、变形缓冲复用、跳过未激活选区叠加层、原始类型贝塞尔网格与关键帧查找快速路径、无锁网格准备跟踪以及 ConstantDynamic 优化槽位分发，进一步提升渲染、变形器编辑与交互式网格编辑性能。
- 降低拖动输入延迟。编辑器延后执行 OpenGL 驱动操作，并行调度独立变形任务，并跳过重复的面板更新。
- 画布右键菜单对插件操作进行分组。
- 拖动复杂变形器时，仅更新受影响的子树，合并排队的拖动事件，并延后重建检查器。
- 性能设置可用复选框控制整组优化。均衡预设采用经过验证的默认值，曲面位置投影默认关闭。
- 启动设置明确说明更新通道和各个启动选项，并简化了对话框操作。
- 编辑模式的曲面变形、变形笔刷、贝塞尔网格求值与叠加层上传显著加快：复用重初始化缓冲、引入反二次与贝塞尔快速路径、按脏标记跳过叠加层上传、合并浮点循环。
- 交互式网格编辑显著加快：引入点在三角形内判定加速、叠加层精灵缓存、视口裁剪、拖动界面更新合并，并让非 Delaunay 自动连接只处理发生变化的数组。
- 纹理图集的缩放、平移与图块拖动不再逐帧光栅化矢量，也不再重复同步拖动界面。
- 框架更新把真实网络下载进度与已校验字节分开上报；已暂存或等待应用的更新显示为已完成进度，而不是不确定进度条。
- 框架更新会复用被目标清单重命名的未变文件，仅改变路径的版本升级不再重复下载这些字节。
- 框架 JAR 组装从已校验的本地归档复用未变的 ZIP 条目区间，只通过 HTTP 范围请求下载发生变化的条目；当归档格式、范围语义或节省阈值不满足条件时回退到完整下载。
- 若干原本需要手动开启的优化改为跟随平台默认值开启：网格插值、着色器 uniform 查找、矩阵暂存复用、模型实例合并、扩展插值同源省略、曲面网格插值、曲面法线点省略、相机矩阵缓存、渲染通道遍历、网格拾取、场景处理器缓存、光标校验省略、弯曲变形器编辑加速与参数行重绘。`config.json` 中的显式用户选择仍然优先，且每个开关都可以在 设置 -> 性能 中关闭。
- 曲面位置投影的准入条件从「恰好 Java 17」放宽为「Java 17 或更高」。
- 光标校验省略识别 JDK 25 的 `MouseInfo.getPointerInfo` 调用形态，在 `SecurityManager` 被移除后依然正确。
- 原生着色器 uniform 查找改用方法句柄而非反射调用；被拒绝的查找仍回退到官方查询并保留原始异常。

- 已发布 base 版本的公共 SDK 表面冻结。新增 SDK 类型或成员必须提升补丁版本，插件 API 下限因此可以区分框架 base。
### 修复

- 修复多页纹理图集缓存复用时未正确提交所有复用页面的问题，并防止纹理图集叠加层渲染时半透明描边透明通道累积加深。
- Parameter Lock 与 Parameter Sync 避免参数行冗余重绘、清理已处理的程序写入抑制残留、为后台任务设置执行边界，并在读取失败时妥善恢复。
- 为 MCP 工具模式显式声明对象根类型，使 DeepSeek 等外部客户端可正常接入；同时修复 Turbo Mesh 与自动网格超出纹理边界时裁剪扩展色边及丢失生成纹理坐标的问题。
- 设置在验证 Cubism JVM 选项前先保存自定义 GraalVM 路径。
- 修复网格工具栏主程序校验缺少半径标签解析的问题，恢复已注册的网格工具按钮与半径滑块。
- 修复 Cubism 在画布重建与面板销毁时跨共享 OpenGL 上下文回收待清理 VBO 而不产生 GL 错误，ArtMesh 镜像为每个网格持久化轴锁定、角度与枢轴位置并居中显示手柄，3D 模型预设导入在替换场景前新增确认提示，几何网格布点支持独立于中心辐条连接同心圆环。
- 网格布局保留几何形状和工具栏选择。自动网格保留所选预设，Turbo Mesh 改进透明出血、纹理区域分离和自适应顶点布置。
- ACP 改进 Antigravity 发现和 DeepSeek 模型选择。
- 修复 Cubism 5.3 自动生成网格时无法找到正确 ArtMesh 更新桥接的问题。
- ACP 可显示 Markdown 表格，改善代码块对比度，显示会话记录错误，并避免重复显示上下文提示。
- Cubism 部件面板可在关闭文档后重新初始化，原生日志与核心日志保持同步。
- 更新窗口的通道控件改为左对齐。
- 已验证的内存与 OpenGL 缓解措施会释放已销毁的 VBO 与纹理、限制撤销历史长度、清理已关闭文档与检视器引用，长时间编辑不再无限增长。
- 部位面板只保留一个键盘监听器并跳过重复的树重建，模型长期打开并切换文档时不再累积监听器。
- 构建对上一次主分支提交遗留的未格式化钩子源码应用固定的 Palantir Java Format 风格，发布格式门禁恢复通过。

- 引用了当前框架缺失的 SDK 类型的插件会被判定为不兼容，而不是加载后无提示失效。
- 最近预览、历史记录面板、纹理图集统计、WebDAV 备份与 MCP 在更新后可正常加载。
- 更新后 Turboism 可正常启动。宿主绑定在会话事件 broker 建立之前连接纹理图集提供器，导致引导阶段以 broker 空指针错误终止。
- 原生日志保持宿主主题配色。启动提示不再在宿主外观加载完成前把日志刷成品红色。

## [0.70.3] - 2026-11-23

相比上一个正式版本 **0.70.2** 的变化。

### 新增

- 新手引导与更新说明卡片新增支持作者入口。
- 「关于」窗口新增 Turboism 赞助页面链接。
- SDK 支持插件注册自定义临时变形工具。
- Turboism 随包提供弯曲行列整体变形插件，可整行或整列移动弯曲变形器的控制点。兼容版本缺少该插件时，可从插件市场补装。
- 画布可通过手柄移动镜像轴。ArtMesh Mirror 增加轴锁定和重置控件，并用空心圆显示枢轴。
- 更新完成后，Turboism 会以所选语言显示发布说明。
- ACP 支持识别 agy CLI。
- 设置 -> 性能新增「弯曲变形器与笔刷编辑加速」「交互式网格编辑加速」「纹理图集画布交互加速」与「Cubism 内存与 OpenGL 资源泄漏缓解」四个开关。Windows 安装器配置合并接受这四个新字段，优化预设会同时启用它们。

### 变更

- 模型打开与画布纹理载入进一步提速：引入混合流式 XML 反序列化与高频值类型零 JDOM 直解、有界归档预取与缓冲 ZIP 读取、反序列化与建模文档打开控制器 GC 省略、模式感知的活跃画布纹理 PNG 预解码与后台 RGBA 预打包及 GL3 直通上传、均摊 O(1) 图像缓存列表维护、并行 RGBA 纹理打包以及扩展插值并行预计算优化。
- 工程保存与自动备份（`.cmo3` 与 `.can3`）、大型模型打开、`8192×8192` OpenGL 纹理上传、PSD 导入与重导、多页纹理图集重建、动画时间线与曲线编辑器重绘以及物理模拟运行更快，显著降低内存分配，并消除图集缓存复用检查造成的界面线程停顿。
- 设置 -> 性能 将全部 Cubism 性能优化模块统一收敛管理，并更新文件读取与保存加速说明，涵盖工程保存、PSD 导入、模型打开与导出。
- 新手引导入口迁入 设置 -> 维护，同时更新检查支持按通道与版本区间查询发布说明。
- 通过零分配索引部位遍历、变形目标键缓存、O(1) 未修改网格纪元跳过、Cubism 5.3+ 原生类型贝塞尔加速、编译期排序访问器及着色器材质参数对缓存，进一步提升建模拖动、贝塞尔曲面变形求值、部位遍历与参数面板重绘性能。
- 设置 -> 性能精简为 5 个清晰分区：32 项默认开启的优化合并为 11 个三态复选框，默认关闭或冲突的 11 项收纳到默认折叠的「过时与实验性选项」分区，并重写全部 6 种语言的通俗说明；从 0.70.3 beta.3 升级（优化默认版本 v1 -> v2）时会自动启用帧末延迟 GL 错误检查，同时保留其他显式关闭项与全部关闭预设。
- 通过零分配渲染矩阵与材质通道、变形缓冲复用、跳过未激活选区叠加层、原始类型贝塞尔网格与关键帧查找快速路径、无锁网格准备跟踪以及 ConstantDynamic 优化槽位分发，进一步提升渲染、变形器编辑与交互式网格编辑性能。
- 降低拖动输入延迟。编辑器延后执行 OpenGL 驱动操作，并行调度独立变形任务，并跳过重复的面板更新。
- 画布右键菜单对插件操作进行分组。
- 拖动复杂变形器时，仅更新受影响的子树，合并排队的拖动事件，并延后重建检查器。
- 性能设置可用复选框控制整组优化。均衡预设采用经过验证的默认值，曲面位置投影默认关闭。
- 启动设置明确说明更新通道和各个启动选项，并简化了对话框操作。
- 编辑模式的曲面变形、变形笔刷、贝塞尔网格求值与叠加层上传显著加快：复用重初始化缓冲、引入反二次与贝塞尔快速路径、按脏标记跳过叠加层上传、合并浮点循环。
- 交互式网格编辑显著加快：引入点在三角形内判定加速、叠加层精灵缓存、视口裁剪、拖动界面更新合并，并让非 Delaunay 自动连接只处理发生变化的数组。
- 纹理图集的缩放、平移与图块拖动不再逐帧光栅化矢量，也不再重复同步拖动界面。
- 框架更新把真实网络下载进度与已校验字节分开上报；已暂存或等待应用的更新显示为已完成进度，而不是不确定进度条。
- 框架更新会复用被目标清单重命名的未变文件，仅改变路径的版本升级不再重复下载这些字节。
- 框架 JAR 组装从已校验的本地归档复用未变的 ZIP 条目区间，只通过 HTTP 范围请求下载发生变化的条目；当归档格式、范围语义或节省阈值不满足条件时回退到完整下载。
- 若干原本需要手动开启的优化改为跟随平台默认值开启：网格插值、着色器 uniform 查找、矩阵暂存复用、模型实例合并、扩展插值同源省略、曲面网格插值、曲面法线点省略、相机矩阵缓存、渲染通道遍历、网格拾取、场景处理器缓存、光标校验省略、弯曲变形器编辑加速与参数行重绘。`config.json` 中的显式用户选择仍然优先，且每个开关都可以在 设置 -> 性能 中关闭。
- 曲面位置投影的准入条件从「恰好 Java 17」放宽为「Java 17 或更高」。
- 光标校验省略识别 JDK 25 的 `MouseInfo.getPointerInfo` 调用形态，在 `SecurityManager` 被移除后依然正确。
- 原生着色器 uniform 查找改用方法句柄而非反射调用；被拒绝的查找仍回退到官方查询并保留原始异常。

### 修复

- 修复多页纹理图集缓存复用时未正确提交所有复用页面的问题，并防止纹理图集叠加层渲染时半透明描边透明通道累积加深。
- Parameter Lock 与 Parameter Sync 避免参数行冗余重绘、清理已处理的程序写入抑制残留、为后台任务设置执行边界，并在读取失败时妥善恢复。
- 为 MCP 工具模式显式声明对象根类型，使 DeepSeek 等外部客户端可正常接入；同时修复 Turbo Mesh 与自动网格超出纹理边界时裁剪扩展色边及丢失生成纹理坐标的问题。
- 设置在验证 Cubism JVM 选项前先保存自定义 GraalVM 路径。
- 修复网格工具栏主程序校验缺少半径标签解析的问题，恢复已注册的网格工具按钮与半径滑块。
- 修复 Cubism 在画布重建与面板销毁时跨共享 OpenGL 上下文回收待清理 VBO 而不产生 GL 错误，ArtMesh 镜像为每个网格持久化轴锁定、角度与枢轴位置并居中显示手柄，3D 模型预设导入在替换场景前新增确认提示，几何网格布点支持独立于中心辐条连接同心圆环。
- 网格布局保留几何形状和工具栏选择。自动网格保留所选预设，Turbo Mesh 改进透明出血、纹理区域分离和自适应顶点布置。
- ACP 改进 Antigravity 发现和 DeepSeek 模型选择。
- 修复 Cubism 5.3 自动生成网格时无法找到正确 ArtMesh 更新桥接的问题。
- ACP 可显示 Markdown 表格，改善代码块对比度，显示会话记录错误，并避免重复显示上下文提示。
- Cubism 部件面板可在关闭文档后重新初始化，原生日志与核心日志保持同步。
- 更新窗口的通道控件改为左对齐。
- 已验证的内存与 OpenGL 缓解措施会释放已销毁的 VBO 与纹理、限制撤销历史长度、清理已关闭文档与检视器引用，长时间编辑不再无限增长。
- 部位面板只保留一个键盘监听器并跳过重复的树重建，模型长期打开并切换文档时不再累积监听器。
- 构建对上一次主分支提交遗留的未格式化钩子源码应用固定的 Palantir Java Format 风格，发布格式门禁恢复通过。

[查看自 0.70.2 以来的完整变化](https://github.com/turboism/Turboism/compare/v0.70.2...v0.70.3)

## [0.70.2] - 2026-11-22

相比上一个正式版本 **0.70.1** 的变化，包含期间各个 Beta 版本的更新。

### 新增

- 全面支持经过兼容性审查的 Cubism Editor 5.3.05（覆盖运行时兼容性校验与各项性能优化钩子）。
- 设置 -> 性能新增默认开启的“模型打开与纹理载入加速”和“运行时文件导出加速”开关，同步接入优化预设与 Windows 安装器配置合并。
- 支持导出 ArtMesh 显示信息，以及在纹理图集中锁定单张模型图像的缩放比例。

### 变更

- 大幅加速模型打开与纹理载入：引入直接 OpenGL 纹理上传、直通 RGBA PNG 解码、无校验 JDOM XML 解析、零拷贝归档读取、零切片浮点反序列化以及首次扩展插值并行初始化。
- 大幅加速导出运行时文件并消除大型模型内存溢出：引入内存直传 JDOM 与浮点数组克隆、多页及页内并行图集重建、分条边缘扩色、并行无损 PNG 编码与线性时间 MOC3 表索引。
- 纹理图集显示加载进度、默认并行执行网格三角剖分，并通过空间索引加速大型模型加载。用户可以关闭加载优化。
- 优化 MCP 与 ACP 的工具定义效率、stdio 桥接传输延迟、并行 CLI 探测与会话清理；MCP 连接窗口的提示词标签改为“给智能体的提示词”，提示词区域按三行显示完整内容。

### 修复

- 修复图集缓存复用在内容命中时未清除脏标记与未记录缓存的问题，避免导出阶段重复哈希整张图集。
- 修复 ACP 在 Windows 退出时完整终止子进程树，并统一 Pi 桥接超时与取消通知处理。
- 纹理图集在保存模型时保存图像缩放锁定设置，关闭文档时丢弃未保存的锁定修改。
- 恢复已审查版本的工作区控制。可选适配器不可用时，已支持的功能仍可使用。
- 弯曲变形器镜像跟随原生控制点拖动。最近工程看板切换布局时保留行高。
- 更新器保留所选通道。Windows 启动器兼容 Unicode 路径并处理 Cubism BAT 备份冲突。
- Windows 安装器在最终配置时正常显示 UAC 提示，重装时清理残留的框架更新状态。
- 未签名安装器跳过安装凭据刷新。Windows 卸载器将保留配置选项放在安装路径下方。

[查看自 0.70.1 以来的完整变化](https://github.com/turboism/Turboism/compare/v0.70.1...v0.70.2)

## [0.70.1] - 2026-11-18

相比上一个正式版本 **0.67.4** 的变化，包含期间各个 Beta 版本的更新。

### 新增

- 框架签名更新支持下载变更文件、校验签名，并在下次托管启动时安装，支持启动恢复。
- 统一更新窗口集中显示框架与插件更新、本地化说明、下载进度和兼容插件选择。
- Windows 安装器增加插件独立选择和多语言预览；插件市场增加安装数量和筛选功能。
- 最近工程看板支持缓存缩略图、布局切换、缩略图删除，以及调用原生菜单新建模型和动画工程。
- 工程工时插件统计前台编辑时长；启动加载窗口和产品引导改善首次使用体验。
- 物理设置支持录制 GIF 和动态 PNG；新增参数同步、几何网格布局和变形器批量重命名工具。
- 参数批量转移支持原地反转绑定；3D 导入窗口整合文件选择和实时预览。
- ACP 增加交互问答、任务进度、速度显示、工具折叠、持久连接、会话授权及 DeepSeek Harness 支持。
- 新增九项优化，覆盖插值、曲面网格、相机矩阵、渲染遍历、网格选择、场景处理、光标和参数重绘。
- 优化预设同步各项开关；已审查兼容范围覆盖 Cubism 5.0.00 至 5.3.04。
- SDK 增加预览捕获、宿主面板、网格编辑扩展、选择对话框、前台状态、最近文件访问和有时限的界面清理。

### 变更

- Stable 与 Beta 允许双向更新，但目标 Build 必须严格大于当前 Build。
- 框架 API 提升至 0.70.1；最近预览和最近工程看板通过此 API 重放缓存缩略图。
- 插件发现与更新共用通道和依赖检查；插件市场发布与安装器捆绑分离。
- 官方插件统一采用无上限的最低 API 范围；插件模板迁入独立仓库。
- 简化插件管理操作；性能监视器合并堆与非堆内存曲线，移除 FPS 和 GC 暂停图表。
- 目录校验和暂存操作移出界面线程；日志采用有界写入和会话轮转。
- 移除过时 SDK 接口、冗余内部哈希及无用权限别名；弃用的 GIF 命令改用预览捕获 API。

### 修复

- 恢复最近预览的画布捕获；新启用的看板无需重启即可获取缓存缩略图。
- 参数锁名称点击保留原生行选择行为；点击锁图标不会改变既有选择。
- 框架更新正确识别完整安装并接受合法目录说明；GitHub 发布被拒绝时撤回刚准入的更新条目。
- 修复启动结算、主题初始化、面板图标、画布滚动条、菜单和原生深色控件的一致性。
- 修复增量回调、几何失效、镜像拖动、参数同步和插件生命周期清理的状态边界。
- Windows 安装正确处理 UAC 取消、旧启动器、插件复选框状态和文件参数。

[查看自 0.67.4 以来的完整变化](https://github.com/turboism/Turboism/compare/v0.67.4...v0.70.1)

## [0.70.0] - 2026-11-15

### 新增

- `recent-project-board` 在标题栏布局切换按钮左侧新增两个纯图标创建按钮：Lucide `plus` 用于新建模型工程，`clapperboard` 用于新建动画工程。两者都调用宿主原生的“新建”菜单命令，因此弹出的是原生对话框；宿主未开放对应命令时该按钮不显示。
- 用户可在启动设置页与更新窗口中选择 Stable 或 Beta 更新通道。选择以可选字段 `updateChannel` 持久化到 `update-preferences.json`，字段缺失时仍跟随安装包通道。`RuntimeUpdateService` 按通道重新解析传输、解析器与状态存储，切换时清空上一通道的 ETag 缓存并立即重新检查，下载或应用待处理期间拒绝切换。`UpdateManifestVerifier` 仅在该用户选择存在时允许跨通道更新：同一内核由 Stable 切至 Beta 视为预发布降级，由 Beta 切至 Stable 且构建号更高视为毕业，Nightly 始终不允许。插件市场、自动更新与协同规划跟随实时通道，切换到 Beta 后立即提供预览插件版本。
- 新增 `RecentPreviewCacheService.requestReplay()` 与提供方 `ReplayHandler` 契约：依赖插件可按需请求最近预览提供方重新发布已缓存缩略图，因此在插件市场实时安装或重新启用的看板无需重启 Cubism 即可显示现有预览图。
- 插件市场改用与后台自动更新相同的 `PluginReleaseCompatibility` 准入规则（`stable` 仅允许 `stable`，`beta`/`nightly` 同时接受 `preview`，校验 `windows-x64` 与 `required` 依赖）。`packaging/market-plugins.json` 记录每插件 `publication` 决定（新增默认 `withheld`），暂存时自动递增版本号并将字节未变的 `preview` 插件提升至 `stable`。
- 新增官方预览插件 `recent-project-board` 以及 `RecentFileService.open`、`PanelView.Card`/`Grid`/`Centered`/`Link` 与 `RecentPreviewCacheService`（含 `RecentPreviewDeletedEvent`、`thumbnail.deleted` 事件与 `turboism.ui.recent-preview.manage` 权限），支持滚动区外固定垂直居中标题栏布局切换（6 列/3 列/详情）、空状态新建项目与新建动画链接、卡片垃圾桶图标按项删除缓存缩略图，以及优先使用编辑器原生离屏模型渲染缩略图（失败或无模型时回退组件截图）。
- 新增官方 `project-work-time` 插件及共享运行时前台计时器（`CubismFacade.isEditorForeground()`、`activity()`、`CubismActivityChangedEvent` 与 `ProjectWorkTimeService`），仅在工程打开且 Cubism 位于前台时统计当前会话与跨会话累计工时。
- 启动外壳后首次弹出产品引导窗口介绍框架更新、插件市场与反馈渠道，关闭后不再弹出，可从 Turboism 菜单重新打开（`config.json` 记录 `guide.showOnStartup` 并在升级时保留）。
- 正式公开并推广已审核 SDK 能力：`PreviewFrameService`（`cubism.preview.capture`）、`HostViewPanel`（`HostViewAnchors.TEXTURE_ATLAS_EDITOR`）、`MeshCanvasSession`（`MeshToolContext.canvasSession()`）、`MeshMirrorControl`、`MeshEditContributionSurface`、`SelectionTableFooter`（`openSelectionTableDialog(request, footer, listener)`）、单一来源权限表 `permission-ids.txt`，并将全部 39 个官方插件的 `turboismApi` 迁至无上限半开区间 `[lower,)`。
- 物理模拟预览支持在 `:plugins:physics-editor` 内录制 GIF 与进程内动画 PNG，提供暂停/继续/放弃、快捷键、缩放与 Gifsicle 目标体积优化（默认 20 MB）、持久化导出目录及状态栏完成提示。
- `deformer-batch-rename` 新增读取进度框与单遍命名索引；3D 预设导入将选择与实时预览合并至同一窗口，内置纹理按逻辑面着色并编号。
- ACP 输入区支持按语言目录随机展示本地化示例占位符、Paseo 风格任务进度（Todo）与生成速度（TPS）胶囊及详情浮层、可折叠工具详情、交互式问答对话框、DeepSeek Harness 支持、会话内工具授权记忆、自动允许模式以及本地消息时间戳。
- 新增 9 项经 JFR 实测验证并覆盖 Cubism 5.0.00–5.3.04 的热点字节码优化（`extendedInterpolationSiblingElision` 修复 Live2D 社区 #4556 卡顿、`warpGridInterpolation`、`warpNormalPointElision`、`cameraMatrixCache`、`renderPassTraversal`、`meshHitTest`、`sceneHandlerCache`、`cursorValidationElision` 与 `parameterRowRepaint`），全部持久化至性能设置顶部可折叠“热点路径”分组并附可点击的 `#4556` 参考链接，同时新增与全部 35 项开关双向同步的性能优化预设（`关闭`、`均衡`、`重度编辑`、`自定义`）。

### 变更

- `perf-stats` 将 JVM 堆与 JVM 非堆合并为一张“内存”图表，在同一坐标轴上绘制两条曲线，并从嵌入式面板与独立性能监视器窗口中移除 FPS 与 GC 暂停图表。
- 插件管理底部拆分为靠右对齐的获取与选择两行，移除过时的“待办变更”及多余“关闭”按钮；`PanelView.Centered` 允许单维为 0 以保持子节点自然尺寸。
- 将插件模板拆分为独立仓库 `turboism/turboism-plugin-template`。

### 已弃用

- `PhysicsEditorService.gifCommand` 与 `PhysicsEditorService.GifCommand` 已标记为待移除（当前为空操作；请改用 `PreviewFrameService`）。

### 移除

- 移除冗余内部自校验哈希（脚本清单 `sourceSha256`、`.tplugin` `packageHash`/`pluginDescriptorSha256`、事件 `abiSha256` 与 `PublicEventAbi`），保留归档与目录边界校验并向后兼容旧版读取。
- 移除未使用的权限 ID（`turboism.ui.menu`、`turboism.ui.palette`、`turboism.ui.toolbar`），并将五项同义能力收拢至规范 ID（`cubism.parameter.read`/`write`、`cubism.editor-history.read`/`move`）。
- 移除未被引用的 1.0 前废弃 SDK 接口（`TextureAtlasEditorUi`/`Panel`、`MeshMirrorAxisService`/`Counterparts`/`MoveParticipation`/`ToolEligibility`、`MeshEditParticipation`/`UiService`、`UiHostCapabilityService.refreshOffCanvasAppearance()`、`EditorCommand.MOVE_END*`、`Motion3Validator`/`Issue`/`Report` 与 `dev.turboism.sdk.failure`），由 `HostViewPanel`、`MeshMirrorControl`、`MeshEditContributionSurface` 与 `PreviewFrameService` 替代。

### 修复

- 在 `recent-preview` 已运行时安装或重新启用 `recent-project-board`，看板会在启用时请求重放缓存缩略图，卡片立即显示已有预览图，而不是等到下次重启编辑器才正常。
- 被拒绝的 GitHub 发布现在会撤回刚刚登记的框架更新源条目，更新源因此不会再宣传一个 GitHub Release 并不存在的更新；发布流程还会在自身工作流头与候选源不一致时报告该情况，这正是 GitHub 拒绝 `GITHUB_TOKEN` 写入标签与 Release 的条件。
- 为运行时外壳启动增加独立超时并将完成结算移至专用通道，防止主题管理器阻塞与周期刷新在首次超预算后停止；消除 ArtMesh 镜像拖拽等热路径反射与分配抖动，并补全启动字幕回退字体解析。
- 修复最近工程看板悬停/按下反馈、列表行样式、原生侧轨遮挡、`Bitmask Nesting` 名称一致性、最近工程预览弹窗高度贴合内容，以及点击垃圾桶后原地清空缩略图而不丢失最近工程条目。
- 修复画布滚动条主题键值、按屏幕显示比例（100%–200%）选取原生面板图标、`AcpChatWindow` 的 `MultiUIDefaults` 外观解析（保留全局 `JComboBox` 主题）、恢复设置中隐藏的启动复选框并将导出目录开关移至运行时页、修复安装器部署 `LICENSE.txt` 以匹配签名引导收据清单，以及自更新中非重定向 Wine 挂载边界检查。
- 保持 ACP 输入框跨连接状态可编辑聚焦，支持持久化 Agent 直连、`user_message_chunk` 与原生 Codex/Claude Code/Pi 历史会话重放、Agent 按钮去重对勾、全控件与 Todo 浮层主题适配、流式增量更新、界面预缓存与图片右键菜单。
- 修复 3D 与预设导入在图集重映射后重读快照（解决甜甜圈回滚）及多语言对象命名，修正批量重命名基准标签，修复剪贴蒙版 GL scissor、ArtMesh 镜像拖拽延迟、T 徽章与镜像按钮显隐问题。
- 将 ACP 插件内置 Pi MCP 扩展脚本从 `native/` 迁至 `extensions/`（解决插件自动更新与框架联合更新因 `PLUGIN_CONTENT_CONTAMINATION` 被拒收并连带取消框架更新的问题），并在第一方构建门禁与市场打包阶段补全插件内容污染校验。
- 修复 Windows 安装器与配置器提权弹窗未绑定前台窗口句柄（改用 `ShellExecuteExW` 归属当前窗体以在前台弹出 UAC）、Windows PowerShell 5.1 下 `ERROR_CANCELLED`（1223）取消识别失效、完整安装包覆盖升级未刷新签名安装收据，以及框架自更新缺失收据报错丢失路径并误显示为插件下载失败的问题。

## [0.68.1] - 2026-10-30

0.68.0 仅以 Beta 版本发布（`0.68.0-beta.1`、`0.68.0-beta.2`），本版本包含这些 Beta 版的全部变更。

### 新增

- 更新窗口统一列出待更新的框架和插件，隐藏无需更新的组件，右侧随选中项显示对应的多语言更新日志。支持单独更新插件，下载进度合计显示 MB 大小并保留计时。底部仅保留“检查更新”“取消更新”“安装更新”三个按钮；点击安装即可下载、校验并准备所选更新，文件在下次启动时替换并生效。可用的框架更新固定勾选，一次检查同时包含框架和插件。顶部当前版本与目标版本分列两侧，中间显示箭头；缩小日志内边距，底部状态提示使用紧凑行距。进度条中间显示 MB，最右侧显示 `12m31s` 形式的耗时。插件下载优先尝试约定的 API/CDN 入口，不可用时自动回退到签名目录中的原始 GitHub Release URL，两条链路均保留完整文件校验。

- 官方 Windows Stable/Beta 完整包新增签名验证的框架自更新：在 Cubism 内下载发生变化的框架文件，可同时安排所选兼容插件的更新；下次通过托管启动器启动时应用框架更新，并支持启动失败恢复。现有安装需要先升级到包含签名安装收据的完整包。
- SDK 新增孵化中的 `UiScheduler.runUiTeardown(Runnable, Duration)`，用于插件停用时有界地清理界面。在 EDT 上直接执行，否则最多等待指定时长；EDT 阻塞或调用线程被中断时返回 `false`，清理任务保留在队列中且只执行一次，并恢复中断标记。插件代际围栏在停用后放行该调用。
- Windows 安装器新增第一方插件选择页，支持通过 RichEdit20W 实时渲染中、英、日、韩四语 README 预览，提供全选/全不选操作、单插件安装跳过标记与载荷过滤。
- 正式将参数同步（`parameter-sync`，归一化进度数值联动）与变形器批量重命名（`deformer-batch-rename`，带有 Cubism 原生弯曲/旋转图标预览）提升为官方发布插件，并随安装包分发。
- 全量第一方官方插件新增完整韩语多语言文档（`README_ko.md`），并提供运行时归档元数据与打包支持。
- 插件市场窗口新增已安装与市场总数统计、靠左对齐的详情面板标题，以及全部/已安装/未安装快速筛选切换。
- 启动引导阶段新增紧凑无边框加载窗口，在编辑器主界面呈现前提供平滑视觉过渡。
- 参数批量传递支持在原参数上直接反转自绑定关键点取值，无需创建临时过渡参数。
- 为选区画笔与网格镜像编辑按钮适配原生深色主题工具栏图标与调色板。
- 新增官方插件 `geometric-mesh-layout`（预览）：在网格编辑工具栏中提供工具，在画布上设置中心锚点后生成圆形或正多边形的顶点与边，支持同心环与放射辐条。
- SDK 新增类型化的表格选择对话框（`SelectionTableDialogRequest`、`SelectionTableDialogRequest.Row`、`SelectionTableDialogResultListener`）、`ArtMeshMirrorService.Unavailable` 与 `OrdinaryKeyformWriteSupport.Check.ABSENT` 哨兵值，并为其余公开的钩子、网格、模型、文件选择与 PSD 接口补齐 `@CubismEditor` 版本注解。

### 变更

- `clipmask-viewer` 和 `project-inspector` 改用新的清理接口关闭窗口，最低 API 要求改为 `0.68.1`；其他官方插件保持原有下限。EDT 未及时响应时，`project-inspector` 记录警告而不再令停用失败。
- 运行时改为从内置的 `packaging/release-plugins.txt` 读取第一方插件列表，不再手工维护副本；清单缺失或格式错误时直接失败。
- 解耦插件市场发布清单（`packaging/market-plugins.txt`）与安装包捆绑清单（`packaging/release-plugins.txt`），支持官方插件（如 `parameter-lock`）独立发布至插件市场而无需捆绑进安装包。
- 将插件市场的目录下载、归档校验和磁盘暂存操作完全移出 Swing 事件派发线程（EDT），交由有界后台线程池处理。
- 限制异步日志文件写入并引入会话日志轮转，防止极端高频日志导致内存膨胀。
- 统一性能设置的布局、命名与提示文字。
- 扩大已审核宿主的支持范围：保护导出钩子覆盖 Cubism 5.1.00 及以后版本，控件外观与变形器来源配置覆盖自 5.0.00 起的全部已审核版本。
- `acp` 接受 `[0.1.0,1.0.0)` 范围内的 `mcp` 插件版本。

### 修复

- 修复插件联动更新拒绝包含较长权限或依赖说明的有效签名目录；客户端长度上限对齐目录 v2 约定的 2000 个 Unicode 字符。

- 只包含较新官方插件（`atlas-bitmask-nesting`、`atlas-dalsoo-polygon`、`atlas-folder-layout`、`deformer-batch-rename`、`frame-animation-import`、`parameter-sync`）的完整安装不再被更新器误判为精简版。
- WebDAV 备份停用测试改为等待工作线程结束而非轮询；准入变更测试会报告其变更钩子是否触发。
- 修复 Cubism 跨线程重放原生增量回调的问题，扩展优化兼容性，并可靠失效重建后的几何体及镜像拖拽选区归属。
- 恢复最近文件预览插件（`recent-preview`）的画布视口捕获与最近打开文件悬停缩略图预览。
- 优化 Windows 安装器稳定性：妥善处理 UAC 取消、设置提权等待超时、自愈失效的 BAT 启动器记录并在重装时清理过期的 GraalVM 启动路径。
- 修复 3D 模型导入插件的升级路径并紧凑化导入确认界面。
- 强化参数同步插件的缓存生命周期与程序写入抑制，移除测试预览滑块；修正变形器批量重命名的韩语标点并修复过期预览检测。
- 视图右键菜单及其引导宿主配置在 Cubism 5.0.00–5.3.04 全部可用。
- Windows 安装器插件选择页同步选择时能正确读取复选框状态。
- 点击 `parameter-lock` 行标签与点击该行其他位置效果一致。
- 强化插件代际围栏与致命错误传递。
- 对未审核宿主进行兼容性探测时，每次运行都按固定顺序遍历切片；此前顺序可能在每次启动时变化。

## [0.67.4] - 2026-10-24

### 新增

- 文件夹一键纹理排版支持 Bitmask 和 Dalsoo 多边形算法，跨文件夹复用页面空余区域，尽可能提高纹理利用率。
- 插件管理显示已安装及市场插件数量；共用进度窗口居中显示于编辑器。
- SDK 新增源图像轮廓、多边形输出页面及可复用进度窗口。保留现有纹理排版构造方法签名；记录类型的反射、相等性和字符串表示包含新增组件，原规范构造方法不再提供参数名元数据。

### 变更

- `atlas-folder-layout`、`atlas-bitmask-nesting`、`atlas-dalsoo-polygon` 和 `psd-clip-mask-import` 使用了新增 SDK，最低 API 要求改为 `0.67.4`；其他官方插件保持原有下限。

### 修复

- 新导入的 PSD 尚无纹理集时，一键排版会自动创建并立即生成纹理，无需原生初始放置，也无需另开纹理集窗口确认。
- 裁剪源图像轮廓，并精确放置单个多边形，避免 Bitmask 在接近 4096 像素页面上限时误报超尺寸。排版失败会区分图像过大和无法放置，并提供相关尺寸。
- 避免纹理排版弹窗重叠，保留启动模型时的文件参数。
- Windows 安装器采用 Turboism 品牌样式，并隐藏提权配置控制台。
- 简化文件夹排版与剪贴蒙版窗口，统一 PSD 导入进度显示。

## [0.67.2] - 2026-10-23

### 新增

- 新增插件作者指南，涵盖生命周期、线程、权限、设置、存储、事件和测试，并明确稳定版发布前的 `@Incubating` 策略。
- `SettingsControl` 新增 `FilePath` 变体；插件重新编译时，针对 `SettingsControl` 的穷尽式 switch 必须添加对应分支。
- 纹理图集 SDK 新增逐页尺寸、打包失败诊断与规划器协商支持。

### 修复

- 插件管理明确标示 SDK API 兼容范围，并分别显示 Cubism 可用、完整功能及部分功能的精确版本；缺失或无效声明显示为未声明。
- README 同步不再随框架补丁发版自动抬高所有插件的 API 门槛；每个官方插件的最低 API 只反映其实际使用的 SDK。
- 完整功能版本的生成计算纳入 SDK 与端点限制；插件 README 明确审核范围及完整功能范围，并移除过期的未发布安装说明。
- 任务在 Swing 事件线程上启动期间收到的中断，现在与执行期间的中断一样触发放弃补偿。

### 变更

- `external-psd-edit`、`atlas-bitmask-nesting`、`atlas-folder-layout` 和 `atlas-maxrects-bssf` 使用了上述 SDK 新增内容，最低 API 要求改为 `0.67.2`；其他官方插件保持原有下限。

## [0.67.1] - 2026-10-20

### 修复

- 下载 API 监控改为校验标准 EXE 与便携 ZIP 两个文件，避免旧四下载格式检查引起误报，同时继续拒绝缺失、重复或旧格式文件。

### 变更

- Windows 工作区验证在同一就绪截止时间内重试暂时不可用的状态，在布局未变化时重试调整，并在更新或重置默认布局前重新选择自定义工作区。此项提升验证可靠性，不代表重新完成了 Windows 宿主版本矩阵验证。

## [0.67.0] - 2026-10-19

### 新增

- 支持全部 20 个已审核 Cubism Editor 版本（5.0.00–5.3.04）的多版本适配：143 项能力中有 129 项在所有版本上准入；覆盖率 5.3.x 为 100%、5.2.x 为 97.9%、5.1.x 最高 95.1%、5.0.x 为 90.2%。补丁线能力单调递增，每个排除项都在 `compatibility/cubism/version-boundaries.json` 中有证据（例如 5.0.x 没有自动备份与受保护导出，编辑协议从 5.1.02 起，动画时间线与选择笔刷从 5.2.00 起）。能力与插件兼容矩阵以四种语言发布在 `compatibility/cubism/`。
- 所有第一方插件 JAR 均包含由审核能力依赖派生的 `META-INF/turboism/cubism-versions.json` 描述文件，声明其支持的 Editor 版本。确立 SDK `@CubismEditor` 注解契约：不带参数的裸注解表示在全部 20 个审核版本上可用，显式属性用于限定特定版本子集。
- 第一方插件适配范围扩大：`parameter`、`recent-preview`、`warp-deformer-alt-symmetry` 在全部 20 个版本上功能完整；`mesh-edit-mirror-axis-enhance`、`selection-brush` 与 `mcp`（含纹理写入与事务）在全部 20 个版本上可用，部分功能限制已在文档中注明；`command-palette`、`protected-export` 与 WebDAV 自动备份需要 5.1.00 及以上。
- 实机验证自动处理 Cubism 启动对话框（选择并确认 PRO 试用、更新提示、Home 新闻、低版本打开新版工程的警告、5.0.x 的 JavaFX 公告）。56 个验证任务的版本由兼容矩阵派生，探针覆盖全部 20 个已审核版本。
- 3D 模型导入插件（`dev.turboism.plugin.model-import-3d`）：原生 3D 模型导入，支持静态不透明 GLB、glTF、OBJ/MTL 及模型 ZIP 压缩包，支持 PNG/JPEG 纹理贴图、XYZ 全范围 360 度旋转及有界几何优化，并以单个可撤销的编辑事务提交创建。
- Turboism ACP 插件（`dev.turboism.plugin.acp`）：提供 ACP v1 Agent 与设置窗口，将用户安装的 ACP 兼容 AI 代理（Claude Agent ACP、Codex ACP、Pi、Gemini CLI、OpenCode、Antigravity、Devin CLI 或自定义可执行程序）连接至经过身份验证的 Turboism MCP 服务器，支持 PATH 可执行程序探测、持久化会话以及免凭据的 stdio-to-HTTP MCP 挂载桥接。
- 动画工作区 SDK 与运行时支持：插件可枚举动画文档、工程时间线、轨道、属性与关键帧；切换与重命名场景；控制播放寻道；应用批量关键帧编辑与曲线类型；并记录求值结果。提供纯 SDK 的 `Motion3Validator` 用于检测 motion3 数据的结构问题。动画工作区支持 Cubism 5.2.00–5.3.04。
- 历史面板插件（`dev.turboism.plugin.historypanel`）：Photoshop 风格的历史停靠面板，投射当前活动文档的原生撤销历史，支持基于快照的点击跳转撤销/重做导航。
- 最近项目预览插件（`dev.turboism.plugin.recent-preview`）：捕获最近打开工程文件的视口缩略图，通过内存有界缓存将其接入宿主“最近使用的文件”悬浮桥接。
- 纹理图集排列插件：MaxRects-BSSF 自动布局插件（`dev.turboism.plugin.texture-atlas`）、Dalsoo 多边形紧密装箱插件（`dev.turboism.plugin.texture-atlas-dalsoo`）及纹理图集统计；运行时支持瓦片包围盒处理与输出缓存复用，大幅降低工程打开与导出耗时。
- 选区笔刷插件（`dev.turboism.plugin.selection-brush`）：建模曲面选区笔刷工具，支持带权重顶点选区。
- 弯曲变形器镜像对称编辑插件（`dev.turboism.plugin.warp-deformer-alt-symmetry`）：在全部已审核版本上按住 Alt 垂直对称、Alt+Shift 水平对称拖动弯曲变形器控制点。
- 快捷键窗口与运行时调度器：Turboism 菜单新增“快捷键”管理窗口，拦截宿主按键事件以触发插件操作并重绑定原生快捷键，具备冲突检测功能，持久化存储于 `state/runtime/keybindings.properties`。
- 独立 SDK 分发：每次发布均随附 `turboism-sdk-<version>.jar` 及其 SHA-256 校验文件作为独立开发者资产，支持通过 `publishToMavenLocal` 发布至本地 Maven，并提供 `templates/plugin-template` 独立工程模板。
- 通过 `PluginContext.services()` 与 `PluginServiceDirectory` 进行类型化的插件服务检索。
- 通过 `TurboismWindowFactory.installWindowIcon` 实现进程级窗口图标定制。
- 启动设置页提供 Cubism JVM ZGC 启动控制与编辑期间挂起自动备份开关。
- `devCheck` 新增版本适配门禁：补丁线单调性、字面版本集登记、SDK `@CubismEditor` 注解基线与实机验证任务版本。规则见 `CONTRIBUTING.md`。
- 测试资产：`test-assets/model-import-3d/` 收录自建小型 GLB 模型；新增版本化测试语料（`test-assets/corpus.json`、`scripts/test_corpus.py fetch|verify`），CC0-1.0 许可的纹理图集 CMO3/PSD 大型测试集以 GitHub Release 资产发布。远端卫生检查拒绝提交 `.cmo3`、`.can3`、`.psd` 与 `.moc3` 文件。
- 每个发布都会在元数据中声明支持的 Cubism Editor 版本；下载站按通道显示，并链接到新的兼容性页面（https://turboism.dev/docs/use/compatibility）。
- 插件开发者可以从独立模板仓库 `turboism/turboism-plugin-template` 开始：setup 脚本会拉取并校验 SDK 和新增的发布文件 `turboism-event-processor-<version>.jar`（`@SubscribeEvent` 需要它），重命名脚手架并写入 Cubism 版本声明。
- Cubism 内插件市场（Turboism → 插件市场…）：从已签名的插件目录浏览、安装、更新和卸载插件。声明 `lifecycle.hotReload` 的插件立即生效，其余在重启 Cubism 后生效。第一方插件会在后台自动更新，可在设置中关闭。网页插件市场 https://turboism.dev/plugins 显示每个插件的 README 并支持筛选。
- Cubism 菜单更名为“Turboism”，并新增独立的插件设置窗口。
- 发行包仅区分 Windows EXE 安装包（`TurboismInstaller-<v>.exe`）与便携 ZIP（`turboism-<v>.zip`），均默认包含全部随包第一方插件和完整离线 GraalJS 引擎；GraalVM 运行时单独安装。既有安装可通过安装器升级。不再发布 Java 安装器。

### 变更

- SDK 契约收敛，exact 基线升级为 v21（保留 v2–v20 历史审计），受影响的插件需要迁移：
  - 移除已弃用的按服务 `PluginContext` getter，改用 `ctx.services().find(...)` 或 `require(...)`。
  - 参数查询读取面由 `ParameterAppearance` 与 `cubism().model().active().parameters().all()` 取代。
  - 旧命令队列与 `TransactionManager` 由创作事务和 `Parameter.setValue` 取代，`StrictJson` 由 `dev.turboism.sdk.json.Json` 取代，自动备份路径由 `BackupArtifactHandle` 取代。
  - `PermissionIds` 成为权限标识的唯一来源。
  - 公开的 `dev.turboism.sdk.cubism` API 带有 `@CubismEditor` 版本声明，art-mesh、渲染、MOC 与插值 API 纳入审核接口。
- 内置核心插件折叠入运行时框架外壳（`dev.turboism.shell`），取消独立插件 JAR，同时保留配置、任务与日志归属。
- 托管启动默认启用 Cubism JVM ZGC（`-XX:+UseZGC`），消除 G1 秒级停顿并降低常态内存占用。
- CSV 参数批量导入合并至单一编辑事务中执行，使结构重建减少 89%，中位写入延迟降低 75%。
- 启动抑制功能（跳过更新检查、启动闪屏与通知对话框）默认开启。
- 宿主钩子改为在 `META-INF/turboism/hooks` 中声明并通过 `HookContributor` 扫描，取代手动硬编码并保持 fail-closed 准入。
- 语义事件类型包路径迁移至 `dev.turboism.sdk.cubism.event`。
- 插件的 Turboism API 版本现在跟随框架基础版本（含 beta/nightly 构建）。插件 SDK API 范围从 `0.67.0` 起、到 `1.0.0` 之前；旧的 `[0.1.0,0.2.0)` 插件会被拒绝，并提示运行时实际的 API 版本。运行时元数据记录实现版本与 API 版本；已审核的 SDK JAR 不变。
- Windows 安装器现在默认勾选官方 Cubism BAT 集成，与 legacy 的自动启动行为一致：默认
  备份并修改所选 `CubismEditor5.bat` 启动器，使现有 Cubism 快捷方式、文件关联和其他
  入口无需经过托管启动器即可加载 Turboism。该选项仍可在启动选项页取消勾选，保持哈希
  保护与幂等，并在卸载时恢复。静默安装同样应用；仅集成步骤通过 UAC 提权。

### 移除

- 完全移除托管 fx 运行时：不包含内嵌 agent 二进制、凭据存储或 OpenAI 网关适配器；退役开发期 `turboism-with-fx` 插件。
- 从 SDK 中移除 `ParameterQueryService`、`ParameterSummary`、`ParameterBounds` 及 `PluginContext.parameterQuery()`。
- 移除已废弃的单服务 `PluginContext` 快捷访问方法、`availableServices()` 以及历史 `cubism.transaction` 队列类型。

### 修复

- ACP 挂载代理可通过预编译的 stdio 桥接使用 Turboism MCP 写入工具，无需宿主 JRE 具备编译器，且在 MCP 端点变化时自动重连。
- 当引导类未定义 ClassLoader 时，`ClassPinTable.load` 回退使用系统类加载器。
- 强化插件生命周期与权限校验：在动画、剪贴蒙版、PSD、纹理图集与物理服务关闭后拒绝后续无效访问。
- 动画时间缩放对贝塞尔控制手柄应用一致的仿射变换。
- 内存增长边界化：浮层按钮表采用 FIFO 淘汰，编辑器绑定标识弱引用缓存，最近预览与调色板遍历清理失效条目。
- 纹理图集哈希缓存无法计算输入摘要时正确回退至重建路径。
- `Motion3Validator` 在收窄段标识符前校验数值范围，避免溢出。
- 托管 Graal 安装程序正确协调因中断遗留的孤立激活标记。
- 文档切换时立即发布新绑定的模型，避免求值读取引用并固定旧模型。
- 画布上下文菜单不再接收多余的工作区级插件条目注入。

### 安全

- MCP 回环服务器针对引起变更的 `tools/call` 请求与会话生命周期强制要求 `Authorization: Bearer` 令牌认证，由仅所有者可读的本地持久化令牌与 stdio 桥接保障安全。
- 强化作用域销毁保证与钩子原子化注销，防止跨会话资源泄漏与销毁后的未授权操作。

## [0.44.0] - 2026-09-11

### 新增

- Turboism 现在会针对已部署的发布 API（`api.turboism.dev/v1/releases/stable.json`）检查稳定版更新。比较使用安装包内嵌的权威构建号，因此更低的构建号永远不会被当作更新提供，构建号相同但版本不同的情况会被视为身份冲突而不是更新。早于构建号机制的安装仍然只按版本比较，并且永远不会被赋予臆造的编号。
- 可用更新现在以绘图区上的原生 Cubism 提示呈现，与宿主自身右下角消息使用同一层界面，而不再是 Turboism 停靠面板中的条目。提示以 key 标识，因此更新的构建会替换旧文案；一旦更新不再被提供，提示会自动消失。点击提示会打开固定的官方下载页；不会打开或安装来自发布源的任何 URL，也不会自动下载或执行安装程序。
- 更新检查不阻塞界面，最多每 24 小时运行一次，并始终提供手动检查。自动检查在“启动”设置页有独立的持久开关，且不受 Cubism 自身更新抑制设置的影响。
- 插件现在可以通过 `UiHostCapabilityService.notifyCanvasHint`、`notifyDismissibleCanvasHint` 和 `showCanvasHintWhile`，以及 `CanvasHintNotification`、`CanvasHintHandle`、`CanvasHintPosition` 和 `ConditionalCanvasHint`，在绘图区显示原生 Cubism 提示（需要新增的 `turboism.ui.canvas.hint` 权限）。该能力按版本路由到已校验的 5.2.03、5.3.02 和 5.3.03 宿主路径；在无法解析该路径的宿主上会报告为不可用，而不是以近似方式实现。详见 SDK v10 历史评审记录（已归档，原路径 `sdk/api-contracts/sdk-api-v10-review.md` 已从仓库移除）：本次修订为纯增量，插件无需迁移。
- 发布说明现在在简体中文与日文之外还提供经过审阅的韩文：发布文档通过 `notesByLanguage` 暴露，缺少译文时网站回退显示英文；Nightly 的标题与警告提供四种语言，而原始提交标题保持原文并明确标注。

### 改进

- 已评审的 SDK exact 基线升级为 v10，锚定到 canvas hint 提交。本次修订新增 42 条 API 记录，未删除或修改任何记录；v9 与 v8 保留为历史 exact 审计，每次发布仍会执行。
- WebDAV 备份插件由 `backup` 更名为 `webdav-backup`：Gradle 模块与 Java 包为 `webdav-backup`/`dev.turboism.plugin.webdavbackup`，安装包内文件为 `plugins/webdav-backup.jar`（原 `plugins/backup.jar`），插件 id 为 `dev.turboism.plugin.webdav`（原 `dev.turboism.plugin.backup`），菜单项也已本地化。`backup/webdav.cfg` 中已保存的端点设置不受影响。
- `release-notes/<version>.json` 中若出现受审阅矩阵之外的语言，现在会让发布直接失败，而不是静默丢弃，因此拼写错误不会发布出缺少译文的版本。

### 修复

- 当 GitHub 不可达时，发布 API 会继续提供最后一次校验过的发布快照，而不是对所有通道都回答“unavailable”。快照在最长 24 小时内保持可用，单个通道的临时故障不再丢弃该通道此前已校验的数据，刷新失败也会保留上一份快照。发布仍会立即通知 API，并新增定时监控以确认去重后的故障通告。
- Windows 安装器在预置托管 Graal 运行时不再要求预装 Java：它直接下载并校验压缩包，为独立安装初始化完整的运行时配置，其 Graal 页面也不再声明已过时的 Java 前提条件。该预置流程已在 Windows PowerShell 5.1 与 7 上验证。
- 升级既有安装不再残留两个 WebDAV 插件条目。两个安装器都会在受管升级时按内嵌插件 id 从 `plugins/` 删除更名前的旧 JAR（因此任何文件名都被覆盖），旧 id `dev.turboism.plugin.backup` 也加入了已退役/被取代边界：运行时拒绝加载它，插件管理不再列出它，`config.json` 的 `disabledPlugins` 也不再保留它。更名前的 WebDAV 设置对话框现在也会本地化每一个标签、按钮、提示与状态消息，而不再始终显示中文。

## [0.43.11] - 2026-09-11

### 新增

- 安装器新增显式语言选择，不再只依赖宿主语言，并在英文、简体中文、日文之外加入韩文。NSIS 向导在欢迎页之前显示标准语言对话框，且无论宿主语言为何都列出全部语言；IzPack 安装器附带 `kor` 语言包、其许可资源以及模态语言包选择器。安装器所选语言仅作用于安装器，不会写入 `config.json`。
- `GET /v1/downloads/<version>.json` 提供每个版本的下载请求统计：官方镜像的请求起始次数会与 GitHub 的二进制 `download_count` 相加，响应为每个二进制文件返回一行 `assets`，包含名称、key、SHA-256、official、GitHub 与 total，且逐文件数值与版本总计一致。校验文件、HEAD/304、失败请求、非零断点续传区间以及带验证标记的流量都不计入；未知来源保持为 `null`，不会伪造为 0。
- Stable、Beta 与 Nightly 版本现在携带经过审阅的简体中文与日文说明（`notesByLanguage`），英文作为回退，网站本地切换语言。摘要与英文段落不一致的译文会被拒绝，而不会被复用。Nightly 在准备候选时冻结已发布的祖先基线与真实提交标题，因此之后落入的提交不会改变已构建候选的内容。
- 经过审阅的译文也会在不改写历史版本的前提下增强其展示：0.43.10 与 0.43.10-0.nightly.3 获得与其 release ID、源码修订和原始可见正文精确绑定的展示补充，其公开 Release 正文、标签、回执、文件与构建号均不变。
- 框架消息目录现在与官方插件接受同一套语言矩阵校验（`verifyFrameworkCatalogs`）。插件在目录不完整时本就会明确失败，而框架通过 `ResourceBundle` 解析自身界面，缺失目录只会静默回退到英文。新的校验还会拒绝在受验证根目录之外提供目录的框架模块。

### 改进

- Beta 与 Nightly 候选记录其冻结的说明上下文（`schemaVersion: 2`），晋升时将 Stable 说明绑定到精确的 `CHANGELOG.md` 段落以及经过审阅的译文摘要。若候选在检出后改动过 `CHANGELOG.md`、`release-notes/` 或说明模块，现在会直接失败，而不是发布未经审阅的说明。
- Java 卸载程序默认保留 `config.json`，与 NSIS 卸载程序保持一致；未传入该属性的无界面或控制台运行也会保留。
- 已评审的 SDK v9 exact 锚点移至宿主语言修复，使 SDK 契约保留宿主实际应用的语言，而不是启动器的 DISPLAY 区域。规范 API 转储不变，只有 `UiHostCapabilityService.hostLocale()` 默认方法体的字节发生变动；v2–v8 历史锚点仍保持已审计状态。

### 修复

- 插件界面语言现在跟随 Cubism Editor 的“文件 → 环境设置 → 常规 → 语言”中所选语言。启动器的 `-Duser.language` 只用于选择构建的语言版本，运行时不会变化，因此不再被视为宿主语言。由于 Cubism 会在本运行时挂载之后把保存的设置应用到进程默认区域，有效区域会在确认宿主处于 ACTIVE 后重新解析一次；显式的 `-Dturboism.locale` 或 `config.json` 区域设置仍然优先于宿主。
- 框架自身的 `ResourceBundle` 目录现在覆盖完整的 zh-Hans/zh-Hant/en/ja/ko 矩阵。`dev.turboism.ui.panel` 缺少 `messages_en.properties` 与 `messages_zh_Hans.properties`，导致简体中文宿主静默回退到旧的无脚本 `messages_zh.properties`。该目录保留为可选兼容别名，但不再能替代带脚本后缀的目录。
- 工具栏图标改为通过插件提供的显示缩放变体（125/150/175/200%）加载，并解析为单个多分辨率图标，因此安装器入口在高 DPI 显示器上不再由单个未缩放位图绘制。
- Java 卸载程序确认对话框的韩文分支已本地化，不再回退为英文文本；四份 README 模板现在描述卸载程序默认勾选的“保留 `config.json`”，而不再是默认删除。

## [0.43.10] - 2026-09-09

### 新增

- 当前页纹理图集排布，明确缩放契约，并为原生排布集成加入保护检查
- 可捕获的语义历史时间线、稳定导航，以及可配置的核心工具栏图标
- 独立更新 API、GitHub Release 同步、经过校验的流式镜像，以及全局分配的产品构建身份

### 改进

- 采用经评审的 SDK v9 精确发布基线，并将 v8 降级为历史审计。该锚点新增一个展示字段：`CubismOperationEvent` 获得可选的 `label`，使观察到的原生 Cubism Editor 编辑可以携带可本地化的原生编辑名称。该组件追加在 `subjectId` 之后，且明确不作为身份标识。**插件 API 可能需要迁移：** 直接构造 `CubismOperationEvent` 的插件必须传入新增的第五个组件；参见 SDK v9 历史评审记录（已归档，原路径 `sdk/api-contracts/sdk-api-v9-review.md` 已从仓库移除）。
- 采用经评审的 SDK v8 精确发布基线，并将 v7 降级为历史审计。该锚点捕获了 v7 门禁未曾记录的已捕获语义时间线与 UI 接口，以及原生编辑器编辑的四个新增 `CubismOperation` 标识（`SET_HIERARCHY_PARENT`、`DETACH_HIERARCHY_PARENT`、`MOVE_DRAWABLE`、`SET_DRAWABLE_COLOR`，均为追加因此不移动既有常量序数）。**插件 API 可能需要迁移：** `HistoryEntry`、`RuntimeSettings` 与 `PanelView.Toggle` 的构造函数已变更；参见 SDK v8 历史评审记录（已归档，原路径 `sdk/api-contracts/sdk-api-v8-review.md` 已从仓库移除）。
- 将产品发行拆分为只读候选构建和明确授权的受保护 GitHub 发布流程。失败的候选尝试沿用预期版本；只有发布阶段才创建正式附注标签，并直接发布已验证文件，不重新构建
- 采用已审阅的 SDK v8 当前页纹理排布契约
- 新增四语言项目与安装文档，以及限制在任务范围内的本地宿主验证监督

### 修复

- 加固多版本 Scene 面板桥接，加入 Cubism 5.3.03 精确路由，并保留统一的面板清理逻辑
- 将核心工具栏图片调整为与宿主主页图标一致的尺寸
- 加固宿主验证的环境处理，并拒绝格式错误的结果

## [0.43.9] - 2026-09-06

本发布取代未发布的 0.43.4–0.43.8 候选。

### 新增

- 同步编写事务、分组 Glue 写入、稳定的历史条目/事务身份、扩展的类型化 MCP 读写操作、
  从 JAR 文件直接安装插件，以及恢复的包围盒覆盖控制。

### 变更

- 采用经评审的 SDK v7 精确发布基线，同时保留 v2–v6 历史基线。**插件 API 可能需要
  迁移：** `McpHttpConnection` 现在只接受 endpoint/protocol，不再暴露 `authorization()`；
  `HistoryEntry` 携带额外的身份字段；异常枚举序数已变更。见
  SDK v7 历史评审记录（已归档，原路径 `sdk/api-contracts/sdk-api-v7-review.md` 已从仓库移除）。
- 统一调色板工具栏/过滤器贡献，减少重复的模型与历史扫描。
- 本地回环 MCP 服务器不再需要 bearer 认证即可工作。
- 发布包排除托管 fx 运行时字节与仅开发用途的 Turboism with fx 插件。

### 修复

- 稳定快照竞争与异步插件禁用回归测试，修正包围盒草稿元数据，并将原生 Java 安装器
  Full 载荷测试与 Windows 策略覆盖分离，且不削弱生产验证。
- 包含载荷变更前的安装器配置校验、参数批量传输行布局修复、SDK 接口代理覆盖、
  Cubism 5.3.03 纹理图集自动布局钩子选择，以及 MCP/运行时事务与生命周期修复。

## [0.43.8] - 2026-09-06

本发布取代未发布的 0.43.4–0.43.7 候选。

### 新增

- 同步编写事务、分组 Glue 写入、扩展的类型化 MCP 读写操作、从 JAR 文件直接安装插件，
  以及恢复的包围盒覆盖控制。

### 变更

- 统一调色板工具栏/过滤器贡献，减少重复的模型与历史扫描。
- 本地回环 MCP 服务器不再需要 bearer 认证即可工作。
- 发布包排除托管 fx 运行时字节与仅开发用途的 Turboism with fx 插件。

### 修复

- 修正发布验证：确定性的快照竞争与异步插件禁用测试、符合 schema 的包围盒草稿元数据，
  以及带独立 Windows 策略覆盖的原生 OS Java 安装器 Full 载荷测试。这些验证修复未改变
  任何生产验证、生命周期行为或宿主选择器。
- 包含载荷变更前的安装器配置校验、参数批量传输行布局修复、SDK 接口代理覆盖、
  Cubism 5.3.03 纹理图集自动布局钩子选择，以及 MCP/运行时事务与生命周期修复。

## [0.43.7] - 2026-09-06

本发布取代未发布的 0.43.4–0.43.6 候选。

### 新增

- 同步编写事务、分组 Glue 写入、扩展的类型化 MCP 读写操作、从 JAR 文件直接安装插件，
  以及恢复的包围盒覆盖控制。

### 变更

- 统一调色板工具栏/过滤器贡献，减少重复的模型与历史扫描。
- 本地回环 MCP 服务器不再需要 bearer 认证即可工作。
- 发布包排除托管 fx 运行时字节与仅开发用途的 Turboism with fx 插件。

### 修复

- 修正 Cubism 5.3.03 包围盒草稿映射元数据以符合既有 schema；选择器与验证记录不变，
  该草稿仍未验证。
- 使快照竞争与异步插件禁用回归测试确定性化，不改变生产验证或生命周期行为。
- 包含载荷变更前的安装器配置校验、参数批量传输行布局修复、SDK 接口代理覆盖、
  Cubism 5.3.03 纹理图集自动布局钩子选择，以及 MCP/运行时事务与生命周期修复。

## [0.43.6] - 2026-09-06

本发布取代未发布的 0.43.4 与 0.43.5 候选。

### 新增

- 同步编写事务作用域、分组 Glue 写入、扩展的类型化 MCP 读写操作、从 JAR 文件直接安装
  插件，以及恢复的包围盒覆盖控制。

### 变更

- 统一调色板工具栏与过滤器贡献，带生产宿主生命周期处理，并减少重复的模型与历史扫描。
- 本地回环 MCP 服务器不再需要 bearer 认证即可工作。
- 发布包不再包含托管 fx 运行时字节或仅开发用途的 Turboism with fx 插件。

### 修复

- 稳定发布回归覆盖：快照复制竞争显式覆盖已变更与保留的时间戳，重复插件禁用测试等待
  生命周期终态完成而非回调进入。这些测试修复不改变生产验证与生命周期行为。
- 包含载荷变更前的安装器配置校验、参数批量传输行布局修复、SDK 接口代理覆盖、
  Cubism 5.3.03 纹理图集自动布局钩子选择，以及 MCP/运行时事务与生命周期修复。

## [0.43.5] - 2026-09-06

本发布取代未发布的 0.43.4 候选，并包含其下述变更。

### 新增

- 新增同步编写事务作用域、分组 Glue 写入、扩展的类型化 MCP 读写操作、从 JAR 文件直接
  安装插件，以及恢复的包围盒覆盖控制。

### 变更

- 统一调色板工具栏与过滤器贡献，带生产宿主生命周期处理，并减少重复的模型与历史扫描。
- 本地回环 MCP 服务器改为不再需要 bearer 认证即可工作。
- 从所有发布包中移除托管 fx 运行时字节与仅开发用途的 Turboism with fx 插件。

### 修复

- 使快照复制 ABA 回归测试独立于文件系统时间戳精度，覆盖可观察的文件变更与时间戳未变
  的损坏快照，且不削弱生产验证。
- 包含载荷变更前的安装器配置校验、参数批量传输行布局修复、SDK 接口代理覆盖、
  Cubism 5.3.03 纹理图集自动布局钩子选择，以及 MCP/运行时事务与生命周期修复。

## [0.43.4] - 2026-09-06

### 新增

- 新增同步编写事务作用域（包括分组 Glue 写入）与扩展的类型化 MCP 读写操作。
- 新增从 JAR 文件直接安装插件，并恢复包围盒覆盖控制。

### 变更

- 统一调色板工具栏与过滤器贡献，带生产宿主生命周期处理。
- 本地回环 MCP 服务器改为不再需要 bearer 认证即可工作。
- 减少运行时热路径中重复的模型与历史扫描。

### 修复

- 使 Windows 与 Java 安装器在载荷变更前校验或迁移 `config.json`，要求整数 schema 令牌与
  运行时合法的 v1 值，并在应用升级插件选择时不覆盖无关设置。
- 从每个发布渠道移除托管 fx 运行时载荷，并文档化仅开发用途的 Turboism with fx 插件不
  随任何发布包发布；使可选的 Windows fx 解析器测试在其私有 fixture 路径缺失时安全跳过。
- 修复参数批量传输绑定行重叠、SDK 接口代理覆盖与 Cubism 5.3.03 纹理图集自动布局钩子
  选择。
- 处理围绕事务结果与生命周期处理的 MCP 与运行时评审发现。

## [0.43.3] - 2026-09-03

### 新增

- 为 Full 安装器与归档新增托管 Windows x64 fx v0.0.5 产品载荷，启动前按精确大小与
  SHA-256 验证；Windows 产品修复或重装会恢复它，因为上游不提供 Windows 修复归档。
- 在 Core About 窗口的 Turboism 标题下方新增本地化的“For you, a bouquet”献词。
- 在仓库根目录与公开安装器中新增以简体中文为准的完整 Turboism 最终用户运行声明 v2.0，
  包含项目身份、合法 Cubism 授权、用户内容备份与按现状运行四项独立必选确认。
- 新增配置、服务、宿主适配器、插件加载与最终报告的简洁启动阶段耗时诊断。
- 新增 Turboism MCP Connection 窗口，显示当前本地 MCP 地址、其 bearer 令牌、显式复制
  动作，以及有界的进程内连接与请求历史——绝不记录 bearer 值或 MCP 会话标识符。
- 新增稳定的默认 MCP 端口 `43123`，`turboism.mcp.port=0` 仍选择临时端口，并提供已验证
  的 Claude Code、Visual Studio Code 与 Codex CLI 配置示例。
- 新增直接的 **Turboism → fx Settings** 菜单项，使运行时路径、fx 自有 shell 与提供方
  设置在任何 MCP 或 ACP 连接建立之前即可到达。
- 新增已保存的 fx 提供方档案，带模态的新增、编辑、移除与选择对话框：fx 自有的 Vercel、
  Codex 与 Grok 内置项启动其精确的 fx 登录命令，自定义 OpenAI 兼容或自托管端点由
  Turboism 自有的回环适配器服务。
- 为自定义提供方档案新增尽力而为的 `/v1/models` 发现，外加模态的手动模型 ID 对话框。
- 新增自定义提供方 API 密钥的持久存储，密钥只需输入一次：在可用时使用 Windows DPAPI
  为当前用户保护，否则写入插件自身配置目录下的 `auth.json`。
- 新增确定性的 Windows 安装器载荷处理：按 SHA-256 跳过未变化的 JAR 与 fx 产品载荷，
  不再显示空白的完成页。
- 新增 PSD Clip Mask Import 进度报告，并在导入运行期间防止重入。
- 新增持久的安装器启动器与托管子进程诊断，并使 MCP 参数与模型写入结果、显式绑定
  存在性与已提交创建可重试且关联进运行时诊断。

### 变更

- 使 Core About 窗口显示由权威 Gradle 发布版本生成的框架版本。
- 修正发布插件白名单，发布 History Panel 与 PSD Clip Mask Import 业务插件，同时让
  开发 shell、演示与旧占位符留在公开安装器与归档之外。
- 扩大 Windows 安装器并使手动配置器可调整大小、可最大化；安装现在发现精确受支持的
  Cubism Editor 安装（5.2.03、5.3.02 与 5.3.03），选择发现的每个兼容安装，并无头地
  应用所选的 Turboism 快捷方式与哈希守护的官方 BAT 控制项，而不打开配置器。
- 使可选的托管 GraalVM 安装失败或取消可见并记录日志，不中止其余 Turboism 安装。
- 将普通底部状态通知定义为最新消息槽，并通过调用插件的作用域 Turboism 日志器记录
  每次状态调用；紧凑常驻指标保留独立的带键槽位。
- 在每个官方 UI Theme locale 中澄清：应用主题后应重启 Cubism Editor 以确保正确渲染。
- 文档化 Windows fx 候选仅接纳 Turboism 的精确认证数字回环 HTTP MCP 服务器，不宣称
  与官方 Linux/macOS fx 资产在持久会话、原生工具、通用网络、进程或持久化上的对等。
- 使 Clip Mask Viewer 立即显示本地化的加载状态，并将分离的关系索引、计数、分析与图
  投影移出 Cubism 宿主线程，带取消与过期结果守卫。
- 文档化 fx v0.0.5 没有 Claude 订阅登录，Claude Pro/Max 或 Claude Code 订阅不是
  Anthropic API 凭据，因此不提供此类提供方档案；自定义适配器只实现 OpenAI Chat
  Completions。
- 文档化 fx 的 Gateway reasoning 级别被有意不转发到 OpenAI 兼容端点，而不是被翻译成
  猜测的 `reasoning_effort`。
- 使 fx Agent 窗口无需提供方、模型或兼容性选择即可自动连接；缺少提供方/模型设置现在
  只在用户发送提示词时才报告。
- 使自定义提供方默认模型可选，并使 **Use** 立即重连所选档案。

### 修复

- 修复 MCP 工具写入与宿主模型操作竞争的问题：使模型对象创建与 Cubism 运行时保持一致，
  并将运行时诊断资源与连接状态分离。
- 修复 MCP 写入无法存活于重试、参数绑定与已提交创建被误报，以及非法运行时请求被不安全
  记录的问题；写入警告现在与运行时诊断关联，应用的 schema 与绑定运行时对齐。
- 修复 PSD Clip Mask Import 跨命名空间比较模型 id 的问题（不同场景中的相等 id 可能
  误触发）；id 比较现在保持在单一命名空间内，导入报告进度且不再重入。
- 修复载荷 SHA-256 工作后 Windows 安装器完成页空白的问题，并使安装器启动器诊断可靠
  地排空并发带标签的 stdout/stderr。
- 修复 Windows 卸载器配置保留复选框挂在外层向导窗口上的问题——这导致无法可靠交互且
  可能使确认页卡顿。
- 将卸载选项改为明确无歧义、默认启用的“保留 config.json”行为；仅在用户清除该选项时
  才删除配置。
- 在保持精确版本 SDK 准入的同时，恢复 Cubism Editor 5.2.03 上的 History 快照可用性。
- 在 Java 暴露可用 ACL 视图或既有每用户 Windows 路径与重解析点检查时恢复 Windows MCP
  启动，且不记录 bearer 值、端点或私有连接文件路径。
- 新增持久的配置器与托管 GraalVM 子进程诊断，包括并发带标签 stdout 与 stderr 排空，
  使失败的 BAT 集成与可选运行时设置可定位。
- 阻止插件激活创建空的每插件 config、data 与 cache 目录；存储现在只创建首个真实操作
  所需的目录，插件日志使用共享运行时日志，不再产生已过时的 `palette-filter-attach.tsv`
  诊断。
- 移除不受支持的反射式画布外重绘尝试；主题变更现在使用已在 Cubism Editor 5.2.03 与
  5.3.02 上确认的可靠的重启生效行为。
- 修复 fx Settings 窗口要求先建立连接才能打开 fx shell 的问题——这使全新安装上的
  提供方与模型设置无法到达。
- 修复自定义端点适配器拒绝 fx 每次请求都发送的 reasoning 字段、忽略
  `ai-language-model-id` 请求头，以及对无认证自托管端点要求 API 密钥的问题。
- 修复自定义档案从用户常规 fx home 继承无关 Codex 或 Grok 选择的问题：适配的连接以
  插件自有的仅 Gateway fx home 启动，并可选传入 `--model` 参数。
- 修复提示词文本在 Turboism 能报告没有可用提供方或模型之前就被清空的问题。
- 用可独立复现的构建替换此前受限的 Windows fx 载荷（它会拒绝 ACP MCP 服务器），新构建
  仅允许 Turboism 的精确认证数字回环 HTTP MCP 服务器。
- 修复托管 Windows 启动将带路径的 Turboism JVM 选项重解析为独立 `cmd.exe` 命令的问题；
  选项现在作为带引号的参数插入临时 Cubism BAT，继承的 Java 选项变量与过期 Turboism
  集成块被排除在子进程之外。

## [0.43.2] - 2026-08-29

### 修复

- 修复当 Cubism 自带 JVM 不暴露可选 `java.net.http` 模块时，Turboism 运行时启动在 Core
  插件 UI 注册之前中止的问题；托管 GraalVM 控制项现在失败关闭，而不会禁用菜单、工具栏
  条目或面板。
- 将托管 GraalVM 整包下载期限从 20 分钟延长到 4 小时，使缓慢但持续进展的 Windows 下载
  不会被过早终止。

## [0.43.1] - 2026-08-29

### 变更

- 澄清 Windows 配置器的独立快捷方式与快捷方式接管模式，两种模式都保持官方 Cubism BAT
  文件不被修改，生成的托管 `.lnk` 文件名不含空格，并新增安装完成时打开 Turboism 目录
  的选项。
- 在 `logs/installer/managed-graal-install.log` 新增持久的托管 GraalVM 安装进度与诊断。

### 修复

- 修复 Windows PowerShell 启动与托管 GraalVM 辅助脚本因其大小写不敏感的 `$home` 变量与
  PowerShell 只读 `$HOME` 自动变量冲突而失败的问题。
- 修复托管 GraalVM 安装拒绝普通 Windows 文件与目录的问题——OpenJDK 在 Windows 上对
  `BasicFileAttributes.fileKey()` 返回 null；Windows 现在重新校验文件类型、大小与
  重解析点状态，不要求该不可用的键。

## [0.43.0] - 2026-08-28

### 新增

- 面向 Cubism Editor 5.3.03 的精确版本运行时、SDK 可用性、编写、历史、生命周期与
  纹理图集支持。
- Turboism with fx，包括 ACP 集成、持久会话恢复，以及面向受支持的 Linux 与 macOS
  Java 安装器包的经评审托管 fx 运行时载荷。

### 变更

- 扩展 GitHub README，加入受支持的 Windows 宿主平台、精确 Cubism Editor 版本、安装
  选项、当前能力与验证指引。
- 新增回归检查：每个 GitHub Release 必须取自 `CHANGELOG.md` 中匹配版本的段落。
- 将可复用测试支持与跨模块集成测试归入 `testing/`，并将经评审的 SDK API 契约移到
  `sdk/` 域下。
- 将公开 Cubism 兼容性契约与被忽略的本地 Cubism 引用及宿主证据分离，生成的参考报告
  移到 `build/reports/` 下。
- 强化仓库卫生，拒绝强制添加本地引用、研究、AI 评审证据、生成报告与验证输出路径。
- 拆分 Windows 安全与 Java 安装器载荷暂存，使托管原生 fx 运行时限于经评审的 Linux 与
  macOS Java 包。
- 新增确定性发布计划、精确候选与载荷验证、不可变的八资产框架契约，以及协调的
  Plugin Directory 与 Updates 发布顺序。

### 修复

- 保留旧版 SDK 历史实现，同时拒绝过期文档绑定并在不泄漏宿主对象图的前提下保留原生
  绑定。
- 使参数组与绑定批量访问线性扩展，保留每个原生纹理图集条目，并将图集解析器与视图
  绑定到单一宿主世代。
- 加固托管运行时生命周期、ACP 持久会话重放、安装器平台策略与本地 JSON 解析，包括
  纯 ASCII JSON 数字与 Unicode 转义。
- 使 MCP bearer 发布在无法建立仅所有者权限或受保护 Windows DACL 证明时失败关闭。
- 发布前验证精确的插件名册、Windows/Java 载荷分离以及每个发布验证器调用点。

### 已知限制

- Windows 包不包含托管原生 fx 运行时。在原生受保护 DACL 与重解析安全的 bearer 文件
  发布机制可用之前，基于 MCP 的 Turboism with fx 在 Windows 上仍不可用。
- 托管子进程清理在实现原生 Unix 进程组与 Windows Job Object 约束之前仍是尽力而为。
- 已发布二进制未代码签名或公证；下载后请验证随附的 SHA-256 旁挂文件。

## [0.42.0] - 2026-08-25

### 新增

- 面向 Live2D Cubism Editor 的 Java 17 agent 运行时与公开插件 SDK。
- 面向 Cubism Editor 5.2.03 与 5.3.02 的精确版本运行时适配器。
- Windows NSIS 安装器、Lite 与 Full ZIP 发行版，以及跨平台 IzPack 安装器。
- 官方第一方插件包，含插件生命周期、权限、配置、本地化、任务、事件、动作、菜单、
  工具栏、工作区与 Cubism 集成服务。
- 插件包检查与 Plugin Directory 集成，带确定性发布元数据。
- 每个已发布安装器与归档的 SHA-256 旁挂文件。

### 变更

- 将公开 SDK 治理整合为单一发布 API 层级，带精确 Cubism Editor 可用性注解。
- 统一运行时事件投递，加固插件激活、替换、拆除与失败隔离。
- 使发布打包使用单一共享暂存载荷与单一经评审插件白名单。

### 修复

- 稳定实机钩子、公共事件验证、插件关闭、备份继续围栏与最近预览悬停缩略图。
- 加固包检查、配置合并、路径处理、报告脱敏与供应链验证。

### 已知限制

- Windows 是主要的 Cubism 宿主平台。
- Java 安装器可用于 macOS 与 Linux，但不宣称 macOS Cubism 宿主就绪，Linux Cubism
  托管不受支持。
- 本发布中已发布二进制未代码签名或公证；安装前请验证随附的 SHA-256 旁挂文件。

[Unreleased]: https://github.com/turboism/Turboism/compare/v0.70.20...HEAD
[0.70.20]: https://github.com/turboism/Turboism/releases/tag/v0.70.20
[0.70.19-beta.1]: https://github.com/turboism/Turboism/releases/tag/v0.70.19-beta.1
[0.70.18]: https://github.com/turboism/Turboism/releases/tag/v0.70.18-beta.1
[0.70.17]: https://github.com/turboism/Turboism/releases/tag/v0.70.17-beta.3
[0.70.16]: https://github.com/turboism/Turboism/releases/tag/v0.70.16
[0.70.15]: https://github.com/turboism/Turboism/releases/tag/v0.70.15-beta.3
[0.70.14]: https://github.com/turboism/Turboism/releases/tag/v0.70.14-beta.5
[0.70.13]: https://github.com/turboism/Turboism/releases/tag/v0.70.13-beta.1
[0.70.12]: https://github.com/turboism/Turboism/releases/tag/v0.70.12-beta.3
[0.70.11]: https://github.com/turboism/Turboism/releases/tag/v0.70.11-beta.5
[0.70.10]: https://github.com/turboism/Turboism/releases/tag/v0.70.10-beta.2
[0.70.9]: https://github.com/turboism/Turboism/releases/tag/v0.70.9-beta.1
[0.70.8]: https://github.com/turboism/Turboism/releases/tag/v0.70.8-beta.3
[0.70.7]: https://github.com/turboism/Turboism/releases/tag/v0.70.7-beta.7
[0.70.6]: https://github.com/turboism/Turboism/releases/tag/v0.70.6-beta.1
[0.70.5]: https://github.com/turboism/Turboism/releases/tag/v0.70.5-beta.2
[0.70.4]: https://github.com/turboism/Turboism/releases/tag/v0.70.4-beta.9
[0.70.3]: https://github.com/turboism/Turboism/releases/tag/v0.70.3-beta.20
[0.70.2]: https://github.com/turboism/Turboism/releases/tag/v0.70.2
[0.70.1]: https://github.com/turboism/Turboism/releases/tag/v0.70.1
[0.70.0]: https://github.com/turboism/Turboism/releases/tag/v0.70.0-beta.5
[0.68.1]: https://github.com/turboism/Turboism/releases/tag/v0.68.1-beta.11
[0.67.4]: https://github.com/turboism/Turboism/releases/tag/v0.67.4
[0.67.2]: https://github.com/turboism/Turboism/releases/tag/v0.67.2
[0.67.1]: https://github.com/turboism/Turboism/releases/tag/v0.67.1
[0.67.0]: https://github.com/turboism/Turboism/releases/tag/v0.67.0
[0.44.0]: https://github.com/turboism/Turboism/releases/tag/v0.44.0
[0.43.11]: https://github.com/turboism/Turboism/releases/tag/v0.43.11
[0.43.10]: https://github.com/turboism/Turboism/releases/tag/v0.43.10
[0.43.9]: https://github.com/turboism/Turboism/releases/tag/v0.43.9
[0.43.8]: https://github.com/turboism/Turboism/releases/tag/v0.43.8
[0.43.7]: https://github.com/turboism/Turboism/releases/tag/v0.43.7
[0.43.6]: https://github.com/turboism/Turboism/releases/tag/v0.43.6
[0.43.5]: https://github.com/turboism/Turboism/releases/tag/v0.43.5
[0.43.4]: https://github.com/turboism/Turboism/releases/tag/v0.43.4
[0.43.3]: https://github.com/turboism/Turboism/releases/tag/v0.43.3
[0.43.2]: https://github.com/turboism/Turboism/releases/tag/v0.43.2
[0.43.1]: https://github.com/turboism/Turboism/releases/tag/v0.43.1
[0.43.0]: https://github.com/turboism/Turboism/releases/tag/v0.43.0
[0.42.0]: https://github.com/turboism/Turboism/releases/tag/v0.42.0
