Software libre que usa py-tagger
================================

*(English: [THIRD-PARTY.md](THIRD-PARTY.md))*

py-tagger es software libre, bajo la Licencia Pública General de GNU,
versión 3 o posterior (GPL-3.0-or-later). Esta página reúne lo que el APK
lleva de otros, lo que se tomó de los demás programas del autor y de otros
proyectos libres, los documentos que siguen sus formatos de archivo y las
herramientas que lo compilan, lo prueban y lo publican. Las licencias van
con su identificador SPDX, como las declara cada proyecto.


Lo que lleva el APK
-------------------

| Software | Versión | Licencia | Copyright | Para qué |
|---|---|---|---|---|
| [Biblioteca estándar de Kotlin](https://kotlinlang.org) | 2.2.10 | Apache-2.0 | © JetBrains s.r.o. y colaboradores de Kotlin | El lenguaje de la app |

La licencia Apache 2.0 permite usarla en un programa bajo la GPL 3. Su
texto completo, y el de la GPL, están en [`LICENSES/`](../LICENSES) y en la
app (menú > Licencias). Todo lo demás que usa la app (el selector de
carpetas, el acceso a los archivos, la ventana, la decodificación de las
portadas para mostrarlas) es parte de Android. Los lectores y escritores de
etiquetas son de py-tagger; no usan ninguna biblioteca.


Lo que tomó de otros programas
------------------------------

Son programas del mismo autor, Nicolas Vaughan, bajo la GPL 3 o posterior.

| Programa | Qué se tomó |
|---|---|
| [py-record](https://github.com/nivaca/py-record) | La forma de la app: una ventana sin AndroidX, clara u oscura según el teléfono, el idioma elegido solo para la app, las licencias a la vista en la app; la compilación (Gradle, R8, la copia del APK firmado en `dist/` con su firma OpenPGP), el corredor de pruebas (`tools/test.sh`), las herramientas de publicación (`tools/release.py`, `tools/zenodo.py`, `tools/store_notes.py`, `tools/check_reproducible.py`) y la receta de F-Droid. Código copiado y adaptado. |
| [py-metronome para Android](https://github.com/nivaca/py-metronome-android) y [py-tuner para Android](https://github.com/nivaca/py-tuner-android) | Por medio de py-record, adonde llegaron de ellos: las mismas herramientas de compilación y publicación. |

De otros proyectos libres:

| Proyecto | Autor | Licencia | Qué se tomó |
|---|---|---|---|
| [Mutagen](https://github.com/quodlibet/mutagen) | Joe Wreschnig, Michael Urman, Christoph Reiter y colaboradores | GPL-2.0-or-later | La manera de nombrar las claves en bruto en la vista avanzada: un comentario de ID3 como `COMM:descripción:idioma`, un marco de texto del usuario como `TXXX:descripción`, un elemento libre de MP4 como `----:mean:name`. Solo se leyeron su documentación y las claves que muestra; no se copió código. Mutagen revisa además, en las pruebas, los archivos que escribe py-tagger (véase abajo). |
| [Kid3](https://kid3.kde.org) 3.10.2 | Urs Fleisch | GPL-2.0-or-later | Las ideas de varias herramientas para muchos archivos: copiar las etiquetas de un archivo y pegarlas en otros, llenar campos con otros (el número de pista desde un título, «Artista - Título» separado en dos), títulos de una lista de pistas dada como texto, numerar desde un número elegido o poner solo los totales, nombrar una carpeta según las etiquetas de sus archivos, una lista de reproducción de la selección, un filtro de archivos con etiquetas incompletas, y partes de un patrón que solo aparecen si sus campos tienen valor. Solo se leyeron su manual y su interfaz; no se copió código. |


Documentos que sigue
--------------------

Para estos no se copió ni se leyó código; py-tagger sigue las descripciones
publicadas de los formatos.

| Documento | Para qué |
|---|---|
| *ID3 tag version 2*, *ID3 tag version 2.3.0* e *ID3 tag version 2.4.0* (estructura principal y marcos nativos), M. Nilsson y otros, id3.org | Las etiquetas ID3v2 de los MP3: la cabecera, los marcos, la desincronización, la compresión, las codificaciones del texto |
| La etiqueta ID3v1 e ID3v1.1, y su lista de géneros con los añadidos de Winamp (id3.org) | La etiqueta ID3v1 al final de los MP3, y los géneros que ofrece el editor y que se leen de los marcos `TCON` numerados |
| ISO/IEC 11172-3 y 13818-3 (audio MPEG), y las cabeceras Xing/Info y VBRI tal como las escriben los codificadores | La duración, la tasa de bits y la frecuencia de los MP3 |
| ISO/IEC 14496-12 (*ISO base media file format*) y el *QuickTime File Format* de Apple (lista de elementos de metadatos) | Los átomos de los M4A, la lista `ilst`, los desplazamientos `stco` y `co64` |
| [RFC 9639](https://www.rfc-editor.org/rfc/rfc9639), *Free Lossless Audio Codec (FLAC)* | Los bloques de metadatos de los FLAC, y el bloque de imagen |
| [RFC 3533](https://www.rfc-editor.org/rfc/rfc3533), *The Ogg Encapsulation Format* | Las páginas Ogg, su tabla de segmentos y su CRC |
| La *Vorbis I specification* (xiph.org), y los nombres de campo de los comentarios Vorbis (xiph.org) | La cabecera de comentarios de los Ogg Vorbis, y los nombres de los campos en FLAC, Vorbis y Opus |
| [RFC 7845](https://www.rfc-editor.org/rfc/rfc7845), *Ogg Encapsulation for the Opus Audio Codec* | Los paquetes `OpusHead` y `OpusTags` |
| ITU-T T.81 (JPEG) y la especificación de PNG (W3C) | El tamaño de una portada, leído de su cabecera |


Herramientas que lo compilan y lo prueban
-----------------------------------------

| Software | Licencia | Para qué |
|---|---|---|
| [Gradle](https://gradle.org) y su envoltorio (`gradle/wrapper/`, en el código) | Apache-2.0 | Compila la app |
| [Android Gradle Plugin](https://developer.android.com/build) y el SDK de Android (build-tools, plataforma 36) | Apache-2.0 (el SDK bajo la Android Software Development Kit License) | Compila, reduce (R8), firma y revisa el APK |
| [Compilador de Kotlin](https://kotlinlang.org) | Apache-2.0 | Compila la app |
| [JUnit](https://junit.org/junit4/) 4.13.2 | EPL-1.0 | Las pruebas del código en Kotlin |
| [JSON-java](https://github.com/stleary/JSON-java) (org.json) 20250517 | Dominio público | El JSON de los ajustes y del historial para deshacer en las pruebas en la JVM (en Android, el sistema trae el suyo) |
| [Mutagen](https://github.com/quodlibet/mutagen) | GPL-2.0-or-later | Las pruebas leen con él las etiquetas que escribió py-tagger, si está instalado |
| [FFmpeg](https://ffmpeg.org) (`ffmpeg`) | LGPL-2.1-or-later (GPL-2.0-or-later tal como lo compilan casi todas las distribuciones) | Hizo los archivos de muestra de las pruebas; las pruebas decodifican los archivos que escribió py-tagger y comparan su sonido con el del original, si está instalado |
| [FLAC](https://xiph.org/flac/) (la orden `flac`) | GPL-2.0-or-later (la orden; libFLAC es BSD-3-Clause) | Las pruebas revisan los FLAC de py-tagger con el decodificador de referencia, si está instalado |
| [Python](https://www.python.org) | PSF-2.0 | Las herramientas de publicación y sus pruebas, y las llamadas a Mutagen en las pruebas |
| [GnuPG](https://gnupg.org) | GPL-3.0-or-later | Firma el APK, `SHA256SUMS` y la etiqueta |
| [gh](https://cli.github.com) | MIT | Hace las versiones en GitHub |
| [fdroidserver](https://gitlab.com/fdroid/fdroidserver) | AGPL-3.0-or-later | Hace el repositorio de F-Droid propio |
| [Inkscape](https://inkscape.org) | GPL-2.0-or-later | Dibuja el icono de las tiendas a partir de su SVG |
