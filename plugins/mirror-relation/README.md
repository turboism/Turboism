---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.mirror-relation
version: 0.70.18
kind: feature
status: preview
delivery: store-candidate
category: modeling
tags: mirror, symmetry, deformer, artmesh, parts-tree
turboismApi: "[0.70.19,)"
requiresCubism: true
interface: swing
---

# Mirror Relation

> **Official Turboism plugin** · **Status: Preview**

Glue-inspired bidirectional Mirror Relations for ArtMeshes, Warp Deformers, and Rotation Deformers with real-time sync, topology verification, configurable parameter mapping, and Parts tree custom nodes.

| Detail | Value |
|---|---|
| Version | `0.70.18` |
| Plugin ID | `dev.turboism.plugin.mirror-relation` |
| Category | `modeling` |
| Tags | mirror, symmetry, deformer, artmesh, parts-tree |
| Requires Cubism | Yes |
| Interface | `swing` |
| License | Project License |

## What it does

Mirror Relation links two same-kind Cubism objects (two ArtMeshes, two Warp Deformers, or two Rotation Deformers) into a bidirectional, near-real-time mirror pair. Editing either side mirrors geometry, parameter bindings, opacity, draw order, and BlendShape deformations onto the partner inside a single native Cubism Undo step. Each relation also appears as a synthetic custom object inside the Cubism Parts palette tree without modifying native `.cmo3` object graphs.

## Requirements and compatibility

Requires Turboism 0.70.7 or later and an open Cubism model.

<!-- compatibility:begin -->
**Cubism Editor version support (generated):** all reviewed versions (5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05; 21 exact versions).
Full feature set (reviewed versions): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
Full matrix: [compatibility matrix](../../compatibility/cubism/plugins.md)
<!-- compatibility:end -->

## Install and enable

Mirror Relation ships bundled in standard Turboism release packages and is also available from the official Plugin Marketplace. Enable it in **Turboism -> Plugin Management** (or select it in the installer).

## How to use

1. **Duplicate and link (Entry 1):** Select one ArtMesh, Warp Deformer, or Rotation Deformer and choose **Duplicate Mirrored & Create Mirror Relation...** from the Parts, Deformer, or Workspace context menu. Configure mirror axis, control-point position inversion (uncheck for same-side eyeball movement), parameter mapping, value inversion, and Parts tree placement, then confirm.
2. **Link two existing objects (Entry 2):** Select two objects of the same kind and choose **Create Mirror Relation...**. The dialog defaults to the pair's midpoint axis and nearest owning Part, and validates strict 1:1 vertex-edge topological correspondence before enabling confirmation.
3. **Live editing:** Edit either side normally to observe immediate mirrored (or same-direction) deformation on the partner. Single Undo (`Ctrl+Z`) reverts both sides together. Simultaneous edits on both sides are blocked and reverted with a warning dialog.
4. **Inspector & Parts tree management:** Select the synthetic Mirror Relation node in the Parts tree to edit settings directly in Cubism's native Inspector palette, pause/resume sync, switch mirrored vs. same-position mode, trigger one-shot sync, select both sides, reparent by drag-and-drop, or unbind. Unbinding removes only relation metadata and leaves both native objects completely independent.

## Capabilities

- `ui.context-menu.contribute`
- `ui.dialog.contribute`
- `ui.status.notify`
- `cubism.model.read`
- `cubism.model.write`
- `cubism.model.observe`
- `file.read`
- `file.write`

## Permissions

- `turboism.action.register`: Register mirror relation creation, configuration, and unbind actions.
- `turboism.ui.context-menu.contribute`: Add Mirror Relation entry points to Parts, Deformer, and Workspace object context menus.
- `turboism.ui.panel.contribute`: Register synthetic Mirror Relation custom objects inside the Cubism Parts tree.
- `turboism.ui.dialog.contribute`: Open the Mirror Relation configuration and simultaneous-edit conflict dialogs.
- `turboism.ui.status.notify`: Report creation, synchronization, and unbind status feedback.
- `turboism.cubism.model.read`: Read object geometry, topology, Parts hierarchy, and bound parameters.
- `turboism.cubism.model.write`: Create mirrored duplicates, create counterpart parameters, and apply real-time mirror synchronization inside native undo.
- `turboism.cubism.model.observe`: Restore persisted Mirror Relations on model open and clean up on model close.
- `turboism.event.subscribe`: Subscribe to project-document lifecycle events for event-driven Mirror Relation loading on open, switch, and close.
- `turboism.cubism.project.read`: Receive project-document lifecycle event states that identify the active document.
- `turboism.file.read`: Load persisted per-model Mirror Relation configurations from plugin storage.
- `turboism.file.write`: Persist per-model Mirror Relation configurations atomically in plugin storage.
- `turboism.cubism.archive.read`: Read embedded `turboism/mirror-relation.json` entries from project archives when present.
- `turboism.cubism.archive.write`: Write or remove `turboism/mirror-relation.json` entries in project archives according to Turboism settings.

## Privacy and data

Mirror Relation stores per-model relation definitions locally inside the plugin's sandboxed data directory, and optionally embeds or removes `turboism/mirror-relation.json` inside project archives when enabled in Turboism Settings. No model data or telemetry leaves the local machine, and native `.cmo3` `main_xml` data remains untouched.

## Status and limitations

This plugin ships in preview as both a bundled release plugin and an official Plugin Marketplace entry. Linking two existing ArtMeshes requires strict 1:1 vertex, edge, and triangle isomorphism. Editing both endpoints simultaneously is intentionally blocked while a relation is active.

## Troubleshooting

- **Confirm button is disabled in Link dialog:** The two selected objects do not have 1:1 point-line topological correspondence across the chosen mirror axis. Check vertex/edge/grid counts or switch mirror axis and click **Recheck Topology**.
- **Conflict dialog appears during editing:** Both mirrored endpoints were selected or mutated at the same time. Select only one endpoint before editing, pause sync via the Parts tree eye icon, or unbind the relation.

## Changelog


### 0.70.18

- Reorganize plugin internals into `domain/`, `service/`, and `ui/` sub-packages and split `MirrorRelationPlugin` into cohesive collaborators.
### 0.70.17

- Migrate editor startup and model lifecycle hooks to typed `EventBus` subscriptions (`EditorStartupEvent.On`, `ProjectDocumentLifecycleEvent`).
- Repair localized READMEs and align Cubism compatibility documentation with the generated compatibility matrix.

### 0.70.16

- Migrate remaining lifecycle listeners off global AWT hooks onto typed SDK lifecycle events.

### 0.70.15

- Republish the plugin archive for Turboism 0.70.18.

### 0.70.14

- Persist the last selected mirror axis in real time across dialogs and Inspector edits, load it with persisted relations, and prioritize midpoint axes when the last axis is incompatible.

### 0.70.13

- Run 1:1 topology verification before opening the Create Mirror Relation dialog and show an immediate error dialog when objects are incompatible.

### 0.70.12

- Prevent duplicate or overlapping Mirror Relations on already-linked objects and auto-deduplicate previously saved duplicate pairs on load.

### 0.70.11

- Persist Mirror Relations only when saving the Cubism model, and isolate persisted relations per project file so template-derived projects never collide.

### 0.70.10

- Replace polling-based model watching with event-driven loading via `ProjectDocumentLifecycleEvent`.

### 0.70.9

- Fix cold-restart relation restoration, suppress false conflict dialogs when binding parameter keys, and remember the last selected mirror axis.

### 0.70.8

- Restore saved mirror relations with the persistent model GUID.

### 0.70.7

- Initial release of Mirror Relation for ArtMeshes, Warp Deformers, and Rotation Deformers with Parts tree custom object registration, native Inspector palette view, point-line topology validation, configurable mirror/same-position control-point sync, parameter mapping dialog, near-real-time sync, unified Undo, simultaneous-edit conflict blocking, and clean unbinding.

## Support and license

Distributed under the Turboism Project License. Report issues through the Turboism issue tracker.
