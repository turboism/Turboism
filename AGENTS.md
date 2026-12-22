# Turboism Repository Rules

## Prerequisites

- **JDK 17** (Temurin 17; matches `.github/workflows/ci.yml`)
- `xvfb-run` (`xvfb`) and `shellcheck`
- Pinned lint and architecture tools:
  ```bash
  python3 -m pip install 'PyYAML==6.0.3' 'ruff==0.16.9'
  npm install --global '@ast-grep/cli@0.51.4'
  ```

## Pre-commit Hooks

Install the tracked hooks once per clone so hygiene, Python lint, ShellCheck, and Spotless run automatically on staged files:

```bash
pre-commit install
```

Run all hooks across the entire repository on demand:

```bash
pre-commit run --all-files
```

## Local Verification

Run these commands locally before pushing so agent and contributor checks match `.github/workflows/ci.yml` and `.github/workflows/remote-hygiene.yml`:

- Verify the CI coverage contract and remote-hygiene tests:
  ```bash
  python3 scripts/test/test_ci_coverage.py
  python3 scripts/test/test_check_remote_hygiene.py
  ```
- Run the pull-request CI gate (`:buildSrc:test`, `:buildSrc:spotlessCheck`, and `devCheck`, which includes `@all-module-spotless`, `checkPythonLint`, `checkShellLint`, and `checkRepositoryHygiene`):
  ```bash
  xvfb-run -a -s '-screen 0 1920x1080x24' ./gradlew --no-daemon :buildSrc:test :buildSrc:spotlessCheck devCheck --console=plain
  ```
- Run the full `main` push gate (`devCheck` + `checkCompletedCommit`):
  ```bash
  xvfb-run -a -s '-screen 0 1920x1080x24' ./gradlew --no-daemon :buildSrc:test :buildSrc:spotlessCheck devCheck checkCompletedCommit --console=plain
  ```
- Run the remote-hygiene history scan:
  ```bash
  python3 scripts/check_remote_hygiene.py --all
  ```
- Auto-format Java, Kotlin, Gradle, and JSON files with Spotless:
  ```bash
  ./gradlew --no-daemon spotlessApply :buildSrc:spotlessApply --console=plain
  ```
