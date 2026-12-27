#!/usr/bin/env bash
# Runs shellcheck over every tracked shell script in the repository:
#   - all tracked *.sh and *.command files (including packaging/java-installer/uninstall.command)
#   - all tracked extensionless/other files with a POSIX/Bash shebang (e.g. .githooks/*, gradlew)
#
# Enforcement:
#   1. `shellcheck -S error` is hard-blocking (0 errors allowed).
#   2. `shellcheck -S warning -f json1` is ratcheted against scripts/shellcheck-warning-baseline.json
#      so per-file warning counts may only decrease and new files must have 0 warnings.
#
# A missing shellcheck binary fails the gate: an unavailable linter cannot prove
# the shell scripts are error-clean, so skipping would be a fail-open pass.
# Install it with `apt-get install shellcheck` (Debian/Ubuntu) or
# `brew install shellcheck` (macOS); CI installs it via apt.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

SHELLCHECK_BIN="${SHELLCHECK_BIN:-shellcheck}"
PYTHON_BIN="${PYTHON_BIN:-python3}"
WARNING_BASELINE="${SHELLCHECK_WARNING_BASELINE:-scripts/shellcheck-warning-baseline.json}"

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

if [ "${1:-}" = "--list-files" ]; then
  discover_shell_scripts
  exit 0
fi

if ! command -v "$SHELLCHECK_BIN" >/dev/null 2>&1; then
  echo "error: shellcheck ('${SHELLCHECK_BIN}') is required by checkShellLint but was not found on PATH." >&2
  echo "error: install it (apt-get install shellcheck / brew install shellcheck) or set SHELLCHECK_BIN to its path." >&2
  exit 1
fi

if [ ! -f "$WARNING_BASELINE" ]; then
  echo "error: shellcheck warning baseline not found: ${WARNING_BASELINE}" >&2
  exit 1
fi

mapfile -d '' -t files < <(discover_shell_scripts)

if [ "${#files[@]}" -eq 0 ]; then
  echo "error: no tracked shell scripts found; run this gate from the repository root." >&2
  exit 1
fi

"$SHELLCHECK_BIN" -S error -- "${files[@]}"

warning_json="$(mktemp "${TMPDIR:-/tmp}/turboism-shellcheck-warnings.XXXXXX")"
trap 'rm -f "$warning_json"' EXIT

warning_rc=0
"$SHELLCHECK_BIN" -S warning -f json1 -- "${files[@]}" >"$warning_json" || warning_rc=$?

"$PYTHON_BIN" - "$WARNING_BASELINE" "$warning_json" "$warning_rc" "${#files[@]}" <<'PY'
import json
import sys
from pathlib import Path

baseline_path = Path(sys.argv[1])
report_path = Path(sys.argv[2])
warning_rc = int(sys.argv[3])
script_count = int(sys.argv[4])

baseline_data = json.loads(baseline_path.read_text(encoding="utf-8"))
ceilings: dict[str, int] = baseline_data.get("maxWarningsByFile", {})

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
for rel, count in sorted(counts.items()):
    ceiling = ceilings.get(rel, 0)
    if count > ceiling:
        violations.append((rel, count, ceiling))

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

total_warnings = sum(counts.values())
total_ceiling = sum(ceilings.values())
print(
    f"OK: shellcheck -S error clean and warning ratchet clean "
    f"({total_warnings}/{total_ceiling} warnings) over {script_count} script(s)."
)
PY
