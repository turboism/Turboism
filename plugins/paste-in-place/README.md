---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.paste-in-place
version: 0.1.5
kind: feature
status: preview
delivery: store-candidate
category: workflow
tags: paste, duplicate, parts, layers
turboismApi: "[0.70.20,)"
requiresCubism: true
interface: none
---

# Paste in Place

> **Official Turboism plugin** · **Status: Preview**

Duplicates the selected Parts, Deformers and ArtMeshes in place so every copy stays under its original parent at the original palette position.

| Detail | Value |
|---|---|
| Version | `0.1.5` |
| Plugin ID | `dev.turboism.plugin.paste-in-place` |
| Category | `workflow` |
| Tags | paste, duplicate, parts, layers |
| Requires Cubism | Yes |
| Interface | `none` |
| License | Project License |

## What it does

- Adds a **Paste in Place (Duplicate Selection)** entry to the Parts, Deformer and Workspace object context menus.
- Reads the ordered parts palette before and after a native copy/paste, then moves every pasted object back under its source's parent at the source's palette position.
- Keeps nested structures intact: selecting a Part or Deformer duplicates its whole subtree, and only the duplicated subtree root is repositioned.
- Intercepts native multi-selection paste inside the same model so every pasted root lands in place instead of at the top of one parent.
- Adds a **Paste to Targets** dialog that lets you choose each copy's destination parent, name and ID.

## Requirements and compatibility

- **SDK API range:** `[0.70.20,)`.
- **Cubism:** 5.1.02 through 5.3.05. The plugin needs the ordered `GetPartStructure` palette read, the native Copy/Paste editor commands, and model-object reparenting.
- **Interface mode:** `none`.
- **Plugin dependencies:** None declared.

<!-- compatibility:begin -->
**Cubism Editor version support (generated):** all reviewed versions (5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05; 21 exact versions).
Full feature set (reviewed versions): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
Full matrix: [compatibility matrix](../../compatibility/cubism/plugins.md)
<!-- compatibility:end -->

## Install and enable

Turboism bundles this plugin in standard release packages and publishes it in the Plugin Directory. Enable **Paste in Place** in Plugin Management and restart Cubism Editor if prompted.

## How to use

1. Open a model in the Modeling workspace.
2. Select one or more Parts, Deformers or ArtMeshes. Select only top-level objects, not a parent and one of its children.
3. Right-click the selection and choose **Paste in Place (Duplicate Selection)**.
4. Each duplicate appears directly above its source under the same parent; nested children come with their duplicated parent.
5. Use Cubism Undo once to reverse the paste together with its placement changes.
6. You can also copy a multi-selection in the same model and paste it normally; the pasted copies return to their source positions.
7. Choose **Paste to Targets** from the context menu to pick each copy's destination parent, name and ID before applying the paste.

## Capabilities

| Declared capability | User effect |
|---|---|
| `ui.context-menu.contribute` | Adds the in-place paste entry to object context menus. |
| `ui.status.notify` | Reports success, refusal and failure outcomes. |
| `cubism.model.read` | Reads the selection and the pasted objects. |
| `cubism.model.write` | Runs the native copy/paste commands and moves each duplicate to its source position. |

## Permissions

| Permission | Scope | Why it is requested |
|---|---|---|
| `turboism.action.register` | `application` | Registers the in-place paste action. |
| `turboism.ui.context-menu.contribute` | `application` | Adds the entry to Parts, Deformer and Workspace object context menus. |
| `turboism.ui.status.notify` | `application` | Reports the outcome of each run. |
| `turboism.cubism.model.read` | `application` | Reads the current model and the pasted objects. |
| `turboism.event.subscribe` | `application` | Subscribes to Cubism history completion events after native Paste. |
| `turboism.cubism.model.observe` | `application` | Observes native Undo history commits so pasted copies are repositioned right after native Paste finishes. |
| `turboism.cubism.model.write` | `application` | Executes the native Copy and Paste commands and reparents each duplicate. |
| `turboism.cubism.edit` | `application` | Reads the ordered parts palette on both sides of the paste. |

## Privacy and data

### Network

Makes no network connections.

### Local data

Does not read files and does not persist plugin data. It reads the active model's palette structure and selection, runs Cubism's own Copy and Paste commands, and moves the newly pasted objects. Cancellation or a rejected plan performs no moves.

### Telemetry

No telemetry is sent by this module. Lifecycle and safe-failure records can appear in Turboism's session log with the plugin ID attached.

## Status and limitations

- Nested selections are refused rather than guessed: select top-level objects only.
- Glue objects cannot be repositioned and are refused; Cubism 5 ArtPath objects support object resolution and custom ID assignment (since 0.1.3), though direct top-level repositioning remains limited to Parts, Deformers, and ArtMeshes.
- A run is grouped into one native Undo step, so one Cubism Undo reverses both the paste and the placement changes.
- Each run overwrites the Cubism clipboard with the same selection it duplicates.

## Troubleshooting

- **The entry is missing:** the selection contains no supported object, or the active model is unavailable.
- **"could not be matched":** the paste created a different number or kind of objects than the selection; nothing was moved, so Undo removes the untouched copies.
- **Nothing moved but the copies exist:** the source's parent is the model root, which is not addressable yet; Undo and duplicate inside a Part instead.

## Changelog


### 0.1.5

- Reorganize plugin internals into `model/`, `service/`, and `ui/` sub-packages and decouple service execution from UI dialogs.
### 0.1.4

- Expand declared Cubism Editor full-feature compatibility to 5.0.00–5.3.05 (all 21 reviewed versions).

### 0.1.3

- Replace global AWT copy/paste listeners with typed `EditorClipboardLifecycleEvent` subscriptions and raise the SDK API floor to `[0.70.20,)`.
- Add Cubism 5 ArtPath object resolution for in-place paste and custom ID assignment.

### 0.1.2

- Republish the plugin archive for Turboism 0.70.18.

### 0.1.1

- Preserve cloned deformer subtrees in in-place and Paste to Targets results, remove Cubism's transient temporary deformer, hyphenate duplicate copy names, and expand selectable target parents.

### 0.1.0

- Initial release: structure-preserving duplicate in place for multi-selection across Parts, Deformers and ArtMeshes, including native paste interception and targeted paste.

## Support and license

Report issues through the Turboism repository. This plugin ships under the project license; see the repository `LICENSE` and `EULA.md`.
