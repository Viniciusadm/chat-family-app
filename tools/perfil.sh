#!/usr/bin/env bash
set -euo pipefail

device="${1:?uso: perfil.sh <serial>, depois de usar por um minuto o app gerado com -PrecordingProfile}"
package="com.archieapps.chatapp"
output="$(dirname "$0")/../app/src/main/baseline-prof.txt"
dump="$(mktemp)"
trap 'rm -f "$dump"' EXIT

adb -s "$device" shell cmd package dump-profiles --dump-classes-and-methods "$package"
adb -s "$device" pull "/data/misc/profman/$package-primary.prof.txt" "$dump"
grep -vE '^[HSP]*L(androidx/compose|coil3)/|\$\$ExternalSynthetic|^\[' "$dump" | LC_ALL=C sort -u > "$output"
wc -l "$output"
