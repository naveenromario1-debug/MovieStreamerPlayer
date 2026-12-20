# Movie Player (companion for Movie Streamer v3.0)

Plays the movies served by the Movie Streamer app from another phone/tablet on the same Wi-Fi.

## Get the APK (no Android Studio needed)
1. Create a free GitHub repository and upload everything in this folder (keep `.github`).
2. Open the repo's **Actions** tab, wait for "Build APK" to finish (about 3 minutes).
3. Open the run, download the **MovieStreamerPlayer-debug-apk** artifact, unzip, install `app-debug.apk`.

Or open the folder in Android Studio and press Run.

## Use
1. On the phone with the movies: open Movie Streamer and tap *Start streaming*.
2. In Movie Player tap **Servers → Scan Wi-Fi**. If nothing shows up, use **Add by IP** with the address and port that Movie Streamer displays.
3. If you set a stream password in Movie Streamer, enter it when asked.

## Features
Library: auto-discovery (DLNA/SSDP), password support, thumbnails, search, sort (A-Z, Z-A, recent), Continue Watching, favorites, random pick, play any link, multiple saved servers.
Player: resume where you left off, auto-play next, swipe left side = brightness, right side = volume, horizontal swipe = seek, double-tap sides = ±10s, double-tap centre = pause, hold = 2x speed, speed 0.5x-3x, audio-track and subtitle-track picker, load external .srt/.vtt/.ass subtitles, fit/zoom/stretch, screen lock, sleep timer, picture-in-picture, opens http video links from other apps.
