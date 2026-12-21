# Duet Watch

A Wear OS app for a Galaxy Watch7 plus an Android companion app that lets you talk to Claude Duet from your wrist: press a button, speak, and read (or hear) the answer. Unofficial, and not affiliated with Anthropic, Google or Samsung.

## How it works

- The watch talks only to the phone, over the Wearable Data Layer.
- The phone app reads Duet's notifications (only the Duet app you choose) and publishes the last 20 messages to the watch.
- A message you speak on the watch goes to the phone, which sends it through the reply action of Duet's notification.
- There is no Duet API, no login and no accessibility service.

Modules: `shared` (protocol and model), `mobile` (phone companion), `wear` (watch app, tile and complication).

## Build

Needs JDK 17 (newer JDKs break the Android Gradle plugin used here) and the Android SDK.

```bash
export JAVA_HOME=/path/to/jdk-17
./gradlew assembleDebug
```

The APKs end up in:

- `mobile/build/outputs/apk/debug/mobile-debug.apk`
- `wear/build/outputs/apk/debug/wear-debug.apk`

Both apps use `applicationId` `app.duetwatch` and must be signed with the same key, or the Data Layer will not connect them. Debug builds on one machine share `~/.android/debug.keystore`, so this holds as long as you build both there.

## Install on the phone

Enable USB debugging on the phone, plug it in, then:

```bash
adb install -r mobile/build/outputs/apk/debug/mobile-debug.apk
```

Installing with adb (not from a file manager or browser) avoids Android's "restricted settings" block on notification access for sideloaded apps.

## Install on the watch

1. On the watch: Settings > About watch > Software information, tap Software version 7 times. Then Settings > Developer options > turn on ADB debugging and Wireless debugging.
2. In Wireless debugging, tap Pair new device. It shows an IP, a pairing port and a code.
3. On the computer:

```bash
adb pair WATCH_IP:PAIR_PORT      # enter the pairing code
adb connect WATCH_IP:PORT        # PORT is shown on the main Wireless debugging screen, not the pairing port
adb devices                      # note the watch's serial
adb -s <watch> install -r wear/build/outputs/apk/debug/wear-debug.apk
```

Campus Wi-Fi often blocks device to device traffic. If `adb pair` or `adb connect` hangs, put the computer and the watch on a phone hotspot.

## Phone setup

Open Duet Watch on the phone. The checklist shows:

1. Notification access: tap Open settings and turn on Duet Watch. If the switch is greyed out: App info, menu, Allow restricted settings.
2. Duet app: tap Choose and pick the Duet app (it suggests one with "duet" in its name).
3. Battery: tap Exempt to set the app to unrestricted battery use. On the Redmagic also allow auto-start in system settings.

Below that, a status block shows whether the watch is connected, when the last Duet message arrived, and whether a reply action is available.

## Bind the button

Double press (should work):

Watch Settings > Advanced features > Customize keys > Double press, then pick Duet Watch.

Press and hold (untested on the Watch7):

Watch Settings > Apps > Choose default apps > Digital assistant app, then pick Duet Watch. The app registers for the assist and voice command actions, but Samsung may not offer it in that list.

## Tile and complication

- Tile: on the watch face, swipe to the tiles, scroll to the end, tap Add tile, choose Duet Watch. It shows the latest Duet message (up to 3 lines) and a mic button. Tap the text to open the conversation, tap the mic to open the voice screen. It updates when the phone publishes new messages, never on a timer. With nothing yet it says "No messages yet".
- Complication: long press the watch face, Edit, pick a complication slot, choose Duet Watch. It supports small image and monochrome image slots, shows the app icon, and opens the voice screen when tapped.

## Test without Duet

The debug phone build includes a fake Duet that posts a chat notification with a reply action and answers 1.5 s after you reply. On the phone (or a phone emulator) with the debug build installed:

```bash
adb shell am broadcast -n app.duetwatch/.FakeDuetReceiver -a app.duetwatch.SELECT_FAKE
adb shell am broadcast -n app.duetwatch/.FakeDuetReceiver -a app.duetwatch.FAKE_DUET --es text "Hello from the fake Duet"
adb shell am broadcast -n app.duetwatch/.FakeDuetReceiver -a app.duetwatch.FAKE_SEND --es text "hi"
```

The first makes the fake the chosen Duet app (notification access must still be on). The second posts a message. The third acts like a message sent from the watch.

The debug watch build can show its screens with sample data and no phone:

```bash
adb -s <watch> shell am start -n app.duetwatch/app.duetwatch.wear.DemoActivity --es demo answer
```

`demo` is one of `prompt`, `listening`, `sending`, `waiting`, `late`, `answer`, `long`, `phone`, `setup`, `failed`, `finish`, `nospeech`, `conversation`, `empty`.

## Troubleshooting

- Duet messages arrive on the phone but their text is empty or missing. Android 15 hides the text of notifications it thinks are sensitive (anything that looks like a login code) from notification listeners. Fix, verified on an Android 15 emulator: `adb shell appops set app.duetwatch RECEIVE_SENSITIVE_NOTIFICATIONS allow`, then turn notification access for Duet Watch off and on again.
- Nothing arrives after a while. The Redmagic battery manager can kill the companion. Set the app to unrestricted battery use (the Battery row in the checklist) and lock it in the recents screen.
- "Open on phone" and "Finish on phone" go through Wear OS's remote activity API to a small relay screen in the companion app, so the watch and phone must be connected.
- Sends end as "Finish on phone". Duet's notifications have no reply action, so the phone cannot send for you. Tap the status on the watch to open the hand-off on the phone; it needs one tap in Duet.
- "Phone not connected" on the watch. Check the watch shows as connected in the Galaxy Wearable app, and that both apps are installed from the same signing key.

## Not verified yet

Everything below needs the real watch and phone. Only the pieces that run on an emulator have been run.

- The Data Layer link between the Watch7 and the Redmagic.
- Speech recognition and spoken answers on the watch.
- Binding the button (double press and press and hold).
- Duet's real notification format and whether it has a reply action.
- The tile showing a real message (only the empty state has been seen).
- The complication on a real watch face.
