---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.main-view-ime-lock
version: 0.1.5
kind: feature
status: preview
delivery: store-candidate
category: workflow
tags: ime, input-method, shortcuts, viewport, workspace
turboismApi: "[0.68.1,)"
requiresCubism: true
interface: none
---

# Main View IME Lock

> **Official Turboism plugin** · **Status: Preview**

Disables input method composition while operating Cubism's main view so single-letter shortcuts never misfire, while keeping IME active for text inputs and other windows.

| Detail | Value |
|---|---|
| Version | `0.1.5` |
| Plugin ID | `dev.turboism.plugin.main-view-ime-lock` |
| Category | `workflow` |
| Tags | ime, input-method, shortcuts, viewport, workspace |
| Requires Cubism | Yes |
| Interface | `none` |
| License | Project License |

## What it does

- Suspends input method composition on non-text components inside Cubism's main window so single-letter modeling shortcuts and `Shift` modifiers never trigger CJK IME popups.
- Leaves editable text fields (`JTextComponent` / `TextComponent`), modal and modeless dialogs, plugin windows, and external applications untouched so IME works normally whenever typing text.
- Keeps identifier fields whose row label ends in `ID` in English input mode because Cubism accepts ASCII identifiers only; normal editable text fields restore the user's previous input mode.
- Adds a toggle checkbox and lock scope selector under **Plugin Settings -> Main View IME Lock**:
  - **Main Cubism window (non-text areas)** *(default)*: locks IME across non-editable controls in the main Cubism window, while keeping dialogs and other windows untouched.
  - **Main view canvas only (OpenGL viewport)**: locks IME strictly when focus is on the OpenGL viewport (`GLJPanel` / `GLCanvas`).
  - **All Cubism windows (non-text areas)**: locks IME on non-editable controls across all Cubism windows and dialogs while keeping editable text fields and external apps unaffected.
- Restores input methods on every touched component automatically when unchecked, when switching scope, or when the plugin is disabled.

## Requirements and compatibility

- **SDK API range:** `[0.68.1,)`.
- Requires a running Cubism Editor 5.x session launched through the Turboism premain agent.

<!-- compatibility:begin -->
**Cubism Editor version support (generated):** all reviewed versions (5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05; 21 exact versions).
Full feature set (reviewed versions): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
Full matrix: [compatibility matrix](../../compatibility/cubism/plugins.md)
<!-- compatibility:end -->

## Install and enable

Turboism bundles this plugin in standard release packages and publishes it in the Plugin Directory.
Enable **Main View IME Lock** in Plugin Management and restart Cubism Editor if prompted.

## How to use

1. Enable **Main View IME Lock** in Plugin Management.
2. Open **Plugin Settings -> Main View IME Lock** to toggle **Lock IME to English** and pick your preferred **Lock scope**.
3. Operate Cubism's main view normally; IME suspends automatically on non-text controls and resumes when you focus an editable text box or open another window.

## Capabilities

No capabilities are declared in the plugin manifest.

## Permissions

- `turboism.config.plugin.read`
- `turboism.config.plugin.write`
- `turboism.ui.settings.contribute`

## Privacy and data

Stores only the boolean toggle and selected lock scope in plugin configuration; collects and transmits no user data.

## Status and limitations

- Preview. The plugin toggles AWT `InputContext` composition status without changing character subsets so Windows preserves half-width conversion modes, while also disabling component input methods as a fallback. Third-party TSF input methods that ignore AWT `InputContext` composition changes may keep their own mode indicator unchanged.

## Troubleshooting

- **IME still activates on a toolbar or palette**: switch **Lock scope** in **Plugin Settings -> Main View IME Lock** to **Main Cubism window (non-text areas)** or **All Cubism windows (non-text areas)**.
- **Need to disable temporarily**: uncheck **Lock IME to English** in **Plugin Settings -> Main View IME Lock** and click **Apply** or **OK**; all modified components restore immediately.

## Changelog

### 0.1.5

- Declare default values for the enabled toggle and scope selector so inline and page-level reset controls restore them.
- Update bundled `:plugins:shared:settings-binding` helpers.

### 0.1.4

- Repair localized READMEs and align Cubism compatibility documentation with the generated compatibility matrix.

### 0.1.3

- Preserve Windows half-width alphanumeric and punctuation conversion modes by toggling AWT `InputContext` composition status without setting character subsets.

### 0.1.2

- Event-driven lifecycle and runtime maintenance updates for Turboism 0.70.19.

### 0.1.1

- Switch between Chinese and English IME modes through AWT `InputContext` subsets after focus activation, and keep identifier fields labeled with an `ID` suffix in English input mode.

### 0.1.0

- Initial release with Plugin Settings checkbox toggle and three lock scopes (`Main Cubism window`, `Main view canvas only`, `All Cubism windows`).

## Support and license

Report issues at [Turboism Issues](https://github.com/turboism/Turboism/issues). Licensed under the Project License.
