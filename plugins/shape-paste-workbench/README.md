---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.shape-paste-workbench
version: 0.1.0
kind: feature
status: development
delivery: development-only
category: modeling
tags: shape, paste, mirror, keyform, rigging, workbench
turboismApi: "[0.70.20,)"
requiresCubism: true
interface: swing
---

# Shape Paste Workbench

> **Official Turboism plugin** · **Status: Development**

Event-driven non-modal workbench for selective 11-attribute filtering, horizontal/vertical mirrored shape paste, blend weight mixing, host blend-settings sync, and reusable paste presets.

| Detail | Value |
|---|---|
| Version | `0.1.0` |
| Plugin ID | `dev.turboism.plugin.shape-paste-workbench` |
| Category | `modeling` |
| Tags | shape, paste, mirror, keyform, rigging, workbench |
| Requires Cubism | Yes |
| Interface | `swing` |
| License | Project License |

## What it does

- **Non-Modal Headless Shape Snapshot Workflow:** Capture current interpolated shapes via `ShapeCopyPasteService.copyShapes` without mutating the system clipboard or opening native modal dialogs (`PasteSettingDialog`, `MultiPasteDialog`), inspect captured `objectId`, `ShapeObjectKind`, `vertexCount`, and `pointWeightCount`, and automatically release sessions on recapture, document switch/close, or plugin disable/shutdown.
- **11-Attribute Selective Filter (`5.2.00+`):** Toggle individual native attributes across Geometry & Appearance (`positions`, `opacity`, `drawOrder`, `multiplyColor`, `screenColor`), Rotation Deformer (`rotationAngle`, `rotationScale`), and ArtPath Stroke (`artPathWidth`, `artPathColor`, `artPathOpacity`, `artPathCorner`) with Select All, Select None, and Invert shortcuts.
- **Mirror Paste & Blend Weight Mixing:** Configure `MirrorAxis` (`NONE`, `HORIZONTAL`, `VERTICAL`), `axisPosition`, `adjustPointOrder`, and `reflectAngle` (`5.2.00+`), mix keyforms with a `[0.0, 1.0]` blend slider/spinner and `overwriteKeyform`, and read or sync host paste-blend settings (`5.0.00+`).
- **Reusable Presets & Command Palette Actions:** Ships 5 built-in presets plus UTF-8 JSON custom preset CRUD persisted under `StorageRoot.DATA`, along with Command Palette and `Turboism` menu quick actions committing in a single native Undo step.
- **Event-Driven Synchronization:** Subscribes to `ProjectDocumentLifecycleEvent.After`, `HistoryLifecycleEvent.After`, `ModelObjectLifecycleEvent.After`, and `ShapeCopyPasteLifecycleEvent.After` with zero timers or polling loops.

## Requirements and compatibility

- **SDK API range:** `[0.70.20,)`.
- **Cubism:** Requires Cubism. Uses only public `dev.turboism.sdk` contracts (`ShapeCopyPasteService`, `SelectionQueryService`, `PluginStorage`) with zero hardcoded host symbols, compatible across all 21 exact reviewed Cubism Editor 5.0.00–5.3.05 releases. On `5.0.00`–`5.1.03`, selective attribute and mirror controls automatically degrade with clear version notices while core blend paste and host settings remain active; `5.3.00+` additionally unlocks `PART` and `ALIAS` object selection.
- **Interface mode:** `swing`.
- **Plugin dependencies:** None declared.

<!-- compatibility:begin -->
**Cubism Editor version support (generated):** all reviewed versions (5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05; 21 exact versions).
Full feature set (reviewed versions): 5.3.00–5.3.05.
Full matrix: [compatibility matrix](../../compatibility/cubism/plugins.md)
<!-- compatibility:end -->

## Install and enable

This is a **development-only** source-repository plugin. Build and load it from this repository's development runtime, then enable **Shape Paste Workbench** in **Turboism -> Plugin Management**.

## How to use

1. Open a model document in Cubism Editor.
2. Open **Turboism -> Shape Paste Workbench...** (or trigger `Shape Paste Workbench` / quick capture & paste actions from Command Palette).
3. Capture a source shape snapshot from the current selection or searchable list.
4. Pick a preset or customize the 11 attribute flags, mirror axis/options, and blend weight.
5. Select one or more target objects and click **Apply Paste (Single Undo)**.

## Reference

- **Plugin ID:** `dev.turboism.plugin.shape-paste-workbench`
