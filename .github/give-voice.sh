#!/bin/bash
# A microphone for the emulator that words can be played into.
set -e
sudo apt-get update -qq; sudo apt-get install -y -qq pulseaudio pulseaudio-utils espeak-ng > /dev/null
pulseaudio --start --exit-idle-time=-1 --load="module-native-protocol-unix socket=/tmp/voice.sock auth-anonymous=1"
export PULSE_SERVER=unix:/tmp/voice.sock
pactl load-module module-null-sink sink_name=quiet
pactl load-module module-null-sink sink_name=voice
pactl set-default-sink quiet; pactl set-default-source voice.monitor; pactl info | tail -4
echo "PULSE_SERVER=$PULSE_SERVER" >> "$GITHUB_ENV"; echo "QEMU_AUDIO_DRV=pa" >> "$GITHUB_ENV"
