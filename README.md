# Rounder

One Android app for streaming services. It starts with Netflix, YouTube, JioHotstar, Stremio, ZEE5, Prime Video and Spotify, and you can add about 35 more. Each service runs full screen, without browser bars. A sidebar on the left edge switches between them and hides itself.

## Using it

- Tap the small line on the left edge, or swipe right from it, to open the sidebar.
- Tap a logo to switch. Services you have already opened are where you left them.
- Tap **+** in the sidebar to add or remove services, and the button below it for settings: memory use, text size, app lock and more.
- When something is playing, its cover is at the top of the sidebar. Tap it for full controls and a sleep timer. Music also has controls on the lock screen.
- Services you haven't used for a while are put to sleep to save memory, and reopen on the same page.
- Hold a logo for Reload, Go to start page and Desktop site.
- Switching away pauses video. Music services keep playing.
- Phones get phone layouts and tablets get full sites. Desktop site overrides that for one service.

You need your own account for each service. Rounder shows the services' real websites and stores no passwords itself.

## Installing

Each push builds the app on GitHub: open the latest run under **Actions**, download the `rounder-apk` file and install `app-arm64-v8a-release.apk` (almost every phone from the last several years). Older 32-bit phones need `app-armeabi-v7a-release.apk`.

## Building

You need JDK 17 or newer and the Android SDK.

```
./gradlew :app:assembleRelease        # APKs in app/build/outputs/apk/release
./gradlew :app:testDebugUnitTest      # tests; screenshots in app/build/screens
```

The services are listed in `StreamApp.kt`. Sites run in GeckoView, the engine behind Firefox. `assets/no-app-prompts` is the small add-on that hides "get the app" prompts and website footers. The *Check sites* workflow lists what it hides on every service.

`app/debug.keystore` is a public test key. Sign with your own key before giving the app to other people.
