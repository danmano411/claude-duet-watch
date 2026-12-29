<h1 align="center">Duet Watch</h1>

<p align="center"><img src="assets/icon.png" alt="Duet Watch icon: two overlapping rings in a chat bubble" width="96"></p>

<p align="center">Talk to Claude Duet from your wrist.<br>Press a button on the watch, ask out loud, and read or hear the answer.</p>

<p align="center"><a href="assets/film.mp4?raw=true"><img src="assets/film.webp" alt="Preview of the film: a press, a question, an answer with replies to tap, a plane and a building that come apart on the watch, and the watch face" width="800"></a></p>

<p align="center"><a href="assets/film.mp4?raw=true"><b>Download the whole film with sound</b></a> (101 seconds, 10.5 MB)<br><sub>The watch screens are the real app with sample data. The devices, the phone's web page and everything above the glass are drawn.</sub></p>

## What it does

- Send messages by voice, typing or a tap on a suggested reply. Pause while you talk: a message goes out when you end it.
- See schedules, boarding passes, countdowns, tables, flights, places, flow charts and 2D or 3D drawings made for the small screen.
- Open links, files and maps on the phone, or lock the phone, from the watch.
- Glance at the latest message, or the event on now or next, on a tile.
- Add the [watch face](docs/setup.md#duet-watch-face), choose what its two sides show and in which color, and open your messages with one tap.

There are two apps, one on the watch and one on the phone, and an optional watch face. The phone app reads Claude Duet's notifications, passes them to the watch, and sends your messages back through the notification's reply button.

## Install

You need a Wear OS 3+ watch, an Android 12+ phone with Claude Duet and, for the first install only, a computer with [adb](https://developer.android.com/tools/releases/platform-tools).

1. Download the phone and watch APKs from the **[latest release](https://github.com/danmano411/claude-duet-watch/releases/latest)**.
2. Turn on USB debugging on the phone, plug it in, and run:

   ```bash
   adb -d install -r duet-watch-phone-x.y.z.apk
   ```

3. [Connect the watch over Wi-Fi](docs/setup.md#connect-the-watch), then run these with the watch's address:

   ```bash
   adb -s WATCH_IP:PORT install -r duet-watch-watch-x.y.z.apk
   adb -s WATCH_IP:PORT shell appops set app.duetwatch REQUEST_INSTALL_PACKAGES allow
   ```

4. Open Duet Watch on the phone and follow its checklist.
5. On a Galaxy Watch, open Settings > Advanced features > Customize keys > Double press, and pick Duet Watch. Or [hold the key instead](docs/setup.md#button-tile-and-watch-face).

After that, both apps update themselves from this page's releases.

## Good to know

- **Unofficial.** Not affiliated with Anthropic, Google or Samsung. There is no Duet API behind it, so a change in the Claude Duet app can break it.
- **Private.** No account and no server. The phone app goes online only to look for updates, and the watch app has no internet access.
- **Locked phone.** Claude Duet does not accept replies while the phone is locked, so messages wait until you unlock it. [Extend Unlock](docs/setup.md#send-with-the-screen-off) avoids the wait.
- **Tested on** a Galaxy Watch7 and a Redmagic 10 Pro. Other devices may need changes.

## More

- [Setup and troubleshooting](docs/setup.md)
- [Building, testing and releasing](docs/development.md)
- [The format behind schedules, tables and the rest](docs/blocks.md), and [what Claude Duet's notifications carry](docs/duet-rich-output.md)

[MIT license](LICENSE)
