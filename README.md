# Tizen Archive Manager

[![check](https://github.com/tizenarchivemanager-art/Tizen-Archive-Manager/actions/workflows/check.yml/badge.svg)](https://github.com/tizenarchivemanager-art/Tizen-Archive-Manager/actions/workflows/check.yml)

Android app of the [Tizen Archive](https://tizen-archive.com) project (named Tizen Companion Installer up to 0.3.0)
that installs Tizen watch packages (`.wgt`, `.tpk`) on a Samsung Galaxy Watch or Gear watch, without a computer. Compatibility is predicted from the package certificate chain; it is not a guarantee that a watch will accept a package. It has two ways of sending, chosen with a switch at the top of the screen:

- **Galaxy Wearable** (no developer mode needed). For every package the app builds a tiny code-free companion APK that
  carries the package in `assets/`, signs it with a key kept in the Android Keystore and asks Android to install it.
  Samsung's Gear Plugin notices the companion and sends the package to the watch over Bluetooth. In testing, the Gear S Plugin required permission to install unknown apps.
- **Wi-Fi** (faster, shows the real result). The phone talks `sdb` to the watch over your Wi-Fi network and installs the
  package with the watch's own package manager (`pkgcmd -w`, the mode that accepts store-signed packages). It needs
  Debugging turned on in the watch's developer options.


Both ways install only what the watch's own package manager accepts (a valid store signature is still required): the app never modifies a package or its signatures.

## Features

- Two ways of sending (see above). The switch, a one-line status ("Ready · [watch address]", "Setup needed") and the setup
  behind it (a bottom sheet) sit above the tabs; the header slides away when you scroll.
- Pick a folder, search, select packages and install them in one queue.
- Handles the "Install on the watch" link of the [Tizen Archive](https://tizen-archive.com) catalog
  (`tizen-archive://install?package=<id>[&version=<v>]`): the package is looked up, downloaded and verified (SHA-256 and
  size) before it is installed. The catalog address is fixed in the app; a link can never change it.
- Open a downloaded `.wgt`/`.tpk` from a file manager ("Open with") or share it to the app.
- Package names, versions and icons are shown in the list; packages already sent are skipped.
- A package the watch is expected to refuse (no distributor signature, a forged or untrusted certificate, an expired or
  device-bound developer certificate) is marked in the list before you send it. This is a prediction from the
  certificate chain (known Samsung CAs), not a full signature check, and it never blocks sending.
- The "On the watch" tab lists what this phone sent to the watch (read from the helper apps themselves, so the list
  survives app updates), sends a package again, checks the catalog for newer versions and updates them, and removes helper
  apps.
- Wi-Fi way: **Find the watch** looks for it in your Wi-Fi network (no other app is needed to learn its IP address), or type
  the address by hand. The first time, the watch asks you to allow this phone. The queue shows sending and installation
  progress and the exact answer of the watch if it refuses a package (for example `Check certificate error -12`).
  A version the watch already has, or a newer one, is skipped (an option installs it again). The "On the watch" tab then shows the
  packages added to the watch with their icons, with search and a filter for watch faces and apps; built-in packages show on
  request. It removes what was added, and on request compares the list with the catalog: it finds updates and installs them, and
  says which packages a reset would lose.
- Wi-Fi way: **Save packages from Galaxy Store** keeps a copy of what you install on the watch with Galaxy Wearable
  (from Galaxy Store, which still serves apps you bought before, or from a companion app). While it is on, the app looks
  every 1.5 s at the directory where the watch keeps a delivered package until its installer is done with it, copies
  each complete package and saves it in the chosen folder as `<id>-<version>.<tpk|wgt>`, with the original store
  signature, so you can reinstall it later or keep a backup of your purchases. It only reads files on the watch.
- Galaxy Wearable way: a card tells what is missing (Galaxy Wearable, Gear Plugin, the install permission); the screen stays on while a queue
  runs and a notification reports its end. While a queue runs a foreground service keeps the app alive when you switch
  away, with a progress notification (and Cancel); when the app is in the background, Android's install confirmation
  arrives as a notification you tap, because Android does not let a background app open windows.
- The setup sheet checks GitHub Releases for a new version of this app when you tap the button and, after you confirm,
  downloads it, verifies its checksum and hands it to Android. The button is hidden when an F-Droid client installed the app.
- No ads, analytics or trackers. The internet is used only for the catalog link above, for the update checks you start
  and, for the app's own update, for GitHub. The Wi-Fi way connects only to the watch in your local network (a private address you type or find with
  the button, port 26101) and never to anything else.
- English interface; Android uses available system-language translations and falls back to English.

## Screenshots

| Connection setup | Wi-Fi installation | Packages on the watch |
|---|---|---|
| ![Connection setup](fastlane/metadata/android/en-US/images/connection-setup.png) | ![Wi-Fi installation](fastlane/metadata/android/en-US/images/install-wifi.png) | ![Packages on the watch](fastlane/metadata/android/en-US/images/on-watch-packages.png) |

## Requirements

- Android 8.0 or newer.
- A package the watch accepts: a `.tpk` has to be signed with a certificate the watch trusts. The app only predicts this
  from the certificate chain; when the watch refuses a package, the Wi-Fi way shows its answer and the Galaxy Wearable
  way shows an error in Galaxy Wearable.

Galaxy Wearable way:

- Galaxy Wearable with Samsung's Gear Plugin and a watch connected over Bluetooth.
- Permission to install apps from this app (Android asks once).

Wi-Fi way:

- Debugging on in the watch's developer options, and the watch on the same Wi-Fi network as the phone (not a guest
  network that isolates devices). To turn it on: Settings → About watch → Software, tap the software version five
  times, then Developer options → Debugging. Keep the watch's screen on while you connect: its Wi-Fi sleeps.
- On Android 17 the permission to use the local network (Android asks when you search or send).
- Tested on a Samsung Gear S3 Frontier (SM-R760, Tizen 4.0.0.7, firmware R760XXU2FUD1) over Wi-Fi. With the same verified Dado 1.0.0 WGT, the mount install path returned `Image error -24`; the standard install path returned `Side loading error -27`. Official Tizen Studio `sdb install` transferred the exact same file successfully but reproduced `-27` when the watch package manager processed it. Galaxy Wearable installed the same package successfully. The difference between the two installation contexts is unresolved; Wi-Fi installation is therefore experimental and not guaranteed.
- No other `sdb` tool connected to the watch at the same moment (the watch serves one host at a time), and no VPN
  running on the phone (it can capture the traffic to the watch).
- A separate test used a Galaxy Watch (SM-R800, Tizen 5.5) with Android 17; its transfer path was not recorded, so this is not counted as Wi-Fi/SDB evidence.

## Install

No APK release has been published in this fork yet. Do not use the upstream project's release APK as a release of this fork.

When a fork release is published, its release page must provide the APK, its SHA-256 checksum and the signing-certificate fingerprint verified from that APK with `apksigner verify --print-certs`. The fork must use a signing key it controls; the upstream project's signing fingerprint is not evidence of the fork's signing identity.

F-Droid: planned. F-Droid only takes apps that have been developed for at least three months, so the submission is
postponed to early 2027; see [docs/RELEASING.md](docs/RELEASING.md).

## Good to know

Wi-Fi way:

- The watch asks once to allow the phone ("Allow debugging"). The phone's key lives in the Android Keystore and never
  leaves the device; the watch keeps it in its list of allowed computers, which the app cannot clear.
- The address of the watch can change (the router hands out addresses); if the watch is not found at the saved address,
  press **Find the watch** again.
- Removing a package from the "On the watch" tab also deletes its data on the watch.
- Not tested: a watch connected to the phone's own hotspot. "Find the watch" may not see it there (the search uses the
  phone's Wi-Fi network); type the watch's address by hand.
- Saving packages from Galaxy Store holds the connection to the watch, so the list of the watch's packages is not
  available meanwhile, and sending over Wi-Fi or removing a package stops it first. A small package stays on the watch
  for a few seconds only: keep the watch's screen on. The folder must be writable; a folder chosen before version 0.3.0
  has to be chosen again. Saving runs as a foreground service, which Android 15 and newer limit to a few hours a day.
- Not supported: `sdb` over Bluetooth. The watches' sdb daemon closes such connections at once (checked on SM-R800), so
  the app uses Wi-Fi.

Galaxy Wearable way:

- Android asks you to confirm the installation of every companion.
- Gear Plugin handles one package at a time and silently drops deliveries that arrive while it is busy, so the app
  waits between installations (15 seconds plus a time that grows with the package size; a large package can take
  minutes over Bluetooth).
- The app cannot see whether the watch accepted the package; it only knows that the companion is installed on the
  phone.
- The "On the watch" tab lists the companions on the phone (they carry the name and version of the Tizen package) and can
  remove them. Removing a companion asks Gear Plugin to remove the app from the watch too, but Gear Plugin does not
  always do it; check the app list in Galaxy Wearable (the app offers to open it).

## How it is built

- `core` (JVM, no Android API): binary `AndroidManifest.xml` writer, companion APK writer, Tizen package reader,
  naming, signing with `apksig`, delivery pacing, catalog client, and an `sdb` host (`sdb` package: packets, RSA
  authorization, the `shell` and `sync` services, `pkgcmd` output parsing, the installer, the scanner that finds watches)
  and the capture of deliveries (`capture` package).
- `app`: Compose UI, Storage Access Framework folder scan, Android Keystore signing key, `PackageInstaller` queue, and
  the Wi-Fi way (`wifi` package: Keystore host key, network binding that avoids VPNs, settings and history).

## Build

```
make check
```

Needs JDK 17 or newer to run Gradle (CI uses JDK 21; the Makefile defaults to `~/.local/share/jdks/temurin-21`; application bytecode targets JVM 17) and the Android SDK (`local.properties` with `sdk.dir`, Android platform 37 and build-tools 37.0.0). Set `AAPT2=<path to aapt2>`
to additionally cross-check the generated manifest against Google's `aapt2`.

`make reproducible` builds the unsigned release APK twice from clean clones of `HEAD` and compares them.

For a catalog on your machine build with `./gradlew :app:assembleDebug -PcatalogUrl=http://<host>:8080` (debug builds
allow plain HTTP).

To write a signed sample companion for manual installation:

```
S4_OUT_DIR=/tmp/out S4_PACKAGE=/path/app.wgt ./gradlew :core:test --tests '*DeviceSamplesTest*'
```

## Testing

`make check` runs the static UI localization guard, unit tests and Robolectric tests; the Gradle checks run without a phone or emulator:

- `core`: JUnit 5 unit tests (binary manifest writer, APK layout and signing, package reader, catalog client,
  link parser, pacing) plus fuzz-style robustness tests. The `sdb` client is tested against `FakeSdbd`, a small sdbd on
  loopback written from the protocol (authorization with key confirmation, busy and resetting watches, `shell` and
  `sync`, stale packets), and the scanner against it and against stand-in services.
- `app`: Robolectric tests. `MainViewModelTest` drives the real `MainViewModel` on fakes (`Dependencies`: installer,
  catalog, folder, clock), including the pacing between operations; `MainContentTest` renders the screen with
  Compose test APIs against a recording `MainActions` (the way-of-sending header, the setup sheet, the Wi-Fi rows and
  tabs included), in English.

GitHub Actions (`.github/workflows/check.yml`) runs the static UI localization guard and `./gradlew check` with an empty Gradle cache on every push and pull request, runs Android instrumentation tests on API 26 and API 35 emulators, and checks that unsigned release builds are reproducible.

Debug builds use the application id suffix `.debug`, so they can be installed next to a release build without touching
it. To run instrumented tests (`app/src/androidTest`, including Keystore and scale) locally, connect an emulator or device
and run `./gradlew :app:connectedDebugAndroidTest`.

Releases: [docs/RELEASING.md](docs/RELEASING.md).


## License

Apache License 2.0, see [LICENSE](LICENSE) and [NOTICE](NOTICE).
