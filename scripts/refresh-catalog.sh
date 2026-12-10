#!/usr/bin/env bash
# Refreshes the bundled JSON Schema Store catalog snapshot (src/main/resources/schema-catalog.json),
# the offline fallback for schema autodetection. Run before every release and commit the result.
#
#   scripts/refresh-catalog.sh          fetch, check, replace, print what changed
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
TARGET="$ROOT/src/main/resources/schema-catalog.json"
URL="${CATALOG_URL:-https://www.schemastore.org/api/json/catalog.json}"
TMP="$(mktemp)"
trap 'rm -f "$TMP"' EXIT

curl -fsSL --max-time 60 "$URL" -o "$TMP"

# Refuse anything that is not a plausible catalog, so a bad fetch never replaces the snapshot.
python3 - "$TARGET" "$TMP" <<'EOF'
import json, sys
old = json.load(open(sys.argv[1]))
new = json.load(open(sys.argv[2]))
schemas = new.get("schemas")
if not isinstance(schemas, list) or len(schemas) < 1000:
    sys.exit(f"refusing: fetched catalog has {0 if not isinstance(schemas, list) else len(schemas)} schemas")
if any(not isinstance(s, dict) or "name" not in s or "url" not in s for s in schemas):
    sys.exit("refusing: fetched catalog has entries without name/url")
before = {s["name"] for s in old["schemas"]}
after = {s["name"] for s in schemas}
print(f"catalog: {len(old['schemas'])} -> {len(schemas)} schemas "
      f"({len(after - before)} new, {len(before - after)} removed)")
EOF

cp "$TMP" "$TARGET"
