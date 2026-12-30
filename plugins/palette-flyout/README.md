---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.paletteflyout
version: 0.68.18
kind: feature
status: preview
delivery: store-candidate
category: workflow
tags: palette, flyout, workflow, floating-window
turboismApi: "[0.70.20,)"
requiresCubism: false
interface: embedded
---

# Sidebar Panels

> **Official Turboism plugin** · **Status: Preview**

Adds Photoshop-style vertical-strip flyout toggles for native Cubism palettes and custom Turboism tabs, sharing one reusable flyout window with live synchronized content.

| Detail | Value |
|---|---|
| Version | `0.68.18` |
| Plugin ID | `dev.turboism.plugin.paletteflyout` |
| Category | `workflow` |
| Tags | palette, flyout, workflow, floating-window |
| Requires Cubism | No |
| Interface | `embedded` |
| License | Project License |

## What it does

- Discovers native Cubism palette tabs (Project, Parts, Deformer, Parameter, Inspector, Tool Details, Log, and more) and custom Turboism tabs in the active workspace.
- Places native HiDPI icon buttons in a fixed order on the right-side vertical tool strip beside the modeling canvas.
- Mounts live native Cubism palettes (**Parameter**, **Parts**, **Deformer**, and others) through a shared component portal so docked tabs and sidebar flyouts coexist in real time with optional scroll, selection, filter-box, and expand-state synchronization controls in Plugin Settings.
- Reuses Cubism's native search bar in Parts palettes and places the Parameter filter box at the top above the keyform toolbar with an auto-hiding clear button.
- Restores shared palette components cleanly to their original dock container when dismissed, switched, or disabled.

## Requirements and compatibility

- Turboism API `[0.70.20,)`
- Live2D Cubism Editor `5.2.00` – `5.3.05` (full-feature support)

<!-- compatibility:begin -->
**Cubism Editor version support (generated):** all reviewed versions (5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05; 21 exact versions).
Full feature set (reviewed versions): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
Full matrix: [compatibility matrix](../../compatibility/cubism/plugins.md)
<!-- compatibility:end -->

## Install and enable

- Included in the Turboism installer bundle and available in the Turboism Plugin Directory.
- Enable **Sidebar Panels** in **Turboism → Plugin Manager** and restart Cubism if prompted.

## How to use

1. Open any modeling or animation document in Live2D Cubism Editor.
2. Click any icon on the right-side vertical tool strip (Project, Parts, Deformer, Parameter, Inspector, Tool Details, Log, or custom Turboism tabs) to expand that tab in the shared flyout.
3. Click another icon to switch the shared flyout to that tab, or click the active icon again to close the flyout and return the live tab to its original dock position.

## Capabilities

- `ui.embedded-panel.contribute`: Discovers workspace palette tabs and borrows live palette content into the shared vertical-toolbar flyout.

## Permissions

- `turboism.ui.panel.contribute` (`application`): Discover live workspace palette tabs and borrow them into the shared vertical-toolbar flyout.
- `turboism.ui.toolbar.main.contribute` (`application`): Attach palette flyout icon buttons to the vertical tool strip.
- `turboism.action.register` (`application`): Register per-palette toggle actions for the vertical tool-strip buttons.
- `turboism.config.plugin.read` (`application`): Read persisted per-panel visibility preferences for the right sidebar.
- `turboism.config.plugin.write` (`application`): Save per-panel visibility preferences for the right sidebar.
- `turboism.ui.settings.contribute` (`application`): Contribute per-panel visibility toggles in Plugin Settings.
- `turboism.event.subscribe` (`application`): Subscribe to editor startup, plugin changes, and document changes.
- `turboism.plugin.lifecycle.observe` (`application`): Reconcile sidebar buttons when other plugins load or unload custom panels.
- `turboism.cubism.project.read` (`application`): Reconcile sidebar buttons when workspace documents open or switch.
- `turboism.cubism.model.observe` (`application`): Reconcile sidebar buttons once Cubism Editor finishes startup.

## Privacy and data

- Operates entirely locally inside the Cubism Editor process.
- Collects, stores, or transmits no user data, model content, or telemetry.

## Status and limitations

- Status: Preview.
- Requires an active Cubism modeling canvas container for the right-side vertical tool strip.

## Troubleshooting

- Sidebar Panels refreshes icons when plugins load or unload and when you open or switch documents.
- Disabling the plugin immediately closes any active flyout and restores the borrowed tab to its original dock box.

## Changelog

### 0.68.18

- Declare default values for sync toggles and panel group assignments so inline and page-level reset controls restore them.
- Update bundled `:plugins:shared:settings-binding` helpers.

### 0.68.17

- Repair localized READMEs and align Cubism compatibility documentation with the generated compatibility matrix.
- Coexist docked and sidebar flyout palette views through a shared live portal with independent scroll, selection, filter-box, and expand-state isolation (configurable under View Synchronization in Plugin Settings, all unchecked by default).
- Reuse Cubism's native search controls in Parts palettes, place the Parameter filter box above the top toolbar, and refine the filter clear button hit area and cursor stability.

### 0.68.16

- Replace periodic dock polling with event-driven document, operation, and plugin lifecycle hooks.

### 0.68.15

- Republish the plugin archive for Turboism 0.70.18.

### 0.68.14

- Declare the event subscription permission so the loader can register sidebar updates.
- Retry a failed toolbar mount every two seconds for up to 15 attempts. Stop when the toolbar appears or the plugin stops.
- Use a framework with deep canvas lookup support for complex dock layouts.

### 0.68.13

- Support organizing sidebar panels into up to 3 user-defined groups in Plugin Settings and via expanded-mode tab drag-and-drop (auto-removing empty groups and syncing bidirectionally).
- Persist expanded dock width and multi-group splitter height ratios on release, and replace the 2-second tab-sync timer with pure event-driven lifecycle subscriptions.

### 0.68.12

- Add per-panel visibility toggles in Plugin Settings so users can choose which panels appear in the right sidebar strip.

### 0.68.11

- Support opening multiple independent draggable floating palette windows simultaneously in collapsed icon-strip mode while keeping single-pane multi-row tab switching in expanded dock mode.

### 0.68.10

- Use dedicated `CubismIcon.PARAMETER_INSPECTOR` and `CubismIcon.RESOURCE` icons for Parameter Inspector, Resource, and Library palettes.

### 0.68.9

- Add a dedicated Performance Statistics (`dev.turboism.plugin.perf-stats`) icon and keep the Turboism main panel ordered ahead of other custom plugin tabs.

### 0.68.8

- Initial release supporting native Cubism palettes and custom Turboism tabs in a shared reusable vertical-toolbar flyout.

## Support and license

- Website: <https://turboism.dev>
- License: Project License
