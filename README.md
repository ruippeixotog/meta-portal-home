# Meta Portal Home

**This is an unofficial project. It is not affiliated with, endorsed by or supported by Meta.**

A home screen and widget dashboard for the Facebook (Meta) Portal. It brings together Home Assistant, Google Calendar, the weather and stock prices, and its background follows the sun through the day. An optional voice assistant answers to "Hey Portal". The layout is a YAML file, and the widgets are native.

![The dashboard with the Miramar background at sunset](docs/images/miramar-sunset.jpg)

- **Home Assistant:** lights, switches, sensors, thermostats, media players, vacuums, scenes and scripts
- **Weather:** now, by the hour and by the day, from Open-Meteo, with no account
- **Google Calendar:** today, the next seven days, or a week in columns
- **Stocks:** prices and charts, with no account
- **Directions in London:** how to get to work, or to an event in the calendar, from Transport for London, with no account
- **Octopus Energy:** half-hourly electricity prices, and answers about what you use and spend
- **Spotify:** what is playing, on any speaker Spotify lists
- **YouTube:** search for a video and play it on a TV with Google Cast, through Home Assistant
- **Backgrounds:** Miramar and London, drawn for every part of the day, or a plain one
- **Home screen:** the dashboard can take the place of the Portal's own, with a switch in its settings
- **Sleep and wake:** a clock takes over after a while, and gives way to the dashboard when somebody comes near, if you turn it on
- **Signing in** happens on the device, and the layout reloads without a rebuild

## Quick start

You need JDK 17 or later, the Android SDK (platform 35 and build tools 35), and a Portal with ADB turned on. Name the SDK's folder in `local.properties` (`sdk.dir=…`), then:

```sh
./gradlew :app:assembleRelease
adb install -r app/build/outputs/apk/release/app-release.apk
adb shell am start -n net.ruippeixotog.metaportalhome/.MainActivity
```

The app starts with sample data. The **[user guide](docs/guide.md)** covers writing your own layout, connecting Home Assistant and Google Calendar, and creating a background.

## Project structure

| Folder | What it holds |
| --- | --- |
| `core/` | The YAML format and its checks, sign-in, the data sources, the voice assistant's conversations, and how near people are. Plain Kotlin, without Android |
| `app/` | The Portal app, in Jetpack Compose |
| `config/` | The sample layout, packaged with the app |
| `docs/` | The user guide, and the [design guide](docs/design.md) for widgets |
| `private/` | Your own layouts. Ignored by Git |

```sh
./gradlew :core:test    # run the tests
./gradlew ktfmtFormat   # format the code; ktfmtCheck only checks it
```

## Other devices

`core/` turns YAML into a `DashboardConfig` and knows nothing about drawing. The Portal app draws that at run time. An ESP32 would need a generator that turns the same `DashboardConfig` into an ESPHome configuration, with simpler widgets. That does not exist yet.

## Licence

[MIT](LICENSE). The typeface is [Figtree](https://github.com/erikdkennedy/figtree), under the SIL Open Font License, included in `app/src/main/assets/figtree-OFL.txt`. The wake phrase is recognised with [Vosk](https://alphacephei.com/vosk/) and its small English model, under the Apache License 2.0. The build downloads both.
