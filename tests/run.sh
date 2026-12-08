#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
classes=$(mktemp -d)
trap 'rm -rf "$classes"' EXIT
pkg=app/src/main/java/lk/vezel/console
javac -encoding UTF-8 -d "$classes" "$pkg/TripMeter.java" "$pkg/TrackingSession.java" "$pkg/LightSignal.java" "$pkg/GaugeScale.java" "$pkg/BluetoothAudioMatch.java" "$pkg/VehicleRegistration.java" "$pkg/VehiclePhoto.java" "$pkg/PowerCue.java" "$pkg/StartupSequence.java" tests/LogicTest.java tests/StartupSequenceTest.java
java -cp "$classes" lk.vezel.console.LogicTest
java -cp "$classes" lk.vezel.console.StartupSequenceTest
javac -encoding UTF-8 -d "$classes" "$pkg/DashboardWidget.java" "$pkg/WidgetSelection.java" "$pkg/ConsolePalette.java" \
  tests/DashboardWidgetTest.java tests/DashboardGlassTest.java
java -cp "$classes" lk.vezel.console.DashboardWidgetTest
java -cp "$classes" lk.vezel.console.DashboardGlassTest
python3 tests/check_vehicle.py
python3 tests/check_startup_audio.py
python3 tests/check_home_map.py
python3 tests/check_preview_assets.py
python3 tests/check_shortcut_task.py

# Both Android build paths use this same dependency-free map compiler and router.
python3 tests/make_navigation_fixture.py "$classes"
javac -encoding UTF-8 -d "$classes" "$pkg"/nav/*.java "$pkg"/basemap/*.java "$pkg/LankaMapScale.java" \
  "$pkg/DashboardCamera.java" "$pkg/DashboardLocation.java" tests/NavigationTest.java tests/NavigationAccuracyTest.java \
  tests/OpenFreeMapTest.java tests/LankaMapScaleTest.java tests/DashboardCameraTest.java tests/DashboardLocationTest.java
java -cp "$classes" NavigationTest "$classes"
java -cp "$classes" NavigationAccuracyTest "$classes"
java -Xmx32m -cp "$classes" OpenFreeMapTest
java -cp "$classes" lk.vezel.console.LankaMapScaleTest
java -cp "$classes" lk.vezel.console.DashboardCameraTest
java -cp "$classes" lk.vezel.console.DashboardLocationTest "$classes"
