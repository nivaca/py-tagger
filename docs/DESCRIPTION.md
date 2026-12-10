How py-tagger was made
======================

py-tagger is an Android app that edits the tags of music files (MP3, M4A,
FLAC, Ogg Vorbis and Opus), one file or many at once, without ever
rewriting their sound. Nicolas Vaughan made it in December 2026. Like
py-record, it has no desktop version behind it, but it was built in the same
way as my other programs, and it took its build and its release tools from
py-record; the current one is 1.1. Here I explain how it was made, in
eleven stages.

py-tagger is free software, under the GNU General Public License, version
3 or later. It carries only the Kotlin standard library (Apache License
2.0); everything else it uses is part of Android, and its readers and
writers of tags are its own. `docs/THIRD-PARTY.md` lists this, with the
documents its file formats follow and the tools that build and test the
app.

Nicolas Vaughan is Associate Professor of Literature at the School of Arts
and Humanities of the Universidad de los Andes, Bogotá, Colombia.


1. What a tag editor must not do
--------------------------------

I wanted a simple editor of tags for the phone, for the files I keep
there: the usual fields, the cover, several files at once, numbering
tracks, and the two passages between file names and tags. Before any of
that, though, came a list of things it must not do. A music file is often
the only copy of a recording, and a tag editor writes into it. So the
sound must never be touched, and this must be checked, not assumed; a save
must be undoable; nothing must be written before the changes are shown and
confirmed; and the date of the file should stay as it was, so that players
and synchronising programs do not take it for a new file.

The formats were chosen for what is common on a phone: MP3 with ID3v2,
M4A with AAC or ALAC, FLAC, Ogg Vorbis and Opus. WAV and AIFF were left
out; their tags are rare and little read. The app does not use the
internet: no lookups of albums, no covers fetched.

The first real decision was to write the tags with my own code and not
with a library. The known Java library for this is large, has a long
history of its own, and changes files in ways I could not check one by
one. Writing a reader and a writer for each format meant more work, but it
also meant that every byte written was one I had decided to write, which
fits the list above better. The formats are well described in public
documents (stage 3 to 5), and the tests compare what the app writes with
what other programs read.


2. One model for five formats
-----------------------------

Each format names its fields in its own way: `TIT2` in ID3, `TITLE` in a
Vorbis comment, `©nam` in an MP4 item list. I chose not to translate them
into one set of names at the bottom. A tag is a list of items, each a key
of its format and a value (`TIT2 = Song`), plus its pictures and an
"opaque" list for what the app does not understand. A layer above
(`Fields`) knows that the title is `TIT2`, `TITLE` or `©nam`, and the
editor speaks only to that layer. This way the advanced view can show the
raw keys as they are, and a tag the app does not know (a private ID3
frame, a binary MP4 item) passes through a save untouched.

The raw keys follow the conventions of Mutagen, the Python library that
the tests use to read the files: an ID3 comment is `COMM:description:lang`,
a user text frame `TXXX:description`, a free-form MP4 item
`----:mean:name`. Only its documentation and the keys it prints were read;
no code was taken.

The other half of the model is the file. Every format is seen as a head
(where the tags are, at the start), the audio, and a tail (an ID3v1 tag, or
MP4 atoms after the sound). A save makes a new head and tail and leaves the
audio as it is. If the new head has the same size as the old, the save
writes only the head, in place; this is possible most of the time because
all these formats keep some padding after their tags for that purpose, and
py-tagger keeps 4 KB of it when it has to write a new head. If the head
grows or shrinks, the file is written again in a temporary file (new head,
the same audio bytes copied, new tail) and then copied back.


3. ID3
------

ID3v2 is the oldest and the least regular of the five. Version 2.2 has
three-letter frame names; 2.3 has four letters and sizes in plain
integers; 2.4 has sizes in "syncsafe" integers, seven bits per byte, which
some programs nevertheless write as plain ones. There is unsynchronisation,
of the whole tag in 2.2 and 2.3 and of each frame in 2.4; frames may be
compressed with zlib; text may be Latin-1, UTF-16 with or without a byte
order mark, or UTF-8. The reader handles all of these, and normalises the
older frames to the names of 2.4, so that the rest of the app sees one
kind of ID3. The date of 2.3, spread over `TYER`, `TDAT` and `TIME`,
becomes one `TDRC`; a genre written as `(17)` or `17` becomes "Rock", from
the list of ID3v1 genres.

When it reads a 2.4 tag with plain sizes, the reader notices it because
the frames do not line up, and reads the sizes the other way. This is the
commonest fault of tags written by old programs.

For writing, the version is a setting, 2.3 by default, since more players
read it than 2.4. In 2.3 several values in a field are joined with a "/",
and the date is split again into its three frames; in 2.4 they are
separated by a null byte. Text goes as Latin-1 when it can, otherwise as
UTF-8 in 2.4 and as UTF-16 in 2.3, which has no UTF-8. Encrypted frames
cannot be rewritten without their key, so a file with one is refused, with
a message. An ID3v1 tag at the end of the file is updated if it is there,
and never added: few players still need it, and adding it would make the
tail of the file grow for nothing.


4. FLAC, Ogg Vorbis and Opus
----------------------------

These three use Vorbis comments, a simple list of `KEY=value` lines, and
put the cover in a `METADATA_BLOCK_PICTURE` (in FLAC a block of its own, in
Ogg a comment with the picture in base64). FLAC was the simplest: its
metadata blocks come one after another before the audio, with a PADDING
block that can absorb a change of size. The other blocks (STREAMINFO, the
seek table, the cue sheet, application blocks) are copied as they are.

Ogg was the hardest. In an Ogg file the comment packet is spread over
pages, each with a sequence number and a CRC, and the audio pages that
follow are numbered after them. If the new comments need one page more or
one page less, every page of the audio must get a new number and a new
CRC, though its content stays the same. py-tagger does this when it copies
the audio in the rewritten file, and then compares the audio page by page,
leaving out only the numbers and the CRC.

The first tests showed a problem with smaller changes too. Ogg comments
have no padding of their own, so a title made one letter shorter moved the
whole audio by one byte, and the file was always written again. Vorbis
allows padding after the comments, and Opus allows it after its own
header, so py-tagger now computes a padding that keeps the head of the
file at the same size and the same number of pages, whenever that is
possible, and writes in place.


5. MP4
------

An M4A file is a tree of atoms. The tags live in `moov/udta/meta/ilst`, as
items with a type (text, integer, image, binary) and, in the free-form
items of iTunes, a "mean" and a "name". The track and disc numbers are
pairs of integers, and the genre may be a number from the ID3 list. The
reader turns all this into items of the model; numeric items keep their
type and their width, so that a BPM of two bytes is written again with two
bytes.

The difficulty of MP4 is that `moov` also holds the table of where each
chunk of sound starts (`stco`, or `co64` for big files), counted from the
start of the file. When `moov` comes before the sound (the "fast start"
files, made for streaming) and grows, every one of those offsets must be
moved by the same amount. py-tagger does this, and the tests check that
the sound of such a file still decodes to the same samples. To avoid it in
the common case, it keeps a `free` atom after `ilst` and uses it as
padding, as other tag editors do. Fragmented MP4 files, which keep their
indexes elsewhere, are refused for now.


6. Saving safely
----------------

The save itself follows the list of stage 1. Before writing, py-tagger
reads the file again and compares it with what it read when the editor was
opened; if another program changed it in the meantime, it stops. Then it
keeps a copy of the old head and tail, writes, and reads the file once
more: the new tags must read back, and a digest of the audio (SHA-256 of
the audio bytes, or of the content of each Ogg page) must be equal to the
one before. If anything fails, the old head and tail are written back.

The copies of the last save are also kept in the app's own folder, with
the URI of each file and its audio digest. "Undo last save" writes them
back, but only after checking that the audio of each file is still the
same, so that an undo can never put an old head in front of other sound.
The last renaming is kept in the same place, so that it can be undone too.

Before the save, a dialog shows what will change, field by field
("Album: — → «Test album»"), with the cover and the number of other raw
tags changed. A setting skips it, for those who prefer speed.


7. Files on Android
-------------------

Since Android 10, an app cannot simply open the files of the music folder
for writing. py-tagger uses the Storage Access Framework: the folder is
chosen once with Android's own picker, the permission is kept, and the
browser of the app lists that folder and its subfolders. Files are opened
for reading and writing through a file descriptor, and read and written
with `pread` and `pwrite` at the offsets the save needs, as with any file.
"Open with" and "Share" from other apps also work, for files those apps
let it write.

The date of a file was the one point Android did not allow. Through the
Storage Access Framework there is no way to set it, and
`File.setLastModified` works only for an app that has "All files access".
I tried it on the phone: without the permission the date changed to the
time of the save, and with it the old date was kept to the second. So
the app asks for nothing at the start; after the first save that could
not keep a date, it says so and offers to open the page of the permission,
or to stop trying. On Android 10 the permission does not exist, and the
offer is not made.


8. The window
-------------

The window follows that of my other Android apps: the framework's own
views, no AndroidX, light or dark as the phone. The main screen is the
folder browser, with the format, artist and title of each file, read in
the background. A long touch starts a selection, with Edit, Number the
tracks, File name → tags and Tags → file name.

The editor shows the basic fields, with "More fields" for the rest; track
and disc go in pairs with their totals. With several files, a field that is
the same in all shows its value, and one that differs is empty, marked
"different: kept", and left alone unless something is written in it. The
cover has a menu to choose an image, save it, or remove it. The advanced
view (for one file) lists every item, picture and unknown frame, and lets
any item be edited, deleted or added, with the key checked for its format.

The patterns of the two passages between names and tags use placeholders
such as `%track%`, `%artist%` and `%title%`, and show at once what the
first file would give. When tags become a name, an empty field would leave
loose separators ("- Title.flac"), so these are removed.

Trying the app on a phone (a Moto g55 with Android 16) found some things
the tests could not. The keyboard corrected the raw keys typed in the
advanced view ("MOOD" became "MODO"), so that box now takes text as it is
typed. On Android 13 and later the back gesture closed the editor without
asking about unsaved changes, because it no longer calls the old method;
the editor now registers its own callback. A selection of many files made
a long list of names at the top of the editor, now cut at two lines. And
the keyboard stayed open over the confirmation dialog.


9. Building and releasing
-------------------------

The build and the release tools came from py-record, which had them from
py-metronome and py-tuner for Android: Gradle with R8, the APK copied to
`dist/` with an OpenPGP signature, `tools/test.sh` to run the tests in
parallel, `tools/release.py` to publish a version (tests, version, signed
tag, signed APK, `SHA256SUMS`, every signature checked with only the public
key, the release on GitHub, the APK in my F-Droid repository, the source
on Zenodo), and the recipe for F-Droid. They were copied and adapted, with
a new Android signing key for the app.

The first release, 1.0, came out on 10 December 2026: a new repository on
GitHub, the APK and its signatures there, py-tagger added as the eighth
app of my F-Droid repository, and the source of the tag on Zenodo, whose
concept DOI, 10.5281/zenodo.25057872, leads always to the newest version.


10. Folders, search and the next file
-------------------------------------

After the first release I used the app on my own music, and the first
thing missing was work on many folders at once: an artist with several
albums, each in its folder, had to be done one folder at a time. So the
browser now lets a folder be selected like a file, by a long touch, and a
selected folder stands for every audio file under it, at any depth. The
folders are only searched when an action is chosen, in the background and
with a bar that can be cancelled; their own files come first, then their
subfolders, in the order of the list. More than 1,000 files at once are
refused with a message, since the tags of every file, covers included, are
read into memory before anything is written, and a phone has not so much
of it.

Each action had to decide what a folder means for it. Numbering starts
again at 1 in each folder, with the total of that folder, because one
folder is usually one album; the list to confirm shows the name of each
folder above its files. The patterns of File name → tags learnt to read the
folders: each "/" stands for one folder above the file, so that
`%artist%/%album%/%track% - %title%` takes the artist and the album from
the two folders over a file, and the preview shows the file with those
folders. A placeholder never crosses a "/". Tags → file name still only
renames a file inside its own folder, and two files of the same folder may
not get the same name.

Then came three smaller things. Find and replace changes a text in one
field, or in every text field (title, artist, album, album artist, genre,
composer and the like, but not numbers, dates, comments or lyrics), with a
plain text or a regular expression, and can change the case afterwards
(Title Case, sentence case, lower or upper). It shows at once how many
files change and how. The list can be filtered, by the name of a file or
by its artist and title, without accents or case mattering; and sorted by
name, title, artist, track number or date. Sorting brought out that "Fugue
No.10" came before "Fugue No.2"; names and titles are now compared with
the numbers in them by their value. Last, a file opened from the list
shows in the editor where it is ("3 of 12"), with two arrows to go to the
previous or the next file of the list, asking first about unsaved changes.

Going up a folder was the last thing to change. It was done by touching
the path under the title, which had a small "↑" but did not look like
something to touch. The browser now has the arrow at the left of the
toolbar that Android apps use to go up, shown only below the chosen
folder, and each folder of the path above the one shown is a link that
goes straight back to it.

I tried all of it on the phone with a small tree of test files in three
formats, without saving anything, since a save there would have taken the
place of a real one in "Undo last save": each action was followed up to
its confirmation, and the files were checked afterwards to be byte for byte
as before. This found that the keyboard stayed open when moving to the next
file, and that the label of "every text field" was cut in its menu.


11. Ideas from Kid3
-------------------

Kid3, by Urs Fleisch (GPL 2 or later), is the desktop tagger I know best,
and I went through its handbook and its interface for Android to see what
py-tagger still lacked for work on whole albums. No code was taken from
it: it is written in C++ on Qt and TagLib, and py-tagger has its own
readers of tags. What came were ideas, eight of them, each shaped to the
way py-tagger already worked (a preview, a list of changes to confirm, and
"Undo last save").

The tags of one file can be copied and pasted onto other files or folders,
choosing the fields; the title, the track number, the ISRC and the lyrics
are not chosen at first, since they seldom are the same in two files of an
album. Fields can be filled from other fields: a text is made from some
fields with a pattern, and read with another, in the same way as a file
name is read. Three ways come ready (the track number from a title like
"01 Intro", a title "Artist - Title" split in two, and the artist copied
to the album artist), and a fourth is one's own. For that, the placeholders
of the patterns grew to every field but the lyrics, and a placeholder that
reads plain text may now take a "/", which in a file name parts folders.

A track list can be pasted, one title a line, and its titles go to the
selected files in their order. Lists copied from a booklet or a web page
come with numbers and times around the titles, and these are removed; the
numbers at the start only if every line has one, since otherwise "99
Luftballons" would lose part of its name. Numbering can now start at
another number, write two digits, or set only the totals.

Selected folders can be renamed from the tags of their files: each
placeholder takes the value that all the files share, or nothing if they
differ. That made the patterns need parts that disappear when they are
empty, so text in brackets now appears only if its placeholders have a
value: `%albumartist% - %album%[ (%year%)]` gives no empty parentheses for
an album whose files have different years. Brackets without placeholders
stay as they are, as in "[Live]". A selection can also become an `.m3u`
playlist, written in the folder shown, with paths relative to it. And
"Show" in the menu keeps in the list only the files with missing tags
(title, artist, album, date, track or genre), or those without a cover.

On the phone, with my own music, I took each of these up to its
confirmation and cancelled it there, and wrote one playlist, which I read
and then deleted. Two labels were too long for their menu, and a count said
"1 titles"; the dialogs where text is typed no longer close with a touch
outside them, which lost a track list once.


Testing
-------

There are 41 tests in Kotlin, run on the JVM, and 20 in Python. They use
samples of every format made with FFmpeg: MP3 with ID3v2.3, and with 2.4
and an ID3v1 tag; FLAC; Ogg Vorbis; Opus; M4A with AAC, with the sound
before and after `moov`, and with ALAC. Each sample is read, written with
new tags, and read again, by py-tagger and by Mutagen; its sound is decoded
by FFmpeg before and after and must be the same; undo must give back the
same bytes as before; small changes must leave the audio at its place, and
big pictures must move it and still keep it intact; both versions of ID3
are written and checked; ID3v1 is kept up to date; raw items survive; and
removing every tag leaves a valid file. Other tests build by hand the cases
the samples do not have: ID3v2.2, unsynchronised and compressed frames,
2.4 tags with plain sizes, UTF-16 text and numbered genres; Ogg pages
checked for their CRC and numbering after a change of size; FLAC files
checked with `flac -t`; and the patterns (those that read folders too),
find and replace with its changes of case, the order of names with numbers,
the tools that came from Kid3 (optional parts of patterns, fields from
fields, track lists, numbering, names of folders, playlists, the filter of
missing tags),
the sizes of images, files that are not audio, the settings and the undo
history in their JSON, the list of changes, the Spanish of every text, and
the licences.

The app was also tried on the phone, through `adb`: the browser, the
editor of one file and of several, the advanced view, a cover added and
found byte for byte in the file, numbering of an Ogg and an Opus file
(their sound checked again on the computer), both passages between names
and tags, undo of a save and of a renaming (the files back to their
checksums), a file opened from another app, the Spanish interface, and the
dates kept with "All files access". For the folders, the search, the
sorting and the arrows of the editor, see the tenth stage, and for the
tools from Kid3, the eleventh.

Without the texts of `LICENSES/`, the documentation, the sample files and
Gradle's wrapper, py-tagger has 77 files of its own (code, layouts, texts,
icons, build files, the store texts, tests and tools) with about 10,000
lines: 5,760 of Kotlin in the app, 840 in its tests and 2,090 in the tools.
