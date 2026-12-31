# nomad — Fe₂O₃ on the phone

![Kotlin](https://img.shields.io/badge/shell-Kotlin%20%2F%20Compose-7f52ff) ![Rust](https://img.shields.io/badge/core-Rust%20%2F%20UniFFI-f74c00) ![Platform](https://img.shields.io/badge/platform-Android-3ddc84) ![License](https://img.shields.io/badge/license-Unlicense-green) ![Stay Amazing](https://img.shields.io/badge/Stay-Amazing-important)

The mobile half of the [Fe₂O₃ suite](https://github.com/isene/fe2o3). Each app
carries one Fe₂O₃ workflow off the laptop and onto an Android phone, sharing a
single Rust core and syncing data over [ferry](https://github.com/isene/ferry) — no
Google account, no cloud middleman.

**Landing page:** [isene.org/nomad](https://isene.org/nomad/)

**Download:** every app as an APK, with three steps to install it, at
[isene.org/nomad/#get](https://isene.org/nomad/#get).

One Cargo workspace and one Gradle multi-project in a single monorepo. The
interesting code lives in **Rust** (`core/`, crate `fe2o3-mobile-core`),
exposed to **Kotlin** through [UniFFI](https://mozilla.github.io/uniffi-rs/);
each app is a thin Compose shell. Anything CPU-bound, data-heavy, or shared
between apps belongs in the core, so the phone and the desktop tools compute
identically.

The apps are released for inspiration: clone the repo, fire up Claude Code,
and prompt the changes that fit *your* phone.

## The apps

| | App | Role | Pairs with |
|---|---|---|---|
| <img src="apps/gluon/src/main/res/mipmap-xxxhdpi/ic_launcher.png" width="40"> | [**gluon**](apps/gluon/) | Mail, calendar and tasks in one app, as on the laptop: a Home tab with the unread mail, the coming week and the tasks; Gmail search; three home-screen widgets | [gluon](https://github.com/isene/gluon), [kastrup](https://github.com/isene/kastrup), [tock](https://github.com/isene/tock), [scribe](https://github.com/isene/scribe) |
| <img src="apps/hyperlist/src/main/res/mipmap-xxxhdpi/ic_launcher.png" width="40"> | [**hyperlist**](apps/hyperlist/) | General [HyperList](https://isene.org/hyperlist/) editor — full syntax highlighting, fold, drag-reorder across depth, auto-renumber | [scribe](https://github.com/isene/scribe) |
| <img src="apps/relay/src/main/res/mipmap-xxxhdpi/ic_launcher.png" width="40"> | [**relay**](apps/relay/) | Notification gateway: relays WhatsApp / Messenger / Instagram / SMS / Discord (and photos) to kastrup and fires replies — replaces the laptop's Marionette bridge | [kastrup](https://github.com/isene/kastrup) |
| <img src="apps/astro/src/main/res/mipmap-xxxhdpi/ic_launcher.png" width="40"> | [**astro**](apps/astro/) | Amateur-astronomy companion: ephemeris, met.no weather + observing conditions, in-the-sky events, APOD, starchart, the Moon lit for the day with a named map, and a telescope/eyepiece gear catalog | [astro](https://github.com/isene/astro), [moon](https://github.com/isene/moon) |
| <img src="apps/orrery/src/main/res/mipmap-xxxhdpi/ic_launcher.png" width="40"> | [**orrery**](apps/orrery/) | Astronomy clock: a 24-hour dial with the sky's colour and twilights, sun and Moon rise and set, the weather hour by hour, each planet's path, a zodiac ring and the Moon lit for its phase; below it, tonight's dark hours and the planets | [astro](https://github.com/isene/astro) |
| <img src="apps/watchit/src/main/res/mipmap-xxxhdpi/ic_launcher.png" width="40"> | [**watchit**](apps/watchit/) | TMDB movie / series browser — top-rated & popular lists, wish/dump lists, posters, full detail, search-to-add | [watchit](https://github.com/isene/watchit) |
| <img src="apps/amardice/src/main/res/mipmap-xxxhdpi/ic_launcher.png" width="40"> | [**amardice**](apps/amardice/) | Amar RPG O6 dice roller: D6, skill, combat (crit/fumble tables), and fear rolls | [amar](https://github.com/isene/amar) |
| <img src="apps/rpnx/src/main/res/mipmap-xxxhdpi/ic_launcher.png" width="40"> | [**rpnx**](apps/rpnx/) | Pocket HP-41 RPN scientific calculator — full stack/registers/modes, multi-shift keypad, and a FOCAL program runner | [rpnx](https://github.com/isene/rpnx) |
| <img src="apps/vox/src/main/res/mipmap-xxxhdpi/ic_launcher.png" width="40"> | [**vox**](apps/vox/) | Voice quick-capture: records on launch, Whisper-transcribes, files the text to your `todo.hl` Inbox or a notes file — say a time ("remind me tomorrow at 12 08 to …") and it files a stamped, alarmed item | laptop VTT |
| <img src="apps/scribe/src/main/res/mipmap-xxxhdpi/ic_launcher.png" width="40"> | [**scribe**](apps/scribe/) | Notes with tags and pictures, as plain Markdown files in a folder you share with your laptop: a list or cards, search, `#tags`, photos from the camera or gallery, and an import from Google Keep | [scribe](https://github.com/isene/scribe) |
| <img src="apps/ref/src/main/res/mipmap-xxxhdpi/ic_launcher.png" width="40"> | [**ref**](apps/ref/) | Offline searchable reference reader — glossaries, books, and writings as JSON collections (bundled + synced) | — |
| <img src="apps/gazette/src/main/res/mipmap-xxxhdpi/ic_launcher.png" width="40"> | [**gazette**](apps/gazette/) | Reader for your personal daily news digest — browse the last 7 daily issues (and the typeset PDF) synced into `~/.news`, open source links | [gazette](https://github.com/isene/gazette) |
| <img src="apps/books/src/main/res/mipmap-xxxhdpi/ic_launcher.png" width="40"> | [**books**](apps/books/) | The library on your phone: read the books you grabbed and had written on the laptop, grouped by shelf, with inline figures and spoken tracks (only finished books appear) | [library](https://github.com/isene/library) |
| <img src="apps/onepage/src/main/res/mipmap-xxxhdpi/ic_launcher.png" width="40"> | [**onepage**](apps/onepage/) | Minimal home-screen launcher: one screen, widgets placed freely, your apps in a panel on a swipe up (switched off while a bank app runs), folders three to six icons wide, widgets in a second column on its side, uninstall an app from the panel or the app list, zero idle cost | — |
| <img src="apps/gaze/src/main/res/mipmap-xxxhdpi/ic_launcher.png" width="40"> | [**gaze**](apps/gaze/) | Web browser around Android's WebView: tabs sent to and from the laptop, the laptop's encrypted passwords and bookmarks, ad blocking, dark pages, and Claude to ask about the page | [gaze](https://github.com/isene/gaze) |
| <img src="apps/fresh/src/main/res/mipmap-xxxhdpi/ic_launcher.png" width="40"> | [**fresh**](apps/fresh/) | Every installed app, newest first: tap opens one, long-press for app info or uninstall | — |
| <img src="apps/pointer/src/main/res/mipmap-xxxhdpi/ic_launcher.png" width="40"> | [**pointer**](apps/pointer/) | File manager: tag items, walk to another folder, copy or move them there; a trash, undo for every step, tabs, archives that open as folders, search inside files, marked folders that other apps can save into, and no network permission | [pointer](https://github.com/isene/pointer) |
| <img src="apps/prism/src/main/res/mipmap-xxxhdpi/ic_launcher.png" width="40"> | [**prism**](apps/prism/) | Colour picker: a foreground and a background, R/G/B and H/S/V sliders, hex, sample text and the WCAG contrast of the pair, copy in four formats | [prism](https://github.com/isene/prism) |
| <img src="apps/science/src/main/res/mipmap-xxxhdpi/ic_launcher.png" width="40"> | [**science**](apps/science/) | Six subjects as tabs: the periodic table, 3,386 isotopes, the Standard Model, 461 stars on the HR diagram, 6,309 exoplanets, and 37 steps from the quantum foam to the universe | [elements](https://github.com/isene/elements), [isotopes](https://github.com/isene/isotopes), [particles](https://github.com/isene/particles), [stars](https://github.com/isene/stars), [exoplanets](https://github.com/isene/exoplanets), [universe](https://github.com/isene/universe) |
| <img src="apps/fleet/src/main/res/mipmap-xxxhdpi/ic_launcher.png" width="40"> | [**fleet**](apps/fleet/) | A buzz when a Claude Code session on the laptop finishes: work given an ETA, or every finished turn | [fleet](https://github.com/isene/fleet) |
| <img src="apps/ferry/src/main/res/mipmap-xxxhdpi/ic_launcher.png" width="40"> | [**ferry**](apps/ferry/) | Folder sync through one relay you run: files sealed on the phone, folders added on the laptop join by themselves, and a trash for every delete | [ferry](https://github.com/isene/ferry) |
| <img src="apps/vault/src/main/res/mipmap-xxxhdpi/ic_launcher.png" width="40"> | [**vault**](apps/vault/) | Passwords from the laptop's encrypted file: type to find one, a tap copies its password for 30 seconds, tags as tabs, change or add entries; no network permission | [vault](https://github.com/isene/vault) |
| <img src="apps/zone/src/main/res/mipmap-xxxhdpi/ic_launcher.png" width="40"> | [**zone**](apps/zone/) | Six mental training drills for athletes and gamers, X0 to X5, each in its own colour. A soft bell ends the timed ones; a log keeps how each went. No network | — |

Each ships as its own signed APK with its own launcher icon. The newest
build of each is one tap away on the
[landing page](https://isene.org/nomad/#get); `tools/publish <app>` puts
it there.

The apps that already use the network offer their own update: astro, fleet,
gaze, gluon, orrery, science, vox and watchit. At start each reads one small
list, `versions.json`, that `tools/publish` keeps in the same release. When
it names a newer version, the app shows "Update to x.y". A tap downloads it
and hands it to Android's installer.

## Architecture

```
nomad/
├── core/                       fe2o3-mobile-core (Rust, UniFFI)
│   ├── src/hyperlist*.rs        HyperList model, parser, highlighter
│   ├── src/astro/               ephemeris (orbit), weather, events, gear, images
│   ├── src/watchit/             TMDB models, parsers, filter/sort
│   ├── src/amardice.rs          O6 engine + crit/fumble/fear tables
│   ├── src/mail.rs              mail records + read state (fe2o3-mail)
│   ├── src/pointer.rs           file manager: list, search, copy, move, trash, undo, archives
│   └── src/xrpn/                RPN stack engine, formatter, FOCAL interpreter
├── apps/<name>/                 Kotlin/Compose shells (one Gradle module each)
├── update/                      "Update to x.y": the one helper the apps share
├── tools/publish                build an APK and put it on the landing page
├── tools/logo                   launcher icon from an app's logo.svg
├── Cargo.toml                   workspace root
├── settings.gradle.kts          Gradle multi-project root
└── gradle/libs.versions.toml    shared Android/Kotlin version catalog
```

- **Rust core + UniFFI** for all logic. Never hand-rolled JNI.
- **Compose** for screens, **Glance** for widgets, **WorkManager** for
  background work (respecting Doze and App Standby).
- **No business logic in Kotlin** that could live in the core.

Design hierarchy, build quirks, and per-app notes live in
[`CLAUDE.md`](./CLAUDE.md).

## Build

```bash
# Rust core — host tests (no emulator needed)
PATH="/usr/bin:$PATH" cargo test -p fe2o3-mobile-core

# An app's signed release APK
export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64
export ANDROID_NDK_HOME="$HOME/.android-sdk/ndk/27.2.12479018"
./gradlew :apps:<name>:assembleRelease
```

cargo-ndk cross-compiles the core to all four Android ABIs; uniffi-bindgen
generates the Kotlin bindings at build time. The APK lands in
`apps/<name>/build/outputs/apk/release/`.

## Sync to phone

Build the signed APK, drop it (and any shared data files) into a
ferry-shared folder, and sideload on the phone. Per-app data —
`~/.tasks/todo.hl`, `~/.astro/gear.json`, the relay gateway dir,
`.xrpn` programs — rides the same ferry channel, so the phone and the
desktop Fe₂O₃ tools share one source of truth.

## License

[Unlicense](https://unlicense.org/) — public domain. Borrow or steal whatever
you want.

— [Geir Isene](https://isene.com)
