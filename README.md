# Ambient

An Android app that mixes ambient sounds and keeps them playing in the background, made for falling asleep to. It is a port of the [Ambient Sounds plugin](https://github.com/hthienloc/dms-plugins/tree/main/ambientSound) for DankMaterialShell.

<img src="docs/mixer.png" width="260" alt="Sound mixer"> <img src="docs/sleep-timer.png" width="260" alt="Sleep timer">

## Features

- 24 built-in sounds, each with its own volume, plus your own audio files
- Presets: save, rename, overwrite, delete, import and export
- Sleep timer from 15 minutes to 8 hours, with an optional fade-out
- Background playback with media controls in the notification
- Quick Settings tile that toggles a preset
- Material 3, with dynamic colour on Android 12 and later

Requires Android 8.0 or later. Some phones stop background apps overnight; allow unrestricted battery use under Settings > Battery optimization in the app.

## Presets

Preset files are JSON. The app can also import a DMS `plugin_settings.json` directly. The presets loaded on first launch are in `app/src/main/assets/default_presets.json`.

## Build

Needs JDK 17 and the Android SDK (platform 35). Set `sdk.dir` in `local.properties`, or set `ANDROID_HOME`.

```bash
./gradlew assembleDebug
```

A signed release build (`./gradlew assembleRelease`) also needs a `keystore.properties` file in the project root with `storeFile`, `storePassword`, `keyAlias` and `keyPassword`.

## Credits

See [CREDITS.md](CREDITS.md) for the authors and licences of the sounds.
