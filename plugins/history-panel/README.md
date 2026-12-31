---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.historypanel
version: 0.68.19
kind: feature
status: preview
delivery: store-candidate
category: workflow
tags: history, navigation, floating-window
turboismApi: "[0.70.4,)"
requiresCubism: false
interface: embedded
---

# History Panel Plugin

> **Official Turboism plugin** · **Status: Preview**

Projects the active document's native Undo history into a toolbar flyout with trusted targets, bounded native decoding, and stable snapshot-bound navigation.

| Detail | Value |
|---|---|
| Version | `0.68.19` |
| Plugin ID | `dev.turboism.plugin.historypanel` |
| Category | `workflow` |
| Tags | history, navigation, floating-window |
| Requires Cubism | No |
| Interface | `embedded` |
| License | Project License |

## What it does

- Adds a localized History button to the right-side vertical Cubism tool strip.
- Renders every reachable Undo entry as `FULL`, `PARTIAL`, or `LABEL_ONLY` semantic detail. Turboism-captured metadata is authoritative; allowlisted native decoders may supplement host entries; unknown operations stay label-only.
- Places the object icon first, the captured object names in bold, and the localized action last. Unknown operations show their source title.
- Shows the native ArtMesh or Deformer icon when the history identifies one of those object types, including in rows with incomplete details.
- Trusted single-target `SET`, `ADD`, and `REMOVE` rows use a localized action/property, a typed Cubism object icon, and the captured target name. Unknown facts, groups, or missing target/icon data keep conservative text fallback; values and context remain structured, `vertexPositions` is never presented as `MOVE`, and only `multiplyColor`/`screenColor` are color properties.
- Refreshes when history identity or semantic content changes and navigates only by stable entry ID against the unchanged generation, revision, document/manager binding, and entry sequence.
- Scrolls to new entries and updates Undo and Redo rows in place. Undone entries use muted icons and italic text.

## Requirements and compatibility

- **SDK API range:** `[0.70.4,)`.
- **Cubism:** Does not require Cubism for initialization. The pane needs an available native history service and host UI integration to display history entries.
- **Interface mode:** `embedded`.
- **Plugin dependencies:** None declared.

<!-- compatibility:begin -->
**Cubism Editor version support (generated):** all reviewed versions (5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05; 21 exact versions).
Full feature set (reviewed versions): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
Full matrix: [compatibility matrix](../../compatibility/cubism/plugins.md)
<!-- compatibility:end -->

## Install and enable

This plugin is bundled with Turboism and is available through **Plugin Market**. Install a Full package or the market build, then enable or disable it in **Plugin Management**. Its native history actions remain subject to the exact Cubism version and active-document availability shown by the panel.

## How to use

1. Install a Turboism Full package and enable the plugin in **Plugin Management**.
2. Click the History button on the right-side vertical tool strip to open the flyout beside it.
3. Review the current native Undo history. Toggle an applied entry to undo back to it, or an undone entry to redo forward past it.
4. Click the History button again to close the pane.

## Capabilities

| Declared capability | User effect |
|---|---|
| `cubism.editor-history.read` | Reads the active document's native Undo history snapshot. |
| `cubism.editor-history.move` | Requests movement through native Undo history entries. |
| `ui.embedded-panel.contribute` | Contributes the History panel. |
| `ui.status.notify` | Declares history-status notification support. |

## Permissions

| Permission | Scope | Why it is requested |
|---|---|---|
| `turboism.cubism.model.read` | `application` | Reads the active document's native Undo history snapshot. |
| `turboism.cubism.model.write` | `application` | Moves the native Undo cursor from History entry actions. |
| `turboism.ui.panel.contribute` | `application` | Contributes the History embedded panel. |
| `turboism.ui.toolbar.main.contribute` | `application` | Adds the vertical History tool-strip button. |
| `turboism.ui.status.notify` | `application` | Declares history snapshot and move-attempt notification support. |
| `turboism.action.register` | `application` | Registers the panel toggle and per-entry history actions. |
| `turboism.event.subscribe` | `application` | Subscribes to history and selection changes. |
| `turboism.cubism.model.observe` | `application` | Observes changes to the document history. |
| `turboism.cubism.selection.observe` | `application` | Observes active document and selection changes. |

## Privacy and data

### Network

Makes no network connections.

### Local data

The plugin keeps the rendered panel state and action registrations in memory.

### Telemetry

No telemetry is sent by this plugin.

The plugin logs lifecycle events, refresh operations, and errors. Turboism and Cubism can include the plugin ID in their logs.

## Status and limitations

- **Status:** Preview release plugin.
- `FULL` means targets and relevant values are complete; `PARTIAL` includes an explicit degradation code; `LABEL_ONLY` makes no semantic claim beyond the host label.
- `TURBOISM` origin is emitted only from operation-time registry metadata. Unregistered native operations remain `HOST_UNATTRIBUTED` in SDK data, but the panel does not display that unattributed origin.
- Native semantic decoding is authorized for the reviewed Cubism selector records listed in the compatibility block below.
- Operation-time capture currently covers controlled SDK writes; native UI capture ingress is not yet implemented. Uncaptured native entries use conservative decoder or label-only fallback, never the current mutable target as an old after-value.
- Two-version SDK probes passed 19 assertions each, including retained color details after later writes and Undo/Redo. These runs required task-scoped forced cleanup, so graceful exit and complete native-semantic readiness remain unverified. The latest panel summary rendering has local test coverage but has not been redeployed for host visual validation.
- Entries without stable IDs are displayed but receive no move action. Changed snapshot binding or entry sequence rejects navigation without index fallback.
- A failed panel refresh, stale navigation, or failed close is logged and handled fail-closed.

## Troubleshooting

| Symptom | What to check |
|---|---|
| History button is missing | Confirm the plugin is enabled and the vertical main-toolbar contribution is available. |
| Pane says history is unavailable | Open an active document and confirm the native history service is available. |
| Pane does not refresh | Confirm document history and selection lifecycle event subscriptions are active while the pane is open, and check the Turboism and host logs for refresh or event-delivery diagnostics. |
| Clicking an entry has no effect | The row may lack a stable entry ID, or the generation/revision/binding/entry sequence changed after rendering. Refresh and retry; no index fallback is used. |
| Pane does not close cleanly | Check the plugin log for host floating-frame teardown diagnostics. |

## Changelog

### 0.68.19

- Sync localized messages and documentation packaged in the plugin release.

### 0.68.18

- Add localized labels for animation scene fade-in/fade-out history entries (`history.property.scene-fade` and `history.value.movie-scene.fade`).

### 0.68.17

- Name the Plugin Market delivery in the install-and-enable section alongside the bundled installer.

### 0.68.16

- Repair localized READMEs and align Cubism compatibility documentation with the generated compatibility matrix.

### 0.68.15

- Replace per-entry move action registration churn with a single parameterized `history.panel.move` action, use O(1) structural panel fingerprinting, and cache row presentations for incremental panel reconciliation.

### 0.68.14

- Narrow history lifecycle subscription to `HistoryLifecycleEvent.After` and bind panel event subscriptions only while the history panel is open.

### 0.68.13

- Fix editor history group semantics and operation mappings.

### 0.68.12

- Decode legacy history UI metadata and nested manager projections.

### 0.68.10

- Complete Cubism Editor history vocabulary, fix panel rendering, and enforce static contract gates.

### 0.68.9

- Replace periodic history polling with event-driven history and document lifecycle hooks.

### 0.68.8

- Show object names first in history entries, remove history flyout chrome, and recognize warp translations (`#522`, `#523`).

### 0.68.7

- Keep the editor responsive during multi-step history jumps (`#514`).

### 0.68.6

- Render structured labels for warp deformer control-point edits, grouped multi-target edits, selection changes, basic properties, mesh topology, and keyform grid updates.

### 0.68.5

- Raise the API floor to 0.70.4 because the plugin links SDK history event types that first shipped in 0.70.4.

### 0.68.4

- Refresh the history panel when history or selection changes.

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
- **Plugin ID:** `dev.turboism.plugin.historypanel`
