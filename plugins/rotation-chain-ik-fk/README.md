---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.rotation-chain-ik-fk
version: 0.1.0
kind: feature
status: development
delivery: development-only
category: modeling
tags: ik, fk, rotation-deformer, posing, rigging
turboismApi: "[0.70.19,)"
requiresCubism: true
interface: embedded
---

# Rotation Chain IK/FK

> **Official Turboism plugin** · **Status: Development**

Event-driven canvas 2D IK drag handles and parent-first FK posing panel for native Cubism Rotation Deformer chains with Virtual Bone Deformer compatibility.

| Detail | Value |
|---|---|
| Version | `0.1.0` |
| Plugin ID | `dev.turboism.plugin.rotation-chain-ik-fk` |
| Category | `modeling` |
| Tags | ik, fk, rotation-deformer, posing, rigging |
| Requires Cubism | Yes |
| Interface | `embedded` |
| License | Project License |

## What it does

Rotation Chain IK/FK brings interactive canvas 2D IK dragging and a native parent-first FK posing panel to standard Live2D Cubism `RotationDeformer` chains using the first-party SDK `RotationChainPoseService` and world-space deformer transforms (`Deformer.transformLocalToCanvas` / `transformCanvasToLocal`).

- **Event-driven chain discovery & validation**: Automatically detects the active 1-bone/2-bone IK chain and arbitrary-length FK chain from the selected `RotationDeformer`, validating topology, parent cycles, lock state, and `defaultKeyformLocked` before any write.
- **Zero-Undo live IK drag preview**: Dragging the canvas IK end-effector handle runs `ExecutionMode.DRY_RUN` previews on pointer move with zero Undo stack pollution, commits once inside a single native Undo group (`ExecutionMode.COMMIT`) on pointer release (supporting `CURRENT_POSE` and `ORDINARY_KEYFORM`), and restores cleanly on `Esc` or right-click cancel.
- **Native FK/IK posing panel**: Aligns with `virtual-bone-deformer` and SDK solver semantics (`bendPositive` with auto-infer, `softness`, `stretch`, `compress`, `mix`), provides a parent-first FK node list with `WORLD`, `PARENT`, and `LOCAL` space switching, per-node angle adjustments, and structured validation diagnostics.
- **Virtual Bone Deformer (`turboism_bone_deformer_`) compatibility**: Automatically suppresses the canvas IK overlay and yields pointer events when a `turboism_bone_deformer_*` backing deformer is selected, while activating normally in world space for native `RotationDeformer` chains nested beneath a virtual bone deformer.

## Requirements and compatibility

Requires Turboism 0.70.19 or later and an open Cubism model containing one or more `RotationDeformer` nodes.

<!-- compatibility:begin -->
**Cubism Editor version support (generated):** all reviewed versions (5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05; 21 exact versions).
Full feature set (reviewed versions): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
Full matrix: [compatibility matrix](../../compatibility/cubism/plugins.md)
<!-- compatibility:end -->

## Install and enable

This is a **development-only** source-repository plugin. It is not currently distributed in standard Turboism release packages or the official Plugin Marketplace. Build and load it from this repository's development runtime, then enable **Rotation Chain IK/FK** in **Turboism -> Plugin Management**.

## How to use

1. **Canvas IK drag**: Select a native `RotationDeformer` (for example an arm or hair chain). The plugin highlights bone segments, joint pivots, reachable bounds, and the end-effector IK handle. Drag the handle to preview live via `DRY_RUN`, release to commit in one Undo step, or press `Esc` / right-click to cancel without mutating the model.
2. **IK solver parameters**: Open the **Rotation Chain IK/FK** panel to adjust `bendPositive` (or enable Auto Bend), `softness`, `stretch`, `compress`, `mix`, and the write target (`Current Pose` or `Ordinary Keyform`).
3. **FK chain posing**: Switch between `WORLD`, `PARENT`, and `LOCAL` coordinate spaces, adjust angles per node in parent-first order, preview via `DRY_RUN`, or commit atomically in a single Undo step.
4. **Coexistence with Virtual Bone Deformer**: Selecting any `turboism_bone_deformer_*` deformer automatically yields canvas control to `virtual-bone-deformer` and displays a yield notice in the panel. Native `RotationDeformer` chains nested under a virtual bone deformer remain fully operable in world space.

## Capabilities

- `ui.embedded-panel.contribute`
- `ui.overlay.contribute`
- `ui.status.notify`
- `cubism.model.read`
- `cubism.model.write`
- `cubism.model.observe`
- `file.read`
- `file.write`

## Permissions

- `turboism.action.register`: Register IK/FK posing, coordinate space, parameter, bookmark, and reset actions for the pose panel.
- `turboism.ui.panel.contribute`: Contribute the embedded Rotation Chain IK/FK posing panel.
- `turboism.ui.overlay.contribute`: Render rotation chain bone segments, joint pivots, reach envelope, and draggable IK end-effector handles on the modeling canvas.
- `turboism.ui.status.notify`: Report IK/FK solve outcomes, validation diagnostics, and Virtual Bone Deformer yield notices.
- `turboism.cubism.model.read`: Inspect RotationDeformer hierarchies, world-space transforms, lock state, and parameter values.
- `turboism.cubism.model.write`: Commit solved IK/FK rotation chain poses in a single native Undo group to current pose or ordinary keyforms.
- `turboism.cubism.model.observe`: Observe editor startup and parameter value changes to refresh rotation chain overlays without polling.
- `turboism.cubism.project.read`: Receive project-document lifecycle events to load and persist per-model IK/FK preferences.
- `turboism.cubism.selection.observe`: Automatically detect the active rotation chain and yield to Virtual Bone Deformer when selection changes.
- `turboism.event.subscribe`: Subscribe to startup, document lifecycle, selection, and parameter value events.
- `turboism.file.read`: Load per-model IK/FK preferences and chain bookmarks from plugin storage.
- `turboism.file.write`: Persist per-model IK/FK preferences and chain bookmarks atomically in plugin storage.

## Privacy and data

Per-model IK/FK preferences and chain bookmarks are stored locally as JSON under the plugin's sandboxed `StorageRoot.DATA` directory by default, with an optional pluggable adapter for project archive extension entries when available. No model data or telemetry leaves the local machine.

## Status and limitations

This plugin focuses strictly on native `RotationDeformer` chain IK/FK posing. Analytical 2D IK supports 1-bone and 2-bone chains; arbitrary-length chains are supported for parent-first FK posing. Virtual bone skinning, WarpDeformer baking, and 4-DOF skeletal physics remain the responsibility of `virtual-bone-deformer`.

## Troubleshooting

- **IK handle is hidden when selecting a deformer**: Check whether the selected deformer ID begins with `turboism_bone_deformer_` (control is yielded to Virtual Bone Deformer), or inspect the panel's validation diagnostics for locked nodes, parent cycles, or `defaultKeyformLocked`.
- **Ordinary Keyform commit rejected**: Ensure the active model parameters sit on an existing keyform coordinate cell and that the default keyform is not locked.

## Changelog

### 0.1.0

- Initial release with event-driven canvas 2D IK drag handles, parent-first FK posing panel, Virtual Bone Deformer (`turboism_bone_deformer_`) compatibility, and pluggable preference persistence.

## Support and license

Part of the official Turboism plugin suite. Report issues or feedback via the Turboism repository issue tracker. Licensed under the project license.
