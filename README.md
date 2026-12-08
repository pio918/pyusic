# pyusic

A friendly terminal music player for YouTube playlists, with real cover art. It also comes as an [Android app](#android-app).

- Paste a YouTube playlist URL (or search YouTube) and play it: audio streams through `mpv`.
- Cover art rendered as an actual image (sixel, kitty graphics, or half-blocks as a fallback).
- Follows your [Omarchy](https://omarchy.org) theme live; sane defaults elsewhere.
- Mouse-friendly: clickable controls, draggable progress and volume bars.
- Download a playlist as a folder of tagged `m4a` files, or as a zip. Downloaded tracks play offline automatically.
- Add any local music folder as a playlist.
- Audio visualizer (spectrum, braille, mirror, oscilloscope, stereo VU) in 5 colour schemes, fed only by pyusic's own audio.
- Optional Omarchy bar widget with now-playing, a player popup and wheel/click controls.

Tested on Arch/Omarchy with the `foot` terminal (sixel).

![pyusic](docs/panel.png)

## Android app

The same player on your phone, built with Kotlin and Jetpack Compose. The Python core of this repo (`pyusic/core`: playlists, queue,
library, statistics, backup) runs inside the app through [Chaquopy](https://chaquo.com/chaquopy/), so the terminal and the phone share one
code base and one `library.json` format. Hobby project for personal use: not for profit, no ads, no tracking.

![Home, Library, Statistics, Now playing and the queue](docs/screens/android-overview.png)

- **Home** with carousels: most played, songs to try next, more from your top artist, your playlists. Each carousel can be switched to a plain list.
- **Library**: favorites, YouTube and local playlists (random 2x2 collage covers, a song's cover or an image from your gallery), Discover suggestions.
- **Search** YouTube, **Now playing** with a draggable queue ("Save as playlist", "Clear queue"), sleep timer, media notification.
- **Downloads** for offline listening, Wi-Fi only by default.
- **Statistics** on your own device: time per day, week, month, year; top artists and songs, artist of the month, listening streak, genres.
  Genres come from the song titles when they say it, from your own choice, or (opt-in, off by default) from an online lookup that sends only artist names.
- **Video** (new in 0.4, still being tested): a separate section behind the `Music | Video` switch, with its own search (dates, views,
  channels), channel pages, favorite channels with their latest videos on the home, resume where you left off, quality up to 1080p,
  speed, full screen, and "Audio only" to save data. It needs no YouTube account. Video history and favorite channels are not in the
  backup yet.
- **Backup**: export or import everything (playlists, favorites, settings, statistics) as one JSON file, then keep it wherever you like. "Delete all data" wipes the app, with two confirmations.
- Three looks, **Pure** (sharp TUI), **Soft** (rounded, filled) and **Classic** (traditional player: system font, plain headers), six themes, English and Italian.
- Adaptive layout: side navigation and a two-column player on tablets and in landscape, large text sizes supported.
- Import a public Spotify playlist or album (paste the link in "Add link"): each song is found on YouTube and saved as a local playlist, with a progress screen. Spotify shares at most 100 songs per list.
- Search puts the artist's official channel and the exact song first, lists albums, and can hide channels you do not want.

![Pure and Soft styles, Latte theme, Search, Settings, Statistics](docs/screens/android-more.png)

**Install**: download `pyusic-*.apk` from the [Releases](https://github.com/pio918/pyusic/releases) page and open it on the phone
(Android 8.0 or newer; you must allow installing from your browser or file manager). The APK is signed with a debug key: it is for personal use and testing.

**Build** (needs the Android SDK; `adb` and the SDK location are your own):

```sh
cd android
./gradlew assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
```

**Updating**: Settings > About > "Check for app updates" downloads the newest APK from the Releases page and opens the system installer
(first time: allow Pyusic to install apps). Updating keeps all your data, as long as the new APK is signed with the same key. A backup is
saved in `Download/Pyusic` before each update. Downloaded songs can also be copied to `Download/Pyusic` (Settings > Downloads).

Your data stays on the phone, in the app's private folder. Third-party components and licences: `android/THIRD_PARTY.md`.
Design and plans: `docs/DESIGN-ANDROID.md`, `docs/PLAN-ANDROID.md`, `docs/ROADMAP-MOBILE.md`.

## Install (terminal)

Requires `python3`, `mpv`, `yt-dlp`, `ffmpeg` (and `socat` for the bar widget's fallback path).
The visualizer needs PipeWire's `pw-cat` and `pw-link` (without them pyusic works, just without it).

```sh
git clone <this repo> && cd pyusic
./install.sh        # venv + ~/.local/bin/pyusic
pyusic
```

## Keys

| key | action |
|---|---|
| `space` | play / pause |
| `n` `p` | next / previous |
| `←` `→` | seek 5 s (shift: 30 s) |
| `+` `-` `m` | volume / mute |
| `s` `r` | shuffle / repeat (off → all → one) |
| `l` | loudness normalisation on/off |
| `z` | sleep timer: off → 15 → 30 → 60 min (`pyusic ctl sleep N`); fades out, then pauses |
| `U` | yt-dlp version and how to update it |
| `f` | add / remove the highlighted (or playing) track from ★ Favorites |
| `e` `E` `o` | queue the highlighted track / play it next / show the queue (d remove, K J move, c clear) |
| `Q` | stream: auto (Opus, HLS fallback on 403) → Opus only → HLS only |
| `v` `c` | visualizer: next style / next colour scheme |
| `w` | visualizer: full width ↔ inside the player panel |
| `b` | beat effect on/off |
| `[` `]` | visualizer sensitivity |
| `a` | add a playlist URL or a local folder |
| `g` | search YouTube (↑ ↓ in the prompt: recent searches) |
| `R` | start a radio (YouTube Mix) from the playing or highlighted track |
| `/` | filter the track list |
| `D` | download the list (folder or zip), `x` cancels |
| `u` `d` | refresh / remove the highlighted playlist |
| `?` | help |

`pyusic <playlist-url>` adds and opens a playlist straight away.

Tracks YouTube refuses for good (private, removed, region- or age-blocked) are greyed out with a `✗`, skipped automatically, and come back to normal if they play again later.

`pyusic --no-resume` starts at the top of the list instead of the last track, and forgets the saved position.

## Visualizer

Styles (`v`): `bars` (with falling peak caps), `thin` (braille, one dot per bar), `mirror`, `wave` (oscilloscope), `vu` (stereo meters), `off`.
Colours (`c`): `theme` (follows your Omarchy accent), `rainbow`, `fire`, `ice`, `mono`. `[` / `]` change the sensitivity.
`w` moves the visualizer between the player panel and a full-width band under the whole window.
Your choices are saved.

Beat effect (`b`): a kick detector watches the bass (40-170 Hz). On each kick the bars flash towards white, the bass end
punches up, and the visualizer's frame lights up. The cover is deliberately left alone: redrawing a sixel image on every
beat would be expensive.

How it works: pyusic opens a PipeWire capture stream and links only mpv's output to it, so it sees pyusic's audio and nothing else
(the sound still goes to your speakers). Each frame it runs an FFT on the last 2048 samples, groups the result into log-spaced
frequency bands (bass on the left, treble on the right) and draws one bar per band. An automatic gain keeps it readable at any volume.
The capture stream is only open while the visualizer is on and music is playing, so it costs nothing otherwise.

## Data

- Library: `~/.config/pyusic/library.json`
- Cache: `~/.cache/pyusic/`
- Downloads: `~/Music/pyusic/<playlist>/` (`$XDG_MUSIC_DIR` is respected)
- Listening statistics: `~/.config/pyusic/stats/` (an append-only log, nothing leaves your machine). `pyusic stats [today|week|month|year|all]` prints a summary.
- Backup: `pyusic backup export FILE` / `pyusic backup import FILE [--replace]` (the same file format as the Android app).

## Remote control

While running, pyusic serves a control socket and a status file under `$XDG_RUNTIME_DIR/pyusic/`.

```sh
pyusic ctl toggle | next | prev | prevtrack | seek 10 | seekto 90 | volume -5 | volumeto 40 | shuffle | repeat | mute | sleep 30
```

Handy for keybindings and bar widgets. `status.json` holds title, artist, position, volume, etc.

## Omarchy bar widget

```sh
./omarchy-widget/install.sh
```

Fixed-width now-playing item next to the clock: cover, title, progress line.
Left click opens a player popup, middle click toggles play/pause, right click opens pyusic, the wheel changes track.
Remove with `omarchy plugin disable pyus.pyusic`.
