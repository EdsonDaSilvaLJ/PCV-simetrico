#!/bin/sh
set -eu
case "${1:-}" in
    configurar|iniciar) exec java -jar /app/target/pcv-bb.jar "$@" ;;
    python3) exec "$@" ;;
    *) echo "Use configurar, iniciar ou python3 analisador/analisar arquivo.csv" >&2; exit 2 ;;
esac
