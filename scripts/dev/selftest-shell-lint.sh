#!/usr/bin/env bash
# Negative self-test for scripts/check_shell_lint.sh.
#
# Proves the shell lint & formatting gate is fail-closed:
#   1. shellcheck missing          -> non-zero exit with an install hint
#   2. shfmt missing               -> non-zero exit with an install hint
#   3. unsupported shfmt version   -> non-zero exit with a version error
#   4. a failing lint run          -> non-zero exit (real findings are not ignored)
#   5. an unformatted script       -> non-zero exit with formatShell hint
#   6. a clean run                 -> zero exit, covers hooks + uninstall.command + validation/, excludes gradlew from shfmt
#   7. warning ratchet regression  -> non-zero exit when a file exceeds its baseline ceiling
#   8. missing python3             -> non-zero exit with an explicit error
#   9. --list-files                -> emits tracked scripts including hooks + uninstall.command + gradlew
#  10. --format                    -> runs shfmt -w on managed scripts (including validation/) excluding gradlew
#  11. warning ratchet underused   -> non-zero exit when actual count < baseline ceiling
#  12. warning ratchet zeroed      -> non-zero exit when a baseline file has 0 warnings
#  13. warning ratchet missing     -> non-zero exit when a baseline file no longer exists / is unscanned
#
# The lint runs against this repository's tracked scripts; the shellcheck and shfmt
# binaries are replaced with stubs so no real tool versions are required.
set -uo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/../.." && pwd)"
LINT_SCRIPT="${REPO_ROOT}/scripts/check_shell_lint.sh"
WORK_ROOT="$(mktemp -d "${TMPDIR:-/tmp}/turboism-shell-lint-selftest.XXXXXX")"
TOTAL=0
FAILED=0

fail() {
  echo "FAIL: $*" >&2
  FAILED=$((FAILED + 1))
}

pass() {
  echo "ok: $*"
}

cleanup() {
  rm -rf "${WORK_ROOT}"
}
trap cleanup EXIT

cat >"${WORK_ROOT}/passing-shfmt" <<STUB
#!/usr/bin/env bash
if [[ "\${1:-}" == "--version" ]]; then
  echo "3.8.0"
  exit 0
fi
printf '%s\n' "\$*" >>"${WORK_ROOT}/shfmt-invocation.log"
exit 0
STUB
chmod +x "${WORK_ROOT}/passing-shfmt"

cat >"${WORK_ROOT}/empty-baseline.json" <<'JSON'
{"schemaVersion": 1, "maxWarningsByFile": {}}
JSON

run_lint() {
  local shellcheck_bin="$1"
  local shfmt_bin="${2:-${WORK_ROOT}/passing-shfmt}"
  local baseline_file="${3:-${WORK_ROOT}/empty-baseline.json}"
  (cd "${REPO_ROOT}" && SHELLCHECK_BIN="${shellcheck_bin}" SHFMT_BIN="${shfmt_bin}" SHELLCHECK_WARNING_BASELINE="${baseline_file}" bash "${LINT_SCRIPT}")
}

# ---------- 1. missing shellcheck fails the gate ----------
TOTAL=$((TOTAL + 1))
if run_lint "${WORK_ROOT}/definitely-absent-shellcheck" >"${WORK_ROOT}/missing.log" 2>&1; then
  fail "missing shellcheck: expected non-zero exit"
elif grep -q "skipping shell lint gate" "${WORK_ROOT}/missing.log"; then
  fail "missing shellcheck: gate still skips"
elif ! grep -q "apt-get install shellcheck" "${WORK_ROOT}/missing.log"; then
  fail "missing shellcheck: install hint not reported"
else
  pass "missing shellcheck fails the gate with an install hint"
fi

# ---------- 2. missing shfmt fails the gate ----------
TOTAL=$((TOTAL + 1))
cat >"${WORK_ROOT}/passing-shellcheck" <<STUB
#!/usr/bin/env bash
printf '%s\n' "\$*" >>"${WORK_ROOT}/invocation.log"
if [[ "\$*" == *"-f json1"* ]]; then
  printf '{"comments":[]}\n'
fi
exit 0
STUB
chmod +x "${WORK_ROOT}/passing-shellcheck"

if run_lint "${WORK_ROOT}/passing-shellcheck" "${WORK_ROOT}/definitely-absent-shfmt" >"${WORK_ROOT}/missing-shfmt.log" 2>&1; then
  fail "missing shfmt: expected non-zero exit"
elif ! grep -q "apt-get install shfmt" "${WORK_ROOT}/missing-shfmt.log"; then
  fail "missing shfmt: install hint not reported, got: $(cat "${WORK_ROOT}/missing-shfmt.log")"
else
  pass "missing shfmt fails the gate with an install hint"
fi

# ---------- 3. unsupported shfmt version fails closed ----------
TOTAL=$((TOTAL + 1))
cat >"${WORK_ROOT}/old-shfmt" <<'STUB'
#!/usr/bin/env bash
if [[ "${1:-}" == "--version" ]]; then
  echo "2.6.4"
  exit 0
fi
exit 0
STUB
chmod +x "${WORK_ROOT}/old-shfmt"
if run_lint "${WORK_ROOT}/passing-shellcheck" "${WORK_ROOT}/old-shfmt" >"${WORK_ROOT}/old-shfmt.log" 2>&1; then
  fail "unsupported shfmt version: expected non-zero exit"
elif ! grep -q "shfmt 3.x is required" "${WORK_ROOT}/old-shfmt.log"; then
  fail "unsupported shfmt version: version requirement not reported, got: $(cat "${WORK_ROOT}/old-shfmt.log")"
else
  pass "unsupported shfmt version fails closed"
fi

# ---------- 4. lint findings still fail the gate ----------
TOTAL=$((TOTAL + 1))
cat >"${WORK_ROOT}/failing-shellcheck" <<'STUB'
#!/usr/bin/env bash
echo "stub shellcheck: simulated error-class finding" >&2
exit 1
STUB
chmod +x "${WORK_ROOT}/failing-shellcheck"
if run_lint "${WORK_ROOT}/failing-shellcheck" >"${WORK_ROOT}/failing.log" 2>&1; then
  fail "failing lint: expected non-zero exit"
elif ! grep -q "simulated error-class finding" "${WORK_ROOT}/failing.log"; then
  fail "failing lint: linter output not propagated"
else
  pass "linter findings fail the gate"
fi

# ---------- 5. unformatted scripts fail the gate ----------
TOTAL=$((TOTAL + 1))
cat >"${WORK_ROOT}/failing-shfmt" <<'STUB'
#!/usr/bin/env bash
if [[ "${1:-}" == "--version" ]]; then
  echo "3.8.0"
  exit 0
fi
echo "--- scripts/check_shell_lint.sh.orig"
echo "+++ scripts/check_shell_lint.sh"
exit 1
STUB
chmod +x "${WORK_ROOT}/failing-shfmt"
if run_lint "${WORK_ROOT}/passing-shellcheck" "${WORK_ROOT}/failing-shfmt" >"${WORK_ROOT}/failing-shfmt.log" 2>&1; then
  fail "failing shfmt: expected non-zero exit"
elif ! grep -q "shfmt formatting check failed" "${WORK_ROOT}/failing-shfmt.log" ||
  ! grep -q "formatShell" "${WORK_ROOT}/failing-shfmt.log"; then
  fail "failing shfmt: expected formatting failure and formatShell hint, got: $(cat "${WORK_ROOT}/failing-shfmt.log")"
else
  pass "unformatted scripts fail the gate with formatShell hint"
fi

# ---------- 6. a clean run passes and covers hooks + uninstall.command + validation/, excluding gradlew from shfmt ----------
TOTAL=$((TOTAL + 1))
rm -f "${WORK_ROOT}/invocation.log" "${WORK_ROOT}/shfmt-invocation.log"
if ! run_lint "${WORK_ROOT}/passing-shellcheck" >"${WORK_ROOT}/passing.log" 2>&1; then
  fail "clean lint: expected zero exit, output: $(cat "${WORK_ROOT}/passing.log")"
elif ! grep -q -- "-S error --" "${WORK_ROOT}/invocation.log"; then
  fail "clean lint: error-only severity not passed to shellcheck"
elif ! grep -q -- "-S warning -f json1 --" "${WORK_ROOT}/invocation.log"; then
  fail "clean lint: warning ratchet invocation not passed to shellcheck"
elif ! grep -Fq -- ".githooks/commit-msg" "${WORK_ROOT}/invocation.log" ||
  ! grep -Fq -- ".githooks/pre-commit" "${WORK_ROOT}/invocation.log" ||
  ! grep -Fq -- ".githooks/pre-push" "${WORK_ROOT}/invocation.log"; then
  fail "clean lint: tracked .githooks/ scripts not passed to shellcheck"
elif ! grep -Fq -- "packaging/java-installer/uninstall.command" "${WORK_ROOT}/invocation.log"; then
  fail "clean lint: packaging/java-installer/uninstall.command not passed to shellcheck"
elif ! grep -q -- "-i 2 -d --" "${WORK_ROOT}/shfmt-invocation.log"; then
  fail "clean lint: expected shfmt -i 2 -d invocation"
elif grep -Eq -- "(^| )gradlew( |$)" "${WORK_ROOT}/shfmt-invocation.log"; then
  fail "clean lint: gradlew must be excluded from shfmt"
elif ! grep -Eq -- "(^| )validation/" "${WORK_ROOT}/shfmt-invocation.log"; then
  fail "clean lint: validation/ scripts must be included in shfmt"
elif ! grep -q "OK: shellcheck -S error clean, shfmt clean" "${WORK_ROOT}/passing.log"; then
  fail "clean lint: success summary missing, got: $(cat "${WORK_ROOT}/passing.log")"
else
  pass "clean lint run passes, covers hooks + uninstall.command + validation/, and excludes gradlew from shfmt"
fi

# ---------- 7. warning ratchet fails when a file exceeds its baseline ceiling ----------
TOTAL=$((TOTAL + 1))
cat >"${WORK_ROOT}/warning-regression-shellcheck" <<'STUB'
#!/usr/bin/env bash
if [[ "$*" == *"-f json1"* ]]; then
  printf '{"comments":[{"file":"packaging/java-installer/uninstall.command","line":10,"code":2086,"level":"warning","message":"Double quote to prevent globbing."}]}\n'
  exit 1
fi
exit 0
STUB
chmod +x "${WORK_ROOT}/warning-regression-shellcheck"
if run_lint "${WORK_ROOT}/warning-regression-shellcheck" >"${WORK_ROOT}/warning-regression.log" 2>&1; then
  fail "warning ratchet: expected non-zero exit on new warning"
elif ! grep -q "shellcheck -S warning ratchet exceeded" "${WORK_ROOT}/warning-regression.log" ||
  ! grep -Fq "packaging/java-installer/uninstall.command" "${WORK_ROOT}/warning-regression.log"; then
  fail "warning ratchet: expected ratchet violation details, got: $(cat "${WORK_ROOT}/warning-regression.log")"
else
  pass "warning ratchet rejects new warnings above baseline ceiling"
fi

# ---------- 8. missing python3 fails closed with explicit error message ----------
TOTAL=$((TOTAL + 1))
if (cd "${REPO_ROOT}" && PYTHON_BIN="${WORK_ROOT}/definitely-absent-python3" SHELLCHECK_BIN="${WORK_ROOT}/passing-shellcheck" SHFMT_BIN="${WORK_ROOT}/passing-shfmt" bash "${LINT_SCRIPT}") >"${WORK_ROOT}/missing-python.log" 2>&1; then
  fail "missing python3: expected non-zero exit"
elif ! grep -q "python3 .* is required by checkShellLint" "${WORK_ROOT}/missing-python.log"; then
  fail "missing python3: expected explicit python3 error, got: $(cat "${WORK_ROOT}/missing-python.log")"
else
  pass "missing python3 fails closed with explicit error message"
fi

# ---------- 9. --list-files emits tracked scripts including hooks + uninstall.command ----------
TOTAL=$((TOTAL + 1))
if ! (cd "${REPO_ROOT}" && bash "${LINT_SCRIPT}" --list-files | tr '\0' '\n' >"${WORK_ROOT}/listed-files.log"); then
  fail "--list-files: expected zero exit"
elif ! grep -Fqx -- ".githooks/pre-commit" "${WORK_ROOT}/listed-files.log" ||
  ! grep -Fqx -- "packaging/java-installer/uninstall.command" "${WORK_ROOT}/listed-files.log" ||
  ! grep -Fqx -- "gradlew" "${WORK_ROOT}/listed-files.log"; then
  fail "--list-files: missing expected tracked scripts"
else
  pass "--list-files emits tracked shell scripts for Gradle input alignment"
fi

# ---------- 10. --format runs shfmt -w on managed scripts (including validation/) excluding gradlew ----------
TOTAL=$((TOTAL + 1))
rm -f "${WORK_ROOT}/shfmt-invocation.log"
if ! (cd "${REPO_ROOT}" && SHFMT_BIN="${WORK_ROOT}/passing-shfmt" bash "${LINT_SCRIPT}" --format) >"${WORK_ROOT}/format.log" 2>&1; then
  fail "--format: expected zero exit, got: $(cat "${WORK_ROOT}/format.log")"
elif ! grep -q -- "-i 2 -w --" "${WORK_ROOT}/shfmt-invocation.log"; then
  fail "--format: expected shfmt -i 2 -w invocation"
elif grep -Eq -- "(^| )gradlew( |$)" "${WORK_ROOT}/shfmt-invocation.log"; then
  fail "--format: gradlew must be excluded from shfmt --format"
elif ! grep -Eq -- "(^| )validation/" "${WORK_ROOT}/shfmt-invocation.log"; then
  fail "--format: validation/ scripts must be included in shfmt --format"
else
  pass "--format invokes shfmt -w on managed scripts (including validation/) excluding gradlew"
fi

# ---------- 11. warning ratchet fails closed when actual count < baseline ceiling ----------
TOTAL=$((TOTAL + 1))
cat >"${WORK_ROOT}/underused-baseline.json" <<'JSON'
{"schemaVersion": 1, "maxWarningsByFile": {"packaging/java-installer/uninstall.command": 2}}
JSON
if run_lint "${WORK_ROOT}/warning-regression-shellcheck" "${WORK_ROOT}/passing-shfmt" "${WORK_ROOT}/underused-baseline.json" >"${WORK_ROOT}/underused.log" 2>&1; then
  fail "warning ratchet underused: expected non-zero exit when actual count < ceiling"
elif ! grep -q "warning ratchet baseline is stale" "${WORK_ROOT}/underused.log" ||
  ! grep -q "lower ceiling to 1" "${WORK_ROOT}/underused.log"; then
  fail "warning ratchet underused: expected tighten hint, got: $(cat "${WORK_ROOT}/underused.log")"
else
  pass "warning ratchet fails closed when actual count is below ceiling"
fi

# ---------- 12. warning ratchet fails closed when a baseline file has 0 warnings ----------
TOTAL=$((TOTAL + 1))
cat >"${WORK_ROOT}/zeroed-baseline.json" <<'JSON'
{"schemaVersion": 1, "maxWarningsByFile": {"packaging/java-installer/uninstall.command": 1}}
JSON
if run_lint "${WORK_ROOT}/passing-shellcheck" "${WORK_ROOT}/passing-shfmt" "${WORK_ROOT}/zeroed-baseline.json" >"${WORK_ROOT}/zeroed.log" 2>&1; then
  fail "warning ratchet zeroed: expected non-zero exit when baseline file has 0 warnings"
elif ! grep -q "warning ratchet baseline is stale" "${WORK_ROOT}/zeroed.log" ||
  ! grep -q "remove zeroed entry" "${WORK_ROOT}/zeroed.log"; then
  fail "warning ratchet zeroed: expected removal hint, got: $(cat "${WORK_ROOT}/zeroed.log")"
else
  pass "warning ratchet fails closed when a baseline file drops to 0 warnings"
fi

# ---------- 13. warning ratchet fails closed when a baseline file is deleted / unscanned ----------
TOTAL=$((TOTAL + 1))
cat >"${WORK_ROOT}/missing-file-baseline.json" <<'JSON'
{"schemaVersion": 1, "maxWarningsByFile": {"validation/nonexistent-probe/build.sh": 1}}
JSON
if run_lint "${WORK_ROOT}/passing-shellcheck" "${WORK_ROOT}/passing-shfmt" "${WORK_ROOT}/missing-file-baseline.json" >"${WORK_ROOT}/missing-file.log" 2>&1; then
  fail "warning ratchet missing file: expected non-zero exit for deleted baseline file"
elif ! grep -q "warning ratchet baseline is stale" "${WORK_ROOT}/missing-file.log" ||
  ! grep -q "does not exist on disk or is not in the scanned shell script list" "${WORK_ROOT}/missing-file.log"; then
  fail "warning ratchet missing file: expected missing-file hint, got: $(cat "${WORK_ROOT}/missing-file.log")"
else
  pass "warning ratchet fails closed when a baseline file does not exist or is unscanned"
fi

echo "shell lint self-test: $((TOTAL - FAILED))/${TOTAL} cases passed"
[ "${FAILED}" -eq 0 ]
