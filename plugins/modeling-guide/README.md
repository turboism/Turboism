---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.modeling-guide
version: 0.1.0
kind: feature
status: development
delivery: development-only
category: modeling
tags: guide, modeling, angle, constraint
turboismApi: "[0.70.17,)"
requiresCubism: true
interface: embedded
---

# Modeling Guide

> **Official Turboism plugin** · **Status: Development**

Adds free angles to native Cubism modeling guides, persists per-model angles in plugin storage, and constrains object movement along guide directions from a main-toolbar toggle.

| Detail | Value |
|---|---|
| Version | `0.1.0` |
| Plugin ID | `dev.turboism.plugin.modeling-guide` |
| Category | `modeling` |
| Tags | guide, modeling, angle, constraint |
| Requires Cubism | Yes |
| Interface | `embedded` |
| License | Project License |

## What it does

- Keeps native guide creation through the canvas right-click **Guide** submenu.
- Adds an absolute line angle to each native guide, with runtime rendering, native snapping and canvas rotation handle support.
- Persists guide angles per model through plugin storage, loading on project open and writing on guide create, delete, adjust and angle edits.
- Adds a main-toolbar toggle for the movement direction constraint. While enabled, drag deltas project onto the guide direction closest to the requested movement.

## Requirements and compatibility

- **SDK API range:** `[0.70.17,)`.
- **Cubism:** All reviewed Editor versions. Native guide hooks are exact reviewed selectors.
- **Interface mode:** `embedded`.
- **Plugin dependencies:** None declared.

<!-- compatibility:begin -->
**Cubism Editor version support (generated):** all reviewed versions (5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05; 21 exact versions).
Full feature set (reviewed versions): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
Full matrix: [compatibility matrix](../../compatibility/cubism/plugins.md)
<!-- compatibility:end -->

## Install and enable

Enable **Modeling Guide** in **Plugin Management** and restart Cubism Editor if prompted. This development-only plugin is built from the repository module.

## How to use

1. Open a model and add guides from the canvas right-click **Guide** submenu as usual.
2. Edit a guide angle in the **Guide Angles** panel, or select a guide in Guide Settings and drag its diamond handle on the canvas.
3. Toggle **Direction Constraint** on the main toolbar to constrain dragged objects to the closest guide direction.
4. Guide angles persist per model and reload when the project opens.

## Capabilities

| Declared capability | User effect |
|---|---|
| `cubism.model.read` | Reads active model identity and native guides. |
| `cubism.model.write` | Applies runtime guide angles and the direction constraint. |
| `ui.embedded-panel.contribute` | Adds the Guide Angles panel. |

## Permissions

| Permission | Scope | Why it is requested |
|---|---|---|
| `turboism.action.register` | `application` | Registers angle apply and constraint toggle actions. |
| `turboism.event.subscribe` | `application` | Subscribes to history and document lifecycle events. |
| `turboism.cubism.project.read` | `application` | Reads active document lifecycle to load angles with projects. |
| `turboism.cubism.model.read` | `application` | Reads active model identity and guide snapshots. |
| `turboism.cubism.model.write` | `application` | Sets guide angles and toggles direction constraint. |
| `turboism.cubism.model.observe` | `application` | Observes native history commits for persistence. |
| `turboism.ui.toolbar.main.contribute` | `application` | Adds the direction constraint toggle to the main toolbar. |
| `turboism.ui.panel.contribute` | `application` | Adds the Guide Angles panel. |

## Privacy and data

### Network

Makes no network connections.

### Local data

Stores per-model guide angles under the plugin data storage root.

### Telemetry

No telemetry is sent by this plugin.

## Status and limitations

- Real-host validation on representative Cubism versions is pending.
- Native guide colors and memos remain owned by Cubism and are not changed by this plugin.

## Troubleshooting

- If the plugin reports that the native guide service is unavailable, verify that the Cubism version is in the reviewed release set and restart Cubism.
- If an angle input is rejected, enter a finite numeric value in degrees.

## Changelog

### 0.1.0

- Added free-angle native modeling guides with canvas rotation handle and panel angle input.
- Added per-model angle persistence and native guide snap support.
- Added main-toolbar direction constraint toggle.

## Support and license

Report issues at the Turboism repository issue tracker. Licensed under the Project License.
