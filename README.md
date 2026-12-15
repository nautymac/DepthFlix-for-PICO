# DepthFlix for PICO

**English** · [한국어](README.ko.md)

A 3D video and photo viewer for PICO headsets (PICO OS 6). It decodes the file itself and shows the left
and right picture to the matching eye. Nothing is captured from the display.

> **Work in progress.** Tested on the PICO emulator 6.3.0 only. Not yet confirmed on a headset.

## What it plays

- 3D video and photos, side by side or top and bottom, half or full. The layout is detected from the
  pixels, not trusted from the file name.
- Flat video and photos, turned into 3D by the headset's own converter. If that is not available, the
  app makes the 3D itself.
- Files on the headset, USB drives, SMB shares, DLNA servers and direct video addresses. Once a USB drive
  is allowed, what is in its folders shows up among the videos and photos by itself.
- Links shared from another app ("Share" → DepthFlix).
- Subtitles (`.srt`, `.smi`, text tracks inside the file), drawn once for each eye. DTS and AC3 sound.

## Using it

**The list.** Choose *Simple list* or *Large cards* at the top right; the choice is remembered. The star
pins a folder to the top. *Continue watching* goes back to where you stopped.

**Watching.** The picture opens straight ahead with a bar under it. The bar leaves after a few seconds;
pinch the picture to bring it back. While paused it stays. On photos, pinch and move sideways for the
next one.

| On the bar | |
|---|---|
| List | back to the list |
| ◀◀ ▶▶ | 30 seconds, again and again while held; for photos, ten pictures |
| Timeline | drag to any point |
| Subtitles | pick a file or a track |
| Settings | screen size, picture shape (with fill), 3D on or off, video format, nearer or farther, swap eyes, 2D-to-3D method, subtitles, sound track |

The picture moves aside for the settings, so you can watch a change as you make it. Pinch the picture to
close them.

Every 3D photo is measured as it opens and placed at a depth that is easy on the eyes. What you set by
hand is kept for each photo.

## By voice

DepthFlix is registered with the headset's assistant for: play and pause, skipping, next and previous photo, 3D
on or off, screen size and picture shape, continue watching, opening the lists, and opening a file by its name.
The assistant is told whether it worked, never a file name. The list "Apps Doubao AI Can Control" in its settings holds only
apps PICO has chosen, so DepthFlix is not in it. Play and pause also come in through Android's media session,
which does not depend on that list.

## Install

There is no release yet. Build it as below, then:

```
adb install -r app3d/app/build/outputs/apk/picoGithub/debug/app-pico-github-debug.apk
```

Package `com.nauty.p3d.pico`. Allow storage access the first time it starts.

## Build

JDK 17 and the Android SDK (platform 36). The FFmpeg static libraries are not in the repository; see
[app3d/ffmpeg/README.md](app3d/ffmpeg/README.md).

```
cd app3d
gradlew :app:assemblePicoGithubDebug
```

## Known limits

- The headset's 2D-to-3D converter has no published interface. The app calls it inside PICO's own video
  player, as installed on the headset, and falls back to its own 3D if that fails. It refuses to run on
  the emulator, so it is unconfirmed.
- Protected (DRM) video cannot be played.
- The PICO emulator 6.3.0 itself crashes on some H.264 files. The app is not the cause.

How it is put together: [PICO-PORT.md](PICO-PORT.md) (Korean).

## Related

The same player for Leia tablets: [DepthFlix](https://github.com/nautymac/DepthFlix). This repository
started from it and still contains those builds.

## Licence

See [LICENSE](LICENSE). Interface icons are Material Icons (Apache 2.0).
