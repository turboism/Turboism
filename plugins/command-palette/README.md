---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.command-palette
version: 0.68.16
kind: feature
status: preview
delivery: store-candidate
category: workflow
tags: launcher, commands, shortcut
turboismApi: "[0.70.20,)"
requiresCubism: true
interface: swing
---

# Command Palette

> **Official Turboism plugin** · **Status: Preview**

Opens a Ctrl+K launcher over the Editor's supported menu commands and other plugins' registered actions, searchable by id or localized name.

| Detail | Value |
|---|---|
| Version | `0.68.16` |
| Plugin ID | `dev.turboism.plugin.command-palette` |
| Category | `workflow` |
| Tags | launcher, commands, shortcut |
| Requires Cubism | Yes |
| Interface | `swing` |
| License | Project License |

## What it does

- Opens a command palette with **Ctrl+K** (also available from **Turboism → Command Palette**).
- Lists every Editor command the host currently admits, every action other plugins register, recent projects, model entities, and Cubism 5.0+ workspaces (switch workspace, save default layout, reset default layout). Action rows show the label the owning plugin supplied and dispatch back to that plugin.
- Opens with a Recent section of up to eight previously run commands above the full catalog, persisted in plugin storage.
- Shows a Clear Query action, a metadata footer, and a dismissible inline banner when a command or action fails.
- Filters by subsequence as you type: the query matches both the display name and the stable identifier (for example `new.model` or `perf-stats.window.show`).
- Highlights the matched characters in green inside each result row; all other text stays in the normal foreground.
- Shows a gray inline completion hint for the top match; **Tab** accepts it.
- **Enter** executes the selected command or action and closes the palette. Typing a full id and pressing **Enter** executes it even when the dropdown is empty.
- **Up/Down** move the selection, **Esc** or clicking away closes the palette without running anything.

## Requirements and compatibility

- **SDK API range:** `[0.70.20,)`.
- **Cubism:** Requires Cubism. Turboism currently admits exact reviewed Editor artifacts `5.2.03`, `5.3.02`, and `5.3.03`; this plugin exposes each host-facing feature only when its declared services and capabilities are available.
- **Interface mode:** `swing`.
- **Plugin dependencies:** None declared.

<!-- compatibility:begin -->
**Cubism Editor version support (generated):** all reviewed versions (5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05; 21 exact versions).
Full feature set (reviewed versions): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
Full matrix: [compatibility matrix](../../compatibility/cubism/plugins.md)
<!-- compatibility:end -->

## Install and enable

This official plugin is bundled with Turboism and is available through **Plugin Market**. Select it in the installer, or enable and disable it in **Plugin Management**.

## How to use

1. Press **Ctrl+K** (or use **Turboism → Command Palette**).
2. Type part of a command name or id, such as `undo`, `new model`, or `new.model`.
3. Press **Tab** to accept the gray completion hint, or **Up/Down** to pick a row.
4. Press **Enter** to run the command. Press **Esc** to dismiss the palette.

## Capabilities

| Declared capability | User effect |
|---|---|
| `cubism.editor-commands.execute` | Runs the Editor command chosen in the palette through the host menu system. |
| `action.catalog.invoke` | Lists other plugins' registered actions and invokes the one the user picks. |

## Permissions

| Declared permission | Scope | User effect |
|---|---|---|
| `turboism.action.register` | `application` | Registers the Command Palette open action and its default Ctrl+K shortcut. |
| `turboism.action.invoke` | `application` | Enumerates other plugins' registered actions as palette rows and invokes the one the user picks. |
| `turboism.ui.menu.contribute` | `application` | Adds the Command Palette entry to the Turboism top-level menu. |
| `turboism.cubism.model.read` | `application` | Executes read-tier Editor commands chosen in the palette and indexes active model objects and parameters. |
| `turboism.cubism.model.write` | `application` | Executes write-tier Editor commands and selects model objects and parameters chosen in the palette. |
| `turboism.cubism.mesh.read` | `application` | Indexes ArtMeshes in the Command Palette and selects ArtMeshes chosen by the user. |
| `turboism.cubism.project.read` | `application` | Reads available Cubism workspaces and active workspace status for the Command Palette. |
| `turboism.cubism.recent-file.read` | `application` | Indexes recently opened Cubism projects in the Command Palette and opens the selected project. |
| `turboism.ui.workspace.modify` | `application` | Switches workspaces, saves the default workspace layout, and resets the default workspace layout from the Command Palette. |
| `turboism.ui.workspace.observe` | `application` | Refreshes Command Palette workspace entries when the active workspace changes while the palette is open. |
| `turboism.file.read` | `application` | Loads recently executed commands from plugin storage. |
| `turboism.file.write` | `application` | Allows the SAVE Editor command and persists recently executed commands in plugin storage. |
| `turboism.network.fetch` | `application` | Allows the palette to launch Editor commands that open Live2D web pages. |
| `turboism.process.run` | `application` | Allows the palette to launch Editor commands that open local folders. |

## Privacy and data

### Network

Makes no network connections. Commands that open Live2D web pages hand the address to the host Editor, which performs the navigation.

### Local data

Stores up to eight recently executed command identifiers in plugin storage (`recent-commands.txt`) under the plugin state directory. Clear the file or uninstall the plugin to remove this history.

### Telemetry

No telemetry is sent by this plugin.

Plugin lifecycle and failure records can appear in Turboism's session log and Cubism's host log with the plugin ID attached.

## Status and limitations

- **Status:** Preview.
- The palette lists the parameterless Editor command set exposed by `EditorCommandService` and plugin actions exposed by `ActionCatalogService`; file-path and parameterized commands are not included.
- Only commands the host reports as currently available (and permitted for this plugin) appear in the list; actions appear while their owning plugin stays enabled. The palette's own action and the shell's internal `turboism.core` actions are excluded.
- Action rows display the label supplied by the owning plugin, which may be English-only when that plugin does not localize its action labels.
- A user's own Ctrl+K keybinding override takes precedence over the plugin default.

## Troubleshooting

| Symptom | What to check |
|---|---|
| Ctrl+K does nothing | Confirm the plugin is enabled and no user keybinding overrides Ctrl+K. |
| A command is missing from the list | The host reports it as unavailable in the current state, or this plugin lacks a permission the command requires. |
| A plugin action is missing from the list | The owning plugin is disabled or registers no actions; shell-internal `turboism.core` actions are intentionally hidden. |
| A command or action does not run on Enter | Check the host log; the result status is logged when execution is denied or fails, and action invocations are audited with this plugin's identity. |

## Changelog

### 0.68.16

- Add localized command labels and baseline i18n keys for the 8 modeling-view temporary snapshot `EditorCommand` entries (`SAVE_TEMP_SNAP_SHOT_0..3`, `SHOW_TEMP_SNAP_SHOT_0..3`).

### 0.68.15

- Move dirty model entity indexing off the Swing EDT via `PluginTaskScheduler` with single-flight coalescing and stale-generation guards, replace full catalog re-sorting with a linear merge, and replace the 80 ms relayout timer with event-driven `SwingUtilities.invokeLater` coalescing.

### 0.68.14

- Aggregate Cubism 5.0+ workspaces into the Command Palette (switch workspace with active badge, save default layout, and reset default layout) using fine-grained workspace modification permission.
- Delegate theme color blending helpers to SDK `TurboismThemeTokens`.
- Add localized command labels and baseline i18n keys for the 22 newly supported Cubism 5.2–5.3 `EditorCommand` entries.

### 0.68.13

- Name the Plugin Market delivery in the install-and-enable section alongside the bundled installer.

### 0.68.12

- Synchronize displayed shortcuts with `KeybindingService` (including host `EditorCommand` overrides and disabled shortcuts) with event-driven live refresh while open, and add direct jump to the target row in Keybindings (`Alt+K` and right-click context menu).

### 0.68.11

- Add event-driven model entity indexing (`ArtMesh`, `WarpDeformer`, `RotationDeformer`, `Part`, `Parameter`) with `@`, `@mesh`, `@def`, `@part`, and `@param` prefix filters and keyboard-first selection/viewport focus via `ModelSelectionService`.

### 0.68.10

- Repair localized READMEs and align Cubism compatibility documentation with the generated compatibility matrix.

### 0.68.9

- Index recent `.cmo3` and `.can3` projects in the Command Palette with fuzzy display-name and path matching, pinning (`Alt+P`), and one-step launch.
- Raise the minimum Turboism API to `[0.70.20,)` for `RecentFileService.open(RecentFileId)`.

### 0.68.8

- Replace the 250ms focus-loss suppression window on error reopen with an event-driven focus state machine so stale focus events cannot prematurely dismiss the inline error banner.

### 0.68.7

- Add localized command names across all shipped locales for the four newly exposed Editor commands (`change.sync.parameter.to.same.model`, `change.visible.guide.image`, `hide.palette`, and `tool.mode.mesh.edit.deform.brush`).

### 0.68.6

- Add categorized Recent and All Commands sections backed by persisted recent history.
- Add the Clear Query action, metadata footer, and dismissible inline failure banner with theme-aware contrast.

### 0.68.5

- Support the command palette on Cubism 5.0.

### 0.68.4

- Update the Cubism 5.3.05 compatibility declaration.

### 0.68.1

- Bound UI teardown through the framework scheduler; reject stale queued window opens after disable or re-enable.

### 0.1.0

- Initial release.

## Support and license

- **Project website:** [https://turboism.dev](https://turboism.dev)
- **Publisher:** Turboism Contributors
- **License:** Project License
- **Plugin ID:** `dev.turboism.plugin.command-palette`
