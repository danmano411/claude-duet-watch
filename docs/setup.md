# Setup and troubleshooting

## Connect the watch

1. Put the watch and the computer on the same Wi-Fi. Campus and office Wi-Fi often blocks this; a phone hotspot works.
2. On the watch, open Settings > About watch > Software information and tap Software version 7 times.
3. In Settings > Developer options, turn on ADB debugging and Wireless debugging.
4. In Wireless debugging, tap Pair new device. Then, on the computer:

   ```bash
   adb pair WATCH_IP:PAIR_PORT      # asks for the code on the watch
   adb connect WATCH_IP:PORT        # the port on the main Wireless debugging screen
   ```

Check the file name before you install. Both apps share one id, so the wrong one installs without a warning and replaces the app that was there.

## Phone checklist

Open Duet Watch on the phone. The rows show what is done; only Auto-start has to be checked by hand.

| Row | What to do |
|---|---|
| Notification access | Turn on Duet Watch. If the switch is grey: App info > menu > Allow restricted settings. |
| Duet app | Pick Claude Duet. No other app's notifications are read. |
| Duet channel | The one channel the watch writes to and reads from: Everything, unless you choose another. A channel can be chosen after its first notification. Tested with Claude Duet 1.261225; an older one may not name its channels. |
| Battery | Tap Exempt. |
| Unused app pause | Should read Off. If not, open the app settings from here and turn off "Pause app activity if unused". |
| Auto-start (Redmagic) | Settings > Battery > Apps AI-control > By strategy: set Duet Watch and Claude Duet to Allowed under Auto-start, Secondary launch and Background running. Without it the phone can stop or freeze them when the screen is off. |
| Updates | Tap Allow, so the app can install its own updates. |
| Dictation | "You end it": pause as long as you like, then tap the mic, or use the watch's key again, to send. Letting go of the key does not end it. "A pause ends it": the message goes out when you stop talking. Listening always stops after a minute without a new word, or after five minutes; what you said is sent. |
| Watch-sized replies (optional) | Only about 170 characters of each Duet message reach the watch while Duet is closed. This opens a note that asks Duet for short messages, and tells it how to write schedules, tables and the rest. Read it and send it yourself. After that, watch messages end with ⌚ so Duet can tell them apart. |
| Duet screen sync (optional) | Duet sends no notification while it is open on the phone. This accessibility service copies the open conversation to the watch, if it is the channel above. Duet has to be in English for that. It only reads: it never types or taps. |
| Lock from watch (optional) | Adds a Lock phone button to the watch's Messages screen. After it, the phone wants its PIN. Turn it off here before you uninstall the app. |

## Updates

The phone app looks for a new release a few times a day, or when you tap Check now. It sends the watch its update, then updates itself.

If Google Play Protect shows "App scan recommended", tap Scan app, then Install.

## Button, tile and watch face

- **Button:** Settings > Advanced features > Customize keys > Double press > Duet Watch. To hold the key instead, make Duet Watch the digital assistant: Settings > Apps > Choose default apps > Digital assistant app. Either way it opens listening. How a message ends is set under Dictation in the [phone checklist](#phone-checklist).
- **Tile:** swipe to the end of the tiles, tap Add tile, pick Duet Watch. Tap the text for the conversation, or for the day when it shows an event, and the mic to talk.
- **Watch face:** in an image slot, Duet Watch opens the voice screen. In a short text slot, Duet countdown shows the time left to the next countdown in the conversation. For a face of its own, see [Duet Watch face](#duet-watch-face).

## Duet Watch face

A watch face with the time, a button that opens your Duet messages, and two sides that show what you choose. It starts with steps on the left and the battery on the right. A value with a scale, such as the battery, fills its side with light. A plain value, such as your heart rate, lights the whole side evenly.

It needs Wear OS 4 or later. Update the watch app first, then install the face with `adb -s WATCH_IP:PORT install -r duet-watch-face-x.y.z.apk`. Press and hold the current watch face, swipe to the end, tap Add and pick Duet Watch face. The face does not update itself: install the new file by hand.

### Change the sides

Press and hold the face and tap Customize, or the pencil. Swipe left or right between the pages. To change a look or a color, turn the bezel or the crown:

- **Look:** black, dark gray, light gray or slate.
- **Left color** and **Right color:** green, gold, sky, coral, orange or white. On the light looks each one is darker, and white is black.
- **The two sides:** on the last page, tap the left or the right one and pick what it shows. You can choose steps, battery, heart rate, notifications and whatever else the apps on the watch offer. For the sleep and energy score, see [Your scores](#your-scores).

A tap on a side opens the app behind it, if that app wants it to.

### Make a face of your own

The face has no code, only drawings, and `face/make.py` writes them. The lines at its top hold the colors, the looks, what each side shows first and the number of ticks.

1. Change them and run `python face/make.py`. A new color or look also needs a name in `face/src/main/res/values/strings.xml`.
2. Change `applicationId` in `face/build.gradle.kts`, so that your face can stand next to this one.
3. Run `./gradlew :face:assembleDebug` and install `face/build/outputs/apk/debug/face-debug.apk` on the watch.

## Your scores

The sides of the watch face can show the sleep and energy score that Samsung Health works out. Samsung lets an app read them only with its own kit, which may not be passed on, so the small app that does it is not in the releases. To build it:

1. Get the [Samsung Health Data SDK](https://developer.samsung.com/health/data) and put its `.aar` file in `scores/libs/`.
2. Run `./gradlew :scores:assembleRelease` and install `scores/build/outputs/apk/release/scores-release.apk` on the phone. Duet Watch must be signed with the same key, so build the phone and watch apps yourself, too. Remove the released ones first: Android does not install yours over them. Yours do not update themselves.
3. Turn on Developer Mode for Data Read in Samsung Health: Settings > About Samsung Health, tap the version 10 times. Samsung means this mode for testing your own app.
4. Open Duet Watch scores and tap Allow in Samsung Health.
5. On a Redmagic, also set Duet Watch scores to Allowed under Secondary launch and Background running (Settings > Battery > Apps AI-control > By strategy). Otherwise the phone does not let Duet Watch wake it, and the scores stop updating.

Then [change the sides](#change-the-sides) of the watch face: the scores are called Duet Watch sleep score and Duet Watch energy score. A tap on one opens it in Samsung Health.

New scores reach the watch within about 15 minutes of reaching the phone. They go from the phone to your watch and nowhere else.

## Send with the screen off

Claude Duet does not accept a reply while the phone is locked, so the message waits and goes out when you unlock it.

To avoid the wait, add the watch as a trusted device in Android's Extend Unlock. The phone then stays unlocked while the watch is connected, which gives up some of the lock's protection. Android still asks for the PIN after a restart and from time to time.

## Troubleshooting

| What you see | What to do |
|---|---|
| "Phone not connected" | Check that the watch is connected in the Galaxy Wearable app, and that both apps come from the same release. |
| Nothing arrives, or Notification access says "On, not connected" | Open Duet Watch on the phone once, and check the Battery and Auto-start rows. |
| Messages arrive empty | Android 15 hides texts that look like login codes. Run `adb -d shell appops set app.duetwatch RECEIVE_SENSITIVE_NOTIFICATIONS allow`, then turn notification access off and on. |
| "Finish on phone" | There is no Duet notification to reply to, for example after a restart. Tap Send in Duet once; the next answer brings the reply button back. |
| "Not sent, Phone couldn't deliver it" | Duet refused the message. Send it again. |
| An answer shows in Duet but not on the watch | It is in another channel than the one under Duet channel, or Duet was open on the phone. Leave it in the background, or turn on Duet screen sync. |
| An update will not install | It must be signed with the same key as the installed app. Your own builds never update from here. |
