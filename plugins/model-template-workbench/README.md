---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.model-template-workbench
version: 0.1.0
kind: feature
status: development
delivery: development-only
category: modeling
tags: template, rigging, artmesh, mapping, workflow
turboismApi: "[0.70.20,)"
requiresCubism: true
interface: swing
---

# Model Template Workbench

> **Official Turboism plugin** · **Status: Development**

Event-driven non-modal workbench for browsing Cubism model templates, managing local templates, dry-run ArtMesh mapping inspection, merge configuration, and Cubism 5.0 `.cmo3` fallback.

| Detail | Value |
|---|---|
| Version | `0.1.0` |
| Plugin ID | `dev.turboism.plugin.model-template-workbench` |
| Category | `modeling` |
| Tags | template, rigging, artmesh, mapping, workflow |
| Requires Cubism | Yes |
| Interface | `swing` |
| License | Project License |

## What it does

- **Template Catalog Browsing:** Lists `LOCAL` and `OFFICIAL` Cubism model templates via `ModelTemplateService.list()`, with scope filtering, keyword search across name/ID/author/description, and attachment counts.
- **Template Library Management:** Create local templates from the active model (`create`), import `.cmo3` files via `UserFileAccessService` (`importTemplate`), and delete `LOCAL` templates with confirmation while automatically protecting read-only `OFFICIAL` templates.
- **Dry-Run ArtMesh Mapping Preview:** Runs side-effect-free `preview(PreviewRequest)` to inspect template/target ArtMesh pairings, filter by All / Matched / Unmatched, reassign or clear mappings inline, toggle `replaceAutoMappings`, or reset to native auto-matches.
- **Merge Strategy Configuration:** Configures `IdMergeMode` (`OVERWRITE` / `ADD`) and all six fine-grained `MergeOptions` rules (`physicsNameMergeMode`, `motionSyncNameMergeMode`, and label-color rules for parameter groups, parts, deformers, and ArtMeshes) with one-click reset to host defaults.
- **Cubism 5.0 Compatibility Fallback:** On Cubism 5.0.x, clearly explains the 5.1+ feature boundary and lets artists apply user-authorized `.cmo3` template files directly via `EditorFileCommand.MODELING_TEMPLATE` with single-step Undo.
- **Event-Driven Synchronization:** Subscribes to `ModelTemplateLifecycleEvent.After`, `ProjectDocumentLifecycleEvent.After`, `ModelObjectLifecycleEvent.After`, and `HistoryLifecycleEvent.After` with zero timers or polling loops.

## Requirements and compatibility

- **SDK API range:** `[0.70.20,)`.
- **Cubism:** Requires Cubism. Uses only public `dev.turboism.sdk` contracts (`ModelTemplateService`, `EditorCommandService`, `UserFileAccessService`) with zero new hardcoded host symbols (see the auto-generated compatibility block below).
- **Interface mode:** `swing`.
- **Plugin dependencies:** None declared.

<!-- compatibility:begin -->
**Cubism Editor version support (generated):** all reviewed versions (5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05; 21 exact versions).
Full feature set (reviewed versions): 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
Full matrix: [compatibility matrix](../../compatibility/cubism/plugins.md)
<!-- compatibility:end -->

## Install and enable

This is a **development-only** source-repository plugin. It is not currently distributed in standard Turboism release packages or the official Plugin Marketplace. Build and load it from this repository's development runtime, then enable **Model Template Workbench** in **Turboism -> Plugin Management**.

## How to use

1. Open a model document in Cubism Editor.
2. Open **Turboism -> Model Template Workbench...** (or trigger `Model Template Workbench` from Command Palette).
3. On Cubism 5.1+, filter templates on the left, review or adjust ArtMesh mappings on the right, configure `IdMergeMode` and `MergeOptions`, and click **Apply Template (Single Undo)**.
4. On Cubism 5.0.x, click **Select .cmo3 File and Apply...** to apply a `.cmo3` template file directly with single-step Undo.

## Capabilities

- `cubism.editor-commands.execute`

## Permissions

| Permission | Scope | Why it is requested |
|---|---|---|
| `turboism.event.subscribe` | `application` | Subscribes to model template, project document, model object, and history lifecycle events to refresh the catalog or invalidate stale previews without polling. |
| `turboism.action.register` | `application` | Registers the rebindable Model Template Workbench action discoverable in Command Palette. |
| `turboism.ui.menu.contribute` | `application` | Contributes the Model Template Workbench entry under the Turboism menu. |
| `turboism.ui.file-chooser.request` | `application` | Requests user-authorized .cmo3 file grants for importing local templates on Cubism 5.1+ and applying template files directly on Cubism 5.0. |
| `turboism.file.read` | `application` | Reads user-authorized .cmo3 payloads for local template import without exposing filesystem paths. |
| `turboism.cubism.model.read` | `application` | Lists native model templates and computes read-only dry-run ArtMesh mapping previews against the active model. |
| `turboism.cubism.model.write` | `application` | Creates, imports, deletes local model templates, and applies templates to the active model inside a single native Undo group. |

## Privacy and data

### Network

Makes no network connections.

### Local data

Stores no plugin-private files on disk. Template creation, import, and deletion operate exclusively through Cubism's managed `ModelTemplateService` and user-authorized `UserFileAccessService` grants without exposing filesystem paths.

### Telemetry

No telemetry is sent by this plugin.

Plugin lifecycle and failure records can appear in Turboism's session log and Cubism's host log with the plugin ID attached.

## Status and limitations

- **Status:** Development.
- Full template library browsing, dry-run ArtMesh mapping preview, and fine-grained merge options require Cubism Editor 5.1.00 or later.
- On Cubism 5.0.x, the workbench automatically switches to the compatibility fallback view for direct `.cmo3` template application.

## Troubleshooting

| Symptom | What to check |
|---|---|
| Compatibility Mode shown on launch | You are running Cubism 5.0.x or `ModelTemplateService` is unavailable; use **Select .cmo3 File and Apply...** or upgrade to Cubism 5.1.00+. |
| Delete button is disabled | `OFFICIAL` templates are read-only; select a `LOCAL` template to enable deletion. |
| Preview banner says out of date | Click **Re-preview** to re-run `ModelTemplateService.preview` against the latest model state. |

## Changelog

### 0.1.0

- Initial release with event-driven template catalog browsing, local template management, dry-run ArtMesh mapping preview/editing, full `MergeOptions` controls, and Cubism 5.0 `.cmo3` fallback.

## Support and license

- **Project website:** [https://turboism.dev](https://turboism.dev)
- **Publisher:** Turboism Contributors
- **License:** Project License
- **Plugin ID:** `dev.turboism.plugin.model-template-workbench`
