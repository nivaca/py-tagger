Open-source software used by py-tagger
======================================

*(Español: [TERCEROS_es.md](TERCEROS_es.md))*

py-tagger is free software, under the GNU General Public License, version 3
or later (GPL-3.0-or-later). This page lists what the APK carries from
others, what was taken from the author's other programs and from other free
projects, the documents its file formats follow, and the tools that build,
test and publish it. Licences are given as SPDX identifiers, as each project
declares them.


What the APK carries
--------------------

| Software | Version | Licence | Copyright | What it is for |
|---|---|---|---|---|
| [Kotlin standard library](https://kotlinlang.org) | 2.2.10 | Apache-2.0 | © JetBrains s.r.o. and Kotlin contributors | The language of the app |

The Apache License 2.0 allows its use in a program under the GPL 3. Its full
text, and that of the GPL, are in [`LICENSES/`](../LICENSES) and in the app
(menu > Licences). Everything else the app uses (the folder picker, the
access to the files, the window, the decoding of the covers to show them) is
part of Android. The readers and writers of the tags are py-tagger's own;
they use no library.


What it took from other programs
--------------------------------

These are programs by the same author, Nicolas Vaughan, under the GPL 3 or
later.

| Program | What was taken |
|---|---|
| [py-record](https://github.com/nivaca/py-record) | The shape of the app: a window without AndroidX, light or dark as the phone, the language chosen for the app alone, the licences shown in the app; the build (Gradle, R8, the copy of the signed APK to `dist/` with its OpenPGP signature), the test runner (`tools/test.sh`), the release tools (`tools/release.py`, `tools/zenodo.py`, `tools/store_notes.py`, `tools/check_reproducible.py`) and the F-Droid recipe. Code copied and adapted. |
| [py-metronome for Android](https://github.com/nivaca/py-metronome-android) and [py-tuner for Android](https://github.com/nivaca/py-tuner-android) | Through py-record, where they came from: the same build and release tools. |

From other free projects:

| Project | Author | Licence | What was taken |
|---|---|---|---|
| [Mutagen](https://github.com/quodlibet/mutagen) | Joe Wreschnig, Michael Urman, Christoph Reiter and contributors | GPL-2.0-or-later | The way the raw keys are named in the advanced view: an ID3 comment as `COMM:description:language`, a user text frame as `TXXX:description`, a free-form MP4 item as `----:mean:name`. Only its documentation and the keys it prints were read; no code was copied. Mutagen also checks, in the tests, the files py-tagger writes (see below). |
| [Kid3](https://kid3.kde.org) 3.10.2 | Urs Fleisch | GPL-2.0-or-later | The ideas of several tools for many files: copying the tags of one file and pasting them onto others, filling fields from other fields (the track number from a title, "Artist - Title" split in two), titles from a track list given as text, numbering from a chosen number or only the totals, renaming a folder from the tags of its files, a playlist of the selection, a filter for files with missing tags, and parts of a pattern that appear only when their fields have a value. Only its handbook and its interface were read; no code was copied. |


Documents it follows
--------------------

No code was copied or read for these; py-tagger follows the published
descriptions of the formats.

| Document | What for |
|---|---|
| *ID3 tag version 2*, *ID3 tag version 2.3.0* and *ID3 tag version 2.4.0* (main structure and native frames), M. Nilsson and others, id3.org | The ID3v2 tags of MP3 files: the header, the frames, unsynchronisation, compression, text encodings |
| The ID3v1 and ID3v1.1 tag, and its list of genres with the additions of Winamp (id3.org) | The ID3v1 tag at the end of MP3 files, and the genres offered in the editor and read from numbered `TCON` frames |
| ISO/IEC 11172-3 and 13818-3 (MPEG audio), and the Xing/Info and VBRI headers as encoders write them | The length, bit rate and sample rate of MP3 files |
| ISO/IEC 14496-12 (*ISO base media file format*) and Apple's *QuickTime File Format* (metadata item list) | The atoms of M4A files, the `ilst` item list, `stco` and `co64` offsets |
| [RFC 9639](https://www.rfc-editor.org/rfc/rfc9639), *Free Lossless Audio Codec (FLAC)* | The metadata blocks of FLAC files, and the picture block |
| [RFC 3533](https://www.rfc-editor.org/rfc/rfc3533), *The Ogg Encapsulation Format* | The Ogg pages, their lacing and their CRC |
| The *Vorbis I specification* (xiph.org), and the Vorbis comment field names (xiph.org) | The comment header of Ogg Vorbis files, and the names of the fields in FLAC, Vorbis and Opus |
| [RFC 7845](https://www.rfc-editor.org/rfc/rfc7845), *Ogg Encapsulation for the Opus Audio Codec* | The `OpusHead` and `OpusTags` packets |
| ITU-T T.81 (JPEG) and the PNG specification (W3C) | The size of a cover, read from its header |


Tools that build and test it
----------------------------

| Software | Licence | What for |
|---|---|---|
| [Gradle](https://gradle.org) and its wrapper (`gradle/wrapper/`, in the source) | Apache-2.0 | Builds the app |
| [Android Gradle Plugin](https://developer.android.com/build) and the Android SDK (build-tools, platform 36) | Apache-2.0 (the SDK under the Android Software Development Kit License) | Builds, shrinks (R8), signs and checks the APK |
| [Kotlin compiler](https://kotlinlang.org) | Apache-2.0 | Compiles the app |
| [JUnit](https://junit.org/junit4/) 4.13.2 | EPL-1.0 | The tests of the Kotlin code |
| [JSON-java](https://github.com/stleary/JSON-java) (org.json) 20250517 | Public Domain | The JSON of the settings and of the undo history in the tests on the JVM (on Android, the system has its own) |
| [Mutagen](https://github.com/quodlibet/mutagen) | GPL-2.0-or-later | The tests read with it the tags py-tagger wrote, when it is installed |
| [FFmpeg](https://ffmpeg.org) (`ffmpeg`) | LGPL-2.1-or-later (GPL-2.0-or-later as most distributions build it) | Made the sample files of the tests; the tests decode the files py-tagger wrote and compare their sound with the original's, when it is installed |
| [FLAC](https://xiph.org/flac/) (the `flac` command) | GPL-2.0-or-later (the command; libFLAC is BSD-3-Clause) | The tests check py-tagger's FLAC files with the reference decoder, when it is installed |
| [Python](https://www.python.org) | PSF-2.0 | The tools of the release and their tests, and the calls to Mutagen in the tests |
| [GnuPG](https://gnupg.org) | GPL-3.0-or-later | Signs the APK, `SHA256SUMS` and the tag |
| [gh](https://cli.github.com) | MIT | Makes the releases on GitHub |
| [fdroidserver](https://gitlab.com/fdroid/fdroidserver) | AGPL-3.0-or-later | Makes the own F-Droid repository |
| [Inkscape](https://inkscape.org) | GPL-2.0-or-later | Draws the icon of the stores from its SVG |
