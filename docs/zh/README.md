[English](../en/README.md) / [简体中文](../zh/README.md) / [日本語](../ja/README.md) / [한국어](../ko/README.md)

# Turboism

[![CI 状态](https://img.shields.io/github/actions/workflow/status/turboism/Turboism/ci.yml?branch=main&style=flat-square&label=CI)](https://github.com/turboism/Turboism/actions/workflows/ci.yml)
[![最新版本](https://img.shields.io/github/v/release/turboism/Turboism?include_prereleases&sort=semver&style=flat-square&label=release)](https://github.com/turboism/Turboism/releases)
[![许可证：AGPL-3.0-only](https://img.shields.io/badge/license-AGPL--3.0--only-blue?style=flat-square)](../../LICENSE)
[![平台：Windows x64](https://img.shields.io/badge/platform-Windows%20x64-0078D6?style=flat-square)](#平台支持)
[![Cubism Editor 5.0-5.3](https://img.shields.io/badge/Cubism%20Editor-5.0%20--%205.3-31A8FF?style=flat-square)](#cubism-兼容支持)
[![ACP v1](https://img.shields.io/badge/ACP-v1-6E56CF?style=flat-square)](../../plugins/acp/README_zh.md)
[![MCP 服务器](https://img.shields.io/badge/MCP-server-6E56CF?style=flat-square&logo=modelcontextprotocol&logoColor=white)](../../plugins/mcp/README_zh.md)
[![Discord](https://img.shields.io/badge/Discord-join-5865F2?style=flat-square&logo=discord&logoColor=white)](https://discord.gg/bect4anknH)
[![QQ 群](https://img.shields.io/badge/QQ-726739398-1EBAFC?style=flat-square&logo=qq&logoColor=white)](#社区)

<p align="center">
  <img src="../assets/readme/Turboism-loading-beta.gif" alt="Turboism Beta 启动画面" width="428" height="135">
</p>

## 免责声明

Turboism 是独立的第三方项目，与 Live2D Inc. 无任何隶属、背书或赞助关系，也非 Cubism 官方产品（Live2D、Cubism 及相关商标归 Live2D Inc. 或对应权利人所有）。

Turboism 不分发 Cubism Editor，也绝不会协助用户绕过授权校验、解锁受限功能或越权使用超出许可范围的 Cubism 能力——使用前需自行安装并取得合法授权的 Cubism Editor。

本软件基于 [AGPL-3.0-only](../../LICENSE) 协议按**现状**提供。安装前请阅读[最终用户声明与免责声明](EULA.md)，并务必自行备份工程文件。

## 项目简介

Turboism 是面向 **Live2D Cubism Editor** 的运行时增强工具与插件框架（以 Windows 为主）。它通过 Java Agent 和公开 SDK 扩展建模工作流，提供参数与网格工具、PSD 辅助、面板增强和本地自动化等功能；具体可用功能取决于启用的插件与 Editor 版本。

## 截图

<p align="center">
  <img src="../assets/readme/Turboism-sidebar.gif" alt="Live2D Cubism Editor 侧边栏中的 Turboism 面板" width="49%">
  <img src="../assets/readme/performance-opt.png" alt="Turboism 设置中的性能页，包含优化预设和 Python 运行环境状态" width="49%">
  <br>
  <img src="../assets/readme/plugin-market.png" alt="展示插件详情的 Turboism 插件市场" width="49%">
  <img src="../assets/readme/recent-board-and-worktime.png" alt="Cubism Editor 中的最近文件面板" width="49%">
</p>

## 当前功能

### 框架部分

- **性能调优** — 在“设置 → 性能”中选择 JVM 配置，按需优化渲染、模型加载、网格编辑、变形器拖动、纹理图集操作和导出。
- **插件与更新** — 通过插件市场安装、更新或停用插件。Turboism 会校验签名和权限，并检查 SDK 与 Editor 版本兼容性。框架更新通过签名校验后，在下次通过 Turboism 启动时生效。
- **工作区与开发工具** — 从 Turboism 菜单打开设置、快捷键和诊断工具。开发者可使用 Java SDK（`dev.turboism:sdk`），也可在独立进程中使用 Python SDK（`turboism-sdk`）编写脚本与插件自动化。

### 第一方插件

标准发行包内置 **44 个第一方插件**。这些插件也会通过插件市场独立发布和更新。各插件的版本要求和实机测试结果见[插件兼容矩阵](../../compatibility/cubism/plugins_zh.md)。

| 用途 | 内置插件 |
| --- | --- |
| 网格布点、三角剖分与笔刷选择 | `turbo-mesh`, `geometric-mesh-layout`, `selection-brush` |
| 网格与变形器镜像、行列变形、批量重命名与原位粘贴 | `artmesh-mirror`, `mesh-edit-mirror-axis-enhance`, `mirror-relation`, `boundingbox-warp-mirror`, `warp-deformer-alt-symmetry`, `warp-row-column-deform`, `deformer-batch-rename`, `paste-in-place` |
| 参数批量迁移与同步、物理设置与录制和序列帧导入 | `parameter-batch-transfer`, `parameter-sync`, `physics-editor-group-batch`, `physics-gif-recorder`, `physics-runtime-parameter-monitor`, `frame-animation-import` |
| 外部编辑 PSD、从多个 PSD 导入剪贴蒙版，以及导入 GLB、glTF 或 OBJ 模型 | `external-psd-edit`, `psd-clip-mask-import`, `model-import-3d` |
| 纹理图集排布与空间利用率统计 | `atlas-maxrects-bssf`, `atlas-dalsoo-polygon`, `atlas-bitmask-nesting`, `atlas-folder-layout`, `texture-atlas-stats` |
| 自定义面板与侧边栏浮窗、搜索命令（`Ctrl+K`）和主视图输入法锁定 | `ui-theme`, `command-palette`, `main-view-ime-lock`, `cubism-tab-filter`, `palette-flyout`, `palette-label-style`, `scene-palette-enhancer` |
| 重开最近项目、浏览撤销历史、查看蒙版、性能和工时 | `recent-project-board`, `recent-preview`, `history-panel`, `clipmask-viewer`, `perf-stats`, `project-work-time` |
| WebDAV 备份与受保护导出 | `webdav-backup`, `protected-export` |
| 通过本地 MCP 服务自动编辑，或与 ACP 智能体对话 | `mcp`, `acp` |
| 自由角度建模参考线与参数防误改锁定 | `modeling-guide`, `parameter-lock` |

### GraalVM 与 Python SDK

#### JVM 运行环境

Cubism 默认使用自带的 Java 运行环境。你也可以改用 GraalVM，编辑复杂模型时有机会获得更高的帧率。

在「设置 → 性能」中选择 **GraalVM**。在 Windows x64 上，可以让 Turboism 单独安装一份 GraalVM，也可以指定已有的安装路径。通过 Turboism 重启 Cubism 后生效。

#### Python SDK 与脚本

Python SDK（`turboism-sdk`，由 `:sdk` 自动生成）支持使用 Python 3.10+ 自动化处理 Live2D Cubism 建模任务，提供完整 `.pyi` 类型提示、延迟提交 `authoring_transaction(...)` 原子事务和共享内存零拷贝传输。Turboism 在独立进程中运行 Python 工作进程，并对每次 SDK 调用执行权限校验。

可在「设置 → 性能」中查看 Python 3.10+ 运行状态。开发者可在 Turboism 的 `scripts/` 目录下新建子目录，放入 `script.json`（`"language": "py"`）与 `main.py`，再通过 `context.scripts().run(...)` 按脚本 ID 运行。

## 平台支持

- **Windows (x64)** — 主要维护平台，可选 EXE 安装器或 ZIP 便携包。
- **Linux** — 开发者通过 Proton（Wine）验证 Cubism 宿主。项目暂不提供 Linux 原生安装器。
- **macOS** — ZIP 包仅供预览，尚未验证 Cubism 在 macOS 上的运行情况。欢迎通过 [GitHub Issues](https://github.com/turboism/Turboism/issues) 反馈测试结果。

## Cubism 兼容支持

| Cubism Editor | 主要功能与限制 |
| --- | --- |
| 5.0.00 – 5.0.06 | 部分支持动画功能。Turboism 无法创建自动备份、读取网格几何数据或执行受保护导出。 |
| 5.1.00 – 5.1.03 | 新增自动备份、自动摆动数据读取和受保护导出。Edit API 桥接从 5.1.02 起可用。 |
| 5.2.00 – 5.2.03 | 新增 `turbo-mesh`、建模选择笔刷、时间线编辑和多边形图集排布。 |
| 5.3.00 – 5.3.04 | 支持修改部件检查器属性和不透明度，可读取 MOC 导出设置，尚不能读取 MOC 导出显示信息。 |
| 5.3.05 | 能力矩阵中的全部能力组均可用，包括读取 MOC 导出显示信息。 |

Turboism 仅支持表中的 **21 个 Editor 版本**，并自动禁用不兼容的功能。各 API 的支持情况见[能力矩阵](../../compatibility/cubism/capabilities_zh.md)。各插件的实机测试范围可能不同。

## 安装

安装或更新前请先关闭 Cubism Editor 并备份工程，然后从[最新 GitHub Release](https://github.com/turboism/Turboism/releases/latest) 下载对应文件。标准包内置全部第一方插件。

当前安装包尚未代码签名，运行前建议先核对 `.sha256` 校验值：

```powershell
Get-FileHash ".\TurboismInstaller-<version>.exe" -Algorithm SHA256
```

### EXE 安装器（Windows 推荐）

运行 `TurboismInstaller-<version>.exe` 并按向导安装（安装器支持英语、简体中文、日语、韩语；Turboism 运行时语言在 `config.json` 中设置）。默认会集成 Cubism 的启动 `.bat` 并自动备份原文件以便卸载恢复，升级安装会保留现有的 `disabledPlugins` 配置。安装完成后通过生成的 Turboism 快捷方式启动。

### ZIP 便携包

1. 将 `turboism-<version>.zip` 解压到单独的文件夹（不要直接解压到 Cubism 安装目录）。
2. 运行配置器选择 Cubism 安装目录与需要启用的插件：
   ```powershell
   powershell -NoProfile -ExecutionPolicy Bypass -File ".\configure_turboism.ps1"
   ```
3. 通过生成的快捷方式或文件夹内的 `launch-cubism-turboism.bat` 启动 Cubism。

## 开发

### 插件开发

开发插件无需克隆或构建 Turboism 本体，仅需 **JDK 17+**：

1. 从[独立插件模板仓库](https://github.com/turboism/turboism-plugin-template)创建工程，运行 `./scripts/setup.sh`（Windows 下运行 `.\scripts\setup.ps1`）自动下载并校验 `turboism-sdk-<version>.jar` 与 `turboism-event-processor-<version>.jar`，或手动放入 `libs/` 目录。
2. 执行 `./gradlew build`（Windows 下为 `gradlew.bat build`）构建插件 JAR。

如果在当前仓库内开发，可参考[示例插件](../../plugins/demo/README.md)（[build.gradle.kts](../../plugins/demo/build.gradle.kts)、[plugin.json](../../plugins/demo/src/main/resources/META-INF/turboism/plugin.json)），构建命令如下：

```bash
./gradlew :plugins:demo:test :plugins:demo:jar
```

> 说明：`plugins:demo` 仅用于开发验证，不会打入发行包。插件只能以 `compileOnly` 依赖 `:sdk`（`dev.turboism:sdk`），切勿打包 SDK 或直接依赖运行时内部实现及 `com.live2d.*` 类。生命周期、权限与兼容规范见[插件开发指南](../../sdk/plugin-author-guide.md)。

### 框架开发

需要 **Git** 与 **JDK 17**（直接使用仓库自带的 `./gradlew`，Windows 下为 `gradlew.bat`）：

```bash
git clone https://github.com/turboism/Turboism.git
cd Turboism
./gradlew devCheck
```

- **开发与验证环境**：**Windows x64** 可直接运行完整的原生 Cubism 宿主验证；**Linux** 可在 Xvfb 下运行无头 Gradle 与单元测试，并通过 Proton（Wine）运行 Cubism 宿主验证。
- **本地联调 SDK**：可将 SDK 与 `@SubscribeEvent` 注解处理器发布到本地 Maven 仓库（`~/.m2`），供外部插件工程通过 `mavenLocal()` 引用：
  ```bash
  ./gradlew :sdk:publishToMavenLocal :event-processor:publishToMavenLocal
  ```
- 模块边界、事务模型与验证门禁见[架构说明](../architecture/ARCHITECTURE.md)。

## 文档

- [用户与开发者文档](https://docs.turboism.dev)
- [架构说明](../architecture/ARCHITECTURE.md) · [路线图](../ROADMAP.md)
- [SDK API 契约](../../sdk/api-contracts/) · [当前公开 SDK 表面](../../sdk/api-contracts/current.txt)
- [插件开发指南](../../sdk/plugin-author-guide.md) · [Java 插件模板](https://github.com/turboism/turboism-plugin-template) · [Python 插件模板](https://github.com/turboism/turboism-python-plugin-template) · [示例插件](../../plugins/demo/README.md)
- [发布流程](../RELEASING.md) · [更新日志](CHANGELOG.md)

## 社区

- **Discord** — 寻求帮助，或与社区讨论框架与插件：https://discord.gg/bect4anknH
- **QQ 群** — `726739398`，供使用 QQ 的社区成员交流。
- **反馈** — 报告 Bug 或提交功能需求时该提供哪些信息，见[反馈与功能需求](https://turboism.dev/docs/zh/report-a-bug)。

## 开源协议

Copyright © 2026 Turboism Contributors。本项目基于 [AGPL-3.0-only](../../LICENSE) 开源，第三方组件继续适用各自许可。
