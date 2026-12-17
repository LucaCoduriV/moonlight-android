# Moonlit

Moonlit is [Moonlight for Android](https://github.com/moonlight-stream/moonlight-android) with a new interface, made for a
TV across the room and a remote or gamepad. It is a personal fork, not an official Moonlight release: please don't report
its bugs to the Moonlight team.

![The library: box art in a row, the running game first](docs/screenshots/library.png)

| All games | Choose a PC | Settings |
| --- | --- | --- |
| ![Every game in a grid](docs/screenshots/all-games.png) | ![The PC list](docs/screenshots/pcs.png) | ![The settings](docs/screenshots/settings.png) |

The games and PCs in these pictures are made up.

* The library puts box art first: what is running, then what you played last, then the rest by name. Down opens the full grid.
* The PC list, pairing, settings and every dialog are drawn for a TV. Phones and tablets get the same look with touch layouts.
* It has its own application ID (`io.github.lucacoduriv.moonlit`), so it installs beside Moonlight and keeps its own pairing and settings.
* Streaming, decoding, input and the pairing protocol are Moonlight's, unchanged.

Like Moonlight, it is licensed under the [GPL-3.0](LICENSE.txt). The [Outfit](https://github.com/Outfitio/Outfit-Fonts) typeface is under the [SIL Open Font License](licenses/Outfit-OFL.txt).

Everything below is Moonlight's own README, and all credit for the app goes to its authors.

# Moonlight Android

[![CI](https://github.com/moonlight-stream/moonlight-android/actions/workflows/ci.yml/badge.svg)](https://github.com/moonlight-stream/moonlight-android/actions/workflows/ci.yml)
[![Translation Status](https://hosted.weblate.org/widgets/moonlight/-/moonlight-android/svg-badge.svg)](https://hosted.weblate.org/projects/moonlight/moonlight-android/)

[Moonlight for Android](https://moonlight-stream.org) is an open source client for NVIDIA GameStream and [Sunshine](https://github.com/LizardByte/Sunshine).

Moonlight for Android will allow you to stream your full collection of games from your Windows PC to your Android device,
whether in your own home or over the internet.

Moonlight also has a [PC client](https://github.com/moonlight-stream/moonlight-qt) and [iOS/tvOS client](https://github.com/moonlight-stream/moonlight-ios).

You can follow development on our [Discord server](https://moonlight-stream.org/discord) and help translate Moonlight into your language on [Weblate](https://hosted.weblate.org/projects/moonlight/moonlight-android/).

## Downloads
* [Google Play Store](https://play.google.com/store/apps/details?id=com.limelight)
* [Amazon App Store](https://www.amazon.com/gp/product/B00JK4MFN2)
* [F-Droid](https://f-droid.org/packages/com.limelight)
* [APK](https://github.com/moonlight-stream/moonlight-android/releases)

## Building
* Install Android Studio and the Android NDK
* Run ‘git submodule update --init --recursive’ from within moonlight-android/
* In moonlight-android/, create a file called ‘local.properties’. Add an ‘ndk.dir=’ property to the local.properties file and set it equal to your NDK directory.
* Build the APK using Android Studio or gradle (prebuilt native dependencies are downloaded automatically by Gradle during the build)

## Authors

* [Cameron Gutman](https://github.com/cgutman)  
* [Diego Waxemberg](https://github.com/dwaxemberg)  
* [Aaron Neyer](https://github.com/Aaronneyer)  
* [Andrew Hennessy](https://github.com/yetanothername)

Moonlight is the work of students at [Case Western](http://case.edu) and was
started as a project at [MHacks](http://mhacks.org).
