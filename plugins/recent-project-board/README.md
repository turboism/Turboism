---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.recent-project-board
version: 0.68.17
kind: feature
status: preview
delivery: store-candidate
category: workflow
tags: recent-files, preview, viewport, navigation
turboismApi: "[0.70.20,)"
requiresCubism: true
interface: swing
---

# Recent Project Board

> **Official Turboism plugin** · **Status: Preview**

Replaces the empty Cubism modeling viewport with a board of recent project thumbnails. Double-click a card to open that project.

| Detail | Value |
|---|---|
| Version | `0.68.17` |
| Plugin ID | `dev.turboism.plugin.recent-project-board` |
| Category | `workflow` |
| Tags | recent-files, preview, viewport, navigation |
| Requires Cubism | Yes |
| Interface | `swing` |
| License | Project License |

## What it does

- Shows every entry of the native Recent Files list in a compact, configurable layout over the native OpenGL viewport while no document is open, and scrolls when the list outgrows the viewport. The header layout button cycles through one, three, and six projects per row. It remembers the selected layout. Hovering it shows the current layout. Text scales up as the layout gets roomier.
- Places two icon-only create controls left of the layout control: a `plus` for a new model project and a `clapperboard` for a new animation project. Each control runs the same host path as **File > New > Model** and **File > New > Animation**, and a control whose host command is unavailable is not shown at all.
- Uses the official `recent-preview` plugin's public `thumbnail.captured` event for thumbnails, requesting an immediate cached-preview replay on enable so real-time market installation and re-enable pick up existing thumbnails without an editor restart.
- Hides the board immediately when any document opens and restores it after the last document closes.
- Keeps the header title/subtitle left-aligned and the create and layout controls on the right. The header sits outside the scroll region, so the controls never shift when the vertical scrollbar appears, and the controls are vertically centered in the header.
- Keeps every Recent Files entry in its native order, so two projects that share a display name in different folders keep their own card.
- Hovering a card thumbnail shows that project's full path, which tells apart two projects with the same name.
- Centers each card's name and timestamp, and centers the placeholder text vertically and horizontally when no thumbnail is cached.
- Every card carries a trash button that clears that project's cached thumbnail on the click, before the provider confirms the deletion, so the card returns to the placeholder state immediately and the hover popup stops showing the stale image. A rejected provider deletion puts the thumbnail back.
- When there are no recent files, centers an empty-state message with blue **Create New Project** and **Create New Animation Project** links. The first invokes the host's typed `NEW_MODEL` command; the second opens Cubism's native New Animation target dialog.
- Opens a project through the host's own Recent Files action; the plugin reads no project file content and holds no file access grant.

## Requirements and compatibility

- **SDK API range:** `[0.70.20,)`.
- **Cubism:** Requires Cubism. Turboism currently admits exact reviewed Editor artifacts listed in the compatibility block below; each host-facing feature is exposed only when its declared services and capabilities are available.
- **Interface mode:** `swing`.
- **Plugin dependencies:** `dev.turboism.plugin.recent-preview` (required, ordered after the provider).

<!-- compatibility:begin -->
**Cubism Editor version support (generated):** all reviewed versions (5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05; 21 exact versions).
Full feature set (reviewed versions): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
Full matrix: [compatibility matrix](../../compatibility/cubism/plugins.md)
<!-- compatibility:end -->

## Install and enable

This official plugin is bundled with Turboism and is available through **Plugin Market**. Enable, disable or uninstall the installed plugin in **Plugin Management**.

## How to use

1. Enable both **Recent Preview** and **Recent Project Board**.
2. Open a project once so Recent Preview can create its thumbnail.
3. Close the project. The board appears over the empty viewport.
4. Use the header layout button to cycle through one, three, and six projects per row.
5. Use the header `plus` control to create a new model project, or the `clapperboard` control to create a new animation project. Both dispatch the host's own New menu commands, so the resulting dialogs are the native ones.
6. Double-click a card to open that project again, or hover its thumbnail to check the project's full path.
7. With no recent files, use the centered **Create New Project** link to start a new model, or **Create New Animation Project** to open Cubism's New Animation target dialog.

Projects without a cached thumbnail still appear as placeholders, so the board remains a faithful recent-project list. The first successful open or save creates the missing thumbnail.

## Capabilities

| Capability | Scope | Why it is declared |
|---|---|---|
| `ui.embedded-panel.contribute` | `application` | Contributes the recent-project board overlay to the modeling viewport. |

## Permissions

| Permission | Scope | Why it is requested |
|---|---|---|
| `turboism.cubism.recent-file.read` | `application` | List recent projects and dispatch the selected recent file for opening. |
| `turboism.ui.panel.contribute` | `application` | Contribute the board to the empty viewport placement. |
| `turboism.cubism.model.observe` | `application` | Refresh the recent-project list after a project is opened, created, or closed. |
| `turboism.cubism.project.read` | `application` | Receive project-document lifecycle events so opening, saving, or closing an animation project refreshes the board. |
| `turboism.cubism.model.write` | `application` | Create a new model through `NEW_MODEL` and open the native New Animation flow when a header create control or an empty-state link is clicked. |
| `turboism.event.subscribe` | `application` | Receive live and replayed `thumbnail.captured` events and `thumbnail.deleted` events from the provider. |
| `turboism.action.register` | `application` | Register the double-click open action, the header create actions, and the per-card delete action used by board cards. |
| `turboism.file.read` | `application` | Read the plugin-confined layout preference. |
| `turboism.file.write` | `application` | Persist the selected layout preference. |
| `turboism.ui.recent-preview.manage` | `application` | Request cached preview replays on enable and delete one cached preview when the user presses a card's trash button. |

## Privacy and data

### Network

Makes no network connections.

### Local data

Stores the user's selected board layout preference in plugin data storage at `recent-project-board/layout.txt`. No project file paths, model content, or user credentials are stored.

### Telemetry

No telemetry is sent by this plugin.

## Status and limitations

- **Status:** Preview.
- Requires the `recent-preview` plugin for project thumbnails; placeholder cards are displayed when thumbnails have not yet been captured.
- Opens projects through native host actions without exposing local filesystem grants.

## Troubleshooting

| Symptom | What to check |
|---|---|
| The board is not visible | Confirm no Cubism model or animation document is open; the board automatically hides while any document is active. |
| Thumbnails show placeholder text | Confirm `recent-preview` is enabled and open the project once to capture its thumbnail. |
| Double-click does not open a project | Confirm the project file still exists at its original path on disk. |

## Changelog


### 0.68.17

- Reorganize plugin internals into `service/` and `ui/` sub-packages.
### 0.68.16

- Repair localized READMEs and align Cubism compatibility documentation with the generated compatibility matrix.

### 0.68.15

- Add persistent project pinning with a dedicated Pinned section, unavailable-pin cleanup, and event-driven search and project-type (`.cmo3` / `.can3`) filtering across all board layouts.

### 0.68.14

- Replace delayed startup Swing timers with event-driven `UiHostCapabilityService.onUiHostReady` lifecycle subscriptions.

### 0.68.13

- Republish the plugin archive with updated runtime event broker lifecycle compatibility.

### 0.68.12

- Event-driven lifecycle and runtime maintenance updates for Turboism 0.70.19.

### 0.68.11

- Republish the plugin archive for Turboism 0.70.18.

### 0.68.10

- Clear thumbnails immediately and restore them if the provider rejects deletion.

### 0.68.9

- Show every recent project entry instead of truncating to the first eight (`#520`).

### 0.68.8

- Preserve repeated recent entries and show full file paths on thumbnail hover (`#511`).

### 0.68.7

- Remove card borders, support animation projects with native icons, and raise the API floor to `0.70.7`.

### 0.68.6

- Enable full project board features on Cubism 5.0.

### 0.68.5

- Cycle preview layouts and preserve the row height.
- Update the Cubism 5.3.05 compatibility declaration.

### 0.68.2

- Raised the minimum Turboism API to `[0.70.20,)` because the board requests a cached-preview replay through `RecentPreviewCacheService.requestReplay()`, which first shipped in `[0.70.20,)`.

### 0.68.1

- Initial release as an official preview plugin.
- Added viewport recent project board overlay with double-click open dispatch.
- Added 6-column grid, 3-column grid, and single-row list layouts with persisted icon-only Lucide header control.
- Added two icon-only header create controls left of the layout control: `plus` for a new model project and `clapperboard` for a new animation project. Both dispatch the host's native New menu commands, and a control whose host command is unavailable is hidden.
- Added centered empty state with Create New Project and Create New Animation Project links.

## Support and license

- **Project website:** [https://turboism.dev](https://turboism.dev)
- **Publisher:** Turboism Contributors
- **License:** Project License
- **Plugin ID:** `dev.turboism.plugin.recent-project-board`

### Icon attribution

The header create controls use the Lucide v0.468.0 `plus` and `clapperboard` icons, the layout control uses `layout-grid`, and each card's delete control uses `trash-2`, all under the ISC license (including the upstream Feather notice). See `META-INF/licenses/Lucide-LICENSE.txt` and `META-INF/licenses/Lucide-icons.md`.
