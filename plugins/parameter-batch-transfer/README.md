---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.parameter-batch-transfer
version: 0.68.12
kind: feature
status: preview
delivery: store-candidate
category: modeling
tags: parameter, batch-edit, transfer
turboismApi: "[0.70.19,)"
requiresCubism: true
interface: swing
---

# Parameter Batch Transfer

> **Official Turboism plugin** · **Status: Preview**

Transfers parameter bindings from one selected ArtMesh or Deformer to multiple target parameters.

| Detail | Value |
|---|---|
| Version | `0.68.12` |
| Plugin ID | `dev.turboism.plugin.parameter-batch-transfer` |
| Category | `modeling` |
| Tags | parameter, batch-edit, transfer |
| Requires Cubism | Yes |
| Interface | `swing` |
| License | Project License |

## What it does

- Adds batch-transfer entries to Deformer, Part, and canvas context menus.
- Builds a modal target-selection session from one selected ArtMesh, Warp Deformer, or Rotation Deformer.
- Applies confirmed transfers with optional inversion and reports each outcome.

## Requirements and compatibility

- **SDK API range:** `[0.70.19,)`.
- **Cubism:** Requires Cubism. Turboism currently admits exact reviewed Editor artifacts listed in the compatibility block below; this plugin exposes each host-facing feature only when its declared services and capabilities are available.
- **Interface mode:** `swing`.
- **Plugin dependencies:** None declared.

<!-- compatibility:begin -->
**Cubism Editor version support (generated):** all reviewed versions (5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05; 21 exact versions).
Full feature set (reviewed versions): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
Full matrix: [compatibility matrix](../../compatibility/cubism/plugins.md)
<!-- compatibility:end -->

## Install and enable

This official plugin is bundled with Turboism and is available through **Plugin Market**. Enable, disable or uninstall the installed plugin in **Plugin Management**.

## How to use

1. Select exactly one supported ArtMesh or Deformer that already has parameter bindings.
2. Open its context menu and choose the batch-transfer command.
3. Select destination parameters, choose inversion where needed, and confirm the dialog to apply the transfers.

## Capabilities

| Declared capability | User effect |
|---|---|
| `cubism.parameter.read` | Reads source bindings and available target parameters. |
| `cubism.parameter.write` | Writes confirmed binding changes. |
| `cubism.parameter.bindings.transfer` | Executes typed binding transfers with optional inversion. |
| `ui.context-menu.contribute` | Adds the batch-transfer launcher to supported contexts. |
| `ui.status.notify` | Reports precondition and transfer outcomes. |

## Permissions

| Permission | Scope | Why it is requested |
|---|---|---|
| `turboism.cubism.model.read` | `application` | Read the selected object's parameter bindings and the model parameter list for the transfer session. |
| `turboism.cubism.model.write` | `application` | Apply confirmed parameter-binding transfers through the typed Editor authoring API. |
| `turboism.action.register` | `application` | Register the batch-transfer open action behind the context-menu entries. |
| `turboism.ui.context-menu.contribute` | `application` | Expose the batch-transfer entry in Deformer tab, Part tab, and canvas context menus. |
| `turboism.ui.status.notify` | `application` | Notify transfer results and precondition skips. |

## Privacy and data

### Network

Makes no network connections.

### Local data

Does not persist plugin data. It reads the selected object's binding state and writes confirmed target bindings.

### Telemetry

No telemetry is sent by this plugin.

Plugin lifecycle and failure records can appear in Turboism's session log and Cubism's host log with the plugin ID attached.

## Status and limitations

- **Status:** Preview.
- Requires exactly one supported source object and at least one existing source binding.
- Confirmed target rows are transferred individually; the plugin does not claim one combined undo group.
- The modal Swing dialog is unavailable in a headless JVM.

## Troubleshooting

| Symptom | What to check |
|---|---|
| Context command is missing | Select one supported object in the Deformer, Part, or canvas context. |
| Dialog has no source bindings | Choose an object with existing parameter bindings. |
| A transfer is skipped | Check destination validity, selection state, and the status notification for the rejected row. |

## Changelog

### 0.68.12

- Add an **Auto-match mirror (L/R)** button in the transfer dialog and expand similar-change matching to support prefix, suffix, delimiter, CJK-adjacent, and CamelCase L/R symmetry pairs.

### 0.68.11

- Refresh the install-and-enable section so it states the current bundled and Plugin Market delivery.

### 0.68.10

- Repair localized READMEs and align Cubism compatibility documentation with the generated compatibility matrix.

### 0.68.9

- Wrap transfer session preparation reads in `CubismModel.openReadScope()` to avoid repeated model collection scans.
- Parent the batch-transfer modal dialog to the active Cubism Editor window via `TurboismWindowFactory.editorOwner()`.

### 0.68.8

- Republish the plugin archive for Turboism 0.70.18.

### 0.68.7

- Order transfer rows and target parameters by the Parameter palette tree.

### 0.68.6

- Order transfer rows and target parameters by the model parameter order, matching the parameter palette.

### 0.68.5

- Support multi-object selection, owner scope filtering, and progress feedback during batch parameter transfer (`#505`).

### 0.68.4

- Add native-style similar parameter auto-replace confirmation, align dialog layout, guard duplicate-name pairing, and coalesce batch transfer into a single undo transaction.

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
- **Plugin ID:** `dev.turboism.plugin.parameter-batch-transfer`
