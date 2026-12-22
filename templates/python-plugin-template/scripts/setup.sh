#!/usr/bin/env bash
# Set up .venv and install the standalone turboism_sdk wheel with SHA-256 verification.
set -euo pipefail

REPO="${TURBOISM_REPO:-turboism/Turboism}"
CHANNEL="beta"
VERSION=""
WHEEL_PATH=""
PYTHON_BIN="${PYTHON:-python3}"

usage() {
  cat <<'EOF'
Usage: ./scripts/setup.sh [--channel beta|stable] [--version <ver>] [--wheel <local-whl>] [--python <bin>]
EOF
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --channel)
      CHANNEL="${2:-}"
      shift 2
      ;;
    --version)
      VERSION="${2:-}"
      shift 2
      ;;
    --wheel)
      WHEEL_PATH="${2:-}"
      shift 2
      ;;
    --python)
      PYTHON_BIN="${2:-}"
      shift 2
      ;;
    -h|--help)
      usage
      exit 0
      ;;
    *)
      echo "error: unknown option: $1" >&2
      usage >&2
      exit 2
      ;;
  esac
done

if ! command -v "$PYTHON_BIN" >/dev/null 2>&1; then
  echo "error: Python 3.10+ interpreter not found: $PYTHON_BIN" >&2
  exit 1
fi

"$PYTHON_BIN" -c 'import sys; assert sys.version_info >= (3, 10), f"Python 3.10+ required, found {sys.version}"'

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
VENV_DIR="$ROOT/.venv"
TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TMP_DIR"' EXIT

if [[ -n "$WHEEL_PATH" ]]; then
  if [[ ! -f "$WHEEL_PATH" ]]; then
    echo "error: wheel file not found: $WHEEL_PATH" >&2
    exit 1
  fi
  RESOLVED_WHEEL="$WHEEL_PATH"
else
  RESOLVED_WHEEL="$("$PYTHON_BIN" - "$REPO" "$CHANNEL" "$VERSION" "$TMP_DIR" <<'PYEOF'
import hashlib
import json
import re
import sys
import urllib.request
from pathlib import Path

repo, channel, requested_version, tmp_dir = sys.argv[1:5]
headers = {"Accept": "application/vnd.github+json", "User-Agent": "turboism-python-plugin-template"}


def fetch_json(url: str):
    req = urllib.request.Request(url, headers=headers)
    with urllib.request.urlopen(req, timeout=30) as resp:
        return json.loads(resp.read().decode("utf-8"))


def download_file(url: str, dest: Path) -> None:
    req = urllib.request.Request(url, headers=headers)
    with urllib.request.urlopen(req, timeout=60) as resp:
        dest.write_bytes(resp.read())


if requested_version:
    tag = requested_version if requested_version.startswith("v") else f"v{requested_version}"
    release = fetch_json(f"https://api.github.com/repos/{repo}/releases/tags/{tag}")
elif channel == "stable":
    release = fetch_json(f"https://api.github.com/repos/{repo}/releases/latest")
elif channel == "beta":
    releases = fetch_json(f"https://api.github.com/repos/{repo}/releases?per_page=50")
    candidates = [
        r for r in releases
        if not r.get("draft")
        and any(a.get("name", "").startswith("turboism_sdk-") and a.get("name", "").endswith(".whl") for a in r.get("assets", []))
        and re.fullmatch(r"v\d+\.\d+\.\d+(?:-(?:alpha|beta|rc)\.\d+)?", r.get("tag_name", ""))
    ]
    if not candidates:
        raise SystemExit("error: no published Turboism release with a turboism_sdk wheel asset was found")
    release = candidates[0]
else:
    raise SystemExit(f"error: unsupported channel: {channel} (expected beta or stable)")

assets = {a["name"]: a for a in release.get("assets", [])}
wheels = [name for name in assets if name.startswith("turboism_sdk-") and name.endswith("-py3-none-any.whl")]
if len(wheels) != 1:
    raise SystemExit(f"error: expected exactly one turboism_sdk wheel in {release.get('tag_name')}, found {wheels}")
wheel_name = wheels[0]
sha_name = f"{wheel_name}.sha256"
if sha_name not in assets:
    raise SystemExit(f"error: missing checksum sidecar {sha_name} in {release.get('tag_name')}")

out_dir = Path(tmp_dir)
wheel_file = out_dir / wheel_name
sha_file = out_dir / sha_name
download_file(assets[wheel_name]["browser_download_url"], wheel_file)
download_file(assets[sha_name]["browser_download_url"], sha_file)

expected_sha = sha_file.read_text(encoding="utf-8").strip().split()[0].lower()
actual_sha = hashlib.sha256(wheel_file.read_bytes()).hexdigest().lower()
if actual_sha != expected_sha:
    raise SystemExit(f"error: SHA-256 mismatch for {wheel_name}: expected {expected_sha}, got {actual_sha}")

print(str(wheel_file))
PYEOF
)"
fi

if [[ ! -d "$VENV_DIR" ]]; then
  "$PYTHON_BIN" -m venv "$VENV_DIR"
fi

"$VENV_DIR/bin/python" -m pip install --no-deps --force-reinstall "$RESOLVED_WHEEL"
echo "Installed turboism_sdk into $VENV_DIR"
echo "Select $VENV_DIR/bin/python as your editor interpreter for Pylance/PyCharm completion."
