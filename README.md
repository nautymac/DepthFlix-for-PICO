# DepthFlix for PICO Space Pro

**English** · [한국어](README.ko.md)

A 3D video and photo viewer for the PICO Space Pro (PICO OS 6). It decodes the file itself and shows the left
and right picture to the matching eye. Nothing is captured from the display. It is made for the PICO Space Pro
only; other PICO headsets are not supported.

> **Work in progress.** Used on a PICO Space Pro (PICO OS 6.3.1): 3D videos and photos from a USB drive, and
> YouTube and Prime Video in 3D, work there. The notes of each pre-release say what is checked on the emulator only.

## What it plays

- 3D video and photos, side by side or top and bottom, half or full. The layout is detected from the
  pixels, not trusted from the file name.
- Spatial video from an iPhone or Apple Vision Pro (MV-HEVC, `.mov` and `.mp4`), in 3D by itself.
- Flat video and photos, turned into 3D by the headset's own converter. If that is not available, the
  app makes the 3D itself.
- Files on the headset, USB drives, SMB shares, DLNA servers and direct video addresses. Once a USB drive
  is allowed, what is in its folders shows up among the videos and photos by itself.
- Videos on the web: a browser inside the app opens YouTube and Prime Video and shows them in 3D. Any other site
  opens by its address.
- Links shared from another app ("Share" → DepthFlix).
- Subtitles (`.srt`, `.smi`, text tracks inside the file), drawn once for each eye.
- HDR10, HLG and Dolby Vision, shown as HDR. Profile 7 (UHD Blu-ray) plays as HDR10.
- AC3, E-AC3 and DTS sound. Dolby Atmos inside E-AC3 goes to the headset's spatial audio with its height channels;
  Atmos inside TrueHD plays as its 7.1 bed.

Taking the headset off pauses the video.

## Using it

The tabs over the window lead to:

- **Videos** and **Photos**: folders and files, as pictures or as a list (the button at the top right). The star
  pins a folder to the top. *Continue* goes back to where you stopped.
- **Online**: YouTube, Prime Video, and a field for an address or a search. *Play a link* opens a YouTube or video
  address without the browser.
- **Storage**: USB drives, shared folders (SMB) and media servers (DLNA).

**Web videos in 3D.** Start the video on its page and press *Watch in 3D*, or the player's own fullscreen button.
The window itself becomes the 3D screen. Ordinary videos are turned into 3D by the headset (subtle, moderate or
strong); side-by-side and top-and-bottom videos are picked in the settings. For Prime Video the bar and the settings
also have its subtitles, audio, speed, quality and next episode. *Page* leads back.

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

Pre-releases are on the [Releases](https://github.com/nautymac/DepthFlix-for-PICO/releases) page. With
developer mode and USB debugging on the headset:

```
adb install -r DepthFlix-PICO-<version>.apk
```

A build of your own is `app3d/app/build/outputs/apk/picoGithub/debug/app-pico-github-debug.apk`.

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
  the emulator.
- Spatial video in an `.mkv` file shows one eye only, as flat video.
- Protected (DRM) video plays only on its web page, in the quality the site allows a browser. For Prime Video that was
  540p.
- Sign-ins on web sites are kept in this app and not shared with the headset's other browsers.
- The PICO emulator 6.3.0 itself crashes on some H.264 files. The app is not the cause.

How it is put together: [PICO-PORT.md](PICO-PORT.md) (Korean).

## Related

The same player for Leia tablets: [DepthFlix](https://github.com/nautymac/DepthFlix). This repository
started from it and still contains those builds.

## Licence

See [LICENSE](LICENSE). The icons of the player are Material Icons (Apache 2.0); those of the home window are from PICO's design
resources.
