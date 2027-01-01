#!/usr/bin/env bash
set -euo pipefail

# Verifies that the full devCheck + checkCompletedCommit task graph stores a
# Gradle configuration cache entry with zero problems.
./gradlew --no-daemon devCheck checkCompletedCommit \
    --dry-run \
    --configuration-cache \
    --configuration-cache-problems=fail \
    --console=plain
