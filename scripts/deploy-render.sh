#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
REMOTE="${1:-origin}"

if ! command -v mvn >/dev/null 2>&1 || ! command -v npm >/dev/null 2>&1; then
  echo "Install Maven and npm before deploying." >&2
  exit 1
fi

if ! git -C "$ROOT" rev-parse --is-inside-work-tree >/dev/null 2>&1; then
  echo "This folder is not a Git repository. Link it to your GitHub repository before deploying." >&2
  exit 1
fi

BRANCH="$(git -C "$ROOT" branch --show-current)"
if [[ -z "$BRANCH" ]]; then
  echo "Check out a named branch before deploying." >&2
  exit 1
fi

echo "Running backend tests..."
(cd "$ROOT/backend" && mvn -B test)

echo "Building frontend..."
(cd "$ROOT/frontend" && npm ci && npm run build)

if command -v render >/dev/null 2>&1; then
  echo "Validating Render Blueprint..."
  (cd "$ROOT" && render blueprints validate render.yaml)
else
  echo "Render CLI not installed; skipping Blueprint CLI validation."
fi

echo "Pushing $BRANCH to $REMOTE. Render will deploy the connected services."
git -C "$ROOT" push "$REMOTE" "$BRANCH"
