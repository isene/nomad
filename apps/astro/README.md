<div align="center">

<img src="src/main/res/mipmap-xxxhdpi/ic_launcher.png" width="100" height="100">

# astro

**[Download for Android (APK)](https://github.com/isene/nomad/releases/download/apk/astro.apk)** · [how to install](https://isene.org/nomad/#get)

![version](https://img.shields.io/badge/version-0.2.0-3ddc84) ![platform](https://img.shields.io/badge/platform-Android-3ddc84) ![shell](https://img.shields.io/badge/shell-Kotlin%20%2F%20Compose-7f52ff) ![core](https://img.shields.io/badge/core-Rust%20%2F%20UniFFI-f74c00) ![license](https://img.shields.io/badge/license-Unlicense-green) ![Stay Amazing](https://img.shields.io/badge/Stay-Amazing-important)

Amateur-astronomy companion — full parity with the Fe₂O₃ [astro](https://github.com/isene/astro) TUI. Part of the [nomad](../../) mobile suite.

</div>

`com.isene.astro` · pairs with [astro](https://github.com/isene/astro)

## What it does

Everything the desktop astro panel gives you, in your pocket at the telescope.

**Sky mode**
- Ephemeris table — rise / transit / set, with up-now highlighting
- Moon phase, sun & moon times, tonight summary, visible planets
- met.no weather + per-day **observing-condition** colours (good / fair / poor)
- in-the-sky.org events, NASA APOD, and a generated starchart (Coil-loaded)
- GPS location (`LocationManager`, no Google Play Services) + manual override

**Moon mode**
- The near side as it looks on the day shown, lit for the phase
- A strip of the days around it; a tap moves to that day
- A map of the near side with the features named; two fingers zoom
- The same NASA map and IAU names as the laptop's [moon](https://github.com/isene/moon)

**Gear mode**
- Telescope / eyepiece / misc catalog with live optics maths
- Exit-pupil suitability bands; cross-mode "recommended eyepiece for tonight"
- `gear.json` is shared with desktop astro over [ferry](https://github.com/isene/ferry)
  (the desktop `~/.astro/gear.json` is a symlink into the synced folder)

Ephemeris wraps the dependency-free [orbit](https://github.com/isene/orbit)
crate; all parsing, optics, and condition logic live in the Rust core
(`core/src/astro/`). Network GETs stay in Kotlin (OkHttp) so the `.so` stays
free of TLS deps.

At start it asks once if a newer version is out, and offers "Update to x.y" when one is.

## Build

```bash
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64
export ANDROID_NDK_HOME="$HOME/.android-sdk/ndk/27.2.12479018"
./gradlew :apps:astro:assembleRelease
```

APK → `apps/astro/build/outputs/apk/release/`. Sync and sideload; grant the
location permission and pick the synced `gear.json` in Settings.

## License

[Unlicense](https://unlicense.org/) — public domain. Part of [nomad](../../) · [isene.org/nomad](https://isene.org/nomad/)
