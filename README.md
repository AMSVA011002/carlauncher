# Vezel Drive Console

A native, landscape Android **Home launcher** for a **2014 Honda Vezel Hybrid RU3 in Wine Red**. The dashboard is designed at **1024 × 600** for the pictured **Allwinner T3 / K2001N** head unit. It uses Java and Android Canvas, with the supplied vehicle photograph instead of a 3D engine. No native libraries, WebView, account, ads, or root access are required. Minimum Android version: **6.0 (API 23)**; Android 13 and ARMv7 are supported by the package format.

## Install on the head unit

This source builds **Vezel Drive Console 1.9.6 — tap to locate on Home**. In the Live Preview, open **Settings → Android APK** to download it.

1. **While parked**, copy `Vezel-Drive-Console.apk` to the head unit or use `adb install Vezel-Drive-Console.apk`. Open it from the apps list before making it the default. This is a development-signed build for sideloading, not a Play Store release.
2. Tap **Setup** at the top of the dashboard and choose **Vezel Drive Console** as the **Home app**. The same checklist is under **Settings → Home app, GPS and notification access**. You can switch back in Android’s **Default apps → Home app**. If your firmware locks this selection, you can still open the launcher manually.
3. Tap **Allow precise location** in Setup or **Enable GPS** on the dashboard. Grant *precise* location while using the app. Turn on Android location and wait for a clear-sky GPS fix. **Track trips in other apps** is on by default. On Android 13+, **Show GPS tracking notification** is optional; it is separate from the media notification access below.
4. Tap **Allow notification access** in Setup and enable **Vezel media controls**. Start a track in your usual app, then return Home. If a trusted sideload is marked *Restricted* on Android 13, Android may require **App info → ⋮ → Allow restricted settings** before you can grant access. Low-RAM Android 10 and older builds may block notification listeners entirely.
5. Tap **BT Audio** on the dock to open the head unit’s Bluetooth music app. If it does not find a unique match, select the installed app. Change the assignment under **Settings → App shortcuts → BT Audio**. If Bluetooth music is a tab inside the factory Bluetooth app, select that app and open its music tab. Use the head unit’s Bluetooth app to pair your phone.
6. Tap **Maps** for built-in Sri Lanka navigation. Set up the offline map once while parked (see below). **Apps** still shows the full-screen, searchable list of your installed apps, including any separate map apps.

## Map dashboard

Home’s header, instrument panel, navigation controls, widget cards, and shortcut dock use transparent charcoal glass in Day and a pale blue (`#ceddf2`) tint in Night. The map shows through while text, icons, and photos remain fully opaque. Day and Night still change the map and instrument appearance independently of the photo-light switch.

- **On the left:** the original 2014 Vezel photos, GPS speed/alert, distance, drive time and moving average. **Settings → Dashboard appearance** still switches speed styles and edits the registration. **Photo lights** changes only the displayed photo lamps.
- **In the center:** a GPS-follow map. With a fresh precise GPS fix, Android automatically centers the blue position marker, shows its coordinates, and switches to the **50 m** scale over the saved Sri Lanka roads. The map turns with the same GPS course as the compass widget; without a course it holds the last orientation, or starts north-up. Without saved coverage the position still appears, but no unrelated roads are drawn. When a fix goes stale, the blue marker and coordinates disappear; before the first fix, Home shows a labeled **Katubedda, Moratuwa** sample. **Where to?** opens destination search (or map setup if no pack is installed). Home makes no OpenFreeMap requests; the optional layer stays inside **Maps**.
  - **Tap the location badge** at the lower left of the Home map to center and zoom to the freshest precise GPS fix at **50 m**. It shows latitude, longitude, horizontal GPS accuracy, and nearby street or locality names when available in your saved map. Those names are approximate, not a verified address, and the lookup never sends GPS to a server. If there is no fresh fix, the badge shows why and updates as soon as an accurate fix arrives. Tap **×** to hide details and keep following. In the browser, the same button demonstrates this with clearly labeled sample data, not your device location.
- **On the right:** Music, Weather, and Compass are shown by default. The compass needle shows the GPS direction of travel and stays hidden when no course is available. Open **Settings → Widgets** to show or hide these cards, Trip Summary, and GPS Status. **Add app** searches the same launchable apps as the Android Apps drawer. The new card shows the app's icon and name; tapping it opens the app rather than embedding its live content. The browser preview uses sample apps only. Home fits three cards; when it's full, you choose which card to replace. Choices save automatically. Remove pinned apps individually, hide every card for more map space, or use **Restore default widgets** to bring back the original three.
- **At the bottom:** the dock keeps **Home, Maps, Trips, Music, Radio, BT Audio, Phone, Apps, and Settings** together. **Trips** shows the current totals, not a location history. Hiding a widget does not change the shortcuts, playback, location permissions, or weather data settings.
- The top display button cycles **Auto → Night → Day**. The existing factory dimmer calibration and independent photo-light setting carry over. No brightness or vehicle lights are changed by the dashboard.

## What the dashboard uses

| Feature | Behavior and dependencies |
| --- | --- |
| **Gold Honda Welcome and Good Bye** | The gold Honda Welcome screen is followed by a bilingual cabin-style announcement on recognized starts. Ordinary Home returns don’t replay it or change volume. **GOOD BYE** with its own tone is a best-effort key-off cue, not a shutdown command. Preview or mute the cues under **Settings → Start and key-off cues**. The same badge is used on the dashboard, Apps page, launcher icon, and Android splash. |
| **Photo dashboard** | Uses one of four supplied Wine Red JPEGs, selected by theme and displayed light state. The original photos are shown in full, without a filter or simulated light effects. **Settings → Dashboard appearance** switches between the default metallic speedometer and an optional large number with speed bar, and lets you show, edit, or hide a registration label beside the car. This edition does not rotate. |
| **Headlight Sync and day/night display** | Leave actual brightness under the head unit’s control. **Settings → Headlight sync** can learn the head unit's two brightness readings when the car lights turn off/on. In Auto, lights off selects Daylight with the lights-off photo; lights on selects Night Mode with the lights-on photo. The gauge and Apps page also follow the palette. Manual color and photo controls are still available and never change the car’s lights. |
| **Speed, heading and trip** | Uses fresh GPS fixes, not the vehicle bus or canned values. The red needle and blue scale show 0–180 km/h; the numeric readout shows the measured speed, or a dash if no fresh reading is available. The warning triangle appears when the displayed GPS speed reaches the selected threshold. The offline female warning plays after two valid readings at or above it, then re-arms once the speed drops at least 4 km/h below it. Trip distance and moving time persist locally until reset. The tracking service continues to count while another app is open; the audible warning still plays only from the visible dashboard. GPS pauses when the screen turns off or location is unavailable. Missing GPS segments are not estimated. The alert threshold is not a posted road limit. |
| **Sri Lanka offline navigation** | The **Maps** dock button opens a native, in-app map for Sri Lanka only. After a one-time download or USB import, place search, GPS position, route calculation, on-screen guidance and off-route recalculation use the saved map. **Layer → OpenFreeMap** optionally adds online map detail; routing, search, and GPS never depend on it. No external navigation app, account, or API key is needed. |
| **Music** | Shows title, artist and art from the active Android media session when provided, with play/pause and track controls. Returning Home does not send play, pause or stop to other apps. After a recognized power wake, the launcher can try to resume the last *playing* session if nothing is already playing and that player exposes a resumable session. Disable resume in Settings if desired. |
| **Weather** | Requests current conditions from [Open-Meteo](https://open-meteo.com/) over HTTPS using location rounded to two decimal places. Without a location fix it uses Colombo. Recent saved readings are marked as saved when needed; no live values are fabricated when offline. You can turn weather off in Settings. |

The unit in the photos reports **1 GB RAM**. The launcher keeps the current photo and dial face bitmaps, and does not initialize a 3D graphics session. Dashboard rendering, media observation, and new weather requests stop when the dashboard is hidden. The trip service keeps a single GPS subscription when needed and does not hold a wake lock or read media sessions. Check the actual OS API on firmware that relabels Android versions: `adb shell getprop ro.build.version.sdk`. A value below `23` cannot install this build. Firmware integration and memory behavior should be checked on the actual head unit before relying on it on the road.

### Offline OpenStreetMap — Sri Lanka only

1. **While parked**, open **Maps → Download Sri Lanka** on Wi-Fi. This requests only the [Geofabrik Sri Lanka OpenStreetMap extract](https://download.geofabrik.de/asia/sri-lanka.html) (about 140 MB, varies by snapshot). Leave about **580 MB of free internal space during setup**. The launcher builds a smaller indexed driving map in app storage, then discards the raw download and scratch files.
2. **Without internet on the head unit:** Download [`sri-lanka-latest.osm.pbf`](https://download.geofabrik.de/asia/sri-lanka-latest.osm.pbf) on another device and transfer it to Downloads or a USB drive the unit can read. Choose **Maps → Import .osm.pbf**. This accepts the Sri Lanka PBF, not an `.osm` XML file, a tile ZIP, or an Asia/world extract. If Android's file picker cannot access USB, copy the file to Downloads first. **Map data** shows the installed pack, offers an explicit update/import, and can remove the map without clearing trip data. Cancelling or failing an update leaves the previous pack available.
3. **Find a destination** by mapped town, road, address, or place such as a hospital, school, or station. English, Sinhala and Tamil names are searchable when tagged in OpenStreetMap. Add a town after a comma to narrow the results (for example, `Galle Road, Moratuwa`). You can also enter `latitude, longitude` or tap a road. **Preview route** shows the route, estimated driving time and **Route steps**. If GPS is not ready, use **Set start for preview**.
4. Tap **Start GPS guidance** with a fresh precise fix. The app uses a reliable moving heading to distinguish roads, pauses turn cues when GPS is weak, and recalculates after several good off-route fixes. Visual instructions include forks, ramps, and roundabout exit numbers when the mapped layout is unambiguous. **GPS** recenters, and **View** fits the route or the island. Use **+** or pinch to zoom in to a **50 m** scale with either map layer. Leaving Maps for the dashboard ends guidance without stopping playback or resetting the trip.

**Upgrading from 1.7.0 or 1.7.1?** An installed Sri Lanka pack still opens. For the expanded place/address index and mapped ramp cues, refresh it once with **Maps → Map data → Download / update Sri Lanka**, or re-import a Sri Lanka PBF. No country pack is bundled in the APK.

Navigation shares the dashboard's GPS stream. Search terms, routes and positions are not sent to a routing server. Routes and reroutes minimize **driving distance** between the matched points on the installed map. One-way and access rules, barriers and via-node turn restrictions still apply; complex via-way or time-dependent restrictions may exclude roads. Estimated times use road speeds but do not determine the route. This routing change works with existing map packs and does not require another import. Addresses and place outlines are searchable only where mapped. Routes end on a mapped road near the pin, not necessarily at the entrance. The saved route has no live traffic, satellite imagery or live closure data and is not guaranteed to match another app or be fully accurate. Follow road signs and current conditions.

### Optional OpenFreeMap detail

With a Sri Lanka pack installed, open **Maps → Layer → OpenFreeMap** while parked. The same setting is available under **Map data → Map layer**. OpenFreeMap supplies the visible OpenMapTiles vector tiles over HTTPS. The Android Canvas renderer uses a reduced palette from the [OpenFreeMap Styles](https://github.com/hyperknot/openfreemap-styles) **Liberty and Dark** styles and shows roads, water, parks and buildings where present. It does not use a WebView, MapLibre Native, or a newer GPU. The saved map remains the default and is shown if there’s no network, tiles are loading, or the service fails. Use **Layer → Saved map** to turn off online requests. No extra map download/import is needed.

This setting changes the **display only**. Destination search, route and GPS matching stay local, and tiles do not contain live traffic. OpenFreeMap receives the ordinary tile coordinates of your map view (which may follow GPS), not raw GPS fixes, search terms, or routes. Leaving Maps, turning off the screen, or selecting **Saved map** cancels pending tile work. The app caches tiles only in bounded RAM and never downloads them in bulk. The browser **OpenFreeMap style sample** applies the same palette to the local Katubedda demo, not live tiles.

The palette pins its upstream revision in `shared/navigation/openfreemap-style.properties`. To regenerate it, use the pinned `styles/liberty/style.json` and `styles/dark/style.json` as inputs to `python3 tools/prepare_openfreemap_style.py liberty.json dark.json <commit-sha>`. [OpenFreeMap](https://github.com/hyperknot/openfreemap) and the style sources are MIT-licensed projects; the included `shared/navigation/openfreemap-notices.txt` preserves the upstream style and asset notices. The live map credits OpenFreeMap, OpenMapTiles and OpenStreetMap contributors separately from the routing pack. Tap the map credits footer to see the sources and bundled style licenses.

**Head-unit check:** While parked, install or open your Sri Lanka pack. Try **Layer → OpenFreeMap** on Wi-Fi, then disable Wi-Fi/mobile data but leave precise GPS enabled. Confirm the map returns to **Saved map**, you can find a familiar place and preview the same route, and you get a fresh GPS position outdoors. Try guidance and rerouting on a familiar drive with a passenger operating the screen. Country-scale download/indexing, real GPS performance and available heap on the K2001N still need testing on the unit. The browser Maps page is a small **Katubedda, Moratuwa** sample, not the country-sized map or live GPS.

**Map data:** © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright), [ODbL 1.0](https://opendatacommons.org/licenses/odbl/1-0/). The installed road pack is derived from the user-selected Sri Lanka extract; the raw extract above and the compiler in `app/src/main/java/lk/vezel/console/nav` let you reproduce it. No OSM tile server is scraped or used. The orientation coastline in `shared/navigation/sri-lanka-outline.txt` is Sri Lanka only, sourced from [Natural Earth 1:10m Admin 0](https://github.com/nvkelso/natural-earth-vector/blob/master/geojson/ne_10m_admin_0_countries.geojson) (public domain). The Home glance map sample and browser navigation demo share `shared/navigation/katubedda-demo.json`, an ODbL subset derived from the [Katubedda OSM PBF](https://github.com/supunj/sl-to-garmin/blob/HEAD/test/katubedda.osm.pbf), Git blob `ddcdcc8d308fdc575859f8c0a9f0e9ee7c290c8b`, using the same road compiler and router (`tools/NavigationDemo.java`). The Android Home display uses just the sample roads; the demo does not act as an installed Sri Lanka pack.

### Trip tracking and playback in other apps

- Grant **precise location while using the app** and keep Android GPS on. The console starts its location foreground service from the visible dashboard; it does not request **Allow all the time** or start tracking at boot before the dashboard opens. Only totals are saved, not a GPS route.
- **Settings → Driving → Track trips in other apps** controls background tracking. The silent **GPS trip tracking** notification's **Dashboard only** action also switches it off. GPS still works on the visible dashboard if background tracking is off, blocked by firmware, or the service can't start. While the display sleeps or GPS is off, the service pauses sampling and saves the trip. Android can stop the service; reopen the dashboard to start it again.
- Radio, BT Audio, Music and Apps shortcuts open external activities outside the Home task, without resetting the other app's task. Pressing **Home** leaves those apps' playback and tasks alone. An OEM radio can still stop itself when it loses the foreground, or the head unit can reclaim it; the launcher cannot keep other apps running against their own behavior or the firmware. If only the factory radio still stops, compare pressing Home with the factory launcher and check the unit's radio/background playback settings.

**Head-unit check:** Start from a valid GPS fix and note **Trip distance** and **Drive time**. Start Radio or Music, then compare those totals after a known drive and returning Home when parked (e.g. 96 km + 5 km should be about 101 km). Check that speed is current, the sound continues on Home, and reopening the player brings back its existing screen. Repeat with **Track trips in other apps** off to check the dashboard-only mode, and test sleep/wake while parked. The browser preview cannot validate GPS, Android tasks, or OEM radio playback.

### Dashboard photo states

| Dashboard theme | Car lights shown | Original photo |
| --- | --- | --- |
| Daylight | On | `D L On.jpg` |
| Night Mode | Off | `N L Off.jpg` |
| Daylight | Off | `D L Off.jpg` |
| Night Mode | On | `N L On.jpg` |

The theme button cycles Auto, Night and Day; **Photo lights** changes the photo's lights state without changing the theme or the vehicle's real lights. To try all four combinations, toggle both controls independently. Restore Auto in **Settings → Headlight sync** when you want the existing automatic behavior back.

### Sync with the factory dimmer

1. **While parked**, keep your head unit's existing option to dim when the headlights or parking lights come on enabled. The launcher does not write brightness settings or set its own backlight level, including in the Apps screen and setup dialogs.
2. Open **Settings → Headlight sync · Factory dimmer**. With the physical lights off and the screen at its normal level, tap **Capture lights OFF**.
3. Turn on the parking lights or headlights. After the screen finishes dimming, tap **Capture lights ON & save**. Saving selects **Auto** for both **Dashboard colors** and **Lights on the car photo**. Back at the dashboard, toggle the vehicle lights off and on again to verify both light/dark palettes and unlit/lit photos. Existing calibration carries over when updating from 1.5 with the same signer.

This works if the firmware reports two repeatable values in Android's brightness setting. Values stay on the unit. It does not use the camera, read the vehicle bus, or treat any drop in brightness as a headlight event. A manual or adaptive brightness change that lands on the same level cannot be distinguished from factory dimming. Relearn after changing the head unit’s brightness settings. Tap **Restore Auto for colors and photo** in **Headlight sync** if you used the manual controls and want to resume sync.

If the brightness reading is missing or does not change, the factory backlight can still dim independently. This launcher cannot see dimming done only by the unit's hardware or stock launcher. With no learned levels, Auto follows the Android day/night theme unless a documented OEM signal is available. If the vendor supplies a signal for your firmware, enter its action and extra under **Headlight sync → Advanced: documented OEM signal**. Otherwise use the **Car Lights** switch or the manual color options. Automatic sync on the K2001N still needs this parked test; no unverified firmware signal is assumed.

### Bilingual startup announcement

- A recent Android boot or a documented ACC off → on transition enables one announcement. When the dashboard is ready, the console sets the Android **media volume to level 15** (or the maximum if lower). Then it waits **25 seconds**. A late Android boot notification can delay the countdown. Fixed-volume routes or factory amplifiers may not follow Android’s volume control.
- The recording is offline: a soft two-note chime, English, Sinhala, then the closing chime. The English recording says **“two thousand fourteen”**, and the Sinhala uses **“දෙදහස් දාහතර.”** The automatic voice is skipped if another app is in front or media playback is detected at the deadline. It isn’t deferred to the next Home press. Turning off the display or switching off ACC cancels the countdown.
- **Settings → Start and key-off cues → Preview startup announcement** plays it immediately at the current volume while parked. **Play English and Sinhala startup announcement** controls the automatic voice; the startup volume policy is independent. For a unit that sleeps instead of rebooting and has no documented ACC signal configured, enable **Treat a screen wake as startup**. This can also treat a normal screen wake after at least eight seconds off as a start; Android cannot tell whether it was the ignition.
- **Head-unit check:** While parked, lower the media volume, then reboot or do a supported ACC cycle and let the dashboard load. Verify level 15 and the delayed chime. Press Home from Radio afterward and confirm it neither sets volume again nor plays the announcement. Previewing the audio does not change the volume, reboot the unit, or use the real startup timer.

### Engine off and Android power

Use the head unit’s **own power/ACC settings** to select full shutdown rather than sleep, if the firmware offers it. A standard launcher can’t switch off Android, intercept hard power loss, or replace the bootloader graphic. Good Bye can start on the system shutdown notice or on a documented OEM ACC off signal **while the dashboard is visible and the screen still has power**. Allow about three seconds before the screen switches off if the unit supports a delay. A late broadcast or immediate loss of power can cut off the animation or sound.

In **Settings → Start and key-off cues**, only configure an ACC action and ignition-state extra if the vendor documents them (`0`/`off` or `1`/`on`). Dispatch from a separate OEM app additionally requires a configured signature-level sender permission. Leave the fields empty if the signal is unknown. The K2001N-specific ACC signal and full-shutdown setting have not been verified on hardware. The key-off preview only plays the screen and tone.

## Build and preview

Install **JDK 17**, Android SDK Platform **35**, and Android Build Tools **35.0.0**. Set `ANDROID_HOME` to the SDK location.

```sh
bash tests/run.sh
bash tools/build-apk.sh
```

The build script runs the Gradle wrapper, checks the APK signature, alignment, Android API levels and bundled assets, then writes `artifacts/Vezel-Drive-Console.apk` and its `.sha256` checksum. GitHub Actions runs the SDK-only build and saves the APK and checksum as a workflow artifact. To publish a new version, run the **Android** workflow from the desired branch with **Publish the verified APK to GitHub Releases** enabled. The version from `app/build.gradle` is used as the release tag; existing releases are not overwritten. You can also build normally with `./gradlew :app:assembleDebug` or Android Studio.

For this dependency-free launcher, `bash tools/build-apk.sh --sdk-only` can package directly using the installed Android SDK and JDK, without downloading Gradle dependencies. It uses the standard local Android development key (`~/.android/debug.keystore`), or an existing **development** key at `VEZEL_DEBUG_KEYSTORE`. Do not commit signing keys. Android requires the same signer to install an update; a differently signed build requires uninstalling the previous build, clearing its settings and trip. Install a same-signer update with `adb install -r artifacts/Vezel-Drive-Console.apk` if using ADB.

For a browser-only interactive simulation (after building, the download link appears automatically):

```sh
python3 tools/preview.py --port 3000
```

Visit `http://localhost:3000`. Click **DEMO · LIGHTS OFF/ON** (or **Settings → Headlight sync** in a narrow portrait window) to simulate the factory light switch, which changes both the photo and the dashboard palette. **Photo lights** only toggles the photo. Click the Honda badge for Welcome, or use **Settings** for simulated GPS, the bilingual startup audio, and the Good Bye preview. Open **Maps** to preview a route or step through sample turns on a local Moratuwa road network. The Apps page in the browser uses sample entries, not a list from your device. The browser has sample weather and original short audio loops. Its BT Audio shortcut explains the Android setup; it cannot pair with or open a Bluetooth app. It is **not** the Android launcher and never reads device telemetry. The APK’s dependencies and permissions are independent of the preview. The browser and Android share both photo pairs, dial faces, and badge artwork. Settings also demonstrates both speed styles and a registration label saved in the browser.

### Personal registration (optional)

All builds let you enter, edit, or hide the registration in **Settings → Dashboard appearance**, without modifying the photograph. To prefill it in a private APK build:

```sh
python3 tools/personalize_vehicle.py --province LK --plate 'ABC 0123'  # Replace with your own registration
bash tools/build-apk.sh --personal                                    # Add --sdk-only if needed
```

This creates a Git-ignored label under `private-assets/photo/` and a Git-ignored APK in `artifacts/private/`. The default build and GitHub Actions omit the label. The standard browser preview does not serve the private APK or label. Run `python3 tools/preview.py --personal --port 3000` **only** in a private environment if you intend to serve that APK by its download route.

## Artwork and type

- `shared/vehicle/{day,night}-{on,off}.jpg` contain the four original user-supplied JPEGs byte for byte. Android and the browser use the same files. With Pillow installed, `python3 tools/prepare_vehicle.py /path/to/source-folder` copies the four named inputs into their matching slots without painting, cropping, or re-encoding them.
- The selected warning voice is bundled as a short offline MP3. The original ascending and descending power tones can be regenerated with `python3 tools/make_cues.py`. Reassemble the bilingual recording and its matching chimes with `python3 tools/make_announcement.py english.wav sinhala.wav` using 24 kHz mono, 16-bit voice recordings.
- `app/src/main/res/drawable-nodpi/honda_badge.webp` is the supplied beveled gold emblem with its white background removed. Honda marks belong to Honda; this is an independent launcher.
- `python3 tools/prepare_instruments.py` (requires Pillow) regenerates the two metallic dial faces. Optionally pass `--badge /path/to/reference.png` to extract the badge from the supplied reference. Only the needle, progress arc, and live reading are drawn at runtime.
- Font license notices for Space Grotesk, Manrope, and IBM Plex Mono are included with their assets.
