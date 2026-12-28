#!/usr/bin/env bash
set -euo pipefail

device="${1:?uso: medir.sh <serial> <activity> <pasta> <toque da conversa: x y>}"
activity="$2"
out="$3"
tap_x="$4"
tap_y="$5"
package="com.archieapps.chatapp"
runs="${RUNS:-6}"
seconds="${SECONDS_RECORDED:-4}"

phone() { adb -s "$device" "$@" </dev/null; }

mkdir -p "$out"
: > "$out/abertura.txt"

for i in $(seq "$runs"); do
  phone shell am force-stop "$package"
  phone shell am start -a android.settings.DATE_SETTINGS >/dev/null
  sleep 1.2
  phone shell "screenrecord --time-limit $seconds --size 540x1170 --bit-rate 6000000 /data/local/tmp/abertura.mp4 & sleep 0.6; am start -W -n $activity; wait" | grep TotalTime >> "$out/abertura.txt"
  phone pull /data/local/tmp/abertura.mp4 "$out/abertura-$i.mp4" >/dev/null
done
phone shell rm -f /data/local/tmp/abertura.mp4

sleep 2
phone shell dumpsys meminfo "$package" > "$out/memoria-lista.txt"
phone shell input tap "$tap_x" "$tap_y"
sleep 3
phone shell dumpsys gfxinfo "$package" reset >/dev/null
for _ in $(seq 10); do phone shell input swipe 540 700 540 1800 120; sleep 0.45; done
for _ in $(seq 6); do phone shell input swipe 540 1700 540 600 120; sleep 0.45; done
phone shell dumpsys gfxinfo "$package" > "$out/quadros.txt"
phone shell dumpsys meminfo "$package" > "$out/memoria-conversa.txt"
