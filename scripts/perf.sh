#!/usr/bin/env bash
# Benchmarks for large-file validation (issue #32).
#
#   scripts/perf.sh build                 build the jar and the test classpath
#   scripts/perf.sh data                  generate 1/10/50 MB FeatureCollections (valid + errors)
#   scripts/perf.sh cold [runs]           real CLI, fresh JVM per file: median wall time + max RSS
#   scripts/perf.sh minheap [jar]         smallest -Xmx that validates each 50 MB file (live memory)
#   scripts/perf.sh profile <mb> <valid|errors> [report] [tag]
#                                         warm loop under jvmlens bench, JFR kept for diffs
#
# Everything lands in target/perf/ (never committed). Needs JDK 17+; profile needs
# JVMLENS=/path/to/jvmlens.jar (https://github.com/alexmond/jvmlens). EXTRA_CP is prepended to
# the benchmark classpath (e.g. a directory of patched library classes to try a fix).
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="$ROOT/target/perf"
DATA="$OUT/data"
SCHEMA="$ROOT/src/test/resources/perf/geojson-bench-schema.json"
JAVA="${JAVA_HOME:+$JAVA_HOME/bin/}java"
SIZES="${SIZES:-1 10 50}"

jar() { ls "$ROOT"/target/yj-schema-validator-*.jar | grep -v -e sources -e javadoc | head -1; }
classpath() { echo "${EXTRA_CP:+$EXTRA_CP:}$ROOT/target/test-classes:$ROOT/target/classes:$(cat "$OUT/cp.txt")"; }

median() { sort -n | awk '{a[NR]=$1} END {print (NR%2 ? a[(NR+1)/2] : (a[NR/2]+a[NR/2+1])/2)}'; }

case "${1:-}" in
build)
	mkdir -p "$OUT"
	"$ROOT/mvnw" -q -f "$ROOT/pom.xml" package -DskipTests -Djacoco.skip
	"$ROOT/mvnw" -q -f "$ROOT/pom.xml" test-compile dependency:build-classpath -Dmdep.outputFile="$OUT/cp.txt"
	echo "built $(jar)"
	;;
data)
	mkdir -p "$DATA"
	for mb in $SIZES; do
		for variant in valid errors; do
			"$JAVA" -cp "$(classpath)" org.alexmond.yaml.validator.perf.GeoJsonGenerator \
				"$DATA/fc-${mb}mb-${variant}.json" "$mb" "$variant"
		done
	done
	;;
cold)
	runs="${2:-3}"
	tiny="$DATA/fc-tiny.json"
	[ -f "$tiny" ] || "$JAVA" -cp "$(classpath)" org.alexmond.yaml.validator.perf.GeoJsonGenerator "$tiny" 0.001 valid
	# exit 1 = invalid file, which is expected for the *-errors inputs
	printf '%-22s %10s %12s\n' file "wall(s)" "maxRSS(MB)"
	for f in "$tiny" $(for mb in $SIZES; do echo "$DATA/fc-${mb}mb-valid.json" "$DATA/fc-${mb}mb-errors.json"; done); do
		walls=(); rss=()
		for _ in $(seq "$runs"); do
			line=$( { /usr/bin/time -f '%e %M' "$JAVA" -jar "$(jar)" --spring.main.banner-mode=off \
				--logging.level.root=OFF --auto-detect=false --schema="$SCHEMA" --report-type=json \
				--report-file-name="$OUT/cold-report.json" "$f" >/dev/null || true; } 2>&1 | tail -1)
			walls+=("${line% *}"); rss+=("${line#* }")
		done
		printf '%-22s %10s %12s\n' "$(basename "$f")" \
			"$(printf '%s\n' "${walls[@]}" | median)" \
			"$(printf '%s\n' "${rss[@]}" | median | awk '{printf "%.0f", $1/1024}')"
	done
	;;
minheap)
	target="${2:-$(jar)}"
	for f in $(for mb in ${MINHEAP_SIZES:-50}; do echo "$DATA/fc-${mb}mb-valid.json" "$DATA/fc-${mb}mb-errors.json"; done); do
		found=none
		for heap in 64 96 128 160 192 256 320 384 448 512 640 768 1024 1536 2048; do
			code=0
			"$JAVA" -Xmx${heap}m -XX:+ExitOnOutOfMemoryError -jar "$target" --spring.main.banner-mode=off \
				--logging.level.root=OFF --auto-detect=false --schema="$SCHEMA" --report-type=json \
				--report-file-name="$OUT/minheap-report.json" "$f" >/dev/null 2>&1 || code=$?
			# 0 = valid, 1 = invalid file; 3 = out of memory
			if [ "$code" -le 1 ]; then found="${heap}m"; break; fi
		done
		printf '%-22s min -Xmx %s\n' "$(basename "$f")" "$found"
	done
	;;
profile)
	mb="${2:?size in MB}"; variant="${3:?valid|errors}"; report="${4:-json}"; tag="${5:-run}"
	: "${JVMLENS:?set JVMLENS to the jvmlens CLI jar}"
	mkdir -p "$OUT/jfr"
	jfr="$OUT/jfr/${tag}-${mb}mb-${variant}-${report}.jfr"
	"$JAVA" -jar "$JVMLENS" bench --main org.alexmond.yaml.validator.perf.ValidateDriver --cp "$(classpath)" \
		-w "${WARMUP:-3}" -i "${ITERS:-10}" -a org.alexmond.yaml.validator -a com.networknt.schema \
		--jfr "$jfr" -o "$OUT/jfr/${tag}-${mb}mb-${variant}-${report}.md" \
		-- "$DATA/fc-${mb}mb-${variant}.json" "$SCHEMA" "$report"
	echo "jfr: $jfr"
	;;
*)
	sed -n '2,12p' "$0"; exit 2
	;;
esac
