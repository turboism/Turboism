---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.mesh-edit-mirror-axis-enhance
version: 0.68.7
kind: feature
status: preview
delivery: store-candidate
category: modeling
tags: mesh, artmesh, editing
turboismApi: "[0.70.4,)"
requiresCubism: true
interface: embedded
---

# Mesh Edit Mirror Axis Enhance

> **Official Turboism plugin** · **Status: Preview**

Inspects mesh and deformer state and adds a bounded mirror-axis angle control to supported mesh-edit UI.

| Detail | Value |
|---|---|
| Version | `0.68.7` |
| Plugin ID | `dev.turboism.plugin.mesh` |
| Category | `modeling` |
| Tags | mesh, artmesh, editing |
| Requires Cubism | Yes |
| Interface | `embedded` |
| License | Project License |

## What it does

- Registers an Inspect Meshes action that reports mesh, deformer, and context counts.
- Contributes a mirror-axis angle control from -180° to 180° with 0.1° steps and reset support.
- Uses verified typed services for both inspection and angle changes.

## Requirements and compatibility

- **SDK API range:** `[0.70.4,)`.
- **Cubism:** Requires Cubism. Turboism currently admits exact reviewed Editor artifacts listed in the compatibility block below; this plugin exposes each host-facing feature only when its declared services and capabilities are available.
- **Interface mode:** `embedded`.
- **Plugin dependencies:** None declared.

<!-- compatibility:begin -->
**Cubism Editor version support (generated):** all reviewed versions (5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05; 21 exact versions).
Full feature set (reviewed versions): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
Full matrix: [compatibility matrix](../../compatibility/cubism/plugins.md)
<!-- compatibility:end -->

## Install and enable

This official plugin is bundled with Turboism and is available through **Plugin Market**. Enable, disable or uninstall the installed plugin in **Plugin Management**.

## How to use

1. Run **Inspect Meshes** from its contributed action surface to report the current mesh/deformer context.
2. Enter Cubism's supported mesh-edit mode and locate the mirror-axis angle control.
3. Adjust the angle or use reset; the control changes the current mesh-edit tool angle, not stored plugin settings.

## Capabilities

| Declared capability | User effect |
|---|---|
| `cubism.mesh.read` | Reads mesh snapshots for inspection. |
| `cubism.deformer.read` | Reads deformer snapshots for inspection. |
| `cubism.mesh.mirror-axis-angle` | Reads and writes the current mirror-axis tool angle. |
| `ui.mesh-edit.mirror-axis-angle` | Contributes the bounded control to supported mesh-edit UI. |
| `ui.context-source.read` | Reads the typed action context used by inspection. |
| `ui.status.notify` | Reports inspection and fallback outcomes. |

## Permissions

| Permission | Scope | Why it is requested |
|---|---|---|
| `turboism.cubism.model.read` | `application` | Read mesh and deformer snapshots for the inspector. |
| `turboism.ui.context-source.read` | `application` | Read typed context source for inspect context. |
| `turboism.ui.status.notify` | `application` | Notify inspect results and empty fallback. |
| `turboism.action.register` | `application` | Register the mesh inspect action. |
| `turboism.cubism.model.write` | `application` | Changes the current mesh mirror-axis tool angle. |
| `turboism.ui.panel.contribute` | `application` | Contributes the mirror-axis angle control to Cubism's mesh editor. |
| `turboism.event.subscribe` | `application` | Subscribes to project-document lifecycle and archive-settings change events. |
| `turboism.cubism.project.read` | `application` | Identifies the active project document when restoring or migrating per-model mirror-axis angles. |
| `turboism.file.read` | `application` | Loads persisted per-model mirror-axis angles from plugin storage. |
| `turboism.file.write` | `application` | Persists per-model mirror-axis angles atomically in plugin storage. |
| `turboism.cubism.archive.read` | `application` | Reads embedded `turboism/mirror-axis.json` entries from project archives when present. |
| `turboism.cubism.archive.write` | `application` | Writes or removes `turboism/mirror-axis.json` entries in project archives according to Turboism settings. |

## Privacy and data

### Network

Makes no network connections.

### Local data

Stores per-model mirror-axis angle settings locally in the plugin's sandboxed data directory, and optionally embeds or removes `turboism/mirror-axis.json` inside project archives when enabled in Turboism Settings. Inspection reads model/context snapshots.

### Telemetry

No telemetry is sent by this plugin.

Plugin lifecycle and failure records can appear in Turboism's session log and Cubism's host log with the plugin ID attached.

## Status and limitations

- **Status:** Preview.
- Requires reviewed mesh, deformer, context-source, mirror-axis, and mesh-edit UI services.
- Inspection is read-only. The mirror-axis control is omitted when its exact host integration is unavailable.

## Troubleshooting

| Symptom | What to check |
|---|---|
| Mirror control is missing | Confirm the plugin is enabled, mesh-edit mode is active, and the host exposes the reviewed mirror-axis UI service. |
| Inspection reports no objects | Open a model containing meshes or deformers and ensure the relevant editor context is active. |
| Angle change is rejected | Check the supported -180° to 180° range and inspect the plugin log for host-service availability. |

## Changelog

### 0.68.7

- Bump patch version for repackaged plugin artifacts aligned with the current SDK release.

### 0.68.6

- Refresh the install-and-enable section so it states the current bundled and Plugin Market delivery.

### 0.68.5

- Repair localized READMEs and align Cubism compatibility documentation with the generated compatibility matrix.

### 0.68.4

- Expand full-feature Cubism compatibility declarations to include reviewed versions 5.0.00 through 5.1.03.

### 0.68.3

- Update the Cubism 5.3.05 compatibility declaration.

### 0.68.0

- Align README metadata with the plugin descriptor.

### 0.1.0

- Initial release.

## Support and license

- **Project website:** [https://turboism.dev](https://turboism.dev)
- **Publisher:** Turboism Contributors
- **License:** Project License
- **Plugin ID:** `dev.turboism.plugin.mesh`
