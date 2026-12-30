---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.virtual-bone-deformer
version: 0.70.19
kind: feature
status: development
delivery: development-only
category: modeling
tags: bone, ik, physics, skinning, deformer, parts-tree
turboismApi: "[0.70.19,)"
requiresCubism: true
interface: swing
---

# Virtual Bone Deformer

> **Official Turboism plugin** · **Status: Development**

Spine 2D-style virtual bone deformer ("骨骼变形器") syntactic sugar plugin for Live2D Cubism Editor with FK/2-Bone IK/Transform constraints, 4-DOF skeletal physics, LBS/DQS WarpDeformer baking, native compilation, Parts tree custom nodes, canvas overlay, and isolated-copy export baking.

| Detail | Value |
|---|---|
| Version | `0.70.19` |
| Plugin ID | `dev.turboism.plugin.virtual-bone-deformer` |
| Category | `modeling` |
| Tags | bone, ik, physics, skinning, deformer, parts-tree |
| Requires Cubism | Yes |
| Interface | `swing` |
| License | Project License |

## What it does

Virtual Bone Deformer layers a Spine 2D-inspired skeletal rigging workflow on top of Live2D Cubism Editor without mutating native `.cmo3` files:

- **Zero-Intrusion External Sidecar Data**: Stores bone hierarchy, local/world rest & pose transforms, skinning weights, FK / 2-Bone IK / Transform constraints, and 4-DOF skeletal physics configuration in external per-model JSON sidecar files keyed by `modelGuid` under plugin storage.
- **Parts Tree & Canvas Overlay Integration**: Renders synthetic bone nodes inside Cubism's Parts tree via `PartsTreeCustomObject` (with `linkedTargetGuids`, context-menu actions, and Inspector controls) and canvas bone/joint/IK/handle overlays via `OverlayContribution`.
- **LBS / DQS Warp Grid Baking & Native Compilation**: Solves bone skinning onto `WarpDeformer` control points with Linear Blend Skinning (LBS) or 2D Dual Quaternion Skinning (DQS), automatically inserting intermediate keyform samples for large rotations to avoid linear-interpolation shrinkage, and compiles rigs to native `RotationDeformer` chains, Glue Skinning, and `PhysicsSettings`.
- **Isolated-Copy Export Baking**: Hooks `ExportLifecycleEvent` on `.moc3` and `.motion3` export to bake bone motion on an isolated copy without modifying the source `.cmo3` document or host Undo stack.
- **Spine 2D Kinematics & 4-DOF Skeletal Physics**: Supports FK with all 5 Spine transform inheritance modes, analytical 1-Bone and 2-Bone IK (bend direction, mix, softness, compress/stretch/uniform), Transform constraints, and Spine 2D / `zipzi-2d` 4-DOF spring-damper physics (X/Y translation, rotation, longitudinal scale/stretch, shear, wind, gravity, damping, inertia, and deterministic timeline reset).
- **Strictly Event-Driven**: Zero timers or polling loops; all updates and evaluations are driven by document, parameter, selection, and export lifecycle events.

## Requirements and compatibility

Requires Turboism 0.70.19 or later and an open Cubism model.

<!-- compatibility:begin -->
**Cubism Editor version support (generated):** all reviewed versions (5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05; 21 exact versions).
Full feature set (reviewed versions): 5.3.00–5.3.05.
Full matrix: [compatibility matrix](../../compatibility/cubism/plugins.md)
<!-- compatibility:end -->

## Install and enable

This is a **development-only** source-repository plugin. It is not currently distributed in standard Turboism release packages or the official Plugin Marketplace. Build and load it from this repository's development runtime, then enable **Virtual Bone Deformer** in **Turboism -> Plugin Management**.

## How to use

1. **Create a Virtual Bone Rig**: Select one or more Warp Deformers or ArtMeshes and invoke **Create Virtual Bone Deformer** from the Parts, Deformer, or Workspace context menu.
2. **Build & Constrain the Skeleton**: Add child bones, configure 1-Bone/2-Bone IK or Transform constraints, and tune 4-DOF skeletal physics directly from the Parts tree context menu or the native Inspector palette when a synthetic Virtual Bone node is selected.
3. **Interactive Canvas Overlay**: View bone shapes, joint circles, IK target diamonds, and manipulation handles rendered on the modeling canvas via `OverlayContribution`.
4. **Bake or Compile**: Bake deformed grids into target `WarpDeformer` keyforms using LBS or DQS (with automatic intermediate rotation keyform sampling), or compile the rig into native `RotationDeformer` chains, Glue Skinning, and `PhysicsSettings`.
5. **Non-Destructive Export**: Export `.moc3` or `.motion3` normally; pre-export hooks automatically bake bone deformation on an isolated copy without modifying the source `.cmo3` document or host Undo stack.

## Capabilities

- `ui.context-menu.contribute`
- `ui.overlay.contribute`
- `ui.status.notify`
- `ui.dialog.contribute`
- `cubism.model.read`
- `cubism.model.write`
- `cubism.model.observe`
- `file.read`
- `file.write`

## Permissions

- `turboism.action.register`: Register virtual bone creation, editing, binding, baking, and reset actions.
- `turboism.ui.context-menu.contribute`: Add Virtual Bone Deformer entry points to Parts, Deformer, and Workspace object context menus.
- `turboism.ui.panel.contribute`: Register synthetic Virtual Bone custom objects and Inspector views inside the Cubism Parts tree.
- `turboism.ui.overlay.contribute`: Render virtual bones, joints, IK targets, and manipulation handles on the modeling canvas.
- `turboism.ui.status.notify`: Report bone rig creation, baking, compilation, and export status feedback.
- `turboism.ui.dialog.contribute`: Show confirmation dialogs before destructive bone deletion or clearing attached native children.
- `turboism.cubism.model.read`: Read WarpDeformer grids, RotationDeformer chains, ArtMeshes, Parts, and parameters.
- `turboism.cubism.model.write`: Bake virtual bone deformations into WarpDeformer keyforms or compile to native RotationDeformer, Glue Skinning, and PhysicsSettings.
- `turboism.cubism.model.observe`: Observe editor startup and parameter changes to evaluate virtual bone rigs in an event-driven manner.
- `turboism.cubism.project.read`: Receive project-document lifecycle events that identify the active document for sidecar loading.
- `turboism.cubism.selection.observe`: Synchronize canvas overlay highlight and manipulation handles with editor selection changes.
- `turboism.cubism.export.observe`: Observe export lifecycle phases for isolated-copy baking coordination.
- `turboism.cubism.export.intercept`: Hook pre-export lifecycle to bake virtual bone motion on an isolated copy without polluting the source .cmo3 document.
- `turboism.event.subscribe`: Subscribe to document, parameter, selection, and export lifecycle events.
- `turboism.file.read`: Load per-model virtual bone rig sidecar JSON from plugin storage when enabled.
- `turboism.file.write`: Persist per-model virtual bone rig sidecar JSON in plugin storage without modifying .cmo3 files.

## Privacy and data

Virtual Bone Deformer stores per-model rig definitions locally inside the plugin's sandboxed data directory keyed by `modelGuid`. No model data or telemetry leaves the local machine, and native `.cmo3` files remain 100% standard Cubism data.

## Status and limitations

This is a **development-only** source module and is not currently distributed in standard Turboism release packages or the official Plugin Marketplace. Exporting a model without the plugin installed produces standard Cubism objects when baked or compiled.

## Troubleshooting

- **Bones do not appear in the Parts tree**: Ensure an active Cubism model is open and the Virtual Bone Deformer plugin is enabled in **Turboism -> Plugin Management**.
- **Large rotations shrink when baked into a WarpDeformer**: Use DQS skinning and let the automatic intermediate keyform sampler insert intermediate parameter keys for rotations exceeding the threshold.

## Changelog

### 0.70.19

- Initial release of Virtual Bone Deformer with Spine 2D FK/1-Bone & 2-Bone IK/Transform constraints, 4-DOF skeletal physics, LBS/DQS WarpDeformer baking with intermediate rotation keyforms, native compilation to RotationDeformer + Glue Skinning + PhysicsSettings, Parts tree custom objects & Inspector view, canvas overlay, external sidecar persistence, and isolated-copy `.moc3`/`.motion3` export baking.

## Support and license

Distributed under the Turboism Project License. Report issues through the Turboism issue tracker.
