<p align="center">
  <img src="JMReader/Assets.xcassets/AppIcon.appiconset/icon-1024.png" width="120" alt="JM Reader icon">
</p>

<h1 align="center">JM Reader</h1>

<p align="center">A clean, ad-free third-party reader for JMComic<br>Native on iOS and Android, plus a no-install web version</p>

<p align="center"><a href="README.md">简体中文</a> | <strong>English</strong></p>

> Unofficial client, not affiliated with JMComic. For study and personal use only. A JMComic account is required (register on the official site first); favourites and history sync with your account.

This fork tracks upstream v2.33 (`83af750`). Android source version **2.33-glass.2** (versionCode **31**) keeps day/night themes, the QmDeve glass navigation bar, the six-mode native reader based on Venera interactions, local reading progress and browsing history, on-demand comments and keyword blocking. Download the tested APK from [v2.33-glass.2](https://github.com/847832669/jmcomic-app/releases/tag/v2.33-glass.2). See [Android merge notes](android/UPSTREAM_SYNC.md).

Version `2.33-glass.2` automatically switches API hosts when a chapter response contains no usable images. All 46 JVM tests pass; online images, chapter switching and reading progress were verified on a physical device.

## Why use it

- **Zero ads**: no splash screens, banners or pop-ups — open it and read
- **Truly native**: Swift on iOS and Kotlin on Android, each implemented natively, no web wrappers
- **Cloud sync**: favourites and reading history follow your account across devices
- **Web version, no install**: install a configuration profile and read — on iOS it works without signing

## Features

- Home recommendations, Guess You Like, category browsing, search (type / sort filters, direct JM ID lookup)
- Android comic reader: six gallery/continuous directions, zoom, tap to immerse, end-of-chapter navigation, automatic image descrambling and preloading
- My Bookshelf: import local comics and novels (Android: CBZ / ZIP / PDF / EPUB / TXT; iOS also supports RAR), local reading + recent reading
- Novel reader: scroll / page-turn modes, EPUB illustrations placed in their original positions, live page count
- Sign-in, daily check-in, cloud favourites (multiple folders), reading history, reading stats
- Offline downloads
- Tag and author blocking, filtered automatically in lists
- API routes update automatically, with speed test and manual switching

## Download & install

Published fork builds are on [Releases](https://github.com/847832669/jmcomic-app/releases). The current local source has additional changes; check each release's notes. Upstream iOS builds are available from [upstream Releases](https://github.com/denia-dev/jmcomic-app/releases/latest):

| Platform | File | How to install |
| --- | --- | --- |
| iOS | `JMReader-unsigned.ipa` | Self-sign with a tool like LCSign (iOS 16+) |
| iOS (no signing) | `JMReader.mobileconfig` | Install the profile, then open the web version from the home-screen icon |
| Android | `JMReader-Android-….apk` | Install directly (Android 8.0+) |

Or open the web version right in your browser: https://my-modules.peimingliang8.workers.dev/jm/index.html

## Version history

See [CHANGELOG.md](CHANGELOG.md).
