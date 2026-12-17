#!/usr/bin/env bash
# Google Meet window sharing sends no sound on Linux. This makes a virtual microphone,
# "OmniPay-Meet-Mic", that carries your real mic plus the demo phone's voice.
# Usage: meet-audio.sh on | off     (it also disappears when the PC or PipeWire restarts)
set -euo pipefail
off() {
  { pactl list short modules | grep -E 'omnipay_(phone|mix|mic)' || true; } | cut -f1 | tac |
    while read -r id; do pactl unload-module "$id" || true; done
}
case "${1:-}" in
  on)
    off
    MIC=$(pactl get-default-source); OUT=$(pactl get-default-sink)
    pactl load-module module-null-sink sink_name=omnipay_phone sink_properties=device.description=OmniPay-Phone
    pactl load-module module-null-sink sink_name=omnipay_mix sink_properties=device.description=OmniPay-Mix
    pactl load-module module-remap-source master=omnipay_mix.monitor source_name=omnipay_mic source_properties=device.description=OmniPay-Meet-Mic
    pactl load-module module-loopback source="$MIC" sink=omnipay_mix latency_msec=30
    pactl load-module module-loopback source=omnipay_phone.monitor sink=omnipay_mix latency_msec=30
    pactl load-module module-loopback source=omnipay_phone.monitor sink="$OUT" latency_msec=30
    # Creating devices must not change what other apps use.
    pactl set-default-source "$MIC"; pactl set-default-sink "$OUT"
    # Move the phone if it is already playing. demo-emulator.sh handles new starts.
    pactl -f json list sink-inputs | python3 -c '
import json, sys
for s in json.load(sys.stdin):
    if "qemu-system" in s["properties"].get("application.name", ""): print(s["index"])' |
      while read -r id; do pactl move-sink-input "$id" omnipay_phone; done
    echo "In Google Meet, choose the microphone: OmniPay-Meet-Mic" ;;
  off) off; echo "Virtual microphone removed." ;;
  *) echo "Usage: $0 on|off"; exit 1 ;;
esac
