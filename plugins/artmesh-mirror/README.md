---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.artmesh-mirror
version: 0.68.10
kind: feature
status: preview
delivery: store-candidate
category: modeling
tags: mesh, artmesh, editing, symmetry
turboismApi: "[0.70.0,)"
requiresCubism: true
interface: none
---

# ArtMesh Mirror

> **Official Turboism plugin** · **Status: Preview**

Independent mirror editing for ArtMesh vertices in ordinary modeling mode. The axis resets to the selected meshes’ center when the selection changes.

| Detail | Value |
|---|---|
| Version | `0.68.10` |
| Plugin ID | `dev.turboism.plugin.artmesh-mirror` |
| Category | `modeling` |
| Tags | mesh, artmesh, editing, symmetry |
| Requires Cubism | Yes |
| Interface | `none` |
| License | Project License |

## What it does

Independent mirror editing for ArtMesh vertices in ordinary modeling mode. The axis resets to the selected meshes’ center when the selection changes.

## Requirements and compatibility

Turboism API: `[0.70.0,)`. Cubism Editor: see the auto-generated compatibility block below.

<!-- compatibility:begin -->
**Cubism Editor version support (generated):** all reviewed versions (5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05; 21 exact versions).
Full feature set (reviewed versions): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
Full matrix: [compatibility matrix](../../compatibility/cubism/plugins.md)
<!-- compatibility:end -->

## Install and enable

This official plugin is bundled with Turboism and is available through **Plugin Market**. Enable, disable or uninstall the installed plugin in **Plugin Management**.

## How to use

Use the dedicated canvas button to toggle mirroring. The axis opens locked: click the lock badge to unlock it, and the lock state is remembered per ArtMesh across restarts. Drag the hollow diamond or axis line to move the axis; drag the hollow square to rotate it. Double-click an axis control to reset it. The larger angle label has an outline and no background. Handle positions follow canvas zoom while their screen size stays easy to click. Warp Deformer mirroring has its own independent button. No keyboard shortcuts are registered.

## Capabilities

| Capability | Effect |
|---|---|
| `cubism.artmesh.mirror` | Controls mirror vertex edits and the canvas axis. |

## Permissions

| Permission | Scope | Effect |
|---|---|---|
| `turboism.cubism.model.write` | `application` | Controls mirror vertex edits and the canvas axis. |
| `turboism.ui.toolbar.contribute` | `application` | Controls mirror vertex edits and the canvas axis. |
| `turboism.ui.canvas.hint` | `application` | Controls mirror vertex edits and the canvas axis. |

## Privacy and data

No network connections or telemetry. Edits join the native gesture’s Undo/Redo; no plugin data is persisted.

## Status and limitations

Preview. Matching searches within approximately 20 screen pixels of the reflection at the current axis angle. Pairs must be mutual and unambiguous; missing vertices are not created. Mesh topology editing uses its own mirror tool.

## Troubleshooting

If the axis is absent, enable the plugin and its canvas button, select an ArtMesh in ordinary modeling mode, and check runtime hook availability. If no counterpart moves, check that a corresponding vertex exists near the reflected position.

## Changelog

### 0.68.10

- Guard plugin teardown against lifecycle veto exceptions when disabling mirror editing.

### 0.68.9

- Name the Plugin Market delivery in the install-and-enable section alongside the bundled installer.

### 0.68.8

- Repair localized READMEs and align Cubism compatibility documentation with the generated compatibility matrix.

### 0.68.7

- Compatibility and runtime maintenance updates for Turboism 0.70.19.

### 0.68.6

- Start the mirror axis locked, persist lock toggles across restarts, and return to the locked default on reset.

### 0.68.5

- Document axis lock and reset controls and clarify axis dragging.

### 0.68.4

- Update the Cubism 5.3.05 compatibility declaration.

### 0.68.1

- Raised the minimum Turboism API to [0.70.0,) for the deterministic canvas-strip position, so the button no longer depends on plugin load order.

### 0.1.0

- Initial release.

## Support and license

[Issues](https://github.com/turboism/Turboism/issues) · [Project License](../../LICENSE)
