<h1 align="center">Duet Watch</h1>

<p align="center"><img src="assets/icon.png" alt="Duet Watch icon: two overlapping orange rings" width="120"></p>

A Wear OS app for a Galaxy Watch7 plus an Android companion app that lets you talk to Claude Duet from your wrist: press a button, speak, and read (or hear) the answer. Unofficial, and not affiliated with Anthropic, Google or Samsung.

## How it works

- The watch talks only to the phone, over the Wearable Data Layer.
- The phone app reads Duet's notifications (only the Duet app you choose) and publishes the last 60 messages to the watch.
- A message you speak on the watch goes to the phone, which sends it through the reply action of Duet's notification.
- An `https` link in a message gets a button under its bubble that opens it on the phone, up to three per message. Read aloud, a link is just its site name.
- A line such as `[[chips: Tuesday | Thursday]]` in Claude's reply becomes buttons that answer it in one tap. A label that could read as permission is left to the phone. See [docs/blocks.md](docs/blocks.md).
- A `[[schedule ...]]` line becomes a chip that opens the days of that answer as a timeline: the bezel moves an hour, a swipe changes the day, a tap on an event shows all of it.
- A `[[route ...]]` line becomes a chip that opens the trip, with the time left to the next departure. A `[[places ...]]` line opens a list of places; a tap on one opens the map on the phone.
- A `[[table ...]]` line becomes a chip that opens the table, a row per screen: the bezel or a swipe turns to the next row, a tap shows long cells whole. A table with two columns is one list.
- A `[[graph: ...]]` line becomes a chip that opens boxes and arrows: a drag moves them, the bezel zooms, a double tap shows all of them.
- There is no Duet API and no login. Messages come from Duet's notifications; an optional, read-only accessibility service can also read Duet's open conversation (step 6 of the phone setup). Nothing ever types or taps in Duet.
- With Watch-sized replies on (step 9 of the phone setup), the phone app adds a watch sign (⌚) to the end of each watch message it passes to Duet. The watch does not show it.
- The phone app uses the network for one thing: looking for a newer release of this project and downloading it. The watch app has no network access at all.

Modules: `shared` (protocol and model), `mobile` (phone companion), `wear` (watch app, tile and complication).

## Install

Download `duet-watch-phone-x.y.z.apk` and `duet-watch-watch-x.y.z.apk` from the [Releases page](https://github.com/danmano411/claude-duet-watch/releases). Both go on with `adb` (see [Two devices, one computer](#two-devices-one-computer) for the serials and [Install on the watch](#install-on-the-watch) for connecting the watch):

```bash
adb -s PHONE_SERIAL install -r duet-watch-phone-x.y.z.apk
adb -s WATCH_SERIAL install -r duet-watch-watch-x.y.z.apk
adb -s WATCH_SERIAL shell appops set app.duetwatch REQUEST_INSTALL_PACKAGES allow
```

The last line allows the watch app to install its own updates. Then do the [Phone setup](#phone-setup) and [bind the button](#bind-the-button).

## Updates

After that first install, both apps follow the newest published release here by themselves.

- The phone app looks a few times a day, and when you tap Check now in its Updates row. It downloads the new phone app and installs it over itself. Android has to allow Duet Watch to install apps, once: the Allow button in the Updates row opens that switch. Google Play Protect may stop a new version with "App scan recommended", because it has not seen it before: tap Scan app, then Install.
- The phone asks the watch app which version it runs. If a newer one is out, the phone downloads it, sends it over the watch link, and the watch app installs it over itself. The Updates row says which version the watch has, whether it is allowed to install (the `appops` line above), and whether it installed what it was sent. A watch app older than 0.2.0 cannot do this and needs one install by hand.
- Android only accepts an update signed with the same key as the installed app. Builds from this repository's release workflow share one key; a build of your own has yours, so it never updates from here: the phone app's Updates row reports its own refused install, and says the watch "has not installed" what it was sent. It tries again at the next check.

## Build

Three prerequisites. The commands below work in Git Bash; the PowerShell form is given where it differs.

1. JDK 17. JDK 26 was seen to fail, so point Gradle at a 17.

   ```bash
   export JAVA_HOME="C:/path/to/jdk-17"
   ```
   ```powershell
   $env:JAVA_HOME = "C:\path\to\jdk-17"
   ```

2. The Android SDK location. Either create `local.properties` in the repo root (it is gitignored):

   ```
   sdk.dir=C\:/Users/YOU/AppData/Local/Android/Sdk
   ```

   or set `ANDROID_HOME` to the same folder.

3. `adb`, which lives in `<sdk>\platform-tools`. Add that folder to PATH, or call it by full path. The `adb` commands below are identical in both shells.

Then build:

```bash
./gradlew assembleDebug
```
```powershell
.\gradlew assembleDebug
```

The APKs end up in:

- `mobile/build/outputs/apk/debug/mobile-debug.apk`
- `wear/build/outputs/apk/debug/wear-debug.apk`

`./gradlew assembleRelease` builds the same two apps shrunk and without the test-only parts (the fake Duet and the demo screens), as `mobile-release.apk` and `wear-release.apk` under `build/outputs/apk/release`. Your builds, debug and release, are signed with your own debug key: `debug.keystore` in the `.android` folder of your user profile. Two things follow from it:

- A build from another computer has a different key. It will not install over yours or over a published release, and a phone app and a watch app with different keys will not see each other.
- If the keystore is lost, both apps must be uninstalled before the next build can be installed, and the phone setup redone (turn off Lock from watch first). Keep a copy of it.

To publish a version: set `appVersion` in `gradle.properties` (three numbers, each below 100), merge, and push a tag `vX.Y.Z`. The Release workflow builds both apps, signs them with the project's key (a repository secret; the built apps are checked against its fingerprint) and attaches them to a draft release. Installed apps update once the draft is published.

Both apps use `applicationId` `app.duetwatch` and must be signed with the same key, or the Data Layer will not connect them. Debug builds on one machine share `~/.android/debug.keystore`, so this holds as long as you build both there.

## Two devices, one computer

With the phone and the watch both connected, plain `adb install` fails ("more than one device"). Run `adb devices` and note both serials (the watch is `IP:PORT` once connected over Wi-Fi):

```bash
adb devices
```

Every command below uses `-s PHONE_SERIAL` or `-s WATCH_SERIAL`; replace those words with the real serials.

Warning: both APKs have the same id. Installing `wear-debug.apk` on the phone succeeds and silently replaces the companion app. Mobile APK on the phone, wear APK on the watch.

## Install on the phone

Enable USB debugging on the phone and plug it in. `-g` also grants the notification permission the fake Duet needs.

```bash
adb -s PHONE_SERIAL install -r -g mobile/build/outputs/apk/debug/mobile-debug.apk
```

Installing with adb (not from a file manager or browser) avoids Android's "restricted settings" block on notification access for sideloaded apps.

## Install on the watch

1. Put the watch on the same Wi-Fi network as the computer and keep its Wi-Fi on while debugging (Wireless debugging does not work over the Bluetooth link to the phone).
2. On the watch: Settings > About watch > Software information, tap Software version 7 times. Then Settings > Developer options > turn on ADB debugging and Wireless debugging.
3. In Wireless debugging, tap Pair new device. It shows an IP, a pairing port and a code.
4. On the computer:

```bash
adb pair WATCH_IP:PAIR_PORT      # enter the pairing code
adb connect WATCH_IP:PORT        # PORT is on the main Wireless debugging screen, not the pairing port
adb devices
adb -s WATCH_SERIAL install -r wear/build/outputs/apk/debug/wear-debug.apk
```

Campus Wi-Fi often blocks device to device traffic. If `adb pair` or `adb connect` hangs, put the computer and the watch on a phone hotspot.

## Phone setup

Open Duet Watch on the phone. The checklist shows:

1. Notification access: tap Open settings and turn on Duet Watch. If the switch is greyed out: App info, menu, Allow restricted settings.
2. Duet app: tap Choose and pick the Duet app (it suggests one with "duet" in its name).
3. Battery: tap Exempt to set the app to unrestricted battery use.
4. Unused app pause: should read Off. If not, tap the button and turn off "Pause app activity if unused".
5. Auto-start (Redmagic): open Settings, Battery, Apps AI-control, By strategy. Under each of Auto-start, Secondary launch and Background running, set both Duet Watch and Claude Duet to Allowed. Without it for Duet Watch, the Redmagic never restarts the companion once its process has been stopped, and notification access stays "On" while nothing is read; with it, a killed companion was back in one second. Without it for Claude Duet, the Redmagic freezes Duet when the screen is off and silently drops the reply the companion passes to it.
6. Duet screen sync (optional): in Accessibility, turn on "Duet Watch screen sync". Duet posts no notification while its own screen is open, so answers you read there never reach the watch through notifications. With this on, the messages visible in Duet's open conversation are added to the watch thread. It gets events from the chosen Duet app only and is read-only: it never types, taps or performs a gesture. It follows the newest messages only while Duet is scrolled to the bottom; scrolled up, older messages are put in their place or left out, never shown as the newest. A message cut off by the top of the screen is skipped until it is fully visible. An answer that grows taller than the screen while you watch is followed as it scrolls; one that is already taller than the screen when first seen is left to Duet's next notification.
7. Lock from watch (optional): tap Turn on and activate Duet Watch as a device admin app. It asks for one right only, locking the screen. The watch's Messages screen then shows a Lock phone button next to Type and Open on phone. Tapping it locks the phone so that Android wants the PIN: fingerprint and Extend Unlock stay off until you enter it. Meant for use with Extend Unlock, as a way to shut the phone from your wrist. On a phone with no PIN or other screen lock it only turns the screen off. Turn it off in the same row before uninstalling the app.
8. Updates: tap Allow and let Duet Watch install apps. It then keeps itself and the watch app at the newest release (see [Updates](#updates)); Check now looks at once.
9. Watch-sized replies (optional): only about 170 characters of each Duet message reach the watch. Tap Turn on and Duet's share screen opens with a short note asking Duet to answer watch messages in several short ones; read it and send it yourself. From then on watch messages reach Duet with a watch sign (⌚) at the end, which is how Duet tells them apart. If Duet stops doing it, tap Send note again.

Below that, a status block shows whether the watch is connected, when the last Duet message arrived, and whether a reply action is available.

## Bind the button

Double press (should work):

Watch Settings > Advanced features > Customize keys > Double press, then pick Duet Watch.

Press and hold (untested on the Watch7):

Watch Settings > Apps > Choose default apps > Digital assistant app, then pick Duet Watch. The app registers for the assist and voice command actions, but Samsung may not offer it in that list.

## Tile and complication

- Tile: on the watch face, swipe to the tiles, scroll to the end, tap Add tile, choose Duet Watch. It shows the latest Duet message (up to 3 lines) and a mic button. Tap the text to open the conversation, tap the mic to open the voice screen. When Duet's newest answer has a progress or a countdown, it shows that in short instead, such as "Reading goal, 40%". It updates when the phone publishes new messages, and when a countdown it shows ends. It says "No messages yet" when there is nothing, "Finish setup on phone" when notification access or the Duet app is not set up, and "Can't reach phone" when the watch cannot read the phone's data.
- Complication: long press the watch face, tap Customize, pick a complication slot, choose Duet Watch. It supports small image and monochrome image slots: a small image slot shows the app icon, a monochrome slot shows a mic. Tapping it opens the voice screen. If a slot does not list Duet Watch, try another slot.
- Countdown complication: in a short text slot, choose Duet countdown. It shows the time left to the soonest countdown still ahead in the conversation, then "--". The watch counts down by itself, with the phone away too. Tapping it opens the conversation.

## Test without Duet

The debug phone build includes a fake Duet that posts a chat notification with a reply action and answers 1.5 s after you reply. Use the debug APK installed above (with `-g`; otherwise run `adb -s PHONE_SERIAL shell pm grant app.duetwatch android.permission.POST_NOTIFICATIONS`). Turn notification access on first (Phone setup, step 1).

```bash
adb -s PHONE_SERIAL shell am broadcast -n app.duetwatch/app.duetwatch.mobile.FakeDuetReceiver -a app.duetwatch.SELECT_FAKE
adb -s PHONE_SERIAL shell am broadcast -n app.duetwatch/app.duetwatch.mobile.FakeDuetReceiver -a app.duetwatch.FAKE_DUET --es text "'Hello from the fake Duet'"
adb -s PHONE_SERIAL shell am broadcast -n app.duetwatch/app.duetwatch.mobile.FakeDuetReceiver -a app.duetwatch.FAKE_SEND --es text "'hi'"
```

The first makes the fake the chosen Duet app. The second posts a message. The third acts like a message sent from the watch. Keep the quotes exactly as shown: the device shell splits text on spaces otherwise. A wrong `-n` class makes `am` print `result=0` and do nothing.

When done, open Duet Watch on the phone, tap Choose on the Duet app row and pick the real Duet app (the picker no longer suggests the fake).

The debug watch build can show its screens with sample data and no phone:

```bash
adb -s WATCH_SERIAL shell am start -n app.duetwatch/app.duetwatch.wear.DemoActivity --es demo answer
```

`demo` is one of `prompt`, `listening`, `sending`, `waiting`, `late`, `answer`, `long`, `phone`, `setup`, `failed`, `notconfirmed`, `finish`, `nospeech`, `noinput`, `multi`, `conversation`, `tall`, `cut`, `links`, `chips`, `oldchips`, `schedule`, `event`, `schedulechat`, `scheduleanswer`, `card`, `progress`, `countdown`, `ended`, `route`, `places`, `table`, `table2`, `longtable`, `tablechat`, `graph`, `biggraph`, `chain`, `empty`.

## Troubleshooting

- Duet messages arrive on the phone but their text is empty or missing. Android 15 hides the text of notifications it thinks are sensitive (anything that looks like a login code) from notification listeners. Fix, verified on an Android 15 emulator: `adb -s PHONE_SERIAL shell appops set app.duetwatch RECEIVE_SENSITIVE_NOTIFICATIONS allow`, then turn notification access for Duet Watch off and on again.
- Nothing arrives after a while, or Notification access reads "On, not connected". The companion's process was stopped and the phone did not restart it. Do step 5 of the phone setup. Opening the companion repairs the connection by itself, and a watchdog job does the same about every 15 minutes (less often while the phone is in deep sleep).
- The watch says "Phone is locked, Sends when you unlock it". Claude Duet does not take a reply from its notification while the phone is locked: it answers "Couldn't send while your device was locked. Unlock, then send again." So the companion does not try. It keeps the message, shows "Sends when phone unlocks" under it in the conversation, and sends it at the next unlock. To send with the screen off, the phone has to count as unlocked: set up Android's Extend Unlock with the watch as a trusted device (on the Redmagic: Settings, Security & privacy, More security & privacy, Extend Unlock). Android then keeps the phone unlocked while the watch is connected, and Duet takes the reply. This trades away some of the lock's protection, and Android still asks for the PIN after a restart and after some hours without use; then the message is held as above.
- The watch shows "Not sent, Phone couldn't deliver it" a moment after "Waiting for Duet". Duet took the reply and then posted its own "Couldn't send your response" notice, which the companion reads as a failed send. Seen with the phone locked when Duet's notification was no longer shown. Send again.
- An answer never reaches the watch although Duet shows it. Duet posts no notification while its own screen is open, and notifications are otherwise the only way the companion sees answers. Either leave Duet in the background or turn on step 6 of the phone setup.
- The first send after a phone restart ends as "Finish on phone". The reply action comes from a Duet notification and does not survive a restart. It works again as soon as Duet posts its next notification.
- "Open on phone" and "Finish on phone" go through Wear OS's remote activity API to a small relay screen in the companion app, so the watch and phone must be connected.
- Sends end as "Finish on phone". Duet's notifications have no reply action, so the phone cannot send for you. The watch opens the hand-off on the phone by itself, and tapping the status in the conversation opens it again; it needs one tap in Duet.
- "Phone not connected" on the watch. Check the watch shows as connected in the Galaxy Wearable app, and that both apps are installed from the same signing key.

## Verified on the real devices

Run on a Galaxy Watch7 (Wear OS 6) and a Redmagic 10 Pro (Android 15):

- The watch and phone link, a spoken message reaching Duet through the reply action, and the answer coming back and being read aloud.
- Double press bound to Duet Watch.
- After a phone restart the companion and its listener come back without the app being opened.
- After the companion's process is killed it is restarted in about a second (with step 5 of the phone setup done).
- The screen sync on Duet's open conversation: of the 7 messages on screen, the 3 that had never come through a notification were added to the thread in screen order and nothing was duplicated.
- With Extend Unlock set up and the watch trusted: screen off, lock screen showing, a message passed to the companion was accepted by Duet and answered 3 seconds later.
- After the companion is updated it starts again by itself with its listener connected.
- With the phone locked and the screen off, a watch message reaches the companion and is held. Before the hold existed, the reply was delivered to Duet's receiver (with step 5 done for both apps; without it the Redmagic skipped the delivery) and Duet refused it because of the lock.
- After Bluetooth is turned off and on, the link is back within about 10 seconds.
- With the debug build's fake Duet chosen, messages typed on the watch were sent and answered on the watch within about 2 seconds in each of these cases: phone screen off for 40 seconds (kept unlocked by Extend Unlock), about 8 seconds after the companion's process was killed, phone forced into deep idle (`dumpsys deviceidle force-idle`), and after the watch app was force-stopped. A message that arrives twice (through the service and the live listener) was sent once.
- The screen sync while Duet is scrolled back through its history: nothing was added at the end of the thread, and the list reported correctly whether it was at its newest message.

## Not verified yet

- The screen sync following an answer while it is being written, and on Duet screens other than a conversation (it only reads a screen that has a message box and a scrolling list).
- A held message going out at the moment of the unlock, on the Redmagic. It works on a stock Android 15 emulator (one send 0.2 seconds after the unlock). On the phone, holding was checked, and so was sending when the companion next started unlocked.
- Whether Duet still takes a reply through an action whose notification has gone, with the phone unlocked.
- The listener repair freeing a listener that the Redmagic has stopped binding, in its current form (it changes the component setting between enabled and default and never disables it). On the phone it was only run against a healthy listener: the notification service reacted each time and access was kept.
- A send when the Duet app itself is not running.
- The Lock phone button on the real devices. Without the device admin turned on, the watch correctly shows no button.
- Press and hold as the digital assistant.
- Open on phone and Finish on phone over the real link.
- The complication on a real watch face.

## License

[MIT](LICENSE)
