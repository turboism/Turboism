---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.acp
version: 0.68.42
kind: feature
status: preview
delivery: store-candidate
category: integration
tags: automation, acp, agent
turboismApi: "[0.70.20,)"
requiresCubism: true
interface: swing
---

# Turboism ACP

> **Turboism official plugin** · **Status: Preview**

Opens an Agent conversation window and a Settings window. Drives a user-installed, ACP v1 compatible agent through the Agent Client Protocol and attaches the local Turboism MCP server through a credential-free stdio bridge.

| Detail | Value |
|---|---|
| Version | `0.68.42` |
| Plugin ID | `dev.turboism.plugin.acp` |
| Category | `integration` |
| Tags | automation, acp, agent |
| Requires Cubism | Yes |
| Interface | `swing` |
| License | Project License |

### Native CLIs and local sessions

- Bundled adapters connect directly to the original `claude`, `codex`, and `pi` CLIs. The plugin includes the Turboism MCP extension for Pi. [Paseo provider design](https://paseo.sh/docs/providers.md)
- Antigravity uses `agy acp` and supports the standalone `agy-acp` adapter. DeepSeek Harness uses `dsh --profile acp`.
- Harness selectors show available connections. Unsupported options, including permission modes, are hidden; enabled controls use the normal foreground color.
- Select another agent in the composer to continue the same conversation. Select **New** for a separate conversation.
- ACP keeps a native session ID and a history position for each agent, launch command, protocol, and working directory.
- After you switch agents, ACP automatically includes missing messages, tool results and attachment names with your next prompt.
- ACP sends bounded excerpts from recent messages and earlier requests and tool results. It keeps attachment names and omits attachment bytes.
- You can browse saved conversations offline. ACP imports prior local indexes when you connect each agent. Open older chats with the original agent to capture available replay data.
- Custom commands still use ACP. Select original CLIs through their corresponding built-in harness entries.


## What it does

- Opens two Swing windows: **Agent** (chat conversation) and **Agent Settings**.
- Claude Code, Codex, and Pi use native adapters. Gemini CLI, OpenCode, Devin CLI, Antigravity, DeepSeek Harness, Mistral Vibe, and custom commands use ACP.
- Drives `initialize`, `authenticate`, `session/new`, `session/load`, `session/resume`, `session/prompt`, `session/cancel`, `session/close`, `session/list`, `session/update`, `session/request_permission`, `session/set_config_option`, and `logout` per the ACP v1 contract.
- Attaches the Turboism MCP server as an ACP stdio MCP server so the agent can use the Cubism tools. The HTTP endpoint remains a read-only fallback for agents that only advertise HTTP MCP support.
- Provides an embedded, editable quick-commands workspace including **Create a plugin**, **Install and enable a plugin**, and **Submit a plugin** for Java plugins, Python plugins, and Python scripts (with links to official Turboism plugin documentation, the Python SDK, packaging, local enablement, and the Plugin Directory submission wizard), featuring unsaved-changes leave confirmation, `Esc` keyboard navigation back to the conversation view, and empty-list creation guidance.
- Detects the agent executable on PATH and in common install locations, and persists a small amount of plugin-owned state (selected agent, custom command, durable session id, initial instructions).
- Captures event-driven native Undo checkpoints per turn (including cancelled or failed turns with partial writes) so you can see how many model steps a turn added and undo/redo the whole turn in one click. Checkpoints cover only the primary document's native Undo stack (`CubismHistory.snapshot()`), not independent sub-editor `UndoManager` instances; persisted conversation logs store only read-only step summaries.
- Provides inline `@` model entity mention completion across five Cubism entity kinds (`ArtMesh`, `Warp Deformer`, `Rotation Deformer`, `Part`, and `Parameter`) with case-insensitive fuzzy matching by display name, exact ID, or parent/group summary (up to 50 candidates, mutually exclusive with `/` slash completion), alongside an event-driven, toggleable viewport selection context chip in the composer (bounded to at most 20 selected objects and 20 resolved `@` entities per turn).

## Requirements and compatibility

- Turboism SDK API range `[0.70.20,)`.
- A user-installed ACP v1 compatible agent executable, reachable from PATH or configured as a custom command in **Manage agents…**.
- The bundled `dev.turboism.plugin.mcp` plugin provides the Turboism MCP server when MCP tool access is wanted.
- Requires an installed Cubism Editor host; the plugin does not run inside the standalone preview.

<!-- compatibility:begin -->
**Cubism Editor version support (generated):** all reviewed versions (5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05; 21 exact versions).
Full feature set (reviewed versions): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
Full matrix: [compatibility matrix](../../compatibility/cubism/plugins.md)
<!-- compatibility:end -->

## Install and enable

- The plugin is bundled with Turboism, enabled by default, and published in **Plugin Market**.
- Pick an Agent in the composer; use **Manage agents…** for custom commands.

## How to use

1. Open Agent from the main toolbar.
2. Choose an Agent in the composer; choosing one connects it. Use **Manage agents…** in that menu for executable detection, login/logout, custom commands, or reconnecting.
3. Select the model and reasoning effort in the composer. Use the switch above it to control project access. Green **Read** blocks edits through the ACP bridge. Orange **Write** allows edits such as parameter binding. ACP remembers this choice across sessions.
4. Use **+** to select files or images, or paste clipboard images/files with Ctrl/Cmd+V. Plain text paste and copy/cut keep their normal behavior. Review or remove attachment chips before sending; attachment-only prompts are supported.
5. Type `@` in the composer to search and insert active model entities (`ArtMesh`, `Warp Deformer`, `Rotation Deformer`, `Part`, `Parameter`) by display name, exact ID, or parent group; up to 50 fuzzy-matched candidates are shown and `@` completion is mutually exclusive with `/` slash completion. When objects are selected in Cubism Editor, click the selection chip above the composer to toggle between attaching or pausing viewport selection context for the next prompt (up to 20 selected objects and 20 resolved `@` entities per turn).
6. Use the menu next to **Read/Write** to choose when the agent asks for approval. Open Settings for sign-in and initial instructions. The guide opens on first use. Select **Guide** in the status bar or Settings footer to reopen it. Page 2 explains the controls and project access.
7. Use **Quick commands** for common modeling tasks. **Create a plugin** starts a Turboism extension request for a Java plugin, Python plugin, or Python script. **Install and enable a plugin** packages and guides local installation and enablement. **Submit a plugin** runs submission preflight and prepares the Plugin Directory upload. When the list is empty, the embedded editor guides you to click **Add command**; leaving with unsaved edits prompts for confirmation (**Discard unsaved changes?**), and pressing `Esc` returns to the conversation view.

### Mistral Vibe

1. Install Mistral Vibe with `uv tool install --python 3.14 mistral-vibe`.
2. Run `vibe-acp --setup` to configure access.
3. Refresh the list in **Manage agents…** and select **Mistral Vibe**.

Turboism starts `vibe-acp` and attaches its MCP bridge to the session over stdio.
You can use this integration without editing the Vibe configuration file.

### Tool call appearance

Agent Settings enables **Use cards for tool calls** by default.
Clear the checkbox to show tool names and statuses as text.
The window saves this preference immediately and keeps expanded details visible.

### Plugin authoring, enablement, and upload

- **Write with ACP**: Use **Create a plugin** or ask the agent directly. The agent reads `turboism://guides/plugin-development`, follows the official documentation and public SDK, and writes files in a local project folder. Java plugins build against `dev.turboism:sdk` with `compileOnly`. Python plugins and scripts use Python 3.10+ and the generated `turboism-sdk`.
- **Python manifests**: A Python plugin uses `plugin.json` with `"schemaVersion": 3` (supporting `3`–`5`, default `3`; legacy `2` is still accepted with deprecation warnings), `"language": "py"`, and a relative `entry` file or `entry: "file.py:Symbol"`. A Python script uses `script.json` with `"schemaVersion": 2` under `<turboism.home>/scripts/<script-dir>/`.
- **Package the result**: Java plugins produce a JAR from the template Gradle build. Python plugins produce a ZIP with `plugin.json` at the root or inside one top-level folder. The runtime validates the manifest, permissions, API range, and entry file before installation and rejects unsafe ZIP paths.
- **Enable the plugin**: Open **Turboism → Manage Plugins…** and choose **Install** to select the JAR or ZIP. Confirm the local/unverified-source prompt. A plugin that declares `hotReload` can apply immediately; other plugins require a Cubism restart. Use **Enable** or **Disable** to change the desired state and confirm the effective state after restart. For a user-approved manual Python fallback, copy the complete plugin folder under `<turboism.home>/plugins/<plugin-dir>/`, ensure the plugin ID is not in `disabledPlugins`, and restart Cubism. Scripts need no enablement action; place the script folder under `<turboism.home>/scripts/` and invoke it through `ScriptService`.
- **Submit or upload the plugin**: Use **Submit a plugin** to run preflight checks for ID, version, manifest, language, permissions, license, README, compatibility, and test evidence. Upload the package at [the Plugin Directory submission page](https://turboism.dev/plugins/submit) with direct package upload or GitHub Release import. The wizard runs preflight and opens a review pull request. The directory is curated; submission does not guarantee listing.
- **Approval boundary**: The agent must ask before it writes outside the project, enables a local plugin, or uploads a package to an external service. ACP never receives GitHub credentials from the browser sign-in.

### Images and files

- ACP collapses tool results by default. Expand the activity summary and select a tool to see its output and images. Collapse the tool to release its thumbnails.
- ACP previews message images and standalone local Markdown images. It keeps remote and unreadable image references as text.
- Up to 8 attachments and 4 MiB total per prompt. Image previews are limited to 20 million source pixels and scaled to fit 560×320. File reads and image decoding run in background workers.
- Sending follows the Agent's ACP `promptCapabilities`: images use image content blocks when supported; embedded files use resource blocks when `embeddedContext` is supported. Otherwise selected disk files use local resource links. Clipboard images require image or embedded-resource support; rejection keeps the draft so the user can change the Agent or attachments.
- Selected content is sent to the locally launched Agent process. Its provider may process attachments remotely under that Agent's configuration. Attachments are not persisted in plugin settings.

### MCP attachment

- When the MCP server publishes a stdio launch descriptor, the session attaches `{name:"turboism", command, args, env:[]}` and the bridge adds the persisted bearer token itself. The agent can use read and write tools.
- On HTTP 401, the stdio bridge re-reads the token and retries once only if it changed. If authentication still fails, it reports an authentication error without downgrading to read-only access; users do not need to give the token to the agent.
- When only the HTTP endpoint is usable and the agent advertises HTTP MCP support, the session attaches the endpoint in read-only form; mutating calls stay gated by the bearer token that never leaves the MCP state directory.
- When neither form is usable, the session runs without MCP tools.

### Connected but no reply

“Connected” confirms the ACP handshake. If the agent returns `end_turn` without text, thought, image, or tool events for the current prompt, the plugin reports an empty response instead of “Completed.” Check the selected model, provider credentials, and agent logs before retrying.

OpenCode 1.15.13 can hide a provider authentication failure behind `end_turn` and zero token usage. A local mock-provider comparison confirmed that 1.18.4 returns the authentication error. Update OpenCode and reconnect, then use the reported error to check the model configuration.

## Capabilities

| Capability | User effect |
|---|---|
| `automation.agent.acp` | Connects user-installed ACP-compatible agents over Agent Client Protocol v1. |
| `cubism.editor-history.move` | Moves the active document's native Undo cursor to roll back or redo a turn checkpoint. |
| `cubism.editor-history.read` | Reads the active document's native Undo history snapshots to capture and validate per-turn checkpoints. |
| `mcp.client` | Attaches the local Turboism MCP server to agent sessions over a credential-free stdio bridge, with the HTTP endpoint as a read-only fallback. |
| `ui.window` | Opens the Agent conversation window and the Agent Settings window. |

## Permissions

| Permission | Scope | Why it is requested |
|---|---|---|
| `turboism.action.register` | `application` | Registers the action that opens the Agent window. |
| `turboism.ui.toolbar.main.contribute` | `application` | Adds the Agent button beside Turboism Home on the main toolbar. |
| `turboism.config.plugin.read` | `application` | Restores the selected agent id, custom command, durable session id, and initial instructions. |
| `turboism.config.plugin.write` | `application` | Persists that plugin-owned state; agent credentials and MCP authorization are never stored. |
| `turboism.file.read` | `application` | Detects user-installed agent executables on PATH and in common install directories. |
| `turboism.file.write` | `application` | Stores local session indexes and native Pi sessions, and creates temporary MCP configuration and extension files. |
| `turboism.process.run` | `application` | Launches and supervises the selected agent executable. |
| `turboism.mcp.connection.read` | `application` | Reads the current MCP connection snapshot, including the credential-free stdio launch descriptor, and subscribes to endpoint changes so attached sessions reconnect. |
| `turboism.event.subscribe` | `application` | Subscribes to active project, document, selection, and native Undo history lifecycle events to keep the Agent window target project label, composer selection context chip, model entity index, and per-turn checkpoints current. |
| `turboism.cubism.project.read` | `application` | Reads the active Cubism project and document name to display the target project at the top of the Agent window. |
| `turboism.cubism.selection.observe` | `application` | Observes Editor selection change events to refresh the composer selection context chip without polling. |
| `turboism.cubism.model.observe` | `application` | Observes confirmed model-settings and native Undo history lifecycle events so the ACP Target SDK selector and turn checkpoints refresh without polling. |
| `turboism.cubism.model.read` | `application` | Reads the active Cubism model's Target SDK version, host-supported target versions, and native Undo history snapshots for per-turn checkpoints. |
| `turboism.cubism.model.write` | `application` | Updates the active Cubism model's Target SDK version when changed in the ACP composer, and moves the native Undo cursor when rolling back or redoing a turn checkpoint. |

## Privacy and data

- ACP stores conversation files as plain text under `conversations/<id>/` in its state directory. Protect that directory like your project files.
- `metadata.json` stores agent bindings and positions. `messages.jsonl` stores requests, replies, tool results, timestamps and attachment names. Tool results can contain sensitive data.
- ACP excludes thought events, raw tool inputs and attachment bytes from this archive. It uses local file access without a history server.
- The MCP bearer token never enters an ACP payload, a command-line argument, an environment variable, UI text, or a log message; the stdio bridge reads it inside the MCP plugin state directory.
- Bounded model entity metadata (at most 20 selected objects and 20 resolved `@` entities per turn) is appended to the prompt context sent to the locally launched agent process only when the user enables viewport selection context or uses `@` mentions.
- Prompts and transcript content go only to the locally launched agent process.

## Status and limitations

- Preview plugin: the surface and persisted state format may evolve between releases.
- Agent-side features (durable sessions, model selectors, modes) depend on the capabilities each agent advertises.

## Troubleshooting

- **Connect fails with "Executable not found"**: set a custom command in **Manage agents…**, or install one of the detected agents so it is on PATH.
- **"The agent requires sign-in"**: press **Sign in…** and complete the agent's authentication method, then reconnect.
- **DeepSeek Harness lacks model credentials**. Configure your provider in DeepSeek Harness, then reconnect from **Manage agents…**.
- **Cubism tools unavailable in the session**: the Agent transcript reports whether MCP attached writable (stdio bridge), read-only (HTTP), or not at all. Check that the `dev.turboism.plugin.mcp` plugin is enabled and started.
- **Session could not be loaded**: the stored durable session may be stale; the plugin automatically falls back to a new session.

## Changelog

### 0.68.42

- Externalize built-in ACP agent profiles to `agent-profiles.json`, add per-profile environment variable propagation and fallback argument probing (including Gemini CLI `--acp` with `--experimental-acp` fallback), and expand the built-in catalog to 31 domestic and international ACP agents with bundled monochrome icons.

### 0.68.41

- Add Mistral Vibe as an ACP agent with automatic `vibe-acp` detection, setup login, and bundled MCP attachment.
- Add **Use cards for tool calls** in Agent Settings; disable it to render tool calls as text while preserving expanded details.
- Embed Quick commands in the main Agent window with a **Back to ACP** button; Insert and Send return to the conversation.
- Add an unsaved-changes leave confirmation dialog (**Discard unsaved changes?**), `Esc` keyboard navigation back to the conversation view, and empty-list creation guidance (**Add command**) in the embedded Quick commands editor.
- Fix multi-line tool card borders and duplicate status badges, and remove the white background from question dialog option titles.
- Add the selection-observation permission to keep composer selection context current.

### 0.68.40

- Enhance inline `/` slash completion with case-insensitive fuzzy matching across unified Agent, Local, and Quick commands, preserving ACP command descriptions and input hints, mid-draft token replacement, and `<...>` placeholder selection.
- Add real-time search and an **Insert** action to the Quick Commands dialog, refresh inline completions immediately on save/delete, and allow sending quick commands with staged attachments while idle.
- Add inline `@` model entity mention completion across `ArtMesh`, `Warp Deformer`, `Rotation Deformer`, `Part`, and `Parameter` (fuzzy matching by name, exact ID, or parent group; up to 50 candidates; mutually exclusive with `/` slash completion) and a toggleable event-driven viewport selection context chip (bounded to 20 selected objects and 20 resolved `@` entities per turn), along with the required selection observation permission declaration.

### 0.68.39

- Require confirmation before deleting a session from the context menu or swipe-left action, showing a pinned-session warning when applicable and defaulting to Cancel.
- Prompt before overwriting an existing file when exporting a session transcript to Markdown.
- Add a **Clear search** button to the sidebar search empty state so users can quickly reset a non-matching query.

### 0.68.38

- Replace background descendant polling and grace-period polling in `AcpProcessTransport` with POSIX process-group isolation and event-driven teardown.

### 0.68.37

- Name the Plugin Market delivery in the install-and-enable section alongside the bundled installer.

### 0.68.36

- Title each tool card with the localized short name of the MCP tool and keep the raw `turboism.*` tool id readable beside the status label.
- Localize the short name of all 215 MCP tools for English, Simplified Chinese, Traditional Chinese, Japanese, and Korean.

### 0.68.35

- Repair localized READMEs and align Cubism compatibility documentation with the generated compatibility matrix.

### 0.68.34

- Update the bundled modeling reference guide to reflect `turboism.motion_sync.read` and `turboism.motion_sync.apply` support across Cubism `5.0.00–5.3.05`.

### 0.68.33

- Maximize the ACP window inside the current monitor's work area so the Windows taskbar stays visible.
- Resize the ACP window by dragging its outer shadow or content border.

### 0.68.32

- Remove unused `AcpComposerPlaceholder` class.

### 0.68.31

- Render Markdown tables with exact column widths, continuous grid lines, and balanced word-aware cell wrapping.

### 0.68.30

- Add **Install and enable a plugin** and **Submit a plugin** quick commands and update **Create a plugin** for Java plugins, Python plugins, Python scripts, packaging, Manage Plugins enablement, and Plugin Directory submission.
- Sync the ACP Target SDK selector bidirectionally with Cubism Editor and show the active target project in the window title bar.
- Show a running-tool spinner and elapsed reply duration in the transcript.
- Split the animated session list, transcript pane, attachment strip, and status indicator into dedicated components with hardened EDT and lifecycle behavior.

### 0.68.29

- Add the **Create a plugin** quick command and plugin-development guidance with official documentation and public SDK links.
- Point the bundled Live2D modeling reference to the MCP Live2D concepts and advanced-rigging guides.

### 0.68.28

- Send Codex `capabilities.experimentalApi` so interactive questions reach the user as non-blocking prompts, and keep the turn open until they are answered.
- Accept free-form answers on Codex questions by default, fall back to the prompt title, and separate consecutive agent messages with a blank line.
- Extend the bundled Live2D modeling reference with connectivity, hair, lash, mouth, parameter and atlas rules.

### 0.68.27

- Add quick commands, slash command completion beside the access tab, and Codex Persistent mode.
- Clarify Live2D blink, smile, and breathing guidance in the bundled modeling reference.

### 0.68.26

- Removed the standalone Agent Settings menu entry after consolidating settings into the unified Settings dialog.

### 0.68.25

- Show local messages while the agent restores a conversation. Restore the previous view if the switch fails.
- Keep Cubism modeling context on every turn, including after an agent switch.

### 0.68.24

- Fade in streamed replies and show session creation progress. Require Turboism 0.70.13 for the progress dialog API.

### 0.68.23

- Interrupt the active agent turn by default when submitting with Enter while the agent is working, and bind Shift+Enter and Ctrl+Enter explicitly to newline insertion.

### 0.68.22

- Support deleting sessions by swiping left or using the right-click context menu, removing both the local ACP conversation and the corresponding agent session.

### 0.68.21

- Expand the bundled Live2D modeling reference with eye sclera-mask blink/smile articulation, mouth layering/clipping and oral perspective, 4-parameter brow separation, eye/chest/garment Blend Shape physics, breathing scaling, and detachable garment toggles.

### 0.68.20

- Add an optional proxy address setting in Agent Settings, inherit OS system proxies with loopback bypass, and read the Windows user `PATH` during agent discovery.

### 0.68.19

- Hand off conversations, interrupt active turns and use Antigravity tools.

### 0.68.18

- Use the new ACP window and save the read or write mode for each project.

### 0.68.17

- Guide agents through reference model selection and PSD import.

### 0.68.16

- Send short modeling guidance once per session and refresh the SDK constraint after changes.

### 0.68.15

- Sync bundled `modeling-reference.md` with the latest MCP ArtMesh meshing and visual inspection guidance.

### 0.68.14

- Raise the API floor to `0.70.7` and add a three-page onboarding guide built on the shared Turboism card window covering ACP capabilities, local credential boundaries, and read-only preference extraction from existing `.cmo3` projects.
- Streamline the ACP modeling surface and expand the bundled Live2D rigging, VBridger, eye blink, and preference-extractor skills.

### 0.68.13

- Allow changing model, thinking level, and permissions while an agent turn is in progress.

### 0.68.12

- Unify settings and agent management with coordinated connection controls.

### 0.68.11

- Pi's native agent derives thinking levels from model metadata, and the composer marks only fast and plan as active modes.

### 0.68.10

- Improve desktop transitions and detect custom DeepSeek installations on Windows.

### 0.68.9

- Improve Antigravity discovery and DeepSeek model selection.

### 0.68.8

- Render Markdown tables and improve code block contrast.
- Report transcript errors and recognize the agy CLI.

### 0.68.7

- Consolidate SHA-256 computation for ACP clients and the local session index.

### 0.68.6

- Update the Cubism 5.3.05 compatibility declaration.

### 0.68.4

- Move the bundled Pi MCP extension resource from `native/` to `extensions/` to satisfy plugin package content inspection.

### 0.68.1

- Bound UI teardown through the framework scheduler; reject stale queued window opens after disable or re-enable.

### 0.1.0

- Initial release.

## Support and license

- Report issues through the Turboism support channels.
- Distributed under the same license as Turboism.

## Composer controls

- The Agent selector uses the selected agent's own icon; custom agents use a terminal fallback.
- Model, reasoning effort, and permissions use text selectors without icons. Their available values come from ACP `configOptions`.
- Fast mode (lightning) and plan mode (checklist) use icon-only controls, with the current value in the tooltip and accessible label. Only controls advertised by the connected agent are shown; support can differ by agent, adapter version, model, or session. Missing controls do not imply an installation error. Other session modes retain text selectors.
- Thinking and consecutive tool/command activity use text disclosure rows without decorative icons.

## UI inspiration and credits

Parts of this plugin's chat UI are inspired by [Paseo](https://github.com/getpaseo/paseo): the compact composer, Agent identity icons, capability-dependent mode controls, and collapsible thinking/tool activity. The Swing implementation is maintained by Turboism.

Agent icon sources, upstream revisions, modifications, and licenses are documented in [Agent icon acknowledgements](src/main/resources/META-INF/licenses/agent-icons.md). Paseo's license and third-party notice and Lobe Icons' MIT license are bundled with the plugin. Agent names and logos belong to their respective owners; this plugin is not affiliated with or endorsed by Paseo or those providers.

### Initial instructions and references

ACP identifies the active Live2D Cubism project and Turboism as the default context on every turn, including after session restoration. For general preference requests, ACP asks the agent to use modeling examples from the conversation and Turboism MCP.

On the first turn, ACP also sends the target SDK, user instructions, and a short guide. The guide points to `turboism://guides/modeling-reference` and the Turboism and Live2D documentation. When the user changes the target SDK, ACP includes the new constraint with the next message.

Functional icons use Lucide v0.468.0 consistently; provider marks retain their own branding. Draft images use cropped thumbnail cards. File cards show a middle-truncated filename, a file-type label, and the complete filename in the removal tooltip.

Tool images retain typed image/resource data and now carry a bounded thumbnail label tied to the ACP tool call. A complete render result may display its tool-reported capture, document/model, revision, dimensions and valid crop offset. Pose-grid frames are matched by exact imageContentIndex, including reordered frame metadata; ambiguous, missing, oversized or separately delivered metadata falls back to tool identity only. Labels are redacted before truncation and do not assert freshness, visual quality or model consumption. Agent message images retain their existing presentation.

The bundled Pi MCP bridge offers protocol 2025-11-25 and uses the supported initialize response version for all later HTTP requests/notifications. Initialization does not send a premature version header; configured stale version headers cannot override negotiation. Known 2025-06-18/2025-03-26/2024-11-05 responses remain supported; unknown versions stop before discovery. These paths have offline fake-provider/stdio/HTTP and Swing-component evidence, not complete real-CLI or Cubism acceptance.


ACP tool updates without nonempty `content` fall back to `rawOutput`: MCP images and embedded resources remain typed, and ordinary receipts remain readable and redacted. Existing `content` takes precedence without merging raw images. This display fallback preserves the agent-reported tool status and does not prove host commitment or model image consumption.
