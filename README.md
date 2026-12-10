py-tagger
=========

An Android app that edits the tags of music files: MP3 (ID3v2, and ID3v1
where a file already has it), M4A (AAC and ALAC), FLAC, Ogg Vorbis and
Opus. One file or many at once, covers too, and every raw tag a file holds.
It never touches the sound itself.

*Leer en español: [README_es.md](README_es.md).*

A tag editor writes into files that are often irreplaceable, so py-tagger is
careful before it is clever. It reads and writes the tags with its own code,
one reader and writer for each format, and leaves the audio where it is
whenever the new tags fit in the room the old ones had (the padding that
tags keep for that). After each save it reads the file again and checks that
the sound is exactly the same as before, bit for bit; if not, it puts the
file back as it was. The last save can also be undone from the menu.


Screenshots
-----------

<p>
<a href="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" width="200" alt="The files of a folder"></a>
<a href="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" width="200" alt="The editor, with the cover"></a>
<a href="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png" width="200" alt="Five files edited together"></a>
<a href="fastlane/metadata/android/en-US/images/phoneScreenshots/4.png"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4.png" width="200" alt="Tags to file name, with a preview"></a>
<a href="fastlane/metadata/android/en-US/images/phoneScreenshots/5.png"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/5.png" width="200" alt="Every raw tag of a file"></a>
</p>


Installing
----------

It needs Android 10 or later. It does not use the internet. The files it
edits are those of a folder chosen with Android's own folder picker; it asks
for nothing else, except "All files access", and only if it is wanted: Android
lets an app set the date of a file only with that permission, so without it a
saved file gets the date of the save (a setting turns the question off). The
signed APK of each version is in the
[releases on GitHub](https://github.com/nivaca/py-tagger/releases).

[![Get it on Obtainium](docs/img/badge_obtainium.png)](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22io.github.nivaca.pytagger%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2Fnivaca%2Fpy-tagger%22%2C%22author%22%3A%22nivaca%22%2C%22name%22%3A%22py-tagger%22%7D)

With [Obtainium](https://github.com/ImranR98/Obtainium) the phone installs the
newest release and then each new one over the old. The badge adds the app to
Obtainium in one touch, if Obtainium is installed (the link passes through
Obtainium's own redirect page, which has analytics); without it, add the app
in Obtainium by hand, with the address `https://github.com/nivaca/py-tagger`.

It is also in my own F-Droid repository, with the same signed APKs, so each
one updates the other: in F-Droid (or Droid-ify, Neo Store), add the
repository `https://nivaca.codeberg.page/fdroid/repo`, whose key has the
fingerprint `E930B855E234BD2DE4F083D454DA0195549005D91A89309F9A3E5510D71E2E46`;
the page <https://nivaca.codeberg.page/fdroid/> adds it in one touch.

Every release is also kept on Zenodo, with the source and the same signed
files: [10.5281/zenodo.25057872](https://doi.org/10.5281/zenodo.25057872)
(this DOI always leads to the newest version).


What it does
------------

- A folder browser over the folder chosen once (and its subfolders), with
  the format and the title and artist of each file. The arrow in the toolbar
  goes up a folder, and the path under the title goes back to any folder
  above. The list can be filtered by name, artist or title, and sorted by
  name, title, artist, track number or date; "Show" keeps only the files
  with missing tags, or without a cover. Files can also be opened from
  another app, with "Open with" or "Share".
- The usual fields: title, artist, album, album artist, date, track and
  disc (each with its total), genre (with the ID3 genres to choose from)
  and comment. "More fields" adds composer, lyricist, conductor, grouping,
  BPM, label, copyright, ISRC, encoded by and lyrics. A field may hold
  several values, one per line.
- The cover: add one from an image (JPEG or PNG, embedded as it is,
  without converting it), save it as an image file, or remove it.
- An advanced view, for one file, of every tag in it under the key of its
  format (`TIT2`, `TXXX:MOOD`, `TITLE`, `©nam`, `----:com.apple.iTunes:…`),
  to edit, delete or add any of them. Tags it does not know are kept as they
  are.
- Several files at once: a long touch selects them, then Edit shows the
  fields they share; a field that differs is kept as each file has it,
  unless something is written in it. Folders can be selected too: a
  selected folder stands for every audio file under it, at any depth (up
  to 1,000 files at once).
- Number the tracks of the selected files in the order of the list, from 1
  (or another number) in each folder, with two digits if wanted and the
  total; or set only the totals.
- File name → tags and tags → file name, with a pattern such as
  `%track% - %artist% - %title%`, and a preview of the first file before
  anything is done. In file name → tags, each "/" stands for a folder above
  the file: `%artist%/%album%/%track% - %title%`. In tags → file name, text
  in brackets appears only if its fields have a value:
  `%title%[ (%composer%)]`.
- Copy the tags of one file and paste the chosen fields, and the cover,
  onto others.
- Fill fields from other fields: the track number from a title like
  "01 Intro", "Artist - Title" split in two, the artist copied to the album
  artist, or a pattern of one's own.
- Titles from a track list pasted as text, one per line.
- Rename folders from the tags of their files, and write an `.m3u`
  playlist of the selection.
- Find and replace in one field or in every text field, with plain text or
  a regular expression, and then a change of case (Title Case, sentence
  case, lower or upper), with a preview.
- In the editor of a file opened from the list, arrows go to the previous
  or the next file of the list.
- A list of the changes to confirm before each save (a setting can skip
  it), and "Undo last save", which puts back the files of the last save or
  renaming as they were.
- The audio is never rewritten: only the tags at the start of the file
  (and, for MP3, the ID3v1 tag at its end) change. When the new tags do not
  fit, the file is written again around the same audio bytes, and checked.
- ID3v2.3 or ID3v2.4 when it writes MP3 (a setting; 2.3 by default, which
  more players read). It reads ID3v2.2, 2.3 and 2.4, unsynchronised or
  compressed frames too. An ID3v1 tag is updated if the file has one, and
  never added.
- In English and Spanish, as the phone is set (or as chosen in Settings, on
  Android 13 and later). Light and dark.


Building
--------

It needs a JDK (17 or newer) and the Android SDK with platform 36; there is
no native code. Write the path of the SDK in `local.properties`
(`sdk.dir=/home/me/Android/Sdk`), or set `ANDROID_HOME`. With the phone
connected and USB debugging on:

    ./gradlew installDebug
    adb shell am start -n io.github.nivaca.pytagger/.MainActivity

`tools/test.sh` runs all the tests at once: those of the Kotlin code, on the
JVM (every format read and written, the audio checked after each change,
undo, the patterns), and those of the release tools, in Python. With
`python3-mutagen`, `ffmpeg` and `flac` installed, the tests also read the
files the app wrote with them, and decode their audio.


Releases and signing
--------------------

`./gradlew assembleRelease` makes the release APK, shrunk with R8, and copies
it to `dist/py-tagger-VERSION.apk`, replacing the older ones there. It is
signed only if the file `keystore.properties` exists in the root of the
project, with the keys `storeFile`, `storePassword`, `keyAlias` and
`keyPassword`; the key and that file are not in git. Without them, the
release APK comes out unsigned, as on F-Droid's build server.

The copy in `dist/` is also signed with OpenPGP, as
`dist/py-tagger-VERSION.apk.asc`, when gpg has the secret key of the project
(the one of all my programs; its public half is
[GPG-KEY-py-tagger.asc](GPG-KEY-py-tagger.asc)). The variable
`PY_TAGGER_GPG_KEY` names another key; without the key, the build says so
and leaves only the Android signature. To check a release:

    gpg --import GPG-KEY-py-tagger.asc
    gpg --verify py-tagger-VERSION.apk.asc py-tagger-VERSION.apk
    gpg --verify SHA256SUMS.asc SHA256SUMS && sha256sum -c SHA256SUMS
    apksigner verify --print-certs py-tagger-VERSION.apk

The Android certificate's SHA-256 is
`daf3c45e8849902e80e7fb5b0257391e8d1d7fd6ff0b7a2e4a0bec1bb8f75f9d`.

A new version is published with one command, after writing what is new
under `## Unreleased` in `CHANGELOG.md` and `## Sin publicar` in
`CHANGELOG_es.md`:

    python3 tools/release.py [--version X.Y] [--dry-run] [--yes]

It runs all the tests first, and stops if one fails. It raises `versionCode`
and `versionName` (1.0 to 1.1, unless `--version` says otherwise; the first
time, it releases the version written in `app/build.gradle.kts`), gives
those two sections the version and today's date, puts the version in
`docs/`, and writes the notes for the stores. It commits (`vX.Y`), signs the
tag, and builds the signed APK from the tag, as F-Droid needs; if the build
fails, it undoes the commit and the tag. It writes
`build/release/SHA256SUMS` and its signature `SHA256SUMS.asc`, and checks
every signature, and the tag's, as a user would, with only the public key;
if one fails, nothing is published. Then it pushes `main` and the tag to
`origin` (GitHub), makes the release there with the APK, `SHA256SUMS`, their
`.asc` and the public key, with notes taken from the changelog, puts the APK
in my F-Droid repository, and publishes the source of the tag on Zenodo. It
asks before changing anything, and `--dry-run` only says what it would do.
It needs `gh`, `gpg` with the key of the project, a clean `main` and
`keystore.properties`. If it stops after tagging, running it again publishes
what is missing, and a release that GitHub left as a draft gets its files
and is published. At the end it removes `build/release/` and
`build/zenodo/`, since GitHub and Zenodo have those files; `dist/` keeps
only the APK and its signature.


F-Droid
-------

The description, the icon, the screenshots and the notes of each version
for F-Droid are in `fastlane/metadata/android/` (in English and Spanish;
the screenshots in English). The build recipe for
F-Droid's own repository is `fdroid/io.github.nivaca.pytagger.yml`: it
builds the tag `vVERSION` from the folder `app`, and finds new versions by
their tags. `tools/check_reproducible.py [VERSION]` checks, as F-Droid
would, that the tag builds again into the APK of the release, apart from
the signature.


Documentation
-------------

- How it was made: [docs/DESCRIPTION.md](docs/DESCRIPTION.md) (in Spanish,
  [docs/DESCRIPCIÓN_es.md](docs/DESCRIPCIÓN_es.md)).
- The open-source software it uses, the documents its formats follow, and
  the programs its tests use: [docs/THIRD-PARTY.md](docs/THIRD-PARTY.md).
- The changes of each version: [CHANGELOG.md](CHANGELOG.md).


License
-------

py-tagger is free software: you can redistribute it and/or modify it under
the terms of the GNU General Public License as published by the Free
Software Foundation, either version 3 of the License, or (at your option)
any later version (`GPL-3.0-or-later`; see [LICENSE](LICENSE)).

The APK also carries the [Kotlin standard library](https://kotlinlang.org)
2.2.10, © JetBrains and contributors, under the Apache License 2.0. The full
texts of both licences are in [`LICENSES/`](LICENSES), and in the app itself
(menu > Licences).

Nicolas Vaughan, nicolasvaughan@proton.me
