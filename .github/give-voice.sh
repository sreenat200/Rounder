#!/bin/bash
# What it takes to say words into the emulator's microphone: a voice, and the emulator's own remote control.
set -e
sudo apt-get update -qq; sudo apt-get install -y -qq sox > /dev/null
python3 -m pip install --quiet --break-system-packages grpcio grpcio-tools piper-tts
python3 -m piper.download_voices en_US-lessac-medium
