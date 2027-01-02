---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.texture-atlas-stats
version: 0.68.12
kind: feature
status: preview
delivery: store-candidate
category: analysis
tags: texture-atlas, metrics, inspection
turboismApi: "[0.70.20,)"
requiresCubism: true
interface: swing
---

# Texture Atlas Statistics

> **Official Turboism plugin** · **Status: Preview**

Shows model-image counts, page occupancy, RGBA VRAM budget alerts, and per-ArtMesh texel density diagnostics with interactive page switching and quick scale controls in Cubism's native texture-atlas editor.

| Detail | Value |
|---|---|
| Version | `0.68.12` |
| Plugin ID | `dev.turboism.plugin.texture-atlas-stats` |
| Category | `analysis` |
| Tags | texture-atlas, metrics, inspection |
| Requires Cubism | Yes |
| Interface | `swing` |
| License | Project License |

## What it does

- Attaches one localized statistics line (including total estimated RGBA VRAM and budget status) to the active texture-atlas editor UI through the framework host-view panel capability.
- Refreshes model-image counts, per-page occupancy, RGBA VRAM usage, and texel density statistics via texture-atlas lifecycle events without background polling.
- Provides configurable VRAM, page-count, and occupancy budget thresholds persisted via `PluginConfigStore`, with semantic warning/error highlighting, one-click reset, and an isolated summary panel (`TextureAtlasSummaryPanel`) that keeps VRAM budget status separate from texel-density feedback.
- Supports interactive page switching, ArtMesh viewport focusing, and quick atlas item scaling (`0.5x`, `1.0x`, `2.0x`) directly from the statistics window, with a dedicated texel-density status row displaying applied scale confirmation, safe-limit scale clamping notices, and an empty-state notice when a search filter matches no ArtMesh.
- Displays an unavailable state instead of propagating read failures to the host UI.

## Requirements and compatibility

- **SDK API range:** `[0.70.20,)`.
- **Cubism:** Requires Cubism. Turboism currently admits exact reviewed Editor artifacts listed in the compatibility block below; this plugin exposes each host-facing feature only when its declared services and capabilities are available.
- **Interface mode:** `swing`.
- **Plugin dependencies:** None declared.

<!-- compatibility:begin -->
**Cubism Editor version support (generated):** all reviewed versions (5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05; 21 exact versions).
Full feature set (reviewed versions): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
Full matrix: [compatibility matrix](../../compatibility/cubism/plugins.md)
<!-- compatibility:end -->

## Install and enable

This official plugin is bundled with Turboism and is available through **Plugin Market**. Enable, disable or uninstall the installed plugin in **Plugin Management**.

## How to use

1. Open a model and launch Cubism's texture-atlas editor.
2. Locate the statistics line contributed to the native editor window (showing model-image counts, estimated RGBA VRAM, and budget status), or open the standalone texture-atlas statistics window via its registered action.
3. Configure optional VRAM, page-count, and occupancy budget thresholds (with semantic warning/error highlighting, one-click reset, and isolated VRAM budget status in the summary panel), and use the statistics window to switch atlas pages, filter or search ArtMeshes, focus ArtMesh targets in the modeling viewport, or apply quick atlas item scaling (`0.5x`, `1.0x`, `2.0x`).
4. Check the dedicated texel-density status row for immediate scale-applied confirmation, safe-limit scale clamping notices, or empty-state feedback when no ArtMesh matches the current search filter.
5. Metrics refresh automatically on texture-atlas lifecycle and plugin configuration change events without background polling.

## Capabilities

| Declared capability | User effect |
|---|---|
| `cubism.texture-atlas.statistics` | Reads model-image counts from the active texture-atlas editor session. |
| `ui.host-view-panel.contribute` | Renders the statistics line into the native texture-atlas editor window. |

## Permissions

| Permission | Scope | Why it is requested |
|---|---|---|
| `turboism.cubism.model.read` | `application` | Read model-image counts, page occupancy, and texel density from the active texture-atlas editor session. |
| `turboism.cubism.model.write` | `application` | Switch atlas pages, focus ArtMeshes in the viewport, and apply quick atlas item scaling from the statistics window. |
| `turboism.cubism.mesh.read` | `application` | Resolve ArtMesh targets when focusing texel-density outliers in the model viewport. |
| `turboism.ui.panel.contribute` | `application` | Attach the statistics line to the native texture-atlas editor window. |
| `turboism.action.register` | `application` | Register the action that opens the standalone texture-atlas statistics window. |
| `turboism.event.subscribe` | `application` | Subscribes to texture atlas and plugin configuration change events. |
| `turboism.cubism.model.observe` | `application` | Observes the texture atlas lifecycle events that update the counts. |
| `turboism.config.plugin.read` | `application` | Read persisted VRAM, page-count, and occupancy budget thresholds. |
| `turboism.config.plugin.write` | `application` | Persist user-configured VRAM, page-count, and occupancy budget thresholds. |

## Privacy and data

### Network

Makes no network connections.

### Local data

Persists only the plugin's own VRAM, page-count, and occupancy budget thresholds in plugin-scoped configuration (`texture-atlas-budget.properties`). No model content is written to disk by this plugin.

### Telemetry

No telemetry is sent by this plugin.

Plugin lifecycle and failure records can appear in Turboism's session log and Cubism's host log with the plugin ID attached.

## Status and limitations

- **Status:** Preview.
- Requires reviewed texture-atlas session and editor UI services.
- When the editor or a required service is unavailable, interactive actions fail closed and the panel displays the localized unavailable state.

## Troubleshooting

| Symptom | What to check |
|---|---|
| Statistics line is missing | Open the native texture-atlas editor and confirm the plugin is enabled on a reviewed host. |
| Counts remain zero | Confirm a model and texture are active and the panel is visible, then trigger an atlas change or reopen the editor and check the Turboism log for texture-atlas lifecycle event delivery. |
| Unavailable text appears | Check the Turboism log for texture-atlas session read failure. |

## Changelog


### 0.68.12

- Add RGBA VRAM estimation, configurable VRAM/page/occupancy budget alerts persisted via `PluginConfigStore`, and interactive page switching, ArtMesh viewport focusing, and quick atlas item scaling (`0.5x`, `1.0x`, `2.0x`).
- Isolate summary and VRAM budget status in `TextureAtlasSummaryPanel`, add a dedicated texel-density status row (`densityStatusLabel`), and surface quick-scale applied confirmation, safe-limit scale clamping notices, and a no-match empty-state prompt for ArtMesh search filtering.

### 0.68.11

- Sync localized documentation packaged in the plugin release.
### 0.68.10

- Refresh the install-and-enable section so it states the current bundled and Plugin Market delivery.

### 0.68.9

- Repair localized READMEs and align Cubism compatibility documentation with the generated compatibility matrix.

### 0.68.8

- Replace periodic texture-atlas stats polling with host-view binding and texture-atlas lifecycle hooks.

### 0.68.7

- Republish the plugin archive for Turboism 0.70.18.

### 0.68.6

- Publish the formatted counts when the panel attaches, and refresh them once per second while the panel is on screen. A newly opened editor no longer shows the raw `{0}`/`{1}` pattern.

### 0.68.5

- Raise the API floor to 0.70.4 because the plugin links SDK texture-atlas event types that first shipped in 0.70.4.

### 0.68.4

- Refresh statistics when the editor reports texture atlas changes.

### 0.68.3

- Update the Cubism 5.3.05 compatibility declaration.

### 0.68.0

- Align README metadata with the plugin descriptor.

### 0.1.0

- Initial release.

## Support and license

- **Project website:** [https://turboism.dev](https://turboism.dev)
- **Publisher:** Turboism Contributors
- **License:** Project License
- **Plugin ID:** `dev.turboism.plugin.texture-atlas-stats`
