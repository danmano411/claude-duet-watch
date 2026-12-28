# Building, testing and releasing

`shared` holds the protocol and the parsers, `mobile` the phone app, `wear` the watch app with its tile and complications, and `face` a watch face made only of resources. `scores` is a small phone app that reads two health scores; it is built only when Samsung's kit is in `scores/libs`, and is never in a release (see [Your scores](setup.md#your-scores)). The two apps talk over the Wearable Data Layer.

## Build

You need JDK 17 (JDK 26 fails) and the Android SDK, set with `ANDROID_HOME` or `sdk.dir` in `local.properties`.

```bash
export JAVA_HOME="C:/path/to/jdk-17"
./gradlew test assembleDebug
```

The APKs are `mobile/build/outputs/apk/debug/mobile-debug.apk` and `wear/build/outputs/apk/debug/wear-debug.apk`. `assembleRelease` makes the small builds without the test tools below.

Your builds are signed with your own `~/.android/debug.keystore`. Both apps need the same key to see each other, and builds with another key will not install over them, so keep a copy of that file.

## Release

1. Set `appVersion` in `gradle.properties` (three numbers, each below 100) and merge.
2. Push a tag `vX.Y.Z`. The Release workflow builds both apps and the watch face, signs them with the project's key and attaches them to a draft release.
3. Publish the draft. Installed apps update from it; the watch face does not.

## Test without Duet

The debug phone app has a fake Duet that answers 1.5 seconds after you reply. Install it, turn on notification access, then run the rest in bash:

```bash
adb -d install -r -g mobile/build/outputs/apk/debug/mobile-debug.apk

FAKE="-n app.duetwatch/app.duetwatch.mobile.FakeDuetReceiver"
adb -d shell am broadcast $FAKE -a app.duetwatch.SELECT_FAKE
adb -d shell am broadcast $FAKE -a app.duetwatch.FAKE_DUET --es text "'Hello from the fake Duet'"
adb -d shell am broadcast $FAKE -a app.duetwatch.FAKE_SEND --es text "'hi'"
```

These choose the fake, post a message from it, and send one as if from the watch. Keep both pairs of quotes. Pick the real Duet in the phone app when you are done.

The debug watch app can show any screen with sample data and no phone:

```bash
adb -s WATCH_IP:PORT shell am start -n app.duetwatch/app.duetwatch.wear.DemoActivity --es demo schedule
```

The names for `demo` are in `wear/src/debug`.

It also has sources with fixed values for the [watch face](setup.md#change-the-sides), all named Sample.
