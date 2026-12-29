[English](../en/README.md) / [简体中文](../zh/README.md) / [日本語](../ja/README.md) / [한국어](../ko/README.md)

# Turboism

[![CI](https://img.shields.io/github/actions/workflow/status/turboism/Turboism/ci.yml?branch=main&style=flat-square&label=CI)](https://github.com/turboism/Turboism/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/turboism/Turboism?include_prereleases&sort=semver&style=flat-square&label=release)](https://github.com/turboism/Turboism/releases)
[![License: AGPL-3.0-only](https://img.shields.io/badge/license-AGPL--3.0--only-blue?style=flat-square)](../../LICENSE)
[![Platform: Windows x64](https://img.shields.io/badge/platform-Windows%20x64-0078D6?style=flat-square)](#platform-support)
[![Cubism Editor 5.0-5.3](https://img.shields.io/badge/Cubism%20Editor-5.0%20--%205.3-31A8FF?style=flat-square)](#cubism-support)
[![ACP v1](https://img.shields.io/badge/ACP-v1-6E56CF?style=flat-square)](../../plugins/acp/README.md)
[![MCP server](https://img.shields.io/badge/MCP-server-6E56CF?style=flat-square&logo=modelcontextprotocol&logoColor=white)](../../plugins/mcp/README.md)
[![Discord](https://img.shields.io/badge/Discord-join-5865F2?style=flat-square&logo=discord&logoColor=white)](https://discord.gg/bect4anknH)
[![QQ group](https://img.shields.io/badge/QQ-726739398-1EBAFC?style=flat-square&logo=qq&logoColor=white)](#community)

<p align="center">
  <img src="../assets/readme/Turboism-loading-beta.gif" alt="Turboism beta loading screen" width="428" height="135">
</p>

## Disclaimer

Turboism is an independent third-party project—it is not affiliated with, endorsed by, or sponsored by Live2D Inc., and is not an official Cubism product (Live2D, Cubism, and related marks belong to Live2D Inc. or their respective owners).

Turboism does not distribute Cubism Editor and will never help users bypass license checks, unlock restricted features, or exceed the permissions of their Cubism license. A separately installed, legitimately licensed copy of Cubism Editor is required.

The software is provided **as is** under [AGPL-3.0-only](../../LICENSE). Read the [EULA](EULA.md) before installing and keep independent backups of your projects.

## About

Turboism is a Windows-first runtime enhancement tool and plugin framework for **Live2D Cubism Editor**. Built on a Java agent and a public SDK, it extends modeling workflows with parameter and mesh tools, PSD utilities, palette enhancements, and local automation—depending on the plugins you enable and your Editor version.

## Screenshots

<p align="center">
  <img src="../assets/readme/Turboism-sidebar.gif" alt="Turboism panels in the Live2D Cubism Editor sidebar" width="49%">
  <img src="../assets/readme/performance-opt.png" alt="Turboism Settings Performance tab with optimization presets and Python runtime status" width="49%">
  <br>
  <img src="../assets/readme/plugin-market.png" alt="Turboism Plugin Market showing plugin details" width="49%">
  <img src="../assets/readme/recent-board-and-worktime.png" alt="Recent Files board in Cubism Editor" width="49%">
</p>

## Current Features

### Framework

- **Tune performance** — Choose a JVM profile and adjust rendering, model loading, mesh editing, deformer dragging, texture atlas interaction and export in Settings → Performance.
- **Manage plugins and updates** — Install, update or disable plugins in the Marketplace. Turboism checks signatures, permissions and SDK and Editor compatibility. Signed framework updates take effect on the next managed launch.
- **Customize the workspace** — Open settings, keybindings and diagnostics from Turboism. Developers can use the Java SDK (`dev.turboism:sdk`) or the Python SDK (`turboism-sdk`) in an isolated Python process.

### First-Party Plugins

Standard packages include **44 first-party plugins**. The Plugin Marketplace also publishes these plugins for independent updates. Check the [plugin compatibility matrix](../../compatibility/cubism/plugins.md) for version requirements and host test results.

| Task | Bundled plugins |
| --- | --- |
| Place mesh points, triangulate and select with a brush | `turbo-mesh`, `geometric-mesh-layout`, `selection-brush` |
| Mirror ArtMeshes and deformers, edit rows and columns, batch rename and paste in place | `artmesh-mirror`, `mesh-edit-mirror-axis-enhance`, `mirror-relation`, `boundingbox-warp-mirror`, `warp-deformer-alt-symmetry`, `warp-row-column-deform`, `deformer-batch-rename`, `paste-in-place` |
| Transfer and sync parameters, manage physics and import frame sequences | `parameter-batch-transfer`, `parameter-sync`, `physics-editor-group-batch`, `physics-gif-recorder`, `physics-runtime-parameter-monitor`, `frame-animation-import` |
| Edit PSDs, import clipping masks from multiple files and import GLB, glTF or OBJ models | `external-psd-edit`, `psd-clip-mask-import`, `model-import-3d` |
| Pack texture atlases and inspect space usage | `atlas-maxrects-bssf`, `atlas-dalsoo-polygon`, `atlas-bitmask-nesting`, `atlas-folder-layout`, `texture-atlas-stats` |
| Customize panels and flyouts, search commands (`Ctrl+K`) and suppress IME input in the main view | `ui-theme`, `command-palette`, `main-view-ime-lock`, `cubism-tab-filter`, `palette-flyout`, `palette-label-style`, `scene-palette-enhancer` |
| Reopen projects, browse undo history and track masks, performance and work time | `recent-project-board`, `recent-preview`, `history-panel`, `clipmask-viewer`, `perf-stats`, `project-work-time` |
| Back up to WebDAV and export protected models | `webdav-backup`, `protected-export` |
| Automate editing with a local MCP server or chat with an ACP agent | `mcp`, `acp` |
| Add free-angle modeling guides and lock parameters against accidental edits | `modeling-guide`, `parameter-lock` |

### GraalVM & Python SDK

#### JVM Runtime

Cubism runs on its bundled Java by default. GraalVM is an optional Java runtime that can improve frame rates when you edit complex models.

Choose **GraalVM** in **Settings → Performance**. On Windows x64, Turboism can install a private copy or use an existing installation. Restart Cubism through Turboism to apply the change.

#### Python SDK & Scripting

The Python SDK (`turboism-sdk`, generated directly from `:sdk`) lets plugins and scripts automate Live2D Cubism workflows in Python 3.10+ with full `.pyi` type hints, deferred-commit `authoring_transaction(...)` batches, and zero-copy shared-memory buffers. Turboism runs Python workers in a separate process and enforces permissions for every SDK call.

Configure or verify Python 3.10+ in **Settings → Performance**. Place `script.json` (`"language": "py"`) and `main.py` in a subfolder of Turboism’s `scripts/` directory, then call `context.scripts().run(...)` with the script ID.

## Platform Support

- **Windows (x64)** — Primary platform. Use the EXE installer or portable ZIP.
- **Linux** — Developers run Cubism host checks through Proton (Wine). We do not provide a native Linux installer.
- **macOS** — The ZIP is an unverified preview on macOS. Share test results in [GitHub Issues](https://github.com/turboism/Turboism/issues).

## Cubism Support

| Cubism Editor | Highlights by version |
| --- | --- |
| 5.0.00 – 5.0.06 | Partial animation support. Turboism cannot create automatic backups, read mesh geometry or export protected models. |
| 5.1.00 – 5.1.03 | Adds automatic backups, auto sway data and protected export. The Edit API bridge requires 5.1.02 or later. |
| 5.2.00 – 5.2.03 | Adds `turbo-mesh`, the modeling selection brush, timeline editing and polygon-aware atlas layout. |
| 5.3.00 – 5.3.04 | Edit part properties and opacity and read MOC export settings. MOC export display information remains unavailable. |
| 5.3.05 | All capability groups in the matrix are available, including MOC export display information. |

Turboism supports the **21 Editor versions** listed above. It disables unsupported features and skips unlisted versions. The [capability matrix](../../compatibility/cubism/capabilities.md) lists API coverage. Individual plugins have separate host test results.

## Installation

Close Cubism Editor and back up your projects first, then download a package from the [latest GitHub Release](https://github.com/turboism/Turboism/releases/latest). Standard packages include all bundled first-party plugins.

Installers are currently unsigned; verify your download against its `.sha256` file before running:

```powershell
Get-FileHash ".\TurboismInstaller-<version>.exe" -Algorithm SHA256
```

### EXE (Recommended on Windows)

Run `TurboismInstaller-<version>.exe` and follow the wizard (available in English, 简体中文, 日本語, and 한국어; runtime language is configured in `config.json`). Launch-script integration with Cubism's startup `.bat` is enabled by default with automatic backup/restore on uninstall, and upgrades preserve your `disabledPlugins` settings. Launch Cubism via the generated Turboism shortcut afterward.

### ZIP (Portable)

1. Extract `turboism-<version>.zip` to its own folder (not inside the Cubism installation directory).
2. Run the configurator to select your Cubism installations and plugins:
   ```powershell
   powershell -NoProfile -ExecutionPolicy Bypass -File ".\configure_turboism.ps1"
   ```
3. Launch Cubism from the generated shortcut or `launch-cubism-turboism.bat`.

## Development

### Plugins

You do not need to clone or build Turboism to write a plugin—only **JDK 17+** is required:

1. Create a project from the [standalone plugin template](https://github.com/turboism/turboism-plugin-template) and run `./scripts/setup.sh` (or `.\scripts\setup.ps1` on Windows) to fetch and verify `turboism-sdk-<version>.jar` and `turboism-event-processor-<version>.jar`, or place them in `libs/` manually.
2. Build with `./gradlew build` (`gradlew.bat build` on Windows).

If you are working inside this repository, refer to the [demo plugin](../../plugins/demo/README.md) ([build.gradle.kts](../../plugins/demo/build.gradle.kts), [plugin.json](../../plugins/demo/src/main/resources/META-INF/turboism/plugin.json)) and build it with:

```bash
./gradlew :plugins:demo:test :plugins:demo:jar
```

> Note: `plugins:demo` is development-only and excluded from release bundles. Plugins must depend on `:sdk` (`dev.turboism:sdk`) with `compileOnly` scope only—never bundle the SDK or depend on runtime internals or `com.live2d.*`. See the [Plugin Author Guide](../../sdk/plugin-author-guide.md) for lifecycle, permissions, and API rules.

### Framework

Requires **Git** and **JDK 17** (use the bundled `./gradlew`, or `gradlew.bat` on Windows):

```bash
git clone https://github.com/turboism/Turboism.git
cd Turboism
./gradlew devCheck
```

- **Environments**: **Windows x64** runs native Cubism host validation; **Linux** runs headless Gradle/unit checks under Xvfb and Cubism host validation via Proton (Wine).
- **Local SDK testing**: Publish the SDK and `@SubscribeEvent` annotation processor to `~/.m2` so standalone plugins can resolve `mavenLocal()`:
  ```bash
  ./gradlew :sdk:publishToMavenLocal :event-processor:publishToMavenLocal
  ```
- See [Architecture](../architecture/ARCHITECTURE.md) for module boundaries, transactions, and verification gates.

## Documentation

- [User and developer docs](https://docs.turboism.dev)
- [Architecture](../architecture/ARCHITECTURE.md) · [Roadmap](../ROADMAP.md)
- [SDK API contracts](../../sdk/api-contracts/) · [Current public SDK surface](../../sdk/api-contracts/current.txt)
- [Plugin Author Guide](../../sdk/plugin-author-guide.md) · [Java plugin template](https://github.com/turboism/turboism-plugin-template) · [Python plugin template](https://github.com/turboism/turboism-python-plugin-template) · [Demo plugin](../../plugins/demo/README.md)
- [Release process](../RELEASING.md) · [Changelog](CHANGELOG.md)

## Community

- **Discord** — Ask for help or discuss the framework and plugins: https://discord.gg/bect4anknH
- **QQ group** — `726739398`, for community members who use QQ.
- **Feedback** — See [Feedback and Requests](https://turboism.dev/docs/en/report-a-bug) for what to include in a bug report or feature request.

## License

Copyright © 2026 Turboism Contributors. Licensed under [AGPL-3.0-only](../../LICENSE); third-party components retain their respective licenses.
