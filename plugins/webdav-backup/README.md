---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.webdav
version: 0.68.13
kind: feature
status: preview
delivery: store-candidate
category: workflow
tags: backup, webdav, automation
turboismApi: "[0.70.19,)"
requiresCubism: true
interface: swing
---

# WebDAV Auto-Backup Sync Plugin

> **Official Turboism plugin** · **Status: Preview**

Uploads Cubism backup artifacts to a WebDAV endpoint configured by the user.

| Detail | Value |
|---|---|
| Version | `0.68.13` |
| Plugin ID | `dev.turboism.plugin.webdav` |
| Category | `workflow` |
| Tags | backup, webdav, automation |
| Requires Cubism | Yes |
| Interface | `swing` |
| License | Project License |

## What it does

- Opens a plugin-owned **WebDAV Backup** window from the Command Palette action for connection settings, masked credentials, inline connection tests, recent sync activity, and remote backup browsing with non-destructive **Restore as Copy**.
- Contributes a password-free settings note to the shared **Plugin Settings** window; the password is entered or cleared only in the WebDAV Backup window.
- Can upload save-triggered or host auto-backup `.cmo3` artifacts with bounded retries and reports failures in the host status bar.
- Uses JDK `HttpClient`; the stored password stays out of logs and diagnostics.

## Requirements and compatibility

- **SDK API range:** `[0.70.19,)`.
- **Cubism:** Requires Cubism. Turboism currently admits exact reviewed Editor artifacts listed in the compatibility block below; this plugin exposes each host-facing feature only when its declared services and capabilities are available.
- **Interface mode:** `swing` (plugin-owned WebDAV Backup window).
- **Plugin dependencies:** None declared.

<!-- compatibility:begin -->
**Cubism Editor version support (generated):** all reviewed versions (5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05; 21 exact versions).
Full feature set (reviewed versions): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
Full matrix: [compatibility matrix](../../compatibility/cubism/plugins.md)
<!-- compatibility:end -->

## Install and enable

This official plugin is bundled with Turboism and is available through **Plugin Market**. Enable, disable or uninstall the installed plugin in **Plugin Management**.

## How to use

1. Open the **WebDAV Backup** window from the Command Palette (`WebDAV Backup` action).
2. Enter the HTTP(S) endpoint, remote path, optional username and password, trigger mode, timeout, TLS, and retry settings. The password field starts empty; leave it empty to keep the saved password, type a new value to replace it, or press **Clear** and save to remove it.
3. Select **Test connection** to probe the entered settings inline; the result appears in the window.
4. Select **Save Settings** to persist the changes; use the **Recent Sync Activity** tab to retry failed uploads, or open the **Remote Backups** tab to refresh remote snapshots, filter by filename, and download a safe copy via **Restore as Copy** into plugin data storage (`restored/`).

## Capabilities

No capabilities are declared in the plugin manifest.

## Permissions

| Permission | Scope | Why it is requested |
|---|---|---|
| `turboism.config.plugin.read` | `application` | Reads the backup/webdav.cfg endpoint configuration. |
| `turboism.event.subscribe` | `application` | Subscribes to BackupCompletedEvent to upload new backup artifacts. |
| `turboism.cubism.backup.observe` | `application` | Observes backup completion facts and reads runtime-issued artifact bytes through the permission-gated `BackupArtifactHandle` surface; temporary artifacts are discarded through the same handle. |
| `turboism.config.plugin.write` | `application` | Persists the WebDAV endpoint settings edited in Plugin Settings through the backup/webdav.cfg typed keys. |
| `turboism.action.register` | `application` | Registers the backup.webdav.open-window and backup.webdav.test-connection commands. |
| `turboism.ui.settings.contribute` | `application` | Contributes the WebDAV endpoint controls to the shared Plugin Settings window. |
| `turboism.ui.dialog.contribute` | `application` | Reports the connection-test outcome through a runtime-rendered dialog. |
| `turboism.ui.status.notify` | `application` | Alerts the user in the host status bar when a WebDAV backup or upload fails. |
| `turboism.cubism.model.observe` | `application` | Observes model and animation save lifecycle to trigger save-triggered backups. |
| `turboism.network.fetch` | `application` | Uploads, lists, and downloads backup artifacts against the user-configured WebDAV endpoint through the JDK HttpClient (MKCOL/PROPFIND/PUT/GET/DELETE); redirects are never followed. |
| `turboism.file.write` | `application` | Writes downloaded remote backup copies into plugin data storage using a temporary file before non-destructive placement so existing local files are never overwritten. |

## Privacy and data

### Network

Connects to the user-configured WebDAV HTTP(S) endpoint and uses `MKCOL`, `PROPFIND`, `PUT`, and `GET`. Optional Basic authentication sends the configured username and password to that endpoint. Transfers can run automatically after the configured save or auto-backup trigger. Disabling TLS verification makes the client accept any certificate, so a network attacker can intercept the backup traffic (MITM); keep it enabled except for trusted private endpoints.

### Local data

Stores endpoint settings and credentials in plugin configuration at `backup/webdav.cfg`. The password is stored as plaintext — the config store has no credential vault — and relies on owner-only file permissions; the shared Plugin Settings window does not expose a password control, the dedicated WebDAV Backup window masks the password field, and logs and object rendering redact it. The plugin reads eligible backup files in order to upload them.

### Telemetry

No telemetry is sent by this plugin.

Plugin lifecycle and failure records can appear in Turboism's session log and Cubism's host log with the plugin ID attached.

## Status and limitations

- **Status:** Preview.
- Requires a reachable WebDAV server and Cubism save/backup lifecycle events.
- Invalid files, endpoint failures, interrupted requests, and exhausted retries fail closed; successful remote backup is not assumed until the server accepts the upload.

## Troubleshooting

| Symptom | What to check |
|---|---|
| Endpoint test fails | Run **Test WebDAV connection** and verify the URL, remote path, credentials, TLS setting, and server WebDAV support. |
| Backups are not uploaded | Confirm synchronization is enabled, the trigger mode matches the event, and inspect the plugin-scoped log record. |
| Repeated server errors | Check HTTP status and retry settings; the plugin retries only bounded transient failures. |
| Two WebDAV entries after an upgrade | The plugin was renamed to `plugins/webdav-backup.jar`; a managed upgrade deletes the stale pre-rename `backup.jar` by its embedded plugin id, and the old id `dev.turboism.plugin.backup` is refused by the runtime. Delete a leftover `backup.jar` manually only if the installer could not remove a locked file. |

## Changelog

### 0.68.13

- Expose typed configuration key default values through shared settings bindings so inline and page-level reset controls restore plugin settings.
- Split `BackupPlugin` into cohesive application/window collaborators and update bundled `:plugins:shared:settings-binding` helpers.

### 0.68.12

- Repair localized READMEs and align Cubism compatibility documentation with the generated compatibility matrix.

### 0.68.11

- Add remote backup snapshot browsing (`PROPFIND` `Depth: 1`) with event-driven filename filtering and non-destructive **Restore as Copy** streaming downloads (`GET`) in the WebDAV Backup window.

### 0.68.10

- Migrate WebDAV Backup window colors to shared `TurboismThemeTokens` for light and dark host themes and raise the SDK API floor to `[0.70.19,)`.

### 0.68.9

- Extract shared plugin settings binding and revision-chained config bridge into internal `plugins/shared/settings-binding`.

### 0.68.8

- Move WebDAV Backup window configuration reads and writes off the Swing EDT and eliminate the duplicate config load on first open.

### 0.68.7

- Add the plugin-owned WebDAV Backup window for connection settings, masked password entry, inline connection tests, recent sync activity, and retry of failed uploads.
- Replace the placeholder password control in shared Plugin Settings with a password-free guidance note.
- Report backup and upload failures in the host status bar.

### 0.68.6

- Move the endpoint settings into the shared Plugin Settings window and remove the plugin's Turboism menu entry.
- Keep endpoint testing as the `backup.webdav.test-connection` command with a runtime-rendered result dialog.
- Never render the stored password: the password control shows a placeholder that keeps the saved credential.

### 0.68.5

- Raise the API floor to 0.70.4 because the plugin links SDK configuration and backup event types that first shipped in 0.70.4.

### 0.68.4

- Upload files when the backup process reports new artifacts.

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
- **Plugin ID:** `dev.turboism.plugin.webdav`
