# MusicDesk

> A music library and player for Windows and Android that also finds song details and lyrics, downloads and converts audio, and edits tags.
>
> English · [简体中文](README.zh-CN.md)

[![CI](https://github.com/shengpeiyap/music_downloader/actions/workflows/ci.yml/badge.svg)](https://github.com/shengpeiyap/music_downloader/actions/workflows/ci.yml)
[![Latest release](https://img.shields.io/github/v/release/shengpeiyap/music_downloader)](https://github.com/shengpeiyap/music_downloader/releases/latest)
[![Source license: MIT](https://img.shields.io/badge/Source-MIT-blue.svg)](LICENSE)

![The library on Windows](docs/images/windows-library-en.png)

![Now playing, with lyrics and their translation](docs/images/windows-player-en.png)

![The new Android interface: library, now playing and lyrics](docs/images/android-en.png)

<sub>The songs, covers and lyrics in these pictures were made up for them. The phone pictures show the new interface, which you turn on in Settings.</sub>

MusicDesk keeps your music on your own device: no account, no cloud library. It is free, open source and still young, so expect changes between versions.

## Install

Download the newest version from [Releases](https://github.com/shengpeiyap/music_downloader/releases/latest).

**Windows** – `MusicDesk-v…-windows-portable.zip`

1. Unzip it into a new folder.
2. Open `MusicDesk.exe`. Everything needed for downloads is included.
3. If Windows asks whether to run it, that is because the app is not signed. Choose *More info* → *Run anyway* if you got it from this page.

**Android** – `MusicDesk-v…-android-release.apk` (Android 7 or newer, 64-bit ARM)

1. Open the file on the phone and allow your browser or file manager to install apps when Android asks.
2. Later versions can be installed from inside the app: *Settings → Check for updates*.

To update, install over the old version on Android, and unzip into a new folder on Windows. Your settings are kept.

## What it does

**Play**
- Library by song, artist, album and folder, with search and favorites.
- Queue, shuffle and repeat, a five-band equalizer, and lyrics that follow the song, with their translation.
- Windows: floating lyrics above other windows, and an optional Discord status.
- Android: background playback, a sleep timer, recently added songs, and a choice of which folders to show.

**Download**
- Paste a link to a YouTube or Spotify song, album or playlist, or search by artist and title.
- Covers and synchronized lyrics are added, and the songs go straight into the library.
- MP3, M4A, FLAC, WAV or OGG on Windows; MP3 on the phone, or the other formats with a connected computer.

**Edit**
- Change titles, covers and lyrics, trim, and convert between formats.
- Time lyrics line by line. On Windows, an AI model can write a first draft for you to correct.

A new Android interface that needs much less memory is being tested. Turn it on in *Settings → New interface*; you can switch back at any time.

## Questions

<details>
<summary><b>“MusicDesk 原生窗口启动失败” – the window does not open (version 0.4.0)</b></summary>

Use 0.5.0 or newer. To keep 0.4.0: delete the unzipped folder, right-click the ZIP → *Properties* → tick *Unblock* → *OK*, and unzip it again.
</details>

<details>
<summary><b>A download fails</b></summary>

YouTube and Spotify change often. Check for a newer version first. If it still fails, [report it](https://github.com/shengpeiyap/music_downloader/issues/new/choose) with the message you saw.
</details>

<details>
<summary><b>How do I connect the phone to the computer?</b></summary>

You only need this for the other formats and a few other tasks. Run the computer part [from source](CONTRIBUTING.md#run-from-source) with `start_lan.bat`, and enter the address and token it shows in the phone's settings. Use it only on a private Wi-Fi that you trust, and never open its port to the internet.
</details>

<details>
<summary><b>What is sent over the internet?</b></summary>

Your audio files are not uploaded to an online service. A search sends what you typed or the song's details to the services that answer it, such as MusicBrainz, LRCLIB, YouTube and Spotify. With a connected computer, the phone sends it the files it should work on.
</details>

Something else? See [Support](SUPPORT.md). Please report security problems [privately](SECURITY.md).

## For developers

One web page is shared by both apps. On Windows a local Python service does the work; on Android it is Java, with Python inside the app. [CONTRIBUTING.md](CONTRIBUTING.md) explains how to run, build and test MusicDesk. The architecture is described in [AGENTS.md](AGENTS.md) (in Chinese).

## License

MusicDesk's source code is under the [MIT License](LICENSE). The packages for Windows and Android also contain software by other people, some of it under the GPL, so each package as a whole is distributed under the GPL, version 3. [THIRD_PARTY_NOTICES.txt](THIRD_PARTY_NOTICES.txt) lists the components, their licenses and where to get their source.

MusicDesk is not affiliated with YouTube, Spotify, MusicBrainz, LRCLIB or any other service. Only download and edit audio that you own or are allowed to use, and follow your local law and the terms of each service.
