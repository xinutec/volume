#!/usr/bin/env bash
# The gate, runnable from any directory.
#
# `nix run ../dev-lint#gate -- . gate.json` has three cwd-relative parts, and run from the
# wrong directory it fails with "getting status of .../dev-lint: No such file or
# directory", which looks like a broken flake. This cds to itself first. The pre-commit
# hook runs the runner directly (git runs it at the root). Arguments pass through, e.g.
# `./gate.sh --only ktlint`.
#
# `?ref=HEAD`, as in the other repositories' hooks: a plain path would build dev-lint's
# working tree, so someone mid-edit there could fail this gate. See `withTestDb` in
# dev-lint/gate/schema.dhall.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")"
exec nix run "git+file:../dev-lint?ref=HEAD#gate" -- . gate.json "$@"
