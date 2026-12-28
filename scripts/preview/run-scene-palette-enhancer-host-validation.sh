#!/usr/bin/env bash
set -euo pipefail
exec bash "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/run-host-validation-task.sh" "scene-palette-enhancer" "$@"
