# Turboism Plugin Development Guide (Turboism MCP)

Use this guide to choose, write, package, test, install, enable, and submit a Turboism plugin.
Official documentation and the public SDK are authoritative. Full-lifecycle Python plugins and Python scripts require Turboism Beta `0.70.17+` (Stable `0.70.16` does not include the Python runtime) and are documented on the Beta documentation channel; the repository runtime source defines any runtime detail not yet covered on the documentation site.
Read the linked official pages before you fix API details, versions, or manifests.

## Official sources

> **Channel note:** The Stable documentation channel (`0.70.16`) covers general and Java plugin development only and does **not** include Python SDK documentation. Full-lifecycle Python plugins and Python scripts require Turboism `0.70.17` Beta or later; use the Beta links below for Python SDK and runtime specs.

| Source | Use |
|---|---|
| [Build a plugin overview](https://turboism.dev/docs/en/build-a-plugin/overview) | Entry page for extension paths and the first-plugin tutorial (Stable). |
| [LLM coding context](https://turboism.dev/docs/en/build-a-plugin/llm-coding-context) | Vendor-neutral brief, project boundaries, and verification expectations (Stable). |
| [Quick start](https://turboism.dev/docs/en/build-a-plugin/quick-start) | Standalone Java plugin template setup and minimal skeleton (Stable). |
| [Build your first plugin](https://turboism.dev/docs/en/build-a-plugin/first-plugin) | Guided Java plugin tutorial from template to installed, tested plugin (Stable). |
| [Plugin interfaces](https://turboism.dev/docs/en/build-a-plugin/plugin-interfaces) | Services, actions, menus, settings, and events (Stable). |
| [Plugin manifest and packaging](https://turboism.dev/docs/en/build-a-plugin/manifest) | Java plugin descriptor schema, permissions, resources, i18n, and packaging (Stable). |
| [Key mechanisms](https://turboism.dev/docs/en/build-a-plugin/key-mechanisms/lifecycle-and-cleanup) | Lifecycle, cleanup, permissions, availability, threads, tasks, and load failures (Stable). |
| [SDK API guide (Stable)](https://turboism.dev/docs/en/reference/sdk-api) | Public SDK architecture, object model, and version admission (Stable). |
| [SDK API guide (Beta)](https://turboism.dev/docs/en/beta/reference/sdk-api) | Public SDK architecture, Python API floors (`0.70.17+`), and Beta additions. |
| [Python SDK & Plugins (Beta)](https://turboism.dev/docs/en/beta/build-a-plugin/python-sdk) | Authoritative Beta Python plugin manifest schema, runtime IPC, sandbox, and script specification. |
| [Build your first Python plugin (Beta 0.70.17+)](https://turboism.dev/docs/en/beta/build-a-plugin/python-first-plugin) | Guided Python plugin tutorial from template to installed ZIP package. |
| [Python Local Development & Code Completion (Beta)](https://turboism.dev/docs/en/beta/build-a-plugin/local-development) | Local Python environment, wheel setup, and IDE completion guide. |
| [Hosted Python SDK API Reference](https://turboism.dev/docs/python-sdk/index.html) | Generated `turboism` Python SDK modules, classes, and signatures. |
| [Plugin template](https://github.com/turboism/turboism-plugin-template) | Standalone Java plugin project template. |
| [Python plugin template](https://github.com/turboism/turboism-python-plugin-template) | Standalone Python plugin project template. |
| [SDK source and plugin author guide](https://github.com/turboism/Turboism/tree/main/sdk) | Public SDK modules, contracts, and repository annotations. |
| [Python SDK and scripting setup](https://github.com/turboism/Turboism/blob/main/docs/en/README.md#python-sdk--scripting) | Python 3.10+ setup and script entry rules. |
| [Plugin Directory submission](https://turboism.dev/plugins/submit) | Direct package upload or GitHub Release import with preflight and review. |
| [Plugin Directory](https://turboism.dev/plugins) | Curated plugin catalog and listing policy. |

## 1. Choose the extension path

Confirm the requested path before you scaffold a project.

| Path | Runtime model | Use it for |
| :--- | :--- | :--- |
| Java plugin | In-process Java 17 JAR with the public SDK lifecycle, manifest, permissions, and services. | Deep in-process integration, Java services, Swing/AWT UI contributions, per-frame hooks, and event subscribers. |
| Python plugin | Out-of-process Python 3.10+ lifecycle worker with full `.pyi` stubs and the `turboism` SDK. | Fast local plugin development, automation, editable Python packages, and services with persistent callbacks. |
| Python script | One-shot out-of-process Python execution managed by a host plugin. | Bounded project automation and repeatable tasks that a plugin invokes through `ScriptService.run`. |
| MCP | First-party loopback server for trusted external clients. | External agent and tool access. It is not an in-process plugin API. |
| ACP | First-party agent chat window that connects a user-installed agent to Turboism MCP. | Conversation and workflow control. It is not an in-process plugin API. |

- Do not substitute one path for another. Ask the user to choose when the request is ambiguous.
- Python workers run in a separate CPython process. Every SDK call passes a permission check in the host.
- Discovery alone never runs a script or plugin callback.

## 2. Python SDK and runtime

### 2.1 Runtime setup

- Use Python 3.10 or later. Configure or verify the interpreter in **Settings → Performance**.
- The runtime resolves the interpreter in this order:
  1. The `turboism.python.executable` system property.
  2. The managed interpreter under `<turboism.home>/python/runtime/` or `<turboism.home>/python/venv/`.
  3. The `TURBOISM_PYTHON_EXECUTABLE` environment variable.
  4. `python3` or `python` on the system `PATH`.
- Set `-Dturboism.python.enabled=false` to disable the Python host.
- Every full-lifecycle Python plugin runs in its own dedicated companion CPython worker process bound to the plugin's disposable lifecycle scope. One-shot Python scripts with elevated OS permissions also spawn a dedicated worker via `spawnWorker`, while standard scripts share a managed worker. All workers use authenticated local IPC, MessagePack frames, and shared-memory arrays.
- Python objects use snake_case wrappers over the generated Java SDK. Install the generated package for full type hints in an external editor.

### 2.2 Install the Python SDK

- For an external Python project, install the published package:

```bash
python -m pip install turboism-sdk
```

- Add the optional scientific extra for zero-copy NumPy shared-memory views:

```bash
python -m pip install "turboism-sdk[scientific]"
```

- Inside this repository, generate the Python package and PEP 621 distribution layout:

```bash
./gradlew :runtime:generatePythonSdkBindings
```

- Read the generated distribution under `build/python-sdk-dist/`. The runtime also embeds the generated `turboism` package for plugin and script workers.
- The package includes `.pyi` stubs, `authoring_transaction`, `subscribe_event`, permission-checked SDK calls, and shared-memory views.

### 2.3 Python SDK example

```python
from turboism import active_context, authoring_transaction
from turboism.cubism.id import ParameterId

ctx = active_context()
model = ctx.cubism().model().active()
parameter = model.parameters().find_by_id(ParameterId("ParamAngleX"))
if parameter is not None:
    with authoring_transaction("Set test angle"):
        parameter.set_value(15.0)
```

- Use `authoring_transaction(...)` for grouped writes that need one host transaction boundary (read-through, deferred-commit; nested blocks are rejected).
- Keep callbacks short. Use supported immutable snapshots and shared-memory arrays for bulk numerical data.
- Declare every SDK permission that your code uses. The runtime validates against the `PermissionIds` catalog (currently `99` canonical permissions, including `BeforeVeto` intercept permissions) and rejects undeclared calls.

### 2.4 Async futures (`SdkFuture`), thread affinity, cancellation (`ScriptCancelledError`), host streams, closable proxies, and `Charset` mapping

- **`SdkFuture` and UI-thread affinity (`scripts/python-sdk-thread-affinity-manifest.json`)**: Asynchronous SDK methods such as `bake_physics_async` (`CubismModel.bakePhysicsAsync`), `bake_motion_sync_async` (`CubismModel.bakeMotionSyncAsync`), and `analyze_audio_headless_async` (`MotionSyncService.analyzeAudioHeadlessAsync`) return an `SdkFuture` so heavy simulation or audio analysis runs off the Swing EDT before committing results (keyframe bakes commit in one native Undo step). Methods declared `FORBIDS_UI_THREAD` in `scripts/python-sdk-thread-affinity-manifest.json` — `CubismModel.bakePhysics` (`bake_physics`), `CubismModel.bakeMotionSync` (`bake_motion_sync`), and `MotionSyncService.analyzeAudioHeadless` (`analyze_audio_headless`) — throw `IllegalStateException` if called synchronously on the Swing EDT. Methods declared `UI_THREAD_EXEMPT` — `MotionSyncService.analyzeAudioHeadlessAsync` (`analyze_audio_headless_async`), `MotionSyncService.headlessEngineInfo` (`headless_engine_info`), `CanvasOverlaySurface.clearScene` (`clear_scene`), `CanvasOverlaySurface.setScene` (`set_scene`), `TextureAtlasEditorSession.openEditor` (`open_editor`), `TextureAtlasEditorSession.confirmEditor` (`confirm_editor`), `TextureAtlasEditorSession.cancelEditor` (`cancel_editor`), `PhysicsSimulatorService.openWindow` (`open_window`), `NativeExpressionPoseService.openWindow` (`open_window`), `NativeExpressionPoseService.closeWindow` (`close_window`), and `NativeExpressionPoseService.openProject` (`open_project`) — are exempt from UI-thread marshaling and may be invoked without EDT affinity restrictions. `SdkFuture` supports `done()`, `cancelled()`, `result(timeout)`, `exception(timeout)`, `cancel()`, `add_done_callback(...)`, and `await`.
- **`ScriptCancelledError`**: Import from the root package (`from turboism import ScriptCancelledError`). The runtime raises `ScriptCancelledError` in Python script workers when the host requests cooperative cancellation, allowing scripts to catch it for deterministic cleanup before exiting.
- **`SdkInputStream`**: Import from the root package (`from turboism import SdkInputStream`); do **not** import from the private internal module `turboism._runtime`. Host `java.io.InputStream` handles are exposed through `SdkInputStream`, a chunked, lifecycle-managed proxy supporting context-manager cleanup (`with stream:`), `read(size)`, `read_all_bytes()`, `close()`, and `closed`. Always close streams via `with stream:` or `close()` to release host handles.
- **`SdkWritableStream`**: Import from the root package (`from turboism import SdkWritableStream`). Host `java.io.OutputStream` parameters map to the `SdkWritableStream` protocol, which defines `write(data: bytes, /)` so Python sinks (such as `io.BytesIO`, binary file objects, or custom writable objects implementing `write(data: bytes, /)`) receive streamed chunks directly from the host.
- **`ClosableSdkObject`**: Import from the root package (`from turboism import ClosableSdkObject`). Remote host SDK handles implementing `AutoCloseable` / `Closeable` inherit from `ClosableSdkObject`, which provides `close()` and Python `with` context-manager cleanup (`__enter__` / `__exit__`).
- **`java.nio.charset.Charset` mapping**: Java `java.nio.charset.Charset` parameters and return values map directly to Python `str` charset names (for example, `"UTF-8"`), encoded and decoded automatically by the gateway wire codec (`Charset.forName(...)` / `charset.name()`).

## 3. Write a Python plugin

### 3.1 Package layout and manifest

Place a full-lifecycle Python plugin directory at `<turboism.home>/plugins/<plugin-dir>/`.
The directory must contain a regular `plugin.json` at its root.

```text
my-python-plugin/
  plugin.json
  cubism-versions.json   # required by Plugin Directory preflight when requiresCubism is true
  main.py
  README.md
  helpers.py
```

The manifest must be UTF-8 JSON with `schemaVersion` `2` through `5`.
Use only supported schema fields; `PluginDescriptorParser` validates strictly against the declared `schemaVersion` tier and rejects unknown fields (including inside `python`).
`PythonPluginManifestReader.normalizeLegacyV2()` runs **only** when `schemaVersion == 2`. When `schemaVersion` is `3`, `4`, or `5`, legacy v2 shorthands (`hotReload`, bare string `authors`/`permissions`, and legacy `dependencies` fields `versionRange`/`optional`) are **not** normalized and are rejected at load time.

| Field | Tier | Required | Type and rules |
| :--- | :--- | :--- | :--- |
| `format` | 2–5 | No | Canonical manifest format `"turboism.plugin.meta"`; defaults to `"turboism.plugin.meta"` when omitted. |
| `schemaVersion` | 2–5 | Yes | Integer `2` through `5`. `PythonPluginManifestReader.normalizeLegacyV2()` runs **only** when `schemaVersion == 2`. |
| `id` | 2–5 | Yes | Stable dotted plugin identifier, 1–128 characters. Use reverse-domain style, such as `dev.example.angle-tools`. |
| `name` | 2–5 | Yes | Display name, 1–256 characters. |
| `version` | 2–5 | Yes | Plugin version string, 1–128 characters. Use strict `MAJOR.MINOR.PATCH` SemVer for directory releases. |
| `language` | 2–5 | Yes | `"py"` or `"python"` (canonical `"py"`; the parser also accepts `"python"`). |
| `entry` | 2–5 | Yes | Relative path to the entry `.py` file. Append `:Symbol` to select an entry attribute. Declaring `entrypoints` in a Python manifest is rejected. |
| `description` | 2–5 | No | Short description, up to 2048 characters. |
| `turboismApi` | 2–5 | Yes (v3+) | Open-ended API range preferred, such as `"[0.70.17,)"` for Python runtime compatibility or `"[0.70.19,)"` when using `0.70.19` additions. Required when `schemaVersion` is `3`, `4`, or `5` (must declare an explicit version range). Only `schemaVersion == 2` may omit `turboismApi` (or set it to `null`), falling back to the deprecated default `[0.70.0,1.0.0)` with a deprecation warning. |
| `authors` | 2–5 | No | Canonical `{"name", "email"}` objects in schema `2`–`5`. Bare string shorthand is accepted **only** in schema `2`. |
| `license` | 2–5 | No | License text or identifier. Default is `Unspecified`. |
| `website` | 2–5 | No | Absolute HTTP(S) project URL, up to 1024 characters. |
| `resources` | 2–5 | No | Normalized relative resource root prefixes ending in `/`. Defaults to `[]`. |
| `i18n` | 2–5 | No | Optional `{"baseName", "locales"}` localization bundle descriptor. |
| `dependencies` | 2–5 | No | Canonical `{"id", "version", "type", "ordering", "reason"}` objects in schema `2`–`5`. Legacy `{"id", "versionRange", "optional"}` shorthand is accepted **only** in schema `2`. |
| `permissions` | 2–5 | No | Up to 100 canonical `{"id", "scope", "reason"}` objects in schema `2`–`5`. Bare string permission IDs are accepted **only** in schema `2`. |
| `capabilities` | 2–5 | No | Optional declared capability identifiers. |
| `environment` | 2–5 | No | `{"requiresCubism", "ui"}` object. Omitting `environment` or setting it to `null` defaults `requiresCubism` to `true` across all schema versions (`2`–`5`) in both the local runtime and Plugin Directory preflight; only an explicit `environment` object that omits `requiresCubism` defaults it to `false` in schema `3`–`5`. Local runtime defaults `ui` to `"swing"`. Whenever `requiresCubism` is `true`, Plugin Directory preflight requires a root `cubism-versions.json` sidecar file. Declare `requiresCubism` explicitly in `plugin.json`. |
| `lifecycle` | 2–5 | No | `{"hotReload": boolean}` (default `false`). Required form for hot reload in schema `3`–`5`; top-level `hotReload` is accepted **only** in schema `2` and cannot be combined with `lifecycle`. |
| `python` | 2–5 | No | Optional `{"requiresPython", "vendorDir"}` object. `requiresPython` is a PEP 440 version specifier string (1–128 characters); `vendorDir` is a relative directory inside the plugin root (1–512 characters; defaults to `vendor/` if present). Unknown keys, symlinks, reparse points, absolute paths, and `..` traversal are rejected. |
| `category` | 3–5 | Yes (v3+) | Lowercase kebab-case token (2–32 characters), e.g. `"modeling"`, `"workflow"`, `"integration"`, `"development"`. Required when `schemaVersion` is `3`, `4`, or `5`. |
| `tags` | 3–5 | No | Up to 12 lowercase kebab-case tokens (2–32 characters). Defaults to `["python"]` when omitted. |
| `eventExports` | 4–5 | No | Public cross-plugin event declarations `{"id", "contractVersion", "eventType"}`. For `PluginCustomEvent` envelopes, set `"eventType": "dev.turboism.sdk.event.PluginCustomEvent"`. |
| `eventImports` | 4–5 | No | Consumed cross-plugin event declarations `{"provider", "eventId", "contractVersion", "eventType", "required"}`. |
| `eventContracts` | 5 | No | Embedded public event contract artifacts `{"id", "version", "artifact", "sha256"}`. |

#### Schema v2 legacy shorthand vs. schema v3–v5 canonical fields

`PythonPluginManifestReader.normalizeLegacyV2()` runs **only** when `schemaVersion == 2`. Do not mix v2 shorthands into schema `3`–`5`:

| Legacy v2 shorthand (`schemaVersion: 2` only) | Canonical form (required in `schemaVersion` `3`–`5`) |
| :--- | :--- |
| `"hotReload": true` | `"lifecycle": { "hotReload": true }` |
| `"authors": ["Your Name"]` | `"authors": [{ "name": "Your Name" }]` |
| `"permissions": ["turboism.action.register"]` | `"permissions": [{ "id": "turboism.action.register", "scope": "application", "reason": "..." }]` |
| `"dependencies": [{ "id": "...", "versionRange": "...", "optional": true }]` | `"dependencies": [{ "id": "...", "version": "...", "type": "optional", "ordering": "after" }]` |

- Use canonical permission IDs only. The runtime validates each ID against the public `PermissionIds` catalog (`99` permissions).
- Put `id` values in `dependencies` in the standard dotted plugin-ID form.
- Set `lifecycle.hotReload: true` (or legacy `hotReload: true` in schema `2`) only when repeated `init`/`enable`/`disable`/`shutdown` cycles release every registration.
- Keep the manifest at or below `64 KiB`.

#### Root `cubism-versions.json` sidecar and `turboism-plugin` CLI

When a Python plugin has `requiresCubism: true` (the default when `environment` is omitted or `null`), include a UTF-8 JSON sidecar file named `cubism-versions.json` at the plugin root (next to `plugin.json`). Both `PythonPluginZipInstaller` and Plugin Directory preflight validate this sidecar against `CubismVersionSidecar` rules; omitting it when `requiresCubism` is `true` triggers the `zip.cubismVersions` preflight error:

```json
{
  "format": "turboism.plugin-cubism-versions/v1",
  "plugin": "dev.example.angle-tools",
  "supportedVersions": ["5.0.00", "5.1.00", "5.2.00", "5.3.05"],
  "fullFeatureVersions": ["5.3.05"]
}
```

- `format` must be `"turboism.plugin-cubism-versions/v1"` and `plugin` must match `plugin.json`'s `id`.
- `supportedVersions` is a required non-empty list of exact Cubism Editor versions (up to `256` entries); `fullFeatureVersions` is optional and must be a subset of `supportedVersions`. Keep `cubism-versions.json` at or below `64 KiB`.
- Use the official zero-dependency `turboism-plugin` CLI shipped with `turboism-sdk` (also runnable in-repo via `python3 scripts/python_sdk_template/plugin_cli.py`) to scaffold, validate, and package Python plugins locally:
  - `turboism-plugin init --id dev.example.angle-tools --cubism-versions 5.2.00,5.3.05 --full-feature-versions 5.3.05` generates `plugin.json` (default `schemaVersion: 3`) and the root `cubism-versions.json` sidecar.
  - `turboism-plugin validate <dir-or-zip>` runs offline preflight checks on `plugin.json`, `cubism-versions.json`, entrypoints, and ZIP safety rules before upload. It rejects retired plugin IDs with `PLUGIN_RETIRED_ID`, requires `category` when `schemaVersion >= 3` (reporting `PLUGIN_META_MISSING` when omitted), and resolves the effective `requiresCubism` default via `_resolve_requires_cubism` (omitting `environment` or setting it to `null` defaults to `true`, while an explicit `environment` object without `requiresCubism` defaults to `false` in schema `3`–`5` and `true` in schema `2`).
  - `turboism-plugin package <dir>` validates first and builds a deterministic `.zip` archive with a `.sha256` checksum sidecar.
  - **Public CLI export surface (`turboism.plugin_cli.__all__`)**: `turboism.plugin_cli` narrows its public export surface to `__all__ = ("main",)` (supporting the `turboism-plugin = "turboism.plugin_cli:main"` entrypoint and direct script invocation). Do not rely on wildcard imports or internal `_plugin_cli_*` helpers as stable public API.

### 3.2 Entrypoints and hooks

- With `entry: "main.py"`, the loader accepts one of these module forms:
  - Module-level functions `init(context)`, `enable()`, `disable()`, and `shutdown()`.
  - A `create_plugin()` factory that returns the plugin object.
  - A class named `Plugin`; the loader instantiates it.
- With `entry: "main.py:DemoPlugin"`, the loader reads `DemoPlugin`. It calls the attribute when it is callable.
- Provide callable `init(ctx)`, `enable()`, `disable()`, and `shutdown()` hooks on the target as needed.
- `init(ctx)` runs once during plugin initialization. Save `ctx` for later lifecycle calls.
- `enable()` runs when the plugin starts. Register actions, menus, event subscriptions, and tasks here.
- `disable()` runs before teardown. Close registrations and stop optional work here.
- `shutdown()` releases plugin-owned resources. Do not use `ctx` after shutdown.
- **Phase-aware callback cleanup**: The Python gateway tracks registrations and associated Python callback IDs by lifecycle phase (`init()` vs `enable()`). Registrations and callbacks created during `enable()` are automatically drained and closed in LIFO order when `disable()` completes, whereas handles created during `init(ctx)` persist across `disable()` / `enable()` cycles and are drained during `shutdown()`. Still close registrations explicitly in `disable()` or enroll them in `ctx.disposable_scope()` for deterministic teardown.
- **Off-EDT execution and `EventThreadAffinity.UI` fail-fast policy**: Python callbacks run off the Swing event dispatch thread across IPC. Out-of-process Python event subscribers do **not** support `EventThreadAffinity.UI` — passing `thread_affinity=EventThreadAffinity.UI` (or `"UI"`) is rejected fail-fast by the gateway (`PythonSdkGatewaySession.requirePythonThreadAffinity` throws `UnsupportedOperationException`). Always subscribe with `EventThreadAffinity.ASYNC` (the default `thread_affinity`) and marshal UI updates through `UiScheduler.runOnUiThread` or model writes through `AuthoringTransactionService`.

### 3.3 Minimal Python plugin examples

`plugin.json` (schema v2 — legacy shorthand):

```json
{
  "schemaVersion": 2,
  "id": "dev.example.angle-tools",
  "name": "Angle Tools",
  "version": "1.0.0",
  "description": "Bump the active model angle from an action.",
  "language": "py",
  "entry": "main.py:AngleToolsPlugin",
  "turboismApi": "[0.70.17,)",
  "authors": ["Your Name"],
  "license": "MIT",
  "permissions": [
    "turboism.cubism.model.read",
    "turboism.cubism.model.write",
    "turboism.cubism.parameter.read",
    "turboism.action.register"
  ]
}
```

`plugin.json` (schema v4 — canonical form for `0.70.19+`):

```json
{
  "format": "turboism.plugin.meta",
  "schemaVersion": 4,
  "id": "dev.example.angle-tools",
  "name": "Angle Tools",
  "version": "1.0.0",
  "description": "Bump the active model angle and exchange custom events.",
  "category": "workflow",
  "tags": ["python", "parameters"],
  "language": "py",
  "entry": "main.py:AngleToolsPlugin",
  "turboismApi": "[0.70.19,)",
  "authors": [{ "name": "Your Name" }],
  "license": "MIT",
  "lifecycle": { "hotReload": true },
  "environment": { "requiresCubism": true, "ui": "swing" },
  "permissions": [
    {
      "id": "turboism.cubism.model.read",
      "scope": "application",
      "reason": "Reads active model parameters."
    },
    {
      "id": "turboism.cubism.model.write",
      "scope": "application",
      "reason": "Updates ParamAngleX."
    },
    {
      "id": "turboism.cubism.parameter.read",
      "scope": "application",
      "reason": "Finds ParamAngleX by ID."
    },
    {
      "id": "turboism.action.register",
      "scope": "application",
      "reason": "Registers the Bump Angle X action."
    }
  ],
  "eventExports": [
    {
      "id": "dev.example.angle-updated",
      "contractVersion": "1.0.0",
      "eventType": "dev.turboism.sdk.event.PluginCustomEvent"
    }
  ]
}
```

`main.py`:

```python
from turboism.action import ActionRegistry
from turboism.cubism.id import ParameterId


class AngleToolsPlugin:
    def init(self, ctx):
        self.ctx = ctx
        self.registration = None

    def enable(self):
        def bump(_action_context):
            model = self.ctx.cubism().model().active()
            parameter = model.parameters().find_by_id(ParameterId("ParamAngleX"))
            if parameter is not None:
                parameter.set_value(parameter.get_value() + 5.0)

        self.registration = self.ctx.actions().register(
            "example.angle.bump",
            ActionRegistry.Action.of("example.angle.bump", "Bump Angle X", bump),
        )

    def disable(self):
        if self.registration is not None:
            self.registration.close()
            self.registration = None

    def shutdown(self):
        self.ctx = None
```

- Check that permission IDs and SDK method names exist in the installed SDK version.
- Test repeated enable/disable cycles and shutdown cleanup. The runtime logs unhandled callback exceptions.
- Do not depend on runtime internals, host windows, reflection bridges, or another plugin's private classes.

### 3.4 Cross-plugin events (`PluginCustomEvent`) and `BeforeVeto` interception

- **Cross-plugin `PluginCustomEvent` and `@subscribe_event` options**: Plugins using `schemaVersion` `4` or `5` can exchange pure-data envelopes across Java and Python plugins without sharing JVM bytecode by declaring `eventExports` on the publisher and `eventImports` on the subscriber. Decorate handlers on the plugin entrypoint class with `@subscribe_event(PluginCustomEvent, provider_id=..., event_id=..., thread_affinity=..., failure_boundary=..., no_failure_interception=...)`; the runtime automatically discovers and registers `@subscribe_event` handlers on the plugin entrypoint during plugin load, so do **not** also call `register_event_subscribers(ctx, self)` on the entrypoint or each event will fire twice. Call `register_event_subscribers(ctx, helper)` manually only for standalone non-entrypoint helper objects; it returns a `list[Registration]`, so iterate over the returned list to close each registration handle in `disable()` or enroll each handle in `ctx.disposable_scope()`. The `thread_affinity` parameter defaults to `EventThreadAffinity.ASYNC` (`EventThreadAffinity.UI` is rejected fail-fast for Python subscribers; marshal UI or model work via `UiScheduler.runOnUiThread` or `AuthoringTransactionService`). Pass `no_failure_interception=True` on `@subscribe_event(...)` only when a handler explicitly opts out of `@ExceptionAdvice` failure interception so failures fall through directly to runtime structured containment.
- **Payload bounds**: `PluginCustomEvent` payloads must contain only pure data (`None`, booleans, numbers, strings, `bytes`, lists, and string-keyed dicts) within strict runtime limits: maximum nesting depth `16`, maximum `256` total entries, and maximum `256 KiB` estimated payload size.
- **Cancellable `BeforeVeto` interception**: Synchronous `BeforeVeto` events (`ProjectFileLifecycleEvent.BeforeVeto`, `DocumentArchiveLifecycleEvent.BeforeVeto`, `EditorExitEvent.BeforeVeto`, `HistoryLifecycleEvent.BeforeVeto`, `EditorClipboardLifecycleEvent.BeforeVeto`, `TextureAtlasLifecycleEvent.BeforeVeto`, `ModelImageLifecycleEvent.BeforeVeto`, `BackupLifecycleEvent.BeforeVeto`, `ExportLifecycleEvent.BeforeVeto`, `ImportLifecycleEvent.BeforeVeto`, `ExternalAppLinkLifecycleEvent.BeforeVeto`, `EditSessionLifecycleEvent.BeforeVeto`, `TemporaryDeformLifecycleEvent.BeforeVeto`, `ModelObjectLifecycleEvent.BeforeVeto`, `AuthoringTransactionLifecycleEvent.BeforeVeto`, `PhysicsSettingsLifecycleEvent.BeforeVeto`, `PhysicsSimulatorLifecycleEvent.BeforeVeto`, `PhysicsBakeLifecycleEvent.BeforeVeto`, `ModelTemplateLifecycleEvent.BeforeVeto`, `MeshEditLifecycleEvent.BeforeVeto`, `PsdTextureReplaceLifecycleEvent.BeforeVeto`, `AnimationResourceLifecycleEvent.BeforeVeto`, `ParameterControllerLifecycleEvent.BeforeVeto`, `ParameterStructureLifecycleEvent.BeforeVeto`, `ShapeCopyPasteLifecycleEvent.BeforeVeto`, `AnimationParameterBookmarkLifecycleEvent.BeforeVeto`, `AnimationParameterGroupLifecycleEvent.BeforeVeto`, `OwViewerLifecycleEvent.BeforeVeto`, `MirrorRelationLifecycleEvent.BeforeVeto`, `DeformBrushLifecycleEvent.BeforeVeto`, `ModelingGuideLifecycleEvent.BeforeVeto`, `ArtMeshMirrorLifecycleEvent.BeforeVeto`, `ModelingTempSnapshotLifecycleEvent.BeforeVeto`, `ModelingSoloLifecycleEvent.BeforeVeto`, `DeformPathLifecycleEvent.BeforeVeto`, `ModelExtensionLifecycleEvent.BeforeVeto`, `BlendShapeLifecycleEvent.BeforeVeto`, `ModelingCommandLifecycleEvent.BeforeVeto`, `ActionInvocationEvent.BeforeVeto`, and `WorkspaceLifecycleEvent.BeforeVeto`) allow plugins to veto operations via `event.cancel(reason)`. Subscribing to a `BeforeVeto` event requires the corresponding intercept permission from the `99`-entry `PermissionIds` catalog (`turboism.cubism.project.intercept`, `turboism.cubism.archive.intercept`, `turboism.cubism.editor.intercept`, `turboism.cubism.history.intercept`, `turboism.cubism.clipboard.intercept`, `turboism.cubism.texture-atlas.intercept`, `turboism.cubism.model-image.intercept`, `turboism.cubism.backup.intercept`, `turboism.cubism.export.intercept`, `turboism.cubism.import.intercept`, `turboism.cubism.external-app-link.intercept`, `turboism.cubism.edit-session.intercept`, `turboism.cubism.temporary-deform.intercept`, `turboism.cubism.model-object.intercept`, `turboism.cubism.authoring-transaction.intercept`, `turboism.cubism.physics-settings.intercept`, `turboism.cubism.physics-simulator.intercept`, `turboism.cubism.physics-bake.intercept`, `turboism.cubism.model-template.intercept`, `turboism.cubism.mesh-edit.intercept`, `turboism.cubism.psd-replace.intercept`, `turboism.cubism.animation-resource.intercept`, `turboism.cubism.parameter-controller.intercept`, `turboism.cubism.parameter-structure.intercept`, `turboism.cubism.shape-copy-paste.intercept`, `turboism.cubism.animation-parameter-bookmark.intercept`, `turboism.cubism.ow-viewer.intercept`, `turboism.cubism.mirror-relation.intercept`, `turboism.cubism.deform-brush.intercept`, `turboism.cubism.modeling-guide.intercept`, `turboism.cubism.art-mesh-mirror.intercept`, `turboism.cubism.temp-snapshot.intercept`, `turboism.cubism.modeling-solo.intercept`, `turboism.cubism.deform-path.intercept`, `turboism.cubism.model-extension.intercept`, `turboism.cubism.blend-shape.intercept`, `turboism.cubism.modeling-command.intercept`, `turboism.action.invocation.intercept`, or `turboism.ui.workspace.intercept`; `AnimationParameterGroupLifecycleEvent.BeforeVeto` and model-mutation `Before` events require `turboism.cubism.model.intercept`).
- **Static SDK calls, `PluginContext.cubism()`, and host surface permission boundaries**:
  - Python static SDK method calls are permission-checked by the gateway against the declarative manifest `scripts/python-sdk-static-permission-manifest.json` (`requiredAllPermissions`, `requiredAnyPermissions`, and `denyInNarrowed` rules; for example, `RuntimeAnimationExporter.*`, `RuntimeExportPreflightEngine.evaluate`, `DeformerContainmentValidator.*`, `ParameterMappingValidator.validateAll`, `ConditionalCanvasHint.whileTrue`, and blocking `PluginServices.of` in narrowed sessions).
  - `PluginContext.cubism()` and returned `CubismFacade` handles are permission-narrowed per session so undeclared model, project, export, or atlas calls fail closed with `CubismPermissionException`.
  - Host UI surface events (`HostTableEvent`, `HostPanelSurfaceEvent`) and their delivered surface handles (`HostTableSurface`, `HostPanelSurface`) enforce narrowed session surface permissions, separating read-only observation from write or mutation calls.
  - **CSV model ID / parameter import permissions and `IMPORT_MODEL_IDS` lifecycle**: Executing `EditorFileCommand.CSV_IMPORT_MODEL_IDS` or `EditorFileCommand.CSV_IMPORT_MODEL_IDS_PARAMETER` requires the `turboism.cubism.model.write` permission (in addition to file read permissions). `EditorFileCommand.CSV_IMPORT_MODEL_IDS` publishes `CubismOperation.IMPORT_MODEL_IDS` `Before`/`On`/`After` lifecycle events exclusively under `CubismOperationOrigin.TURBOISM_API` (via `RuntimeEditorCommandService`).

### 3.5 Worker isolation and `PythonWorkerSandbox` boundaries

- Every full-lifecycle Python plugin runs in its own dedicated companion CPython worker bound to the plugin's disposable lifecycle scope. Declaring `python.vendorDir` isolates third-party dependencies per plugin without network access or runtime `pip` invocations, while keeping the embedded `turboism` SDK first on `sys.path`.
- Worker processes run under `PythonWorkerSandbox` (OS-level confinement via `sandbox-exec` on macOS, `bwrap`/Landlock with `PR_SET_NO_NEW_PRIVS` on Linux, or workspace ACLs with a Windows Job Object on Windows, layered with PEP 578 audit hooks).
- **Writable roots (`PluginPaths`)**: Only the plugin's four materialized `PluginPaths` directories are writable: `configDir`, `dataDir`, `cacheDir`, and `stateDir` (accessed via `ctx.paths()` or atomic helpers on `ctx.storage()`).
- **Read-only protected roots**: The plugin installation directory, `vendorDir`, and the embedded `turboism` SDK are strictly read-only even when a plugin declares `turboism.file.write`. Never write state, caches, or temporary files next to `main.py` or inside `vendor/`.
- **Static AST capability audit (`scripts/python_sdk_template/python-ast-rules.json`)**: Packaging preflight and Plugin Directory checks scan Python source files against the declarative rule set in `scripts/python_sdk_template/python-ast-rules.json` across five capability risk categories:
  - `filesystemModules` (`filesystem_io` → `turboism.file.read`, `turboism.file.write`): e.g. `codecs`, `tarfile`, `zipfile`, `sqlite3`, `fileinput`, `gzip`, `bz2`, `lzma`, `shelve`, `dbm`, `glob`, `configparser`, `xml.etree.ElementTree.parse`, `logging.FileHandler`, and `logging.handlers.*FileHandler` (`RotatingFileHandler`, `TimedRotatingFileHandler`, `WatchedFileHandler`).
  - `processModules` and `asyncioProcessAttrs` (`process_execution`, high risk → `turboism.process.run`): e.g. `subprocess`, `multiprocessing`, `concurrent.futures`, `_winapi`, `pty`, `asyncio.subprocess`, `asyncio.create_subprocess_shell`, `asyncio.create_subprocess_exec`, `subprocess_exec`, `subprocess_shell`.
  - `networkModules` and `asyncioNetworkAttrs` (`network_io` → `turboism.network.fetch`): e.g. `socket`, `socketserver`, `urllib`, `logging.handlers.*Handler` (`HTTPHandler`, `SocketHandler`, `DatagramHandler`, `SMTPHandler`, `SysLogHandler`), and `asyncio` network APIs (`start_server`, `open_connection`, `create_connection`, `create_server`, `create_datagram_endpoint`, `create_unix_connection`, `create_unix_server`, `start_unix_server`, `open_unix_connection`, `connect_accepted_socket`).
  - `nativeUnsafeModules` (`native_or_unsafe`, high risk → `turboism.host.unsafe`): e.g. `ctypes`, `cffi`, `mmap`, `fcntl`, `winreg`, `msvcrt`.
  - `dynamicModules`, reflection, and frame attributes (`dynamic_loading_or_reflection` → `turboism.host.unsafe`): e.g. `importlib`, `runpy`, `pickle`, `timeit`, `cProfile`, `code`, `pdb`, `inspect`, `gc`, `types`, `sys._getframe`, `operator.methodcaller`; dynamic builtins (`eval`, `exec`, `compile`, `__import__`, `breakpoint`); `sysDynamicAttrs` (`modules`, `_getframe`, `_current_frames`, `settrace`, `setprofile`, `addaudithook`); `sensitiveDunderAttrs` (including `__traceback__`); and `sensitiveFrameAttrs` (`tb_frame`, `gi_frame`, `cr_frame`, `ag_frame`, `f_builtins`, `f_globals`, `f_locals`, `f_back`, `f_code`, checked in both attribute chains and reflection calls such as `getattr`).
  Follow the principle of least privilege: declare only the canonical permissions your plugin actually requires, and avoid unnecessary imports or calls that trigger high-risk audit categories.

## 4. Package and install a Python plugin

### 4.1 Build the ZIP package

Include `plugin.json`, `cubism-versions.json` (required by Plugin Directory preflight whenever `requiresCubism` is `true`), the entry file, helper modules, and optional `README.md`.

```bash
# Recommended: validate and build a deterministic ZIP with the official turboism-plugin CLI (shipped with turboism-sdk)
turboism-plugin validate ./my-python-plugin
turboism-plugin package ./my-python-plugin

# Linux or macOS (manual ZIP fallback)
zip -r angle-tools.zip my-python-plugin

# Windows PowerShell (manual ZIP fallback)
Compress-Archive -Path .\my-python-plugin -DestinationPath .\angle-tools.zip
```

- Put `plugin.json` (and `cubism-versions.json`, when present) at the ZIP root or inside one top-level folder. The installer unwraps one top-level folder.
- Python plugins are supported on the **Beta channel (`0.70.17+`) only**. Keep the compressed ZIP at or below `32 MiB` (`33554432` bytes; `128 MiB` uncompressed, `2048` entries, `64 KiB` `plugin.json`, `64 KiB` `cubism-versions.json`): local Python ZIP installs, the desktop catalog verifier (`PluginCatalogVerifier.MAX_ARTIFACT_BYTES = 32 MiB`), and Beta-channel Plugin Directory distribution all enforce the `32 MiB` (`33554432` bytes) cap. The `16 MiB` (`16777216` bytes) cap applies only to Stable-channel (`<= 0.70.16`) Java plugins. Plugin Directory raw chunked uploads accept up to `128 MiB` before normalization, but the final normalized Beta package must remain at or below `32 MiB`.
- Exclude `.git`, `.venv`, `__pycache__`, editor state, and build caches.
- The ZIP must contain UTF-8 safe relative paths only. Reject traversal, absolute paths, duplicate names, and symlinks.
- **Disallowed extensions and native binaries (`PythonPluginZipInstaller` / `PythonZipArchivePolicy`)**: Pure-Python source packaging is enforced. The installer rejects bytecode and archive extensions `.pyc`, `.pyo`, `.whl`, and `.egg` with error code `ARCHIVE_DISALLOWED_EXTENSION`, and rejects native binary extensions `.so`, `.pyd`, `.dll`, `.dylib`, and versioned shared objects `.so.<n>` with error code `ARCHIVE_NATIVE_BINARY_DISALLOWED`.
- The ZIP installer validates `language`, `plugin.json`, `turboismApi`, and the entry file before install.
- Include `README.md` when the Plugin Details view should show usage notes. Supported names include `README_zh.md`, `README_ja.md`, `README_ko.md`, `README.md`, `readme.md`, and `README.txt`.

### 4.2 Install, enable, and verify

- In Cubism Editor, open **Turboism → Manage Plugins…**.
- Choose **Install** and select a `.jar` or `.zip` file.
- Confirm the local/unverified-source prompt. Managed installs stage a pending change unless the plugin declares `hotReload`.
- Restart Cubism through the same Turboism home when the install is pending.
- Open **Manage Plugins…** and check the runtime kind (`Python` or `Java`), version, effective state, and runtime logs.
- Use the enable or disable action to change the desired state. The runtime stores disabled IDs in `config.json` under `disabledPlugins`. The change applies on the next launch unless hot reload applies it immediately.
- You cannot disable the framework core component.
- For a manual Python fallback, close Cubism and place the complete plugin folder under `<turboism.home>/plugins/<plugin-dir>/`. Remove the plugin ID from `disabledPlugins` when present. Start Cubism again.
- The default Windows installer home is `%LOCALAPPDATA%\Turboism`. A custom installation uses its selected Turboism home.
- Do not place a symlink in `plugins/` and do not create nested plugin JAR folders.
- Hot reload can apply install, enable, disable, and replacement without a restart. This requires `hotReload: true` and an active hot-reload coordinator. Verify cleanup and state after each hot reload.

### 4.3 Use ACP to write and enable a plugin

- Open **Turboism → Agent** and use the **Create a plugin** quick command.
- Describe the task. The ACP agent reads this guide and chooses the Java plugin, Python plugin, or Python script path. It writes files in a local project folder and runs the package or test commands.
- For Python plugins, ask the agent to include `plugin.json`, the entry module, permissions, and a ZIP package.
- For Python scripts, ask the agent to create `script.json` and the entry file in a script folder.
- Ask the agent to prepare the install package and report the exact path. Install managed Java JAR and Python ZIP packages with **Manage Plugins… → Install**.
- With user-approved file access, the agent can copy a complete Python plugin directory to `<turboism.home>/plugins/`. It can also copy a script directory to `<turboism.home>/scripts/`.
- Restart Cubism after a non-hot-reload install. Confirm that the plugin shows the enabled state in **Manage Plugins…**.
- The agent must ask for approval before it changes files outside the project. It must also ask before it enables a local plugin or uploads a package.

## 5. Python scripts

### 5.1 Script directory and manifest

Place each script in its own subdirectory under `<turboism.home>/scripts/`.

```text
scripts/
  batch-angle-check/
    script.json
    main.py
```

`script.json` must be UTF-8 JSON with `schemaVersion: 2`.

| Field | Required | Type and rules |
| :--- | :--- | :--- |
| `schemaVersion` | Yes | Integer `2`. |
| `id` | Yes | Stable script ID, 1–128 characters. |
| `name` | Yes | Display name, 1–256 characters. |
| `version` | Yes | Version string, 1–128 characters. |
| `language` | Yes | `"py"`. |
| `entry` | Yes | Relative path to the entry `.py` file. |
| `permissions` | No | List of canonical permission IDs. Scripts accept a narrower permission set than plugins. |
| `sourceSha256` | No | Legacy field admitted for compatibility. The runtime does not require it. |

- The manifest parser rejects unknown fields and duplicate script IDs.
- Keep the manifest at or below `64 KiB` and the entry source at or below `384 KiB`.
- The runtime admits at most `256` scripts and inspects at most `4096` directory entries.
- Do not use absolute entry paths, symlinks, or entries outside the script directory.

### 5.2 Script example

`script.json`:

```json
{
  "schemaVersion": 2,
  "id": "demo.batch-angle-check",
  "name": "Batch Angle Check",
  "version": "1.0.0",
  "language": "py",
  "entry": "main.py",
  "permissions": [
    "turboism.cubism.model.read",
    "turboism.cubism.model.write",
    "turboism.cubism.parameter.read"
  ]
}
```

`main.py`:

```python
from turboism import authoring_transaction
from turboism.cubism.id import ParameterId

ctx = context
args = args

angle = float(args.get("angle", "15"))
model = ctx.cubism().model().active()
parameter = model.parameters().find_by_id(ParameterId("ParamAngleX"))
if parameter is not None:
    with authoring_transaction("Set angle from script"):
        parameter.set_value(angle)
    print("updated ParamAngleX")
```

- Scripts receive `context` (also available as `ctx`), `args`, `authoring_transaction`, and event subscription helpers.
- A host plugin lists scripts through `context.scripts().list()` and invokes one through `context.scripts().run(ScriptRunRequest)`.
- Discovery never runs a script. The host must call `run`.
- Check the returned handle status: `SUCCEEDED`, `CANCELLED`, `REJECTED`, `TIMED_OUT`, or `FAILED`.
- **Cooperative cancellation**: Import `from turboism import ScriptCancelledError` and catch `ScriptCancelledError` around long-running loops or resource scopes when your script needs to clean up temporary state before exiting as `CANCELLED` (re-raise `ScriptCancelledError` after cleanup so the runtime records cancellation).
- The runtime bounds script stdout and stderr. Use one-shot scripts for bounded automation and Java plugins for high-frequency in-process hooks.
- Scripts have no enable/disable state. Remove or replace the script directory to update them.
- Package a script as a directory or ZIP in the source repository. There is no managed script installer; copy the directory under `<turboism.home>/scripts/`.

## 6. Java plugin workflow

### 6.1 Scaffold and implement

1. Start from the [standalone template](https://github.com/turboism/turboism-plugin-template) or create a module under `plugins/<name>`.
2. Run `./scripts/setup.sh --channel stable` on Linux or macOS, or `.\scripts\setup.ps1 -Channel stable` on Windows.
3. Enter the reverse-domain plugin ID, display name, package name, and author.
4. Verify the downloaded SDK JAR version and `gradle.properties`.
5. For an in-repository module, add `include("plugins:my-plugin")` to `settings.gradle.kts`.

Keep these Java contracts:

- **Descriptor**: Provide `META-INF/turboism/plugin.json` with format `turboism.plugin.meta`, schema version, ID, entrypoint classes, API range, permissions, and metadata.
- **Compile scope**: Use `compileOnly` for `dev.turboism:sdk` and put `turboism-event-processor` on `annotationProcessor`. Do not bundle either JAR.
- **Lifecycle**: Implement `TurboismPlugin` or a subinterface. Register contributions during `enable` and close them during `disable`. Enroll `Registration` handles in `context.disposableScope()`.
- **Services**: Use `PluginContext.services()` and handle missing services with `find`, `require`, and `unavailable()`.
- **Threads**: Keep blocking work off the Swing event dispatch thread. Use the SDK UI and task schedulers.
- **Cubism versions**: Declare `supportedVersions` and `fullFeatureVersions` in `META-INF/turboism/cubism-versions.json`. Catch `CubismEditorApiUnavailableException` at feature boundaries.
- **UI**: Support light and dark themes. Check icon states and keyboard access.
- **Canvas overlays**: For event-driven modeling-canvas overlays, check `UiHostCapabilityService.canvasOverlayCapabilities()` (`CanvasOverlayCapabilityStatus`) before opening a surface. With `turboism.ui.overlay.contribute`, call `openCanvasOverlay(OverlayContribution)` to obtain a `CanvasOverlaySurface`, publish immutable `CanvasOverlayScene` geometry, and attach a `CanvasOverlayPointerListener` for `CanvasPointerEvent` and drag-cancellation callbacks. Hosts without a verified bridge fail closed with `UnsupportedOperationException`; close the surface handle on disable.

### 6.2 Build and install

- Build the JAR with `./gradlew build` or `.\gradlew.bat build`.
- Keep the SDK on the test runtime classpath. Test disable/re-enable cleanup, denied permissions, absent services, unsupported versions, and event threading.
- For an in-repository module, run `./gradlew :plugins:my-plugin:test :plugins:my-plugin:jar validatePluginMeta --console=plain`.
- Install the JAR through **Manage Plugins… → Install**. Restart Cubism unless the manifest declares `hotReload` and the runtime applies it immediately.
- Copy a JAR directly into `<turboism.home>/plugins/` only for local debugging. Do not nest JARs in subfolders or use symlinks.

## 7. Submit or upload a plugin

### 7.1 Preflight before submission

- Confirm the plugin ID, version, descriptor, language, entrypoint, and permissions.
- Confirm the `turboismApi` range and every supported Cubism Editor version.
- Test the package with a clean build and a clean install.
- Remove caches, secrets, local paths, and test artifacts.
- Include a README, license, source repository URL, and support URL.
- Record the tested Turboism version, Cubism Editor versions, steps, and results.

### 7.2 Upload with the Plugin Directory wizard

1. Open [the Plugin Directory submission page](https://turboism.dev/plugins/submit).
2. Sign in with GitHub.
3. Choose a submission mode:
   - **Direct package upload**: Upload a supported `.jar` or `.zip` package, or drop an unpacked plugin folder. The wizard normalizes the package and continues to preflight.
   - **GitHub Release import**: Select a source repository and a published release asset.
4. Run preflight and review all findings. Resolve metadata, permission, compatibility, or bytecode findings before you submit.
5. Submit the review pull request. The Plugin Directory team reviews the pull request and the artifact.
6. Track the review status in the submission page or the pull request.

### 7.3 Submit a Python plugin or feedback candidate

- A Python plugin package is a ZIP with `plugin.json` at the root or in one top-level folder.
- Keep the ZIP, source repository, `README.md`, license, and test evidence together.
- Follow the wizard instructions for the current accepted package types.
- Submit Python plugins through [the Plugin Directory submission wizard](https://turboism.dev/plugins/submit) by uploading a Python ZIP package directly or importing a published GitHub Release asset.
- The Plugin Directory uses curated review. Submission does not guarantee listing, endorsement, or security certification.
- For first-party plugins in this repository, use [docs/RELEASING.md](https://github.com/turboism/Turboism/blob/main/docs/RELEASING.md) and the Plugin Directory publication workflow.
- Ask the user for confirmation before uploading a package to an external service.

## 8. Delivery checklist

- The chosen path matches the job: Java plugin, Python plugin, or Python script.
- The manifest uses the correct schema and fields.
- Every permission is necessary and declared with a reason.
- Python code uses Python 3.10+ and the generated `turboism` SDK.
- The Python plugin handles `init`, `enable`, `disable`, and `shutdown` cleanly.
- The package passes build, startup, enable/disable, reload, and failure tests that apply.
- The package contains no SDK classes, secrets, caches, symlinks, or local paths.
- Install the plugin through **Manage Plugins…** or the documented manual fallback.
- Verify the effective state after install and after restart.
- Submission preflight passes before upload.
- Real-host tests report the environment, versions, steps, and any pending checks.
