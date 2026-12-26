#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
umask 077
mkdir -p exports
log=$(mktemp exports/docker-check.XXXXXXXX)
echo "Log: $PWD/$log"
python3 -Bu scripts/accept_docker.py "$@" 2>&1 | tee "$log"
