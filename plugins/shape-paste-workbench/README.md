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
- **11-Attribute Selective Filter (Cubism 5.2+):** Toggle individual native attributes across Geometry & Appearance (`positions`, `opacity`, `drawOrder`, `multiplyColor`, `screenColor`), Rotation Deformer (`rotationAngle`, `rotationScale`), and ArtPath Stroke (`artPathWidth`, `artPathColor`, `artPathOpacity`, `artPathCorner`) with Select All, Select None, and Invert shortcuts.
- **Mirror Paste & Blend Weight Mixing:** Configure `MirrorAxis` (`NONE`, `HORIZONTAL`, `VERTICAL`), `axisPosition`, `adjustPointOrder`, and `reflectAngle` (Cubism 5.2+), mix keyforms with a `[0.0, 1.0]` blend slider/spinner and `overwriteKeyform`, and read or sync host paste-blend settings across all supported versions.
- **Reusable Presets & Command Palette Actions:** Ships 5 built-in presets plus UTF-8 JSON custom preset CRUD persisted under `StorageRoot.DATA`, along with Command Palette and `Turboism` menu quick actions committing in a single native Undo step.
- **Event-Driven Synchronization:** Subscribes to `ProjectDocumentLifecycleEvent.After`, `HistoryLifecycleEvent.After`, `ModelObjectLifecycleEvent.After`, and `ShapeCopyPasteLifecycleEvent.After` with zero timers or polling loops.

## Requirements and compatibility

- **SDK API range:** `[0.70.20,)`.
- **Cubism:** Requires Cubism. Uses only public `dev.turboism.sdk` contracts (`ShapeCopyPasteService`, `SelectionQueryService`, `PluginStorage`) with zero hardcoded host symbols (see the auto-generated compatibility block below). On pre-5.2 Cubism releases, selective attribute and mirror controls automatically degrade with inline version notices while core blend paste and host settings remain active; Cubism 5.3+ additionally unlocks `PART` and `ALIAS` object selection.
- **Interface mode:** `swing`.
- **Plugin dependencies:** None declared.

<!-- compatibility:begin -->
**Cubism Editor version support (generated):** all reviewed versions (5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05; 21 exact versions).
Full feature set (reviewed versions): 5.3.00–5.3.05.
Full matrix: [compatibility matrix](../../compatibility/cubism/plugins.md)
<!-- compatibility:end -->

## Install and enable

This is a **development-only** source-repository plugin. It is not currently distributed in standard Turboism release packages or the official Plugin Marketplace. Build and load it from this repository's development runtime, then enable **Shape Paste Workbench** in **Turboism -> Plugin Management**.

## How to use

1. Open a model document in Cubism Editor.
2. Open **Turboism -> Shape Paste Workbench...** (or trigger any of these registered commands from the `Turboism` menu or Command Palette):
   - `dev.turboism.plugin.shape-paste-workbench.open-workbench`: Open the non-modal Shape Paste Workbench dialog.
   - `dev.turboism.plugin.shape-paste-workbench.capture-selection`: Capture the current selection into a headless shape copy session.
   - `dev.turboism.plugin.shape-paste-workbench.apply-last-preset`: Apply the last-used preset onto the current selection.
   - `dev.turboism.plugin.shape-paste-workbench.apply-mirror-positions`: Apply horizontal mirror positions-only paste onto the current selection.
3. Capture a source shape snapshot from the current selection or searchable list.
4. Pick a preset or customize the 11 attribute flags, mirror axis/options, and blend weight.
5. Select one or more target objects and click **Apply Paste (Single Undo)**.

## Capabilities

No capabilities are declared in the plugin manifest.

## Permissions

| Permission | Scope | Why it is requested |
|---|---|---|
| `turboism.event.subscribe` | `application` | Subscribes to project document, history, model object, and shape copy/paste lifecycle events to refresh capabilities and release or invalidate stale snapshots without polling. |
| `turboism.action.register` | `application` | Registers Shape Paste Workbench and one-click capture/paste actions discoverable in Command Palette. |
| `turboism.ui.menu.contribute` | `application` | Contributes Shape Paste Workbench and quick capture/paste entries under the Turboism menu. |
| `turboism.cubism.model.read` | `application` | Reads active model objects, current selection, headless shape copy snapshots, and host paste-blend settings. |
| `turboism.cubism.model.write` | `application` | Applies selective, mirrored, and weighted shape blend pastes inside a single native Undo group and updates host paste-blend settings. |
| `turboism.file.read` | `application` | Loads custom shape paste presets from plugin data storage. |
| `turboism.file.write` | `application` | Persists custom shape paste presets as UTF-8 JSON inside plugin data storage. |

## Privacy and data

### Network

Makes no network connections.

### Local data

Stores custom shape paste presets and the last-used preset ID as deterministic UTF-8 JSON under `StorageRoot.DATA` (`shape-paste-workbench/presets.json`) via `PluginStorage`. Active shape copy snapshots live only in Cubism's in-memory session cache and are released automatically on recapture, document switch/close, or plugin teardown.

### Telemetry

No telemetry is sent by this plugin.

Plugin lifecycle and failure records can appear in Turboism's session log and Cubism's host log with the plugin ID attached.

## Status and limitations

- **Status:** Development.
- Selective 11-attribute filtering and mirrored shape paste require Cubism Editor 5.2.00 or later; pre-5.2 releases automatically downgrade requests to full-attribute non-mirrored blend paste.
- `PART` and `ALIAS` object selection requires Cubism Editor 5.3.00 or later.

## Troubleshooting

| Symptom | What to check |
|---|---|
| Attribute checkboxes and mirror controls are disabled | You are running a pre-5.2 Cubism release; core blend paste and host settings remain available, or upgrade to Cubism 5.2+ for selective filtering and mirror paste. |
| Type mismatch or invalid state banner on paste | Verify that captured source objects and target objects have compatible types and active keyforms; your current attribute filter and snapshot remain preserved for immediate retry. |
| Snapshot marked stale after edits or undo | Click **Refresh Snapshot** or recapture the source selection to sync with the latest model state. |

## Changelog

### 0.1.0

- Initial release with non-modal headless shape snapshot capture, 11-attribute selective filter, horizontal/vertical mirror paste, `[0.0, 1.0]` blend weight mixing, host paste-blend settings sync, 5 built-in presets + JSON custom preset persistence, and Command Palette quick actions.

## Support and license

- **Project website:** [https://turboism.dev](https://turboism.dev)
- **Publisher:** Turboism Contributors
- **License:** Project License
- **Plugin ID:** `dev.turboism.plugin.shape-paste-workbench`
