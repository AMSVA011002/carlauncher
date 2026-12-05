#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
classes=$(mktemp -d)
trap 'rm -rf "$classes"' EXIT
pkg=app/src/main/java/lk/vezel/console
javac -encoding UTF-8 -d "$classes" "$pkg/TripMeter.java" "$pkg/TrackingSession.java" "$pkg/LightSignal.java" "$pkg/GaugeScale.java" "$pkg/BluetoothAudioMatch.java" "$pkg/VehicleRegistration.java" "$pkg/VehiclePhoto.java" "$pkg/PowerCue.java" "$pkg/StartupSequence.java" tests/LogicTest.java
java -cp "$classes" lk.vezel.console.LogicTest
python3 tests/check_vehicle.py
python3 tests/check_startup_audio.py

# Both Android build paths use this same dependency-free map compiler and router.
python3 tests/make_navigation_fixture.py "$classes"
javac -encoding UTF-8 -d "$classes" "$pkg"/nav/*.java tests/NavigationTest.java tests/NavigationAccuracyTest.java
java -cp "$classes" NavigationTest "$classes"
java -cp "$classes" NavigationAccuracyTest "$classes"
