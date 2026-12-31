---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.modeling-guide
version: 0.1.1
kind: feature
status: preview
delivery: store-candidate
category: modeling
tags: guide, modeling, angle, constraint
turboismApi: "[0.70.17,)"
requiresCubism: true
interface: none
---

# Modeling Guide

> **Official Turboism plugin** · **Status: Preview**

Adds free angles to native Cubism modeling guides, persists per-model angles in plugin storage, and constrains object movement along guide directions from a modeling-view toolbar toggle.

| Detail | Value |
|---|---|
| Version | `0.1.1` |
| Plugin ID | `dev.turboism.plugin.modeling-guide` |
| Category | `modeling` |
| Tags | guide, modeling, angle, constraint |
| Requires Cubism | Yes |
| Interface | `none` |
| License | Project License |

## What it does

- Keeps native guide creation through the canvas right-click **Guide** submenu.
- Adds a per-guide editable Angle column to native Guide Settings, with runtime rendering and native snapping support.
- Persists guide angles per model through plugin storage, loading on project open and writing on guide create, delete, adjust and angle edits.
- Adds a direction-constraint toggle to the modeling-view tool strip. While enabled, drag deltas project onto the guide direction closest to the requested movement.
- Does not add a side panel tab or a main-toolbar icon button.

## Requirements and compatibility

- **SDK API range:** `[0.70.17,)`.
- **Cubism:** All reviewed Editor versions. Native guide hooks are exact reviewed selectors.
- **Interface mode:** `none`.
- **Plugin dependencies:** None declared.

<!-- compatibility:begin -->
**Cubism Editor version support (generated):** all reviewed versions (5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05; 21 exact versions).
Full feature set (reviewed versions): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
Full matrix: [compatibility matrix](../../compatibility/cubism/plugins.md)
<!-- compatibility:end -->

## Install and enable

This preview plugin is bundled with the Turboism installer and published through **Plugin Market**. Enable **Modeling Guide** in **Plugin Management** and restart Cubism Editor if prompted.

## How to use

1. Open a model and add guides from the canvas right-click **Guide** submenu as usual.
2. Open Guide Settings from the canvas right-click **Guide** submenu. Type a value in the **Angle (°)** column, or press and drag left or right in the cell to adjust the angle. Each guide row owns its own angle.
3. Toggle the direction-constraint button in the modeling-view tool strip at the top of the canvas to constrain dragged objects to the closest guide direction.
4. Guide angles persist per model and reload when the project opens.

## Capabilities

| Declared capability | User effect |
|---|---|
| `cubism.model.read` | Reads active model identity and native guides. |
| `cubism.model.write` | Applies runtime guide angles and the direction constraint. |
| `ui.view-context-menu.contribute` | Adds the direction-constraint toggle to the canvas-top control strip. |

## Permissions

| Permission | Scope | Why it is requested |
|---|---|---|
| `turboism.action.register` | `application` | Registers an explicit user action to reset modeling guide angles. |
| `turboism.event.subscribe` | `application` | Subscribes to history and document lifecycle events for guide persistence. |
| `turboism.cubism.project.read` | `application` | Reads the active document lifecycle so guide angles load with each project. |
| `turboism.cubism.model.read` | `application` | Reads active model identity and native guide snapshots. |
| `turboism.cubism.model.write` | `application` | Updates runtime guide angles and toggles the movement direction constraint. |
| `turboism.cubism.model.observe` | `application` | Observes native history commits to persist guide creates, deletes and adjustments. |
| `turboism.file.read` | `application` | Reads persisted per-model guide angles from plugin storage when a project opens. |
| `turboism.file.write` | `application` | Writes persisted per-model guide angles to plugin storage after guide changes. |
| `turboism.ui.toolbar.contribute` | `application` | Adds the direction constraint toggle to the canvas-top control strip. |
| `turboism.ui.toolbar.main.contribute` | `application` | Admits the shared view-context strip mount for the canvas-top control strip. |

## Privacy and data

### Network

Makes no network connections.

### Local data

Stores per-model guide angles under the plugin data storage root.

### Telemetry

No telemetry is sent by this plugin.

## Status and limitations

- Real-host validation on representative Cubism versions is pending.
- Angles use degrees in the half-open range `[0, 180)`. Editing the guide type still keeps the native type semantics.
- Native guide colors and memos remain owned by Cubism and are not changed by this plugin.

## Troubleshooting

- If the plugin reports that the native guide service is unavailable, verify that the Cubism version is in the reviewed release set and restart Cubism.
- If the direction-constraint button is missing, confirm the plugin is enabled and the active document is a modeling view.

## Changelog

### 0.1.1

- The plugin now packages only the digest helper and omits unused file operations.

### 0.1.0

- Added free-angle native modeling guides with an editable, drag-adjustable Angle column in native Guide Settings.
- Added per-model angle persistence and native guide snap support.
- Added a modeling-strip direction-constraint toggle.

## Support and license

Report issues at the Turboism repository issue tracker. Licensed under the Project License.
