# Rounder

One Android app for Netflix, YouTube, JioHotstar, Stremio, ZEE5, Prime Video and Spotify. Each service runs full screen, without browser bars. A sidebar on the left edge switches between them and hides itself.

## Using it

- Tap the small line on the left edge, or swipe right from it, to open the sidebar.
- Tap a logo to switch. Services you have already opened are where you left them.
- Hold a logo for Reload, Go to start page and Desktop site.
- Switching away pauses video. Spotify keeps playing.

You need your own account for each service. Rounder shows the services' real websites and stores no passwords itself.

## Installing

Each push builds the app on GitHub: open the latest run under **Actions**, download the `rounder-apk` file and install `app-arm64-v8a-debug.apk` (almost every phone from the last several years). Older 32-bit phones need `app-armeabi-v7a-debug.apk`.

## Building

You need JDK 17 or newer and the Android SDK.

```
./gradlew :app:assembleDebug          # APKs in app/build/outputs/apk/debug
./gradlew :app:testDebugUnitTest      # tests; screenshots in app/build/screens
```

The services are listed in `StreamApp.kt`. Sites run in GeckoView, the engine behind Firefox.

`app/debug.keystore` is a public test key. Sign with your own key before giving the app to other people.
