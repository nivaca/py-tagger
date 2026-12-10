py-tagger
=========

Una app de Android que edita las etiquetas de los archivos de música: MP3
(ID3v2, e ID3v1 donde el archivo ya lo tiene), M4A (AAC y ALAC), FLAC, Ogg
Vorbis y Opus. Un archivo o muchos a la vez, también las portadas, y cada
etiqueta en bruto que guarde un archivo. Nunca toca el sonido.

*Read in English: [README.md](README.md).*

Un editor de etiquetas escribe en archivos que muchas veces no tienen
repuesto, así que py-tagger es prudente antes que ingenioso. Lee y escribe
las etiquetas con código propio, un lector y un escritor para cada formato,
y deja el audio donde está siempre que las etiquetas nuevas quepan en el
espacio que tenían las viejas (el relleno que las etiquetas reservan para
eso). Después de cada guardado vuelve a leer el archivo y comprueba que el
sonido sea exactamente el de antes, bit a bit; si no lo es, devuelve el
archivo a como estaba. El último guardado se puede deshacer, además, desde
el menú.


Capturas de pantalla
--------------------

<p>
<a href="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" width="200" alt="Los archivos de una carpeta"></a>
<a href="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" width="200" alt="El editor, con la portada"></a>
<a href="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png" width="200" alt="Cinco archivos editados a la vez"></a>
<a href="fastlane/metadata/android/en-US/images/phoneScreenshots/4.png"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4.png" width="200" alt="Etiquetas a nombre, con vista previa"></a>
<a href="fastlane/metadata/android/en-US/images/phoneScreenshots/5.png"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/5.png" width="200" alt="Todas las etiquetas en bruto de un archivo"></a>
</p>


Instalación
-----------

Pide Android 10 o posterior. No usa internet. Los archivos que edita son
los de una carpeta elegida con el selector de carpetas del propio Android;
no pide nada más, salvo «Acceso a todos los archivos», y solo si se quiere:
Android deja que una app ponga la fecha de un archivo solo con ese permiso,
así que sin él un archivo guardado queda con la fecha del guardado (un
ajuste quita la pregunta). El APK firmado de cada versión está en las
[versiones de GitHub](https://github.com/nivaca/py-tagger/releases).

[![Obtenerlo con Obtainium](docs/img/badge_obtainium.png)](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22io.github.nivaca.pytagger%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2Fnivaca%2Fpy-tagger%22%2C%22author%22%3A%22nivaca%22%2C%22name%22%3A%22py-tagger%22%7D)

Con [Obtainium](https://github.com/ImranR98/Obtainium) el teléfono instala
la versión más nueva y luego cada una sobre la anterior. La insignia añade
la app a Obtainium con un toque, si Obtainium está instalado (el enlace pasa
por la página de redirección de Obtainium, que tiene analítica); sin ella,
se añade a mano en Obtainium, con la dirección
`https://github.com/nivaca/py-tagger`.

También está en mi repositorio de F-Droid, con los mismos APK firmados, así
que uno actualiza al otro: en F-Droid (o Droid-ify, Neo Store), añada el
repositorio `https://nivaca.codeberg.page/fdroid/repo`, cuya clave tiene la
huella `E930B855E234BD2DE4F083D454DA0195549005D91A89309F9A3E5510D71E2E46`;
la página <https://nivaca.codeberg.page/fdroid/> lo añade con un toque.

Cada versión se guarda también en Zenodo, con el código y los mismos
archivos firmados: [10.5281/zenodo.25057872](https://doi.org/10.5281/zenodo.25057872)
(este DOI lleva siempre a la versión más nueva).


Qué hace
--------

- Un explorador de la carpeta elegida una vez (y de sus subcarpetas), con el
  formato y el título y el artista de cada archivo. La flecha de la barra
  sube una carpeta, y la ruta bajo el título vuelve a cualquiera de las de
  arriba. La lista se puede filtrar por nombre, artista o título, y ordenar
  por nombre, título, artista, número de pista o fecha; «Mostrar» deja solo
  los archivos con etiquetas incompletas, o sin portada. Los archivos
  también se pueden abrir desde otra app, con «Abrir con» o «Compartir».
- Los campos de siempre: título, artista, álbum, artista del álbum, fecha,
  pista y disco (cada uno con su total), género (con los géneros de ID3
  para elegir) y comentario. «Más campos» añade compositor, letrista,
  director, agrupación, BPM, sello, copyright, ISRC, codificado por y
  letra. Un campo puede tener varios valores, uno por línea.
- La portada: añadir una desde una imagen (JPEG o PNG, incrustada tal
  cual, sin convertirla), guardarla como archivo de imagen o quitarla.
- Una vista avanzada, para un archivo, de todas sus etiquetas con la clave
  de su formato (`TIT2`, `TXXX:MOOD`, `TITLE`, `©nam`,
  `----:com.apple.iTunes:…`), para editar, borrar o añadir cualquiera. Las
  etiquetas que no conoce se conservan tal como están.
- Varios archivos a la vez: una pulsación larga los selecciona, y Editar
  muestra los campos que comparten; un campo que difiere se conserva como
  lo tiene cada archivo, salvo que se escriba algo en él. También se
  pueden seleccionar carpetas: una carpeta elegida vale por todos los
  archivos de audio que tiene debajo, a cualquier profundidad (hasta 1000
  archivos de una vez).
- Numerar las pistas de los archivos seleccionados en el orden de la
  lista, desde 1 (u otro número) en cada carpeta, con dos cifras si se
  quiere y con el total; o poner solo los totales.
- Nombre → etiquetas y etiquetas → nombre, con un patrón como
  `%track% - %artist% - %title%`, y una vista previa del primer archivo
  antes de hacer nada. En nombre → etiquetas, cada «/» es una carpeta de
  las de encima del archivo: `%artist%/%album%/%track% - %title%`. En
  etiquetas → nombre, el texto entre corchetes aparece solo si sus campos
  tienen valor: `%title%[ (%composer%)]`.
- Copiar las etiquetas de un archivo y pegar los campos elegidos, y la
  portada, en otros.
- Llenar campos con otros: el número de pista desde un título como
  «01 Intro», «Artista - Título» separado en dos, el artista copiado en el
  artista del álbum, o un patrón propio.
- Títulos de una lista de pistas pegada como texto, uno por renglón.
- Nombrar carpetas según las etiquetas de sus archivos, y escribir una
  lista de reproducción `.m3u` de la selección.
- Buscar y reemplazar en un campo o en todos los de texto, con texto
  normal o una expresión regular, y después un cambio de mayúsculas, con
  una vista previa.
- En el editor de un archivo abierto desde la lista, unas flechas pasan al
  archivo anterior o al siguiente de ella.
- Una lista de los cambios para confirmar antes de cada guardado (un
  ajuste puede saltarla), y «Deshacer el último guardado», que devuelve a
  como estaban los archivos del último guardado o cambio de nombre.
- El audio nunca se reescribe: solo cambian las etiquetas del principio
  del archivo (y, en MP3, la etiqueta ID3v1 del final). Cuando las nuevas
  no caben, el archivo se escribe de nuevo alrededor de los mismos bytes de
  audio, y se comprueba.
- ID3v2.3 o ID3v2.4 al escribir MP3 (un ajuste; 2.3 por omisión, que leen
  más reproductores). Lee ID3v2.2, 2.3 y 2.4, también con marcos
  desincronizados o comprimidos. Una etiqueta ID3v1 se actualiza si el
  archivo la tiene, y nunca se añade.
- En inglés y en español, según el idioma del teléfono (o el elegido en
  Ajustes, en Android 13 y posteriores). Claro y oscuro.


Compilación
-----------

Pide un JDK (17 o posterior) y el SDK de Android con la plataforma 36; no
tiene código nativo. Escriba la ruta del SDK en `local.properties`
(`sdk.dir=/home/yo/Android/Sdk`), o defina `ANDROID_HOME`. Con el teléfono
conectado y la depuración por USB activa:

    ./gradlew installDebug
    adb shell am start -n io.github.nivaca.pytagger/.MainActivity

`tools/test.sh` corre todas las pruebas a la vez: las del código en Kotlin,
en la JVM (cada formato leído y escrito, el audio comprobado después de
cada cambio, deshacer, los patrones), y las de las herramientas de
publicación, en Python. Con `python3-mutagen`, `ffmpeg` y `flac`
instalados, las pruebas leen también con ellos los archivos que escribió la
app, y decodifican su audio.


Versiones y firmas
------------------

`./gradlew assembleRelease` hace el APK de publicación, reducido con R8, y
lo copia a `dist/py-tagger-VERSIÓN.apk`, en lugar de los anteriores. Solo
sale firmado si existe el archivo `keystore.properties` en la raíz del
proyecto, con las claves `storeFile`, `storePassword`, `keyAlias` y
`keyPassword`; la clave y ese archivo no están en git. Sin ellos, el APK
sale sin firmar, como en el servidor de compilación de F-Droid.

La copia de `dist/` lleva también una firma OpenPGP,
`dist/py-tagger-VERSIÓN.apk.asc`, si gpg tiene la clave secreta del
proyecto (la de todos mis programas; su mitad pública es
[GPG-KEY-py-tagger.asc](GPG-KEY-py-tagger.asc)). La variable
`PY_TAGGER_GPG_KEY` nombra otra clave; sin la clave, la compilación lo dice
y deja solo la firma de Android. Para comprobar una versión:

    gpg --import GPG-KEY-py-tagger.asc
    gpg --verify py-tagger-VERSIÓN.apk.asc py-tagger-VERSIÓN.apk
    gpg --verify SHA256SUMS.asc SHA256SUMS && sha256sum -c SHA256SUMS
    apksigner verify --print-certs py-tagger-VERSIÓN.apk

El SHA-256 del certificado de Android es
`daf3c45e8849902e80e7fb5b0257391e8d1d7fd6ff0b7a2e4a0bec1bb8f75f9d`.

Una versión nueva se publica con una sola orden, después de escribir lo
nuevo bajo `## Unreleased` en `CHANGELOG.md` y `## Sin publicar` en
`CHANGELOG_es.md`:

    python3 tools/release.py [--version X.Y] [--dry-run] [--yes]

Primero corre todas las pruebas, y se detiene si una falla. Sube
`versionCode` y `versionName` (de 1.0 a 1.1, salvo que `--version` diga otra
cosa; la primera vez, publica la versión escrita en `app/build.gradle.kts`),
pone en esas dos secciones la versión y la fecha de hoy, pone la versión en
`docs/` y escribe las notas para las tiendas. Confirma los cambios (`vX.Y`),
firma la etiqueta y compila el APK firmado desde ella, como pide F-Droid; si
la compilación falla, deshace la confirmación y la etiqueta. Escribe
`build/release/SHA256SUMS` y su firma `SHA256SUMS.asc`, y comprueba cada
firma, y la de la etiqueta, como lo haría quien la baja, solo con la clave
pública; si una falla, no publica nada. Luego sube `main` y la etiqueta a
`origin` (GitHub), hace allí la versión con el APK, `SHA256SUMS`, sus `.asc`
y la clave pública, con notas sacadas del registro de cambios, pone el APK
en mi repositorio de F-Droid y publica el código de la etiqueta en Zenodo.
Pregunta antes de cambiar nada, y `--dry-run` solo dice lo que haría.
Necesita `gh`, `gpg` con la clave del proyecto, un `main` limpio y
`keystore.properties`. Si se detiene después de etiquetar, correrlo otra vez
publica lo que falte, y una versión que GitHub dejó como borrador recibe sus
archivos y se publica. Al final borra `build/release/` y `build/zenodo/`,
porque GitHub y Zenodo ya tienen esos archivos; en `dist/` quedan solo el
APK y su firma.


F-Droid
-------

La descripción, el icono, las capturas y las notas de cada versión para
F-Droid están en `fastlane/metadata/android/` (en inglés y en español;
las capturas, en inglés). La receta de
compilación para el repositorio de F-Droid es
`fdroid/io.github.nivaca.pytagger.yml`: compila la etiqueta `vVERSIÓN`
desde la carpeta `app` y encuentra las versiones nuevas por sus etiquetas.
`tools/check_reproducible.py [VERSIÓN]` comprueba, como lo haría F-Droid,
que la etiqueta vuelve a dar el APK de la versión, salvo la firma.


Documentación
-------------

- Cómo se hizo: [docs/DESCRIPCIÓN_es.md](docs/DESCRIPCIÓN_es.md) (en
  inglés, [docs/DESCRIPTION.md](docs/DESCRIPTION.md)).
- El software libre que usa, los documentos que siguen sus formatos y los
  programas que usan sus pruebas: [docs/TERCEROS_es.md](docs/TERCEROS_es.md).
- Los cambios de cada versión: [CHANGELOG_es.md](CHANGELOG_es.md).


Licencia
--------

py-tagger es software libre: puede redistribuirlo y modificarlo bajo los
términos de la Licencia Pública General de GNU publicada por la Free
Software Foundation, ya sea la versión 3 de la licencia o (a su elección)
cualquier versión posterior (`GPL-3.0-or-later`; véase [LICENSE](LICENSE)).

El APK lleva también la [biblioteca estándar de Kotlin](https://kotlinlang.org)
2.2.10, © JetBrains y colaboradores, bajo la licencia Apache 2.0. Los textos
completos de ambas licencias están en [`LICENSES/`](LICENSES) y en la propia
app (menú > Licencias).

Nicolas Vaughan, nicolasvaughan@proton.me
