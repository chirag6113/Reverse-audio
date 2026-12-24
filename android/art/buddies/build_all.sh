#!/bin/sh
# Builds everything at once, one process per sheet. Usage: sh build_all.sh [preview-dir]
cd "$(dirname "$0")" || exit 1
for e in eggs love dream nature mystic sunshine crystal; do OMP_NUM_THREADS=2 python build.py $e ${1:+--preview "$1"} || echo "FAILED $e" & done
wait
