# Turboism Python Plugin Starter Template

Build, type-check, and package a full-lifecycle Turboism Python plugin using only Python 3.10+ — no Turboism source checkout or Gradle installation required.

## Quick Start

### 1. Set up `.venv` and install the released `turboism_sdk` wheel

Run the setup script to download the matching `turboism_sdk` wheel from GitHub Releases, verify its SHA-256 checksum, create `.venv`, and install the typed SDK stubs for Pylance / PyCharm completion:

```bash
# Linux / macOS (default channel: beta)
./scripts/setup.sh --channel beta

# Windows (PowerShell)
.\scripts\setup.ps1 -Channel beta
```

To target a specific release or an offline wheel file:

```bash
./scripts/setup.sh --version 0.70.17-beta.3
./scripts/setup.sh --wheel /path/to/turboism_sdk-0.70.17b3-py3-none-any.whl
```

Select `.venv/bin/python` (Linux/macOS) or `.venv\Scripts\python.exe` (Windows) as your editor's Python interpreter.

### 2. Declare pure-Python dependencies (optional)

Add pure-Python packages to `requirements.txt` and keep `"python": { "requiresPython": ">=3.10", "vendorDir": "vendor" }` in `plugin.json`.

- Pure-Python packages are bundled offline into `vendor/` by `scripts/build.py`.
- Plugins that declare `vendorDir` automatically run in an isolated companion CPython worker process with `PYTHONPATH` set to the materialized SDK directory followed by `vendor/`, preventing version conflicts with other plugins.
- Native C-extension wheels (such as `numpy`) are out of scope for cross-platform `vendor/` bundles; use the host interpreter's optional scientific environment instead.

### 3. Build the installable plugin ZIP

```bash
# Linux / macOS
.venv/bin/python scripts/build.py

# Windows (PowerShell)
.\.venv\Scripts\python.exe scripts\build.py
```

The validated plugin archive is written to `dist/<id>-<version>.zip`.

### 4. Install in Live2D Cubism Editor

1. Open **Turboism → Manage Plugins… → Install plugin…**.
2. Choose the generated `.zip` file under `dist/`.
3. Confirm the local plugin prompt. Plugins with `"hotReload": true` apply immediately when the hot-reload coordinator is active.
