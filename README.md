# Click Wheel Player

A retro click-wheel music player that runs in the browser as a single `index.html`.

- Pick a music folder or files; tags and album art are read with jsmediatags.
- Turn the wheel to scroll, press Menu / ⏮ / ⏭ / ⏯ on the ring, press the center to select.
- Browse Songs, Artists, Albums, Genres, an On-The-Go playlist (hold center on a song) and Recently Played.
- Settings: shuffle, repeat, EQ, backlight, sleep timer, clicker sound, case color (white, black, silver).
- Extras: clock, stopwatch, and games: Bricks, Parachute (aim a turret with the wheel), Solitaire (Klondike) and Music Quiz (name the song from a clip of your own library).
- Keyboard: arrows to scroll/select/back, Space play/pause, `n`/`p` next/previous, `h` hold.

The player fills the window as a rounded device: screen on top and wheel below in portrait, side by side in landscape. Menu → Full Screen hides the browser bars.

Open `index.html` in a browser, or serve it with GitHub Pages.

## Android app

Every push builds an Android app with GitHub Actions (Capacitor wraps `index.html`).
Download the latest build on your phone:

https://github.com/Bergie15/ipod/releases/download/android-latest/click-wheel.apk

Open the file to install it (Android will ask you to allow installs from your browser or Files app the first time).
New builds install over the old one. The app loads the phone's music library automatically at launch (it asks once for permission to access music). **Rescan Phone Music** in the menu picks up new songs, and **Choose Songs…** still lets you pick files by hand. The phone's back button works like MENU.

In the app, phone songs play through Android's own player (Media3), so music keeps playing with the screen off and shows on the lock screen, Bluetooth controls and **Android Auto**, where you can browse Songs, Albums, Artists or Shuffle All. Because the app isn't from the Play Store, Android Auto only lists it after you turn on *Unknown sources* in Android Auto's developer settings.

A **Click Wheel home-screen widget** (long-press the home screen → Widgets → Click Wheel) is a working iPod: browse Music → Artists / Albums / Songs or Shuffle Songs on its screen (swipe to scroll, tap to open), MENU goes back, the center button switches to Now Playing, and ⏯ ⏮ ⏭ control playback. Tap the title bar to open the full app.

- `android-extras/` holds the app's icon, full-screen activity and build tweaks (`apply.sh`).
- `android-extras/debug.keystore` is a throwaway signing key kept in the repo so updates install cleanly. It is not a Play Store key.
