#!/usr/bin/env bash
# Writes every report format for the 1 MB benchmark files into target/perf/golden-<tag>/,
# so a performance change can be proven output-identical:  diff -r golden-before golden-after
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
TAG="${1:?tag, e.g. before}"
OUT="$ROOT/target/perf/golden-$TAG"
JAVA="${JAVA_HOME:+$JAVA_HOME/bin/}java"
JAR=$(ls "$ROOT"/target/yj-schema-validator-*.jar | grep -v -e sources -e javadoc | head -1)
SCHEMA="$ROOT/src/test/resources/perf/geojson-bench-schema.json"
mkdir -p "$OUT"
for variant in valid errors; do
	f="$ROOT/target/perf/data/fc-1mb-$variant.json"
	for spec in text json yaml junit sarif llm "llm --compact=true" "text --summary" "json --summary"; do
		type=${spec%% *}; extra=""; [ "$type" != "$spec" ] && extra=${spec#* }
		name="$variant-$type$(echo "$extra" | tr -dc 'a-z')"
		"$JAVA" -jar "$JAR" --spring.main.banner-mode=off --logging.level.root=OFF --auto-detect=false \
			--color=false --schema="$SCHEMA" --report-type="$type" $extra \
			--report-file-name="$OUT/$name.out" "$f" >/dev/null || true
		# SARIF carries run timestamps; drop them so runs compare
		sed -i -E '/"(start|end)TimeUtc"/d' "$OUT/$name.out"
	done
done
ls "$OUT" | wc -l
