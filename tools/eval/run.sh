#!/bin/sh
# Run one eval script in a throwaway python:3.12-slim container.
# 在一次性的 python:3.12-slim 容器中运行一个评测脚本。
# Usage / 用法: tools/eval/run.sh prepare.py | augment.py | evaluate.py [args]
# Inside a toolbox / 在 toolbox 中: PODMAN="host-spawn podman" tools/eval/run.sh ...
set -eu
EVAL_DIR="${EVAL_DIR:-$HOME/Dev/idcard-eval}"
TOOLS_DIR="$(cd "$(dirname "$0")" && pwd)"
PODMAN="${PODMAN:-podman}"
IMAGE="docker.io/library/python:3.12-slim@sha256:4a68d3169325c47e1bafbb86425220f03fbdff6f079a419e8d39407183288217"
mkdir -p "$EVAL_DIR/.cache/pip"
# shellcheck disable=SC2086
exec $PODMAN run --rm --security-opt label=disable \
  -v "$EVAL_DIR:/data" -v "$TOOLS_DIR:/work:ro" -w /work \
  -e EVAL_DIR=/data -e PYTHONDONTWRITEBYTECODE=1 -e PYTHONUNBUFFERED=1 \
  "$IMAGE" sh -c 'pip install -q --disable-pip-version-check --root-user-action=ignore \
    --cache-dir /data/.cache/pip -r requirements.txt && exec python "$@"' sh "$@"
