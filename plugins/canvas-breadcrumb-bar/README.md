---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.canvas-breadcrumb-bar
version: 0.70.19
kind: feature
status: development
delivery: development-only
category: workflow
tags: breadcrumb, deformer, hierarchy, navigation, canvas
turboismApi: "[0.70.19,)"
requiresCubism: true
interface: none
---

# Canvas Breadcrumb Bar

> **Official Turboism plugin** · **Status: Development**

Displays an interactive deformer hierarchy breadcrumb bar directly above the Live2D Cubism modeling canvas for one-click ancestor and child navigation.

| Detail | Value |
|---|---|
| Version | `0.70.19` |
| Plugin ID | `dev.turboism.plugin.canvas-breadcrumb-bar` |
| Category | `workflow` |
| Tags | breadcrumb, deformer, hierarchy, navigation, canvas |
| Requires Cubism | Yes |
| Interface | `none` |
| License | Project License |

## What it does

- Resolves the active modeling selection's full deformer ancestor chain from bottom to top with cycle protection and renders it in a single-row interactive strip above the OpenGL modeling canvas.
- Automatically collapses deep hierarchies (>4 nodes) into `[root] > [...] > [parent] > [selected]` with a dropdown menu on `[...]` listing all collapsed ancestors.
- Supports one-click node selection, Shift+Click or Right-Click to select and focus the viewport, and per-ancestor dropdown menus listing direct child deformers and ArtMeshes with distinct native icons.
- Shows a `+N` badge when multiple model objects are selected simultaneously and hides cleanly when nothing is selected or no document is active.
- Updates purely from selection, model-object, history, and document lifecycle events with zero polling timers.

## Requirements and compatibility

- Turboism API `[0.70.19,)`
- Live2D Cubism Editor `5.0.00` – `5.3.05`

<!-- compatibility:begin -->
**Cubism Editor version support (generated):** all reviewed versions (5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05; 21 exact versions).
Full feature set (reviewed versions): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
Full matrix: [compatibility matrix](../../compatibility/cubism/plugins.md)
<!-- compatibility:end -->

## Install and enable

- This is a **development-only** source-repository plugin. It is not currently distributed in standard Turboism release packages, the installer bundle, or the official Plugin Marketplace / Plugin Directory.
- Build and load it from this repository's development runtime, then enable **Canvas Breadcrumb Bar** in **Turboism → Plugin Management** and restart Cubism if prompted.

## How to use

1. Open any modeling document in Live2D Cubism Editor and select a deformer or ArtMesh.
2. Click any ancestor chip in the top canvas strip to select it immediately, or Shift+Click / Right-Click to select and focus the viewport on it.
3. Click the `›` arrow beside any ancestor (or `...` for deep hierarchies) to open a dropdown menu of direct children or collapsed ancestors.

## Capabilities

- `cubism.model.read`: Reads deformer and ArtMesh parent chains and direct children in the active model.
- `cubism.model.write`: Updates active modeling object selection when clicking breadcrumb nodes or dropdown items.
- `ui.toolbar.main.contribute`: Mounts the declarative breadcrumb bar strip above the modeling canvas.

## Permissions

- `turboism.action.register` (`application`): Register breadcrumb selection and viewport focus actions.
- `turboism.ui.toolbar.main.contribute` (`application`): Mount the declarative breadcrumb bar strip above the modeling canvas.
- `turboism.cubism.model.read` (`application`): Read deformer and ArtMesh parent chains and direct children in the active model.
- `turboism.cubism.model.write` (`application`): Update active modeling object selection when clicking breadcrumb nodes or dropdown items.
- `turboism.cubism.mesh.read` (`application`): Select ArtMesh targets through ModelSelectionService.
- `turboism.cubism.project.read` (`application`): Observe active document switches and closes to refresh or hide the breadcrumb bar.
- `turboism.cubism.selection.observe` (`application`): Receive selection change events and query the current modeling selection.
- `turboism.event.subscribe` (`application`): Subscribe to selection, model-object, history, and document lifecycle events for purely event-driven refresh.

## Privacy and data

- Operates entirely locally inside the Cubism Editor process.
- Collects, stores, or transmits no user data, model content, or telemetry.

## Status and limitations

- Status: Development.
- Requires an active Cubism modeling document and modeling canvas container.

## Troubleshooting

- If the breadcrumb bar is hidden, select any deformer or ArtMesh in an open modeling document to display its hierarchy chain.
- Disabling the plugin immediately unmounts the top canvas strip and disposes all event subscriptions.

## Changelog

### 0.70.19

- Initial release of Canvas Breadcrumb Bar with event-driven deformer hierarchy navigation, deep-chain collapsing, child dropdown menus, multi-selection `+N` badge, and 5-locale i18n.

## Support and license

- Report issues and feature requests on the [Turboism issue tracker](https://github.com/turboism/Turboism/issues).
- Licensed under the Turboism Project License.
