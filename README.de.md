# Play Me

🇬🇧 [English version](README.md)

![Play Me – Startseite mit Weiterschauen](screenshots/01-start.jpg)

**Play Me** ist ein Video- und Musik-Player für Android TV. Er spielt Filme, Serien und Musik von **USB-Sticks und Festplatten** und von Netzwerkfreigaben über **SMB, NFS und DLNA** – mit Weiterschauen, Vorschaubildern, Kapiteln und ruhigem dunklem Design mit Gold-Akzenten. Entstanden ist er, weil mir kein anderer Player gefallen hat oder so funktioniert hat, wie ich es wollte.

Play Me ist eine eigene App. Sie läuft mit jedem Launcher und nutzt denselben Player und dasselbe Design wie der [Amoenus Launcher](https://github.com/Lutor-pl/Amoenus-Launcher-2.0).

**Getestet auf:** Philips UHD Android TV, Android 11

## Funktionen

### Quellen
- **USB**-Sticks und -Festplatten, erkannt gleich nach dem Einstecken
- **SMB** (Windows, Samba, NAS) mit Benutzer und Passwort – Passwörter werden verschlüsselt auf dem Gerät gespeichert
- **NFS** (Linux, Unraid, NAS) ohne Passwort – die Freigabe braucht die Option `insecure`
- **DLNA / UPnP**-Medienserver, werden im Netzwerk von selbst gefunden
- Langer Druck (1 s) auf eine Freigabe im Seitenmenü entfernt sie samt ihren Weiterschauen-Einträgen

### Weiterschauen
- Eine Reihe pro Quelle auf der Startseite, mit großem Vorschaubild und Restzeit
- Gespeichert wird nach 5 Sekunden
- Eine abgezogene USB-Platte wird nur ausgeblendet – wieder eingesteckt, ist die Reihe mit allen Stellen wieder da. Platten, die man nicht mehr hat, lassen sich im Seitenmenü entfernen
- Langer Druck auf eine Kachel: weiterschauen, von vorn, Trailer auf YouTube, als gesehen/ungesehen markieren

### Ordner
- Ordner links, Dateien rechts, Vorschaubild des gewählten Films
- Vorschaubilder kommen von 30 % des Films, schwarze Balken werden abgeschnitten und das Bild mittig auf 16:9 gebracht
- Suche über alle Quellen (Namen werden im Hintergrund eingelesen)

### Player
- mpv und Media3 (Android-Player), zuerst Direct Play
- **Automatischer Decoder je Gerät:** „Android-Player + Zeitreparatur“, „Chip mit mpv“ oder „Software mit mpv“ wird passend zu Fernseher und Datei gewählt (z. B. Xvid/AVI, Dolby TrueHD). Eine eigene Wahl lässt sich je Ordner merken
- **Symbole in der Leiste:** wählbare Symbole links über dem Fortschritt für Anzeigemodus, Bild, Datenfluss, Testanzeige und Decoder; das Datenfluss-Fenster sitzt unten rechts
- **Begrenzter Puffer:** höchstens eine Minute oder 150 MB, je nachdem, was zuerst erreicht wird – schont den Speicher kleiner TV-Boxen
- Ton-Durchleitung an AV-Receiver (Dolby Digital, Dolby Digital+ mit Atmos, DTS – je nachdem, was Fernseher und Receiver annehmen)
- Kapitel mit Vorschaubildern, Vorspann überspringen, nächste Folge
- Bildformat: Original, Füllen, Strecken, Zoom (auch nur waagerecht oder senkrecht)

### Musik
- Spielt Audiodateien aus allen Quellen: alle abspielen, zufällig, wiederholen
- Fortschrittsbalken, mit ◀ ▶ spulen
- Nach 20 Sekunden läuft im Hintergrund die Animation „Aurora“ – gemacht für OLED-Fernseher
- Die Musik hört auf, wenn man die App verlässt

### Sprachen
Deutsch, Englisch, Polnisch, Italienisch, Französisch, Spanisch, Niederländisch, Portugiesisch, Türkisch und Tschechisch. Play Me folgt der Sprache des Fernsehers; ist der Amoenus Launcher der Startbildschirm, gilt dessen Sprache.

## Festplattenformate

Play Me liest, was der Fernseher einbindet: FAT32 und exFAT fast überall, NTFS je nach Hersteller (auf vielen TVs nur lesen). Linux-Formate (ext4) und Apple-Formate (HFS+, APFS) bindet Android TV meist nicht ein. Für große Platten am besten exFAT mit GPT.

Gleich nach dem Einstecken liest Android die Platte für seine Mediendatenbank ein. Bei vielen Dateien dauert das bis zu einer Minute; Ordner öffnen sich in der Zeit etwas langsamer.

## Screenshots

| | |
|---|---|
| ![Quellen](screenshots/02-sources.jpg) | ![Ordner](screenshots/03-folder.jpg) |
| ![Menü bei langem Druck](screenshots/04-continue-menu.jpg) | ![Freigabe hinzufügen](screenshots/05-add-share.jpg) |

*Alle Titel, Freigaben und Bilder in den Screenshots sind erfunden.*

## Vorschau zum Ausprobieren

**[Direkt im Browser ausprobieren →](https://lutor-pl.github.io/Play-Me/vorschau/)** – eine kleine bedienbare Vorschau von Play Me (Weiterschauen, Seitenmenü mit Quellen, Ordner, Suche, Player mit Kapiteln und Musik mit der Aurora-Animation). Pfeiltasten, Enter und Esc – Enter lange halten öffnet das Menü bei langem Druck –, am Handy antippen. Quelle: [`vorschau/index.html`](vorschau/index.html). Alle Inhalte sind erfunden.

## Installation

Die APK unter [Releases](https://github.com/Lutor-pl/Play-Me/releases) laden und auf dem Fernseher installieren, z. B. mit einem Dateimanager vom USB-Stick oder per ADB:

```
adb connect DEINE-TV-IP
adb install Play-Me-1.0.69.apk
```

Ab Android 5.0 (mpv braucht Android 8).

## Selbst bauen

Der Code liegt in zwei Modulen: `playme` (die App) und `app` (Player, Design und Übersetzungen, gemeinsam mit dem Amoenus Launcher). Bauen mit:

```
./gradlew :playme:assembleRelease
```

Ohne `keystore.properties` wird die Release-Fassung mit dem Debug-Schlüssel signiert.

## Autor

Entwickelt von **Lutor** · [github.com/Lutor-pl](https://github.com/Lutor-pl)

## Datenschutz

Siehe [PRIVACY.md](PRIVACY.md) – Play Me sammelt keine Daten.
