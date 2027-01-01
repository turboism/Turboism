---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.parameter
version: 0.1.0
kind: feature
status: development
delivery: development-only
category: modeling
tags: parameter, binding, editing
turboismApi: "[0.70.20,)"
requiresCubism: true
interface: embedded
---

# Parameter Tools Plugin

> **Official Turboism plugin** · **Status: Development**

Provides parameter CSV import/export plus typed parameter-binding inversion and transfer workflows.

| Detail | Value |
|---|---|
| Version | `0.1.0` |
| Plugin ID | `dev.turboism.plugin.parameter` |
| Category | `modeling` |
| Tags | parameter, binding, editing |
| Requires Cubism | Yes |
| Interface | `embedded` |
| License | Project License |

## What it does

- Registers **Export Parameters CSV**, **Import Parameters CSV**, **Invert Bindings**, and **Transfer Bindings** actions in both the **Parameter Tools** menu and Command Palette.
- Exports Cubism's native 11-column parameter and parameter-group CSV (with standard or reusable `emptyGuid` template mode and version-gated `UTF-8` / `Shift_JIS` encoding) via mediated file handles.
- Imports Cubism's native 11-column parameter CSV in incremental or single-Undo-group replacement (`replaceExisting`) mode after a bounded preflight summary of parameter/group diff, conflicts, and affected bindings.
- Exposes typed binding inversion and transfer through the **Parameter Tools** menu; transfer is also available in parameter, deformer, and part context menus.

## Requirements and compatibility

- **SDK API range:** `[0.70.20,)`.
- **Cubism:** Requires an active supported Cubism model for parameter and binding workflows. `Shift_JIS` CSV encoding is offered only on Cubism `5.2.00` and newer; earlier versions use `UTF-8`.
- **Interface mode:** `embedded`.
- **Plugin dependencies:** None declared.

<!-- compatibility:begin -->
**Cubism Editor version support (generated):** all reviewed versions (5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05; 21 exact versions).
Full feature set (reviewed versions): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
Full matrix: [compatibility matrix](../../compatibility/cubism/plugins.md)
<!-- compatibility:end -->

## Install and enable

This is a **development-only** module, not a published store listing or release-delivery plugin. Load it through the repository's development runtime and enable it in **Plugin Management** when validating parameter import/export and binding integrations.

## How to use

1. Open an active Cubism model and invoke an action from **Parameter Tools** or the Command Palette.
2. Use **Export Parameters CSV** to pick an encoding (`UTF-8`, plus `Shift_JIS` on Cubism `5.2.00+`) and standard vs. reusable template (`emptyGuid`) mode, then choose the destination `.csv` file.
3. Use **Import Parameters CSV** to choose a `.csv` file, pick encoding and merge vs. single-Undo replace mode, review the preflight parameter/group/binding impact summary, and confirm to run Cubism's native CSV import.
4. Select supported parameter and object targets for binding inversion or transfer. Context-menu transfer requests source/destination and inversion confirmations.

## Capabilities

| Declared capability | User effect |
|---|---|
| `cubism.parameter.read` | Reads parameters, selection, and binding state. |
| `cubism.parameter.write` | Applies validated parameter values and binding changes. |
| `cubism.parameter.bindings.invert` | Inverts bindings through the typed model API. |
| `cubism.parameter.bindings.transfer` | Transfers bindings through a typed transfer plan. |
| `ui.context-menu.contribute` | Adds supported context-menu workflows. |
| `ui.dialog.contribute` | Presents CSV export/import options and preflight confirmation dialogs. |
| `ui.file-chooser.request` | Requests a CSV file for import. |
| `ui.status.notify` | Reports import/export results and fallbacks. |

## Permissions

| Permission | Scope | Why it is requested |
|---|---|---|
| `turboism.cubism.model.read` | `application` | Reads parameter snapshots, selection, and binding state. |
| `turboism.cubism.model.write` | `application` | Applies parameter values, native CSV imports, and confirmed binding changes. |
| `turboism.file.read` | `application` | Reads user-selected parameter CSV files through mediated file handles for preflight impact analysis and native import. |
| `turboism.file.write` | `application` | Writes native 11-column parameter CSV exports to user-selected files through mediated file handles. |
| `turboism.ui.dialog.contribute` | `application` | Presents CSV export/import options dialogs and preflight binding-impact confirmation dialogs. |
| `turboism.ui.file-chooser.request` | `application` | Chooses CSV files for import. |
| `turboism.ui.status.notify` | `application` | Reports import/export results and fallbacks. |
| `turboism.action.register` | `application` | Registers CSV and binding actions. |
| `turboism.ui.menu.contribute` | `application` | Adds Parameter Tools menu entries for CSV export/import and binding workflows. |
| `turboism.ui.context-menu.contribute` | `application` | Adds supported context-menu workflows. |

## Privacy and data

### Network

Makes no network connections.

### Local data

Reads and writes only user-selected `.csv` files mediated by Turboism's `UserFileAccessService` using opaque file handles (no raw filesystem paths are stored or exposed). Preview reads are bounded to 4 MiB and 10,000 rows. The plugin has no settings, cache, database, or other persistent storage.

### Telemetry

No telemetry is sent by this plugin.

The plugin logs lifecycle messages and safe failure diagnostics. Plugin lifecycle and failure records can also appear in Turboism's session log and host log with the plugin ID attached.

## Status and limitations

- **Status:** Development.
- Native 11-column CSV export and import require an active Cubism model plus `UserFileAccessService` and `EditorCommandService`; when unavailable, the plugin reports a warning without mutating the model.
- `Shift_JIS` encoding is offered only when the detected Cubism Editor version is `5.2.00` or newer; when the version cannot be determined, only `UTF-8` is offered.
- Preflight CSV preview is bounded to 4 MiB and 10,000 rows.
- Binding actions require unambiguous eligible selections; precondition failures can be reported as selection-related exceptions.

## Troubleshooting

| Symptom | What to check |
|---|---|
| Export or import says to open a model | Confirm an active supported Cubism model is open. |
| Export or import is unavailable | Confirm `UserFileAccessService` and `EditorCommandService` are active and file/dialog permissions are granted. |
| `Shift_JIS` option is not shown | `Shift_JIS` is only supported on Cubism Editor `5.2.00` and newer; earlier versions and unknown versions offer `UTF-8` only. |
| Import fails during preflight | Check that the file is a valid 11-column Cubism parameter CSV within the 4 MiB / 10,000-row preview limit and matches the selected encoding. |
| Transfer does nothing | Confirm source, distinct destination, and eligible ArtMesh or deformer targets; a context-menu confirmation may have been cancelled. |

## Changelog

### 0.1.0

- Initial release.

## Support and license

- **Project website:** [https://turboism.dev](https://turboism.dev)
- **Publisher:** Turboism Contributors
- **License:** Project License
- **Plugin ID:** `dev.turboism.plugin.parameter`
