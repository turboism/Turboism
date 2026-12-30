---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.psd-clip-mask-import
version: 0.68.10
kind: feature
status: preview
delivery: store-candidate
category: workflow
tags: psd, import, clip-mask
turboismApi: "[0.70.19,)"
requiresCubism: true
interface: embedded
---

# PSD Clip Mask Import Plugin

> **Official Turboism plugin** · **Status: Preview**

Imports ordered PSD clipping relationships into ArtMesh clip-mask assignments after an explicit preview and overwrite confirmation.

| Detail | Value |
|---|---|
| Version | `0.68.10` |
| Plugin ID | `dev.turboism.plugin.psd-clip-mask-import` |
| Category | `workflow` |
| Tags | psd, import, clip-mask |
| Requires Cubism | Yes |
| Interface | `embedded` |
| License | Project License |

## What it does

- Adds a **PSD Clip Mask Import** section with an **Import Clip Masks from PSD** button to the Turboism panel.
- Reads ordered clipping relationships from the active Cubism model's PSD document and resolves the involved ArtMeshes against the active model.
- Previews each proposed target, ordered source ArtMeshes, PSD `documentId/layerId` references, overwrite conflicts, and skipped relationships before any change.
- Applies confirmed changes as one conditional clip-mask replacement batch; the SDK host contract provides all-or-nothing application and one Undo/Redo step.

## Requirements and compatibility

- **SDK API range:** `[0.70.19,)`.
- **Cubism:** Requires the active-model PSD relationship, clip-mask read, ordered replacement, transaction/Undo, embedded-panel, dialog, and status-notification services exposed by a supported exact Cubism version.
- **Interface mode:** `embedded`.
- **Plugin dependencies:** None declared.

<!-- compatibility:begin -->
**Cubism Editor version support (generated):** all reviewed versions (5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05; 21 exact versions).
Full feature set (reviewed versions): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
Full matrix: [compatibility matrix](../../compatibility/cubism/plugins.md)
<!-- compatibility:end -->

## Install and enable

This plugin is bundled with Turboism and is available through **Plugin Market**. Install a Full package or the market build, then enable it through **Plugin Management**. Its action and panel section are registered in the runtime disposable scope, and writes remain unavailable unless the active exact-version host exposes every required reviewed service.

## How to use

1. Open the target model.
2. In the Turboism panel, open **PSD Clip Mask Import** and select **Import Clip Masks from PSD**.
3. Expand a PSD and select individual relationships. The file checkbox selects or clears all its rows.
4. Select **Confirm import** to apply the selection. Close the window to cancel.
5. Use Cubism Undo/Redo to reverse or restore the single confirmed batch.

### External files and MCP

Add up to 16 standard 8-bit PSDs. Each file can contain up to 1 GiB (1,073,741,824 bytes).
The runtime reads layer metadata and skips pixel data. Update the runtime and plugins together.
The importer matches layer paths within a model PSD with the same filename.
It also checks unique layer names. Without a matching filename, it can use unique ArtMesh names.
Clear the corresponding model PSD when its external copy should supply the relationships.
The importer skips targets that multiple selected documents claim. Keep only one document's rows for each shared target.
The list loads small thumbnails for visible rows with a single matching model ArtMesh on either side.
The thumbnails show current model textures. External PSDs supply relationships only.
It leaves model textures unchanged.

Call `turboism.authoring.masks.import_psd` with `{"dryRun":true}` to list model PSD IDs and filenames in `availablePsdDocuments`.
Pass `psdDocumentIds` for model sources or `grantIds` for external files. You can combine both lists.
Omit both lists to import all model PSDs. Each external file requires a separate session READ grant for the PSD extension.
Each call consumes those grants, including previews. Request fresh grants before applying changes.

## Capabilities

| Declared capability | User effect |
|---|---|
| `cubism.psd.layer-relationship.read` | Reads ordered PSD clipping relationships from the active document. |
| `cubism.clipmask.read` | Reads current ArtMesh clip-mask lists and inversion state for planning and conflicts. |
| `ui.dialog.contribute` | Shows the preview and overwrite-confirmation dialog. |
| `ui.status.notify` | Reports imported, skipped, no-write, and safe-failure outcomes. |
| `cubism.clipmask.replace-ordered-sources` | Replaces confirmed ArtMesh clip-mask source lists in their planned order. |
| `cubism.transaction.real-write-undo` | Applies the confirmed batch through Cubism's real write/Undo path. |
| `ui.embedded-panel.contribute` | Adds the import section to the Turboism panel. |

## Permissions

| Permission | Scope | Why it is requested |
|---|---|---|
| `turboism.ui.file-chooser.request` | `application` | Lets users select external PSDs. |
| `turboism.file.read` | `application` | Reads layer metadata from those files. |
| `turboism.cubism.model.read` | `application` | Reads ordered PSD layer relationships and resolves them against existing model Drawable identities. |
| `turboism.cubism.model.write` | `application` | Commits confirmed clip-mask assignments atomically through one conditional model batch. |
| `turboism.action.register` | `application` | Registers the PSD clip-mask import action. |
| `turboism.ui.panel.contribute` | `application` | Contributes the PSD clip-mask import button to the Turboism UI. |
| `turboism.ui.dialog.contribute` | `application` | Shows the import preview dialog that lists targets, ordered masks, conflicts, and skips before any write. |
| `turboism.ui.status.notify` | `application` | Reports imported, skipped, failure, and fail-closed diagnostic counts. |

## Privacy and data

### Network

Makes no network connections.

### Local data

Does not request filesystem or plugin-storage access and does not persist plugin data. It reads active-document PSD relationship metadata, ArtMesh IDs, current ordered clip-mask lists, and inversion state. It writes only explicitly confirmed ArtMesh clip-mask assignments through one conditional batch. The preview displays ArtMesh IDs and PSD source references; cancellation performs zero writes.

### Telemetry

No telemetry is sent by this module.

Lifecycle and safe-failure records can appear in Turboism's session log and Cubism's host log with the plugin ID attached. User-visible failure notifications use localized safe messages rather than host exception details.

## Status and limitations

- **Status:** Preview release plugin.
- This imports clipping relationships only; it does not import PSD image files or textures, create ArtMeshes, repair layer bindings, expand the canvas, or provide general PSD reimport.
- Confirmation is required for every replacement. A current nonempty list or inverted state is shown as an overwrite conflict; replacement sets the planned result to non-inverted.
- Relationships with unresolved targets, missing base/mask ArtMeshes, no usable masks, self-only masks, duplicate identities, cross-document ambiguity, or an already matching desired state are skipped or fail closed rather than written.
- Before commit, the module reacquires the model and verifies that document/model identity and the generated plan still match the preview. Changes between preview and confirmation produce zero writes.
- The host must supply the declared Cubism/UI services; the module is not usable outside Cubism.

## Troubleshooting

| Symptom | What to check |
|---|---|
| Import section or button is missing | Confirm the plugin is enabled and the embedded-panel/action services are available for the active supported Cubism version. |
| Preview has only skipped rows | Confirm the active PSD clipping bases, masks, and targets all resolve to unique ArtMeshes in the active model. |
| Confirmation makes no change | Review the preview for already-matching rows, cancellation, ambiguity, or a document/model/plan change that caused a safe failure. |
| Import fails safely | Check the localized status summary and the plugin log; confirm the required PSD, clip-mask, dialog, write/Undo, and status services are present. |

## Changelog

### 0.68.10

- Rebuilt against updated shared PSD UV alpha coverage utilities.
- Reorganize plugin internals into `model/`, `service/`, and `ui/` sub-packages and decouple import execution from UI dialogs.

### 0.68.9

- Name the Plugin Market delivery in the install-and-enable section alongside the bundled installer.

### 0.68.8

- Repair localized READMEs and align Cubism compatibility documentation with the generated compatibility matrix.

### 0.68.7

- Wrap drawable resolution and clip-mask planning snapshots in `CubismModel.openReadScope()` during source selection and revalidation.

### 0.68.6

- Enforce Spotless formatting on shared PSD helper sources and plugin metadata.

### 0.68.5

- Align the clipping relationship label and the import counts with opposite edges of the list. Remove the separator dot.

### 0.68.4

- Import clipping masks from multiple PSD files in one operation.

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
- **Plugin ID:** `dev.turboism.plugin.psd-clip-mask-import`
