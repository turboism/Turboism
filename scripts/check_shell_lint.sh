#!/usr/bin/env bash
# Runs shellcheck and shfmt over tracked shell scripts in the repository:
#   - all tracked *.sh and *.command files (including packaging/java-installer/uninstall.command)
#   - all tracked extensionless/other files with a POSIX/Bash shebang (e.g. .githooks/*, gradlew)
#
# Enforcement:
#   1. `shellcheck -S error` is hard-blocking (0 errors allowed).
#   2. `shellcheck -S warning -f json1` is ratcheted against scripts/shellcheck-warning-baseline.json
#      so per-file warning counts may only decrease and new files must have 0 warnings.
#   3. `shfmt -i 2 -d` enforces canonical 2-space indentation on managed shell scripts
#      (excluding upstream `gradlew` and historical `validation/` scripts).
#      Pass `--format` (or run `./gradlew formatShell`) to reformat managed scripts in place.
#
# Missing shellcheck, shfmt, or python3 binaries fail the gate: an unavailable linter or
# formatter cannot prove the shell scripts are clean, so skipping would be a fail-open pass.
# Install them with `apt-get install shellcheck shfmt` (Debian/Ubuntu) or
# `brew install shellcheck shfmt` (macOS); CI installs them via apt.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

SHELLCHECK_BIN="${SHELLCHECK_BIN:-shellcheck}"
SHFMT_BIN="${SHFMT_BIN:-shfmt}"
PYTHON_BIN="${PYTHON_BIN:-python3}"
WARNING_BASELINE="${SHELLCHECK_WARNING_BASELINE:-scripts/shellcheck-warning-baseline.json}"
SHFMT_FLAGS=(-i 2)

MODE="check"
case "${1:-}" in
"") ;;
--list-files)
  MODE="list-files"
  ;;
--format)
  MODE="format"
  ;;
*)
  echo "error: unknown option '${1}' (expected --list-files or --format)." >&2
  exit 2
  ;;
esac

if ! command -v "$PYTHON_BIN" >/dev/null 2>&1; then
  echo "error: python3 ('${PYTHON_BIN}') is required by checkShellLint for script discovery and warning ratchet checks, but was not found on PATH." >&2
  echo "error: install python3 or set PYTHON_BIN to its path." >&2
  exit 1
fi

discover_shell_scripts() {
  "$PYTHON_BIN" - <<'PY'
import re
import subprocess
import sys
from pathlib import Path

shebang_re = re.compile(
    r"^#!\s*(?:/\S*/)?(?:env\s+(?:-S\s+)?)?(?:sh|bash|dash|ksh|ash)(?:\s|$)"
)
raw = subprocess.check_output(["git", "ls-files", "-z"]).decode("utf-8")
found = []
for rel in raw.split("\0"):
    if not rel:
        continue
    path = Path(rel)
    if not path.is_file():
        continue
    if rel.endswith((".sh", ".command")):
        found.append(rel)
        continue
    try:
        with path.open("rb") as fh:
            head = fh.read(256)
    except OSError:
        continue
    if not head.startswith(b"#!"):
        continue
    first_line = head.splitlines()[0].decode("utf-8", errors="ignore").rstrip("\r")
    if shebang_re.match(first_line):
        found.append(rel)

for rel in sorted(set(found)):
    sys.stdout.write(rel + "\0")
PY
}

require_shfmt() {
  if ! command -v "$SHFMT_BIN" >/dev/null 2>&1; then
    echo "error: shfmt ('${SHFMT_BIN}') is required by checkShellLint for shell formatting checks, but was not found on PATH." >&2
    echo "error: install it (apt-get install shfmt / brew install shfmt) or set SHFMT_BIN to its path." >&2
    exit 1
  fi
  local shfmt_version
  if ! shfmt_version="$("$SHFMT_BIN" --version 2>&1)"; then
    echo "error: shfmt ('${SHFMT_BIN}') failed to report its version: ${shfmt_version}" >&2
    exit 1
  fi
  shfmt_version="${shfmt_version%%$'\n'*}"
  if [[ ! "$shfmt_version" =~ ^v?3\. ]]; then
    echo "error: shfmt ('${SHFMT_BIN}') version '${shfmt_version}' is unsupported; shfmt 3.x is required to prevent local/CI formatting drift." >&2
    exit 1
  fi
}

filter_shfmt_targets() {
  format_files=()
  local rel
  for rel in "$@"; do
    # Exclude upstream Gradle wrapper and historical validation probes from shfmt reformatting.
    if [[ "$rel" == "gradlew" || "$rel" == validation/* ]]; then
      continue
    fi
    format_files+=("$rel")
  done
}

if [ "$MODE" = "list-files" ]; then
  discover_shell_scripts
  exit 0
fi

mapfile -d '' -t files < <(discover_shell_scripts)

if [ "${#files[@]}" -eq 0 ]; then
  echo "error: no tracked shell scripts found; run this gate from the repository root." >&2
  exit 1
fi

filter_shfmt_targets "${files[@]}"

if [ "${#format_files[@]}" -eq 0 ]; then
  echo "error: no shfmt-managed shell scripts found after exclusions." >&2
  exit 1
fi

if [ "$MODE" = "format" ]; then
  require_shfmt
  "$SHFMT_BIN" "${SHFMT_FLAGS[@]}" -w -- "${format_files[@]}"
  echo "OK: shfmt formatted ${#format_files[@]} managed shell script(s) (excluding gradlew and validation/)."
  exit 0
fi

if ! command -v "$SHELLCHECK_BIN" >/dev/null 2>&1; then
  echo "error: shellcheck ('${SHELLCHECK_BIN}') is required by checkShellLint but was not found on PATH." >&2
  echo "error: install it (apt-get install shellcheck / brew install shellcheck) or set SHELLCHECK_BIN to its path." >&2
  exit 1
fi

require_shfmt

if [ ! -f "$WARNING_BASELINE" ]; then
  echo "error: shellcheck warning baseline not found: ${WARNING_BASELINE}" >&2
  exit 1
fi

"$SHELLCHECK_BIN" -S error -- "${files[@]}"

if ! "$SHFMT_BIN" "${SHFMT_FLAGS[@]}" -d -- "${format_files[@]}"; then
  echo "error: shfmt formatting check failed." >&2
  echo "Run './gradlew formatShell' (or 'bash scripts/check_shell_lint.sh --format') to format managed shell scripts." >&2
  exit 1
fi

warning_json="$(mktemp "${TMPDIR:-/tmp}/turboism-shellcheck-warnings.XXXXXX")"
scanned_list="$(mktemp "${TMPDIR:-/tmp}/turboism-shellcheck-files.XXXXXX")"
trap 'rm -f "$warning_json" "$scanned_list"' EXIT
printf '%s\0' "${files[@]}" >"$scanned_list"

warning_rc=0
"$SHELLCHECK_BIN" -S warning -f json1 -- "${files[@]}" >"$warning_json" || warning_rc=$?

"$PYTHON_BIN" - "$WARNING_BASELINE" "$warning_json" "$warning_rc" "${#files[@]}" "${#format_files[@]}" "$scanned_list" <<'PY'
import json
import sys
from pathlib import Path

baseline_path = Path(sys.argv[1])
report_path = Path(sys.argv[2])
warning_rc = int(sys.argv[3])
script_count = int(sys.argv[4])
formatted_count = int(sys.argv[5])
scanned_list_path = Path(sys.argv[6])

scanned_files = {
    rel for rel in scanned_list_path.read_text(encoding="utf-8").split("\0") if rel
}

try:
    baseline_data = json.loads(baseline_path.read_text(encoding="utf-8"))
except (OSError, json.JSONDecodeError) as exc:
    print(f"error: failed to read shellcheck warning baseline {baseline_path}: {exc}", file=sys.stderr)
    sys.exit(1)

if not isinstance(baseline_data, dict) or not isinstance(
    baseline_data.get("maxWarningsByFile"), dict
):
    print(
        f"error: shellcheck warning baseline {baseline_path} must be a JSON object with a 'maxWarningsByFile' object.",
        file=sys.stderr,
    )
    sys.exit(1)

raw_ceilings = baseline_data["maxWarningsByFile"]
ceilings: dict[str, int] = {}
for rel, ceiling in raw_ceilings.items():
    if not isinstance(rel, str) or not rel:
        print(
            f"error: invalid baseline file key in {baseline_path}: {rel!r}",
            file=sys.stderr,
        )
        sys.exit(1)
    if not isinstance(ceiling, int) or isinstance(ceiling, bool) or ceiling <= 0:
        print(
            f"error: baseline entry {rel} in {baseline_path} must have a positive integer ceiling, got {ceiling!r}",
            file=sys.stderr,
        )
        sys.exit(1)
    ceilings[rel] = ceiling

raw_report = report_path.read_text(encoding="utf-8").strip()
if not raw_report:
    if warning_rc != 0:
        print(
            f"error: shellcheck -S warning exited with code {warning_rc} and produced no JSON output.",
            file=sys.stderr,
        )
        sys.exit(1)
    comments = []
else:
    try:
        parsed = json.loads(raw_report)
    except json.JSONDecodeError as exc:
        print(
            f"error: shellcheck -S warning produced invalid JSON (rc={warning_rc}): {exc}",
            file=sys.stderr,
        )
        sys.exit(1)
    comments = parsed.get("comments", [])

counts: dict[str, int] = {}
details: dict[str, list[str]] = {}
for item in comments:
    rel = item.get("file", "")
    if rel.startswith("./"):
        rel = rel[2:]
    counts[rel] = counts.get(rel, 0) + 1
    details.setdefault(rel, []).append(
        f"  L{item.get('line', '?')} SC{item.get('code', '?')} ({item.get('level', 'warning')}): {item.get('message', '')}"
    )

violations = []
stale_entries = []
for rel in sorted(set(counts) | set(ceilings)):
    count = counts.get(rel, 0)
    in_baseline = rel in ceilings
    ceiling = ceilings.get(rel, 0)
    if in_baseline and (rel not in scanned_files or not Path(rel).is_file()):
        stale_entries.append(
            f"  {rel}: baseline entry does not exist on disk or is not in the scanned shell script list "
            f"(recorded ceiling {ceiling}); remove stale entry from {baseline_path}"
        )
        continue
    if count > ceiling:
        violations.append((rel, count, ceiling))
    elif in_baseline and count == 0:
        stale_entries.append(
            f"  {rel}: 0 warning(s) observed (recorded ceiling {ceiling}); "
            f"remove zeroed entry from {baseline_path}"
        )
    elif in_baseline and count < ceiling:
        stale_entries.append(
            f"  {rel}: {count} warning(s) observed < baseline ceiling {ceiling}; "
            f"lower ceiling to {count} in {baseline_path}"
        )

if violations:
    print(
        f"error: shellcheck -S warning ratchet exceeded for {len(violations)} file(s):",
        file=sys.stderr,
    )
    for rel, count, ceiling in violations:
        print(f"  {rel}: {count} warning(s) > baseline ceiling {ceiling}", file=sys.stderr)
        for line in details.get(rel, [])[:10]:
            print(line, file=sys.stderr)
    print(
        "Fix the new shellcheck warnings (or if burning down existing warnings, update "
        f"{baseline_path} downward only).",
        file=sys.stderr,
    )
    sys.exit(1)

if stale_entries:
    print(
        f"error: shellcheck -S warning ratchet baseline is stale for {len(stale_entries)} entry/entries:",
        file=sys.stderr,
    )
    for line in stale_entries:
        print(line, file=sys.stderr)
    print(
        f"Tighten {baseline_path} by lowering underutilized ceilings and removing zeroed or deleted entries.",
        file=sys.stderr,
    )
    sys.exit(1)

total_warnings = sum(counts.values())
total_ceiling = sum(ceilings.values())
print(
    f"OK: shellcheck -S error clean, shfmt clean ({formatted_count} managed script(s)), "
    f"and warning ratchet clean ({total_warnings}/{total_ceiling} warnings) over {script_count} script(s)."
)
PY
