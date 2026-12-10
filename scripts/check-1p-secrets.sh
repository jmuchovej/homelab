#!/usr/bin/env bash
# Verify every ExternalSecret in src/kubernetes/ resolves against 1Password.
# Two shapes, both derived from the manifests (single source of truth):
#   - data[].remoteRef        → exact check: item `key` has field `property`
#   - dataFrom[] + template   → union check: every `{{ .field }}` ref exists
#     on at least one extracted item
set -euo pipefail

vault="Homelab"
fail=0
declare -A item_cache

item_fields() {
  local key="$1"
  if [[ -z ${item_cache[$key]:-} ]]; then
    if ! item_cache[$key]=$(op item get "$key" --vault "$vault" --format json 2>/dev/null |
      yq -p json '.fields[].label'); then
      item_cache[$key]="__MISSING__"
    fi
  fi
  printf '%s' "${item_cache[$key]}"
}

for f in $(rg -l "kind: ExternalSecret" src/kubernetes); do
  docs=$(yq ea -o=json '[select(.kind=="ExternalSecret") | {
    "name": .metadata.name,
    "pairs": [.spec.data[]? | {"sk": .secretKey, "key": .remoteRef.key, "prop": .remoteRef.property}],
    "keys": [.spec.dataFrom[]?.extract.key],
    "tmpl": (.spec.target.template.data // {})
  }]' "$f")
  n=$(echo "$docs" | yq -p json 'length')

  for i in $(seq 0 $((n - 1))); do
    name=$(echo "$docs" | yq -p json ".[$i].name")

    np=$(echo "$docs" | yq -p json ".[$i].pairs | length")
    for j in $(seq 0 $((np - 1))); do
      key=$(echo "$docs" | yq -p json ".[$i].pairs[$j].key")
      prop=$(echo "$docs" | yq -p json ".[$i].pairs[$j].prop")
      sk=$(echo "$docs" | yq -p json ".[$i].pairs[$j].sk")
      fields=$(item_fields "$key")
      if [[ $fields == "__MISSING__" ]]; then
        echo "✗ $f [$name] $sk: 1P item '$key' not found in vault '$vault'"
        fail=1
      elif ! grep -qx "$prop" <<<"$fields"; then
        echo "✗ $f [$name] $sk: item '$key' has no field '$prop'"
        fail=1
      fi
    done

    # dataFrom union + template refs (skip refs satisfied by data[] secretKeys)
    keys=$(echo "$docs" | yq -p json ".[$i].keys[]" 2>/dev/null || true)
    sks=$(echo "$docs" | yq -p json ".[$i].pairs[].sk" 2>/dev/null || true)
    refs=$(echo "$docs" | yq -p json ".[$i].tmpl[]" 2>/dev/null |
      grep -o '{{ *\.[a-zA-Z0-9_-]* *}}' |
      sed -E 's/\{\{ *\.([a-zA-Z0-9_-]+) *\}\}/\1/' | sort -u || true)
    for ref in $refs; do
      grep -qx "$ref" <<<"$sks" && continue
      avail=""
      for k in $keys; do
        fields=$(item_fields "$k")
        [[ $fields == "__MISSING__" ]] && {
          echo "✗ $f [$name]: 1P item '$k' not found"
          fail=1
          continue
        }
        avail+="$fields"$'\n'
      done
      if ! grep -qx "$ref" <<<"$avail"; then
        echo "✗ $f [$name]: template ref '$ref' not found in data[] keys or dataFrom items"
        fail=1
      fi
    done
  done
done

if [ "$fail" -eq 0 ]; then
  echo "✓ all ExternalSecret ↔ 1Password mappings resolve"
fi
exit "$fail"
