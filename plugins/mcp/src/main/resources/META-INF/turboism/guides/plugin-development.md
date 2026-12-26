# Turboism Plugin Development Guide (Turboism MCP)

Use this guide to choose, write, package, test, install, enable, and submit a Turboism plugin.
Official documentation and the public SDK are authoritative. Full-lifecycle Python plugins and Python scripts require Turboism Beta `0.70.17+` (Stable `0.70.16` does not include the Python runtime) and are documented on the Beta documentation channel; the repository runtime source defines any runtime detail not yet covered on the documentation site.
Read the linked official pages before you fix API details, versions, or manifests.

## Official sources

| Source | Use |
|---|---|
| [Build a plugin overview](https://turboism.dev/docs/en/build-a-plugin/overview) | Entry page for extension paths and the first-plugin tutorial. |
| [LLM coding context](https://turboism.dev/docs/en/build-a-plugin/llm-coding-context) | Vendor-neutral brief, project boundaries, and verification expectations. |
| [Quick start](https://turboism.dev/docs/en/build-a-plugin/quick-start) | Standalone Java plugin template setup and minimal skeleton. |
| [Build your first plugin](https://turboism.dev/docs/en/build-a-plugin/first-plugin) | Guided Java plugin tutorial from template to installed, tested plugin. |
| [Python SDK & Plugins (Beta 0.70.17+)](https://turboism.dev/docs/en/beta/build-a-plugin/python-sdk) | Full-lifecycle Python plugins, dedicated CPython workers, manifest tiers, and sandbox boundaries. |
| [Build your first Python plugin (Beta 0.70.17+)](https://turboism.dev/docs/en/beta/build-a-plugin/python-first-plugin) | Guided Python plugin tutorial from template to installed ZIP package. |
| [Plugin interfaces](https://turboism.dev/docs/en/build-a-plugin/plugin-interfaces) | Services, actions, menus, settings, and events. |
| [Plugin manifest and packaging](https://turboism.dev/docs/en/build-a-plugin/manifest) | Java plugin descriptor schema, permissions, resources, i18n, and packaging. |
| [Key mechanisms](https://turboism.dev/docs/en/build-a-plugin/key-mechanisms/lifecycle-and-cleanup) | Lifecycle, cleanup, permissions, availability, threads, tasks, and load failures. |
| [SDK API guide (Stable)](https://turboism.dev/docs/en/reference/sdk-api) | Public SDK architecture, object model, and version admission for Stable releases. |
| [SDK API guide (Beta)](https://turboism.dev/docs/en/beta/reference/sdk-api) | Public SDK architecture, Python API floors (`0.70.17+`), and Beta additions. |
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

- Use `authoring_transaction(...)` for grouped writes that need one host transaction boundary.
- Keep callbacks short. Use supported immutable snapshots and shared-memory arrays for bulk numerical data.
- Declare every SDK permission that your code uses. The runtime rejects undeclared calls.

## 3. Write a Python plugin

### 3.1 Package layout and manifest

Place a full-lifecycle Python plugin directory at `<turboism.home>/plugins/<plugin-dir>/`.
The directory must contain a regular `plugin.json` at its root.

```text
my-python-plugin/
  plugin.json
  main.py
  README.md
  helpers.py
```

The manifest must be UTF-8 JSON with `schemaVersion` `2` through `5`.
Use only supported schema fields; the manifest parser rejects unknown fields (including inside `python`).
Legacy `schemaVersion: 2` manifests remain supported: top-level `hotReload`, string shorthand in `permissions` and `authors`, and legacy `dependencies` fields (`versionRange`, `optional`) are normalized automatically into the canonical descriptor schema.

| Field | Required | Type and rules |
| :--- | :--- | :--- |
| `format` | No | Canonical manifest format `"turboism.plugin.meta"` (admitted in schema `2`–`5`; defaults to `"turboism.plugin.meta"` when omitted). |
| `schemaVersion` | Yes | Integer `2` through `5`. Schema `2` normalizes legacy shorthand (`hotReload`, string `permissions`/`authors`, `versionRange`/`optional`). |
| `id` | Yes | Stable dotted plugin identifier, 1–128 characters. Use reverse-domain style, such as `dev.example.angle-tools`. |
| `name` | Yes | Display name, 1–256 characters. |
| `version` | Yes | Plugin version string, 1–128 characters. Use SemVer for releases. |
| `language` | Yes | `"py"` or `"python"`. |
| `entry` | Yes | Relative path to the entry `.py` file. Append `:Symbol` to select an entry attribute. |
| `description` | No | Short description, up to 2048 characters. |
| `turboismApi` | No | API range. Default is `[0.70.0,1.0.0)`. Use `[0.70.17,)` or higher for Python runtime compatibility and the minimum API that provides every member you call. |
| `authors` | No | List of `{name, email}` objects (or string shorthand in schema `2` only). |
| `license` | No | License text or identifier. Default is `Unspecified`. |
| `website` | No | Project URL, up to 1024 characters. |
| `permissions` | No | List of `{id, scope, reason}` objects (or permission ID string shorthand in schema `2` only). |
| `capabilities` | No | Optional list of declared capability identifiers (schema `2`–`5`). |
| `dependencies` | No | List of dependency objects (`{id, version, type, ordering, reason}`, or `{id, versionRange, optional}` in schema `2` only). |
| `lifecycle` | No | Canonical `{hotReload}` boolean object (default `false`; required form for hot reload in schema `3`–`5` and cannot be combined with top-level `hotReload`). |
| `hotReload` | No | Legacy top-level boolean shorthand accepted in schema `2` only (use `lifecycle.hotReload` in schema `3`–`5`). Default is `false`. |
| `environment` | No | `{requiresCubism, ui}` object. Default is `{requiresCubism: true, ui: "swing"}`. |
| `python` | No | Optional `{requiresPython, vendorDir}` object. `requiresPython` is a version specifier string (1–128 characters); `vendorDir` is a relative directory inside the plugin (1–512 characters; defaults to `vendor` if present). Unknown keys inside `python` are rejected. |
| `category` | Yes (v3+) | Lowercase kebab-case token (2–32 characters), e.g. `"modeling"` or `"workflow"`. Required when `schemaVersion` is `3`, `4`, or `5`. |
| `tags` | No | Up to 12 lowercase kebab-case tokens (2–32 characters), admitted in schema `3`–`5`. |
| `eventExports` | No | Public cross-plugin event declarations (`{id, contractVersion, eventType}`), admitted in schema `4`–`5`. |
| `eventImports` | No | Consumed cross-plugin event declarations (`{provider, eventId, contractVersion, eventType, required}`), admitted in schema `4`–`5`. |
| `eventContracts` | No | Embedded public event contract artifacts (`{id, version, artifact, sha256}`), admitted in schema `5`. |

- Use canonical permission IDs only. The runtime validates each ID against the public permission catalog.
- Put `id` values in `dependencies` in the standard dotted plugin-ID form.
- Set `hotReload: true` only when repeated `init`/`enable`/`disable`/`shutdown` cycles release every registration.
- Keep the manifest at or below `64 KiB`.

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
- Register cleanup handles in the plugin context scope or close them explicitly during `disable()`.
- Python callbacks run off the Swing event dispatch thread. Use the SDK UI and task services for UI and long work.

### 3.3 Minimal Python plugin example

`plugin.json`:

```json
{
  "schemaVersion": 2,
  "id": "dev.example.angle-tools",
  "name": "Angle Tools",
  "version": "1.0.0",
  "description": "Bump the active model angle from an action.",
  "language": "py",
  "entry": "main.py:AngleToolsPlugin",
  "turboismApi": "[0.70.17,1.0.0)",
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

## 4. Package and install a Python plugin

### 4.1 Build the ZIP package

Include `plugin.json`, the entry file, helper modules, and optional `README.md`.

```bash
# Linux or macOS
zip -r angle-tools.zip my-python-plugin

# Windows PowerShell
Compress-Archive -Path .\my-python-plugin -DestinationPath .\angle-tools.zip
```

- Put `plugin.json` at the ZIP root or inside one top-level folder. The installer unwraps one top-level folder.
- Keep the ZIP at or below `32 MiB`. Keep the uncompressed size at or below `128 MiB` and the entry count at or below `2048`.
- Exclude `.git`, `.venv`, `__pycache__`, editor state, and build caches.
- The ZIP must contain UTF-8 safe relative paths only. Reject traversal, absolute paths, duplicate names, and symlinks.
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
