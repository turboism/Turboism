---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.warp-deformer-alt-symmetry
version: 0.68.9
kind: feature
status: preview
delivery: store-candidate
category: modeling
tags: deformer, warp, editing, symmetry
turboismApi: "[0.70.19,)"
requiresCubism: true
interface: none
---

# Warp Deformer Alt Symmetry

> **Official Turboism plugin** · **Status: Preview**

Button-controlled mirror editing for Warp Deformer control points.
ArtMesh editing has its own [ArtMesh Mirror](../artmesh-mirror/README.md) entry.

| Detail | Value |
|---|---|
| Version | `0.68.9` |
| Plugin ID | `dev.turboism.plugin.warp-deformer-alt-symmetry` |
| Category | `modeling` |
| Tags | deformer, warp, editing, symmetry |
| Requires Cubism | Yes |
| Interface | `none` |
| License | Project License |

## What it does

- Mirrors Warp Deformer control points within the native drag undo group.
- While an axis is armed, mirrors selection-weight writes (Brush Selection Tool
  strokes and every other weighted-selection flow) onto the axis counterpart
  point inside the same selection/undo envelope, so weight painting stays
  symmetric in real time.
- Contributes a three-state mirror-axis button (off / vertical / horizontal) to
  the canvas-top control strip.
- Shows the active mirror mode in the host's native drawing-area hint while armed.

## Requirements and compatibility

- **SDK API range:** `[0.70.19,)`.
- **Cubism:** Requires Cubism. Turboism currently admits exact reviewed Editor
  artifacts listed in the compatibility block below; this plugin exposes each host-facing
  feature only when its declared services and capabilities are available.
- **Interface mode:** `none`.
- **Plugin dependencies:** None declared.

<!-- compatibility:begin -->
**Cubism Editor version support (generated):** all reviewed versions (5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05; 21 exact versions).
Full feature set (reviewed versions): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
Full matrix: [compatibility matrix](../../compatibility/cubism/plugins.md)
<!-- compatibility:end -->

## Install and enable

This official plugin is bundled with Turboism and is available through **Plugin Market**. Select it in the installer, or enable and disable it in **Plugin Management**.

## How to use

1. Arm the mirror axis by clicking the strip button: off → vertical → horizontal.
2. Drag a Warp Deformer control point directly; its counterpart follows.
   Mode changes use the button; no mode keyboard shortcuts are registered.
3. While armed, paint selection weights with the Brush Selection Tool; the same
   weight lands on the axis counterpart point of the same Warp Deformer.
4. Click the button again until it returns to the off state to disarm; the hint
   clears on its own.

## Capabilities

| Declared capability | User effect |
|---|---|
| `cubism.deformer.read` | Reads Warp Deformer grids to snapshot and diff dragged points. |
| `cubism.deformer.alt-axis-mirror` | Mirrors the dragged control points across the armed grid axis. |

## Permissions

| Permission | Scope | Why it is requested |
|---|---|---|
| `turboism.cubism.model.read` | `application` | Snapshots Warp Deformer grids on Alt press and diffs them on release to detect the dragged control points. |
| `turboism.cubism.model.write` | `application` | Commits the mirrored control-point positions through replaceGrid so the symmetric move joins native Undo/Redo. |
| `turboism.ui.toolbar.contribute` | `application` | Adds the mirror-axis toggle button to the canvas-top control strip. |
| `turboism.ui.canvas.hint` | `application` | Shows the armed-axis hint over the drawing area in the host's native lower-right hint surface and clears it on disarm. |

## Privacy and data

### Network

Makes no network connections.

### Local data

Does not persist plugin data. The mirror reads model snapshots and writes only
the mirrored control-point positions of the gesture in progress.

### Telemetry

No telemetry is sent by this plugin.

Plugin lifecycle and failure records can appear in Turboism's session log and
Cubism's host log with the plugin ID attached.

Per-input diagnostics (`SET_ACTION`, input events and drag routes) are disabled at
the default INFO log level. To investigate input routing, temporarily select TRACE
in Turboism's log settings, then restore INFO after capture. Changing the level
takes effect immediately and does not change mirror editing behavior.

## Status and limitations

- **Status:** Preview.
- Undo needs two steps for v1: one for the native drag, one for the mirrored
  commit (the SDK exposes no history-merge API yet).
- Points resting on the active mirror axis only follow the native drag.
- The strip button and hint are omitted when the exact host integration is
  unavailable.

## Troubleshooting

| Symptom | What to check |
|---|---|
| Strip button is missing | Confirm the plugin is enabled and the modeling view is active; check the host log for `BUTTON_MOUNTED`. |
| Drag does not mirror | Confirm a state other than off is armed, the dragged object is a Warp Deformer, and the mirrored point exists across the axis. |
| Hint does not appear | Check that the canvas-hint permission is granted and the host exposes the native hint surface. |

## Changelog

### 0.68.9

- Migrate fallback drag gesture observation from direct global AWT listeners to `WarpAltMirrorParticipation.subscribeFallbackGestures`, running fallback warp diff and mirror writes off the EDT.

### 0.68.8

- Name the Plugin Market delivery in the install-and-enable section alongside the bundled installer.

### 0.68.7

- Repair localized READMEs and align Cubism compatibility documentation with the generated compatibility matrix.

### 0.68.6

- Wrap warp deformer grid snapshotting and mirror application reads in `CubismModel.openReadScope()`.

### 0.68.5

- Republish the plugin archive for Turboism 0.70.18.

### 0.68.4

- Update the Cubism 5.3.05 compatibility declaration.

### 0.68.0

- Align README metadata with the plugin descriptor.

### 0.1.0

- Initial release.

## Support and license

- **Project website:** [https://turboism.dev](https://turboism.dev)
- **Publisher:** Turboism Contributors
- Distributed under the project license.
