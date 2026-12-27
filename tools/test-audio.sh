#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
classes=$(mktemp -d)
trap 'rm -rf "$classes"' EXIT
java com.sun.tools.javac.Main -d "$classes" tests/AudioChecks.java \
  app/src/main/java/org/shiyin/notebook/{QuietGain,Wave,Stems,Registers,VoiceTracker,Instruments,Polyphony,Timbre,LabelNetwork,Dynamics,Folk,MusicStyle,RecordingNames}.java
java -cp "$classes" org.shiyin.notebook.AudioChecks
