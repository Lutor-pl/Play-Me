# Play Me

🇩🇪 [Deutsche Version](README.de.md)

![Play Me – start page with Continue watching](screenshots/01-start.jpg)

**Play Me** is a video and music player for Android TV. It plays movies, shows and music from **USB sticks and hard drives** and from network shares over **SMB, NFS and DLNA** – with Continue watching, preview images, chapters and a calm dark look with gold accents. It was made because no other player looked or worked the way I wanted.

Play Me is a standalone app. It works on any launcher and shares its player and design with the [Amoenus Launcher](https://github.com/Lutor-pl/Amoenus-Launcher-2.0).

**Tested on:** Philips UHD Android TV, Android 11

## Features

### Sources
- **USB** sticks and hard drives, detected as soon as they are plugged in
- **SMB** (Windows, Samba, NAS) with user name and password – passwords are stored encrypted on the device
- **NFS** (Linux, Unraid, NAS) without a password – the export needs the `insecure` option
- **DLNA / UPnP** media servers, found automatically on the network
- Long press (1 s) on a share in the side menu removes it, together with its Continue watching entries

### Continue watching
- One row per source on the start page, with a large preview image and the remaining time
- Progress is saved after 5 seconds
- A USB drive that is unplugged is only hidden – plug it back in and the row is back where you left off. Drives you no longer have can be removed from the side menu
- Long press on a tile: resume, play from the start, trailer on YouTube, mark as watched/unwatched

### Browsing
- Folders on the left, files on the right, preview image of the selected movie
- Preview images are taken at 30 % of the movie, black bars are cut off and the picture is centered to 16:9
- Search across all sources (names are indexed in the background)

### Player
- mpv and Media3 (Android player), Direct Play first
- **Automatic decoder per device:** "Android player + time repair", "Chip with mpv" or "Software with mpv" is chosen to fit the TV and the file (e.g. Xvid/AVI, Dolby TrueHD). A manual choice can be remembered per folder
- **Icons in the bar:** optional icons on the left above the progress bar for display mode, picture, data flow, test display and decoder; the data-flow window sits at the bottom right
- **Limited buffer:** at most one minute or 150 MB, whichever comes first – easy on the memory of small TV boxes
- Audio passthrough to AV receivers (Dolby Digital, Dolby Digital+ incl. Atmos, DTS – depending on what the TV and receiver accept)
- Chapters with thumbnails, skip intro, next episode
- Aspect ratio: original, fill, stretch, zoom (also horizontal or vertical only)

### Music
- Plays audio files from every source: play all, shuffle, repeat
- Progress bar you can scrub with ◀ ▶
- After 20 seconds an "Aurora" animation runs in the background – made for OLED TVs
- Music stops when you leave the app

### Languages
German, English, Polish, Italian, French, Spanish, Dutch, Portuguese, Turkish and Czech. Play Me follows the language of the TV; if the Amoenus Launcher is the home screen, it uses the launcher's language.

## Disk formats

Play Me reads whatever the TV mounts: FAT32 and exFAT almost everywhere, NTFS depending on the manufacturer (read-only on many TVs). Linux (ext4) and Apple formats (HFS+, APFS) are usually not mounted by Android TV. For large drives, exFAT with GPT works best.

Right after plugging in a drive, Android scans it for its media database. With many files this can take a minute, and opening folders may be slow during that time.

## Screenshots

| | |
|---|---|
| ![Sources](screenshots/02-sources.jpg) | ![Folder](screenshots/03-folder.jpg) |
| ![Long press menu](screenshots/04-continue-menu.jpg) | ![Add share](screenshots/05-add-share.jpg) |

*All titles, shares and pictures in the screenshots are made up.*

## Interactive preview

**[Try it in your browser →](https://lutor-pl.github.io/Play-Me/vorschau/)** – a small interactive preview of Play Me (Continue watching, side menu with sources, folders, search, player with chapters and music with the Aurora animation). Arrow keys, Enter and Esc – hold Enter for the long-press menu – or tap on a phone. Source: [`vorschau/index.html`](vorschau/index.html). All content is invented.

## Installation

Download the APK from [Releases](https://github.com/Lutor-pl/Play-Me/releases) and install it on your TV, e.g. with a file manager from a USB stick or via ADB:

```
adb connect YOUR-TV-IP
adb install Play-Me-1.0.69.apk
```

Requires Android 5.0 or newer (mpv needs Android 8).

## Building

The code lives in two modules: `playme` (the app) and `app` (player, design and translations shared with the Amoenus Launcher). Build with:

```
./gradlew :playme:assembleRelease
```

Without a `keystore.properties` file the release is signed with the debug key.

## Author

Developed by **Lutor** · [github.com/Lutor-pl](https://github.com/Lutor-pl)

## Privacy

See [PRIVACY.md](PRIVACY.md) – Play Me collects no data.
