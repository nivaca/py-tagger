# Changelog

All notable changes to py-tagger, an editor of the tags of music files for
Android. The source is on [GitHub](https://github.com/nivaca/py-tagger).

## Unreleased

- The Zenodo deposit holds the source of the tag as a `.zip`
  (`py-tagger-VERSION-source.zip`, made by `git archive`), with its
  signature, a signed `SHA256SUMS` and the public key; before, it was a
  `.tar.gz`. `tools/zenodo.py` still takes a deposit with a `.tar.gz`, as
  older drafts have.

## 1.1 — 2026-12-10

- Folders can be selected like files: a selected folder stands for every
  audio file under it, in its subfolders too (up to 1,000 files at once).
- Numbering starts again at 1 in each folder, with the total of that
  folder.
- In File name → tags, each "/" of the pattern stands for a folder above
  the file, as in `%artist%/%album%/%track% - %title%`.
- Find and replace in one field or in every text field, with plain text or
  a regular expression, and a change of case after it (Title Case,
  sentence case, lower, upper); a preview shows what changes.
- The list can be filtered by name, artist or title, and sorted by name,
  title, artist, track number or date. Numbers in names sort by their
  value ("No.2" before "No.10").
- Copy the tags of one file and paste the fields chosen (and the cover)
  onto other files or folders.
- Fill fields from other fields: the track number from a title like
  "01 Intro", an "Artist - Title" split in two, the artist copied to the
  album artist, or a way of one's own.
- Titles from a track list pasted as text, with the numbers and times
  around them removed.
- Rename the selected folders from the tags of their files, as in
  `%albumartist% - %album%[ (%year%)]`.
- Write an `.m3u` playlist of the selected files or folders.
- Numbering can start at another number, write two digits (01), or set
  only the totals.
- "Show" in the menu keeps only the files with missing tags, or those
  without a cover.
- In Tags → file name, text in brackets appears only if its placeholders
  have a value; every field of "More fields" (but the lyrics) is now a
  placeholder.
- These ideas come from Kid3, by Urs Fleisch.
- Going up: an arrow in the toolbar goes up one folder, and the folders
  of the path under the title can be touched to go straight back to them.
- A file opened from the list shows its place in it ("3 of 12"), and two
  arrows go to the previous or the next file, asking first about unsaved
  changes.

## 1.0 — 2026-12-10

The first version.

- Reads and writes the tags of MP3 (ID3v2.2, 2.3 and 2.4, and ID3v1 where
  the file has it), M4A (AAC and ALAC), FLAC, Ogg Vorbis and Opus, with its
  own code.
- Never rewrites the audio: after each save it reads the file again and
  checks that the sound is the same, bit for bit, or puts the file back.
- A folder browser over a folder chosen once; files can also be opened from
  other apps ("Open with", "Share").
- The usual fields and ten more, several values in a field, the cover (add,
  save as an image, remove), and an advanced view of every raw tag of a
  file, to edit, delete or add them.
- Several files at once: edit their common fields, number their tracks,
  fill their tags from their names, or name them from their tags.
- A list of the changes before each save, and undo of the last save or
  renaming.
- ID3v2.3 or 2.4 when writing MP3, as set; file dates kept when the app has
  all files access.
- In English and Spanish; light and dark.
