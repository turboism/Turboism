---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.viewport-solo-bar
version: 0.70.20
kind: feature
status: development
delivery: development-only
category: workflow
tags: solo, isolate, viewport, canvas, modeling
turboismApi: "[0.70.20,)"
requiresCubism: true
interface: none
---

# Viewport Solo Bar

> **Official Turboism plugin** · **Status: Development**

Adds a purely event-driven solo toggle strip and non-destructive Rest Pose / Active Pose preview strip directly above the Live2D Cubism modeling canvas for one-click isolation, live target counts, cross-version `Dim` / `Hide` background presets, and zero-Undo Rest Pose preview toggling.

| Detail | Value |
|---|---|
| Version | `0.70.20` |
| Plugin ID | `dev.turboism.plugin.viewport-solo-bar` |
| Category | `workflow` |
| Tags | solo, isolate, viewport, canvas, modeling |
| Requires Cubism | Yes |
| Interface | `none` |
| License | Project License |

## What it does

- Mounts a compact declarative `HorizontalStripView` above the modeling canvas with a primary `Solo` chip button (showing active state and target count) and a `Dim` / `Hide` preset menu button.
- Toggles non-destructive Cubism modeling-view solo mode in a single atomic `ModelingSoloService#update` pass without modifying the model file or Undo history stack.
- Supports Shift+Click or Right-Click on the Solo chip (or the `viewport-solo-bar.update-targets` command) to replace the active solo target set with the current selection.
- Provides instant `Dim` (semi-transparent dimmed mask) and `Hide` (zero-alpha mask) presets across all 21 reviewed Cubism Editor versions (`5.0.00`–`5.3.05`), plus `Apply Opacity` and `Apply Color` toggles on Cubism `5.3.00` and later.
- Registers global commands (`viewport-solo-bar.toggle` with rebindable default shortcut `Alt+/`, `viewport-solo-bar.update-targets`, `viewport-solo-bar.mode.dim`, `viewport-solo-bar.mode.hide`) automatically indexed by the Command Palette.
- Mounts a companion `Rest Pose` toggle strip (`rest-pose-preview.strip`) above the modeling canvas to switch between the saved Active Pose and Rest Pose (all parameters at their default values) via `Parameters#applyTransientValues(Map)` without polluting Undo history or marking the document dirty.
- Registers global Rest Pose preview commands: `rest-pose-preview.toggle` (rebindable default shortcut `Alt+T`) to toggle Rest Pose preview on or off, and temporary `rest-pose-preview.exit` (`Escape`, active only while Rest Pose preview is on) to losslessly restore the saved Active Pose.
- Protects user edits and persistence automatically: exits Rest Pose preview without overwriting user edits when any parameter value (`ParameterValueEvent.On`) or parameter structure (`ParameterStructureLifecycleEvent.After`) changes, and restores the saved Active Pose before saving or closing a modeling document (`ProjectDocumentLifecycleEvent.Before`, `ProjectFileLifecycleEvent.Before`).
- Updates purely from `ModelingSoloStateChangedEvent`, `SelectionChangedEvent`, `ParameterValueEvent.On`, `ParameterStructureLifecycleEvent.After`, `ProjectDocumentLifecycleEvent`, `ProjectFileLifecycleEvent.Before`, and host UI readiness events with zero polling timers.

## Requirements and compatibility

- Turboism API `[0.70.20,)`
- Live2D Cubism Editor `5.0.00` – `5.3.05`

<!-- compatibility:begin -->
**Cubism Editor version support (generated):** all reviewed versions (5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05; 21 exact versions).
Full feature set (reviewed versions): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
Full matrix: [compatibility matrix](../../compatibility/cubism/plugins.md)
<!-- compatibility:end -->

## Install and enable

- This is a **development-only** source-repository plugin. It is not currently distributed in standard Turboism release packages, the installer bundle, or the official Plugin Marketplace / Plugin Directory.
- Build and load it from this repository's development runtime, then enable **Viewport Solo Bar** in **Turboism → Plugin Management** and restart Cubism if prompted.

## How to use

1. Open any modeling document in Live2D Cubism Editor and select one or more deformers or ArtMeshes.
2. Click **Solo** in the top canvas strip (or press `Alt+/`, rebindable in keybinding settings) to isolate the current selection; click again to restore the full view.
3. Shift+Click or Right-Click **Solo** to replace the solo target set with your current selection without leaving solo mode.
4. Click the preset dropdown (`Dim` / `Hide`) to switch between dimming and hiding non-target objects, or toggle `Apply Opacity` / `Apply Color` on Cubism `5.3.00+`.
5. Click **Rest Pose** in the top canvas strip (or press `Alt+T`, command `rest-pose-preview.toggle`) to preview all parameters at their default values without creating Undo history or dirtying the document.
6. Click **Rest Pose** again, press `Alt+T`, or press `Escape` (command `rest-pose-preview.exit`) to losslessly restore the saved Active Pose. Manually editing any parameter exits preview without overwriting your edit, and saving or closing the document automatically restores the Active Pose first.

## Capabilities

- `cubism.model.read`: Reads active modeling-view solo state, display-control availability, and parameter values/defaults for Rest Pose preview.
- `cubism.model.write`: Updates modeling-view solo activation, target object set, mask color, display controls, and transient Rest Pose preview values without Undo pollution.
- `ui.status.notify`: Shows status bar feedback when solo actions are invoked without a selection or fail.
- `ui.toolbar.main.contribute`: Mounts the declarative viewport solo strip and Rest Pose preview strip (`rest-pose-preview.strip`) above the modeling canvas.

## Permissions

- `turboism.action.register` (`application`): Register global solo toggle, target update, Dim/Hide preset, and Rest Pose preview toggle/exit actions and shortcuts.
- `turboism.ui.toolbar.main.contribute` (`application`): Mount the declarative viewport solo and Rest Pose preview strips above the modeling canvas.
- `turboism.ui.status.notify` (`application`): Show status bar feedback when solo actions are invoked without a selection or fail.
- `turboism.cubism.model.read` (`application`): Read active modeling-view solo state, display-control availability, and parameter values/defaults for Rest Pose preview.
- `turboism.cubism.model.write` (`application`): Update modeling-view solo activation, target object set, mask color, and display controls, and apply transient Rest Pose preview values.
- `turboism.cubism.model.observe` (`application`): Observe parameter value changes, parameter structure mutations, and pre-save/close model file events to exit transient Rest Pose preview automatically without overwriting user edits.
- `turboism.cubism.selection.observe` (`application`): Observe selection changes and read selected model object IDs when entering or updating solo mode.
- `turboism.cubism.project.read` (`application`): Observe document switches, saves, and closes to refresh/hide strips and restore Active Pose before persistence.
- `turboism.event.subscribe` (`application`): Subscribe to solo-state, selection, parameter, and document/file lifecycle events for purely event-driven refresh and Rest Pose auto-exit.

## Privacy and data

- Operates entirely locally inside the Cubism Editor process.
- Collects, stores, or transmits no user data, model content, or telemetry.

## Status and limitations

- Status: Development.
- Requires an active Cubism modeling view; automatically hides when viewing animation timelines or when no document is open.
- Rest Pose preview requires host support for transient parameter application (`Parameters#applyTransientValues`); if unsupported, the Rest Pose strip hides automatically.
- Modifying any parameter value or parameter structure while Rest Pose preview is active exits preview immediately without overwriting user edits, and saving or closing the document automatically restores the saved Active Pose before persistence.
- On Cubism versions prior to `5.3.00` (see the generated compatibility block above), `Apply Opacity` and `Apply Color` menu toggles are omitted and `Dim`/`Hide` presets operate solely via `maskColorRgba`.

## Troubleshooting

- If the solo bar is hidden, switch to an active modeling document view.
- Disabling the plugin immediately unmounts the top canvas strip and disposes all event subscriptions and action registrations.

## Changelog

### 0.70.20

- Initial release of Viewport Solo Bar with event-driven solo toggling, live target count indicator, externalized `Dim` / `Hide` presets, Cubism `5.3.00+` display-control toggles, global command palette actions, and 5-locale i18n.
- Added non-destructive, zero-Undo Rest Pose / Active Pose preview strip (`rest-pose-preview.strip`) with `Alt+T` (`rest-pose-preview.toggle`) and `Escape` (`rest-pose-preview.exit`) shortcuts plus automatic exit/restore protection on parameter edits and document save/close.

## Support and license

- Report issues and feature requests on the [Turboism issue tracker](https://github.com/turboism/Turboism/issues).
- Licensed under the Turboism Project License.
