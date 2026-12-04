#!/bin/sh
# Runs every tla/*.cfg as a passing model and every tla/*.bad*.cfg as a model TLC must reject.
set -eu
root=$(CDPATH= cd -- "$(dirname "$0")" && pwd)
jar=${TLA_JAR:-}
if [ -z "$jar" ]; then
  echo "TLA_JAR is not set" >&2
  exit 1
fi
fail=0
run_good() {
  cfg=$1
  base=$(basename "$cfg" .cfg)
  echo "== TLC pass $base =="
  if ! java -XX:+UseParallelGC -jar "$jar" -deadlock -workers 1 -config "$cfg" "$root/$base.tla"; then
    echo "expected pass: $base" >&2
    fail=1
  fi
}
run_bad() {
  cfg=$1
  file=$(basename "$cfg" .cfg)
  base=${file%%.bad*}
  echo "== TLC fail $file =="
  if java -XX:+UseParallelGC -jar "$jar" -deadlock -workers 1 -config "$cfg" "$root/$base.tla"; then
    echo "expected violation: $file" >&2
    fail=1
  else
    echo "violation found, as required: $file"
  fi
}
for cfg in "$root"/*.cfg; do
  case $(basename "$cfg") in
    *.bad*.cfg) ;;
    *) run_good "$cfg" ;;
  esac
done
for cfg in "$root"/*.bad*.cfg; do
  run_bad "$cfg"
done
exit "$fail"
