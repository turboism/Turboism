---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.physics-editor-group-batch
version: 0.1.2
kind: feature
status: preview
delivery: store-candidate
category: modeling
tags: physics, editing
turboismApi: "[0.70.19,)"
requiresCubism: true
interface: swing
---

# Physics Group Batch Control

> **Official Turboism plugin** · **Status: Preview**

Adds a tri-state select-all checkbox to the Cubism Physics Settings group list header. Each group keeps the enabled flag Cubism already stores on it, so a reopened dialog shows the selection you left behind without the plugin remembering anything.

| Detail | Value |
|---|---|
| Version | `0.1.2` |
| Plugin ID | `dev.turboism.plugin.physics-editor-group-batch` |
| Category | `modeling` |
| Tags | physics, editing |
| Requires Cubism | Yes |
| Interface | `swing` |
| License | Project License |

## What it does

- **Table header select-all checkbox:** Contributes a native-styled tri-state checkbox to the header of Cubism's Physics calculation group table through `HostTableSurfaceService`.
- **Aggregate state reflection:** Shows checked when all groups are enabled, unchecked when all groups are disabled, and indeterminate when groups are mixed.
- **One-click bulk toggle:** Toggles all physics groups at once (enables all when disabled or mixed; disables all when every group is enabled).
- **Atomic host transactions:** Applies batch toggles through Cubism's verified Editor transaction path while preserving the selected table row.
- **Native selection handling:** Never writes group flags while a dialog opens, so the enabled state Cubism persists in the model is exactly what the reopened dialog shows.
- **Clean lifecycle teardown:** Unsubscribes table listeners and restores the native header renderer when disabled or hot-reloaded.

## Requirements and compatibility

- **SDK API range:** `[0.70.19,)`.
- **Cubism:** Requires Cubism. Turboism admits reviewed Editor builds `5.0.00` through `5.3.05`; this plugin activates only when `HostTableSurfaceService` is available.
- **Interface mode:** `swing`.
- **Plugin dependencies:** None declared.

<!-- compatibility:begin -->
**Cubism Editor version support (generated):** all reviewed versions (5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05; 21 exact versions).
Full feature set (reviewed versions): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
Full matrix: [compatibility matrix](../../compatibility/cubism/plugins.md)
<!-- compatibility:end -->

## Install and enable

1. Install this plugin through Turboism's official release packaging or **Plugin Management**.
2. Enable **Physics Group Batch Control** in **Plugin Management**.
3. Open **Modeling → Open Physics/Scene Blending Settings** in Cubism Editor.

## How to use

1. Open the Physics/Scene Blending Settings dialog for the active model.
2. Locate the tri-state select-all checkbox in the group table header.
3. Click the header checkbox to enable all groups (when none or some are enabled) or disable all groups (when all are enabled).
4. Toggle individual rows as needed; the header checkbox updates immediately to reflect the aggregate state.
5. Close and reopen the dialog to see the same selection: the enabled flag is model data the host saves and restores.

## Capabilities

No capabilities are declared in the plugin manifest.

## Permissions

| Permission | Scope | Why it is requested |
|---|---|---|
| `turboism.cubism.model.write` | `application` | Atomically enables or disables Physics Settings groups through the verified Editor transaction path. |

## Privacy and data

### Network

Makes no network connections.

### Local data

Keeps no state of its own. Group enabled flags are read from and written to the open model through Cubism's own transaction path, exactly as if you clicked each row checkbox by hand.

### Telemetry

No telemetry is sent by this plugin. Plugin lifecycle and failure records can appear in Turboism's session log and Cubism's host log with the plugin ID attached.

## Status and limitations

- **Status:** Preview.
- Requires an active `HostTableSurfaceService` on the Cubism host.
- Reflects the group enabled flags Cubism stores in the model; the plugin holds no separate selection and never rewrites those flags on its own.
- Does not alter physics simulation equations, pendulum settings, or motion sync parameters.

## Troubleshooting

| Symptom | What to check |
|---|---|
| Select-all checkbox is missing | Confirm the plugin is enabled before opening Physics Settings. Close and reopen the dialog if it was already open. |
| Clicking the header does nothing | Check that another modal dialog is not blocking edits and inspect the session log for transaction rollback messages. |
| Selection resets on reopen | The enabled flag is model data, so a reset means the edit was undone or never confirmed. Check the Undo history and whether the project was saved after confirming. |
| Header shows a dash | The indeterminate mark means some groups are enabled and others are disabled. Click once to enable all groups. |

## Changelog

### 0.1.2

- Repair localized READMEs and align Cubism compatibility documentation with the generated compatibility matrix.

### 0.1.1

- Stop rewriting the group selection when the dialog opens. Every group's enabled flag is native `CPhysicsSettingsSource` model data that the host already restores on reopen, so the removed in-memory retention only pushed a stale all-enabled baseline back into the model and made a reopened dialog show every group checked again.

### 0.1.0

- Initial standalone release split from `physics-editor`, built on the generic `HostTableSurfaceService` SDK contract.

## Support and license

- **Project website:** [https://turboism.dev](https://turboism.dev)
- **Publisher:** Turboism Contributors
- **License:** Project License
- **Plugin ID:** `dev.turboism.plugin.physics-editor-group-batch`
