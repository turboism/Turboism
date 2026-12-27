#!/usr/bin/env bash
# Negative self-test for scripts/check_shell_lint.sh.
#
# Proves the shell lint gate is fail-closed:
#   1. shellcheck missing        -> non-zero exit with an install hint
#   2. a failing lint run        -> non-zero exit (real findings are not ignored)
#   3. a clean lint run          -> zero exit
#
# The lint runs against this repository's tracked scripts; the shellcheck binary
# is replaced with a stub so no real linter version is required.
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

run_lint() {
  local shellcheck_bin="$1"
  ( cd "${REPO_ROOT}" && SHELLCHECK_BIN="${shellcheck_bin}" bash "${LINT_SCRIPT}" )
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

# ---------- 2. lint findings still fail the gate ----------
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

# ---------- 3. a clean run passes and covers hooks + uninstall.command ----------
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
if ! run_lint "${WORK_ROOT}/passing-shellcheck" >"${WORK_ROOT}/passing.log" 2>&1; then
  fail "clean lint: expected zero exit, output: $(cat "${WORK_ROOT}/passing.log")"
elif ! grep -q -- "-S error --" "${WORK_ROOT}/invocation.log"; then
  fail "clean lint: error-only severity not passed to shellcheck"
elif ! grep -q -- "-S warning -f json1 --" "${WORK_ROOT}/invocation.log"; then
  fail "clean lint: warning ratchet invocation not passed to shellcheck"
elif ! grep -Fq -- ".githooks/commit-msg" "${WORK_ROOT}/invocation.log" \
  || ! grep -Fq -- ".githooks/pre-commit" "${WORK_ROOT}/invocation.log" \
  || ! grep -Fq -- ".githooks/pre-push" "${WORK_ROOT}/invocation.log"; then
  fail "clean lint: tracked .githooks/ scripts not passed to shellcheck"
elif ! grep -Fq -- "packaging/java-installer/uninstall.command" "${WORK_ROOT}/invocation.log"; then
  fail "clean lint: packaging/java-installer/uninstall.command not passed to shellcheck"
elif ! grep -q "OK: shellcheck -S error clean and warning ratchet clean" "${WORK_ROOT}/passing.log"; then
  fail "clean lint: success summary missing"
else
  pass "clean lint run passes and covers hooks + uninstall.command"
fi

# ---------- 4. warning ratchet fails when a file exceeds its baseline ceiling ----------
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
elif ! grep -q "shellcheck -S warning ratchet exceeded" "${WORK_ROOT}/warning-regression.log" \
  || ! grep -Fq "packaging/java-installer/uninstall.command" "${WORK_ROOT}/warning-regression.log"; then
  fail "warning ratchet: expected ratchet violation details, got: $(cat "${WORK_ROOT}/warning-regression.log")"
else
  pass "warning ratchet rejects new warnings above baseline ceiling"
fi

# ---------- 5. missing python3 fails closed with explicit error message ----------
TOTAL=$((TOTAL + 1))
if ( cd "${REPO_ROOT}" && PYTHON_BIN="${WORK_ROOT}/definitely-absent-python3" SHELLCHECK_BIN="${WORK_ROOT}/passing-shellcheck" bash "${LINT_SCRIPT}" ) >"${WORK_ROOT}/missing-python.log" 2>&1; then
  fail "missing python3: expected non-zero exit"
elif ! grep -q "python3 .* is required by checkShellLint" "${WORK_ROOT}/missing-python.log"; then
  fail "missing python3: expected explicit python3 error, got: $(cat "${WORK_ROOT}/missing-python.log")"
else
  pass "missing python3 fails closed with explicit error message"
fi

# ---------- 6. --list-files emits tracked scripts including hooks + uninstall.command ----------
TOTAL=$((TOTAL + 1))
if ! ( cd "${REPO_ROOT}" && bash "${LINT_SCRIPT}" --list-files | tr '\0' '\n' >"${WORK_ROOT}/listed-files.log" ); then
  fail "--list-files: expected zero exit"
elif ! grep -Fqx -- ".githooks/pre-commit" "${WORK_ROOT}/listed-files.log" \
  || ! grep -Fqx -- "packaging/java-installer/uninstall.command" "${WORK_ROOT}/listed-files.log" \
  || ! grep -Fqx -- "gradlew" "${WORK_ROOT}/listed-files.log"; then
  fail "--list-files: missing expected tracked scripts"
else
  pass "--list-files emits tracked shell scripts for Gradle input alignment"
fi

echo "shell lint self-test: $((TOTAL - FAILED))/${TOTAL} cases passed"
[ "${FAILED}" -eq 0 ]
