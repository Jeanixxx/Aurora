#!/usr/bin/env bash
set -o pipefail
# Corre gradle con los argumentos dados; si falla solo porque Maven Central pidió esperar (429), lo reintenta.
for i in 1 2 3 4; do
  if gradle "$@" 2>&1 | tee /tmp/gradle.log; then exit 0; fi
  grep -q "status code 429" /tmp/gradle.log || exit 1
  echo "::warning::Maven Central pidió esperar (429); reintento en 120 s"
  sleep 120
done
exit 1
