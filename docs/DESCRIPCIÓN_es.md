# py-tagger 1.1: descripción

## Análisis

py-tagger es una app de Android que edita las etiquetas de los archivos de
música: MP3 (ID3v2, e ID3v1 donde ya existe), M4A (AAC y ALAC), FLAC, Ogg
Vorbis y Opus. La hizo Nicolas Vaughan en diciembre de 2026, para los
archivos que lleva en el teléfono. WAV y AIFF quedaron fuera: sus
etiquetas son raras y pocos reproductores las leen.

Los requisitos venían en dos listas. La primera, de lo que debía hacer: los
campos de siempre (título, artista, álbum, artista del álbum, fecha, pista
y disco con sus totales, género, comentario) y otros diez a pedido; la
portada, incrustada tal cual; una vista de todas las etiquetas en bruto,
editable; varios archivos a la vez; numerar pistas; llenar etiquetas a
partir de los nombres de archivo y nombrar archivos a partir de las
etiquetas; elegir los archivos con un explorador de carpetas y recibirlos
de otras apps con «Abrir con» o «Compartir»; inglés y español.

La segunda lista, más importante, era de lo que no debía hacer. Un archivo
de música suele ser la única copia de una grabación, y un editor de
etiquetas escribe en él. Así que el sonido no se toca nunca, y eso se
comprueba en cada guardado; todo guardado se puede deshacer; nada se
escribe sin mostrar antes los cambios y pedir confirmación; la fecha del
archivo se conserva, para que los reproductores y los programas de
sincronización no lo tomen por nuevo. Tampoco usa internet: no busca
álbumes ni descarga portadas.

En MP3, la versión de ID3v2 que se escribe es un ajuste (2.3 por omisión,
que leen más reproductores, o 2.4), y una etiqueta ID3v1 se actualiza si
el archivo la tiene, pero nunca se añade.

Tras la versión 1.0, el uso con una discoteca de verdad pidió más: trabajar
con carpetas enteras y sus subcarpetas (un artista con varios álbumes),
buscar y reemplazar texto en los campos, filtrar y ordenar la lista, y
pasar de un archivo al siguiente sin volver a ella. Después, la lectura
del manual de Kid3 (de Urs Fleisch, GPL 2 o posterior) trajo ocho ideas
más: copiar y pegar etiquetas, llenar campos con otros, títulos de una
lista de pistas pegada, más opciones al numerar, nombrar carpetas según
las etiquetas, listas de reproducción, un filtro de etiquetas incompletas
y partes opcionales en los patrones. De Kid3 no se copió código.

## Diseño

La decisión de fondo fue escribir las etiquetas con código propio, sin
biblioteca: cada byte escrito es uno que el programa decidió escribir, y
las pruebas lo contrastan con lo que leen otros programas. Hay un lector y
un escritor por formato (`Id3.kt`, `Flac.kt`, `Ogg.kt` con `Vorbis.kt`,
`Mp4.kt`), y `Codecs.kt` reconoce el formato por sus primeros bytes, no por
la extensión.

El modelo (`Model.kt`) no traduce los nombres de cada formato a un juego
común. Una etiqueta es una lista de elementos con la clave de su formato
(`TIT2`, `TITLE`, `©nam`) y su valor, más sus imágenes y una lista
«opaca» con lo que la app no entiende, que pasa intacto por cada guardado.
Encima, `Fields.kt` sabe qué clave es el título en cada formato; el editor
solo habla con esa capa, y la vista avanzada muestra las claves en bruto.
Para nombrarlas se siguió la convención de Mutagen (`COMM:descripción:idioma`,
`TXXX:descripción`, `----:mean:name`), leída en su documentación, sin
copiar código.

Cada archivo se ve como una cabeza (donde están las etiquetas), el audio y
una cola (ID3v1, o átomos de MP4 después del sonido). Guardar (`Saver.kt`)
es hacer una cabeza y una cola nuevas alrededor del mismo audio. Si la
cabeza conserva su tamaño, gracias al relleno que dejan todos estos
formatos, se escribe en su sitio; si no, el archivo se escribe de nuevo en
uno temporal y se copia de vuelta.

La parte de Android se reparte entre `MainActivity` (el explorador y la
selección), `EditorActivity` (el editor de uno o varios archivos), `Raw.kt`
(la vista avanzada), `Batch.kt` (numerar, patrones, buscar y reemplazar,
confirmar, guardar, deshacer), `Replace.kt` (las reglas de reemplazo y
los cambios de mayúsculas), `Actions.kt` y `Helpers.kt` (las herramientas
que vienen de Kid3: sus diálogos y su lógica, esta sin Android para
probarla), `Work.kt` (el trabajo en segundo plano), `History.kt` (el último
guardado, para deshacerlo) y `Docs.kt` (los archivos del Storage Access
Framework).

## Implementación

Está escrita en Kotlin, sin AndroidX, con las vistas del propio Android; el
APK solo lleva la biblioteca estándar de Kotlin. Tiene unas 5760 líneas en
la app, 840 en las pruebas y 2090 en las herramientas de publicación.

### ID3

Lee ID3v2.2, 2.3 y 2.4, con desincronización, marcos comprimidos con zlib,
cabecera extendida y texto en Latin-1, UTF-16 o UTF-8, y lo normaliza todo
a los marcos de 2.4. Una etiqueta 2.4 con tamaños sin el formato
«syncsafe», defecto común de programas viejos, se detecta porque los
marcos no encajan. Al escribir 2.3, varios valores van separados por «/» y
la fecha se reparte de nuevo en `TYER`, `TDAT` y `TIME`.

### Ogg

En Ogg, si los comentarios ocupan una página más o una menos, cada página
del audio necesita un número y un CRC nuevos. La app los rehace al copiar
el audio, y compara el sonido página por página sin contar esos campos. Las
primeras pruebas mostraron que hasta un título más corto movía el audio un
byte; ahora se calcula un relleno que deja la cabeza del mismo tamaño y con
el mismo número de páginas.

### MP4

Cuando `moov` va antes del sonido y crece, los desplazamientos de `stco` o
`co64` se corren en la misma cantidad. Para evitarlo casi siempre, se deja
un átomo `free` después de `ilst` como relleno. Los MP4 fragmentados se
rechazan.

### Guardar y deshacer

Antes de escribir, la app vuelve a leer el archivo y lo compara con el que
abrió; después, lo lee otra vez y compara un SHA-256 del audio. Si algo
falla, devuelve la cabeza y la cola viejas. Deshacer comprueba también que
el audio siga siendo el mismo antes de restaurar.

### Carpetas

Una carpeta se selecciona como un archivo y vale por todo el audio que
tiene debajo. Se recorre solo al elegir la acción, en segundo plano y con
una barra que se puede cancelar; más de 1000 archivos se rechazan, porque
sus etiquetas, portadas incluidas, se leen en memoria antes de escribir.
Cada archivo lleva la carpeta en que está y los nombres de las de encima:
la numeración empieza en 1 en cada carpeta, y en los patrones cada «/» es
una carpeta (`%artist%/%album%/%track% - %title%`). La lista se filtra sin
tildes ni mayúsculas y se ordena con los números de los nombres por su
valor («No.2» antes de «No.10»). Para subir hay una flecha en la barra,
como en las demás apps de Android, y las carpetas de la ruta son enlaces.

### Patrones con partes opcionales

Al nombrar una carpeta según sus archivos, cada marcador toma el valor que
todos comparten, o nada. Para que eso no deje paréntesis vacíos, lo que va
entre corchetes solo aparece si todos sus marcadores tienen valor
(`%album%[ (%year%)]`); unos corchetes sin marcadores son texto. Llenar
campos con otros arma un texto con un patrón y lo lee con otro, como se
lee un nombre de archivo. Una lista de pistas pegada pierde sus duraciones
y, si todos los renglones lo tienen, el número del principio.

### Fechas

El Storage Access Framework no deja poner la fecha de un archivo, y
`File.setLastModified` solo funciona con «Acceso a todos los archivos». La
app no lo pide al empezar: tras el primer guardado que no pudo conservar
una fecha, lo dice y ofrece el permiso, o dejar de intentarlo.

## Validación

Hay 41 pruebas en Kotlin, en la JVM, y 20 en Python, que `tools/test.sh`
corre en paralelo. Usan muestras de cada formato hechas con FFmpeg (MP3
con ID3v2.3 y con 2.4 más ID3v1, FLAC, Ogg Vorbis, Opus, M4A con AAC antes
y después de `moov`, y con ALAC). Cada muestra se lee, se escribe con
etiquetas nuevas y se vuelve a leer con py-tagger y con Mutagen; su sonido
se decodifica con FFmpeg antes y después y debe ser idéntico; deshacer
devuelve los mismos bytes; un cambio pequeño deja el audio en su sitio y
una imagen grande lo mueve sin dañarlo; se escriben y revisan las dos
versiones de ID3, la etiqueta ID3v1, las claves en bruto y un archivo sin
ninguna etiqueta. Otras pruebas arman a mano lo que las muestras no tienen
(ID3v2.2, marcos desincronizados y comprimidos, tamaños sin «syncsafe»,
UTF-16, géneros numerados), revisan el CRC y la numeración de las páginas
Ogg y los FLAC con `flac -t`, y comprueban los patrones (también los que
leen carpetas, y sus partes opcionales), buscar y reemplazar, el orden
natural, las herramientas que vienen de Kid3, los ajustes, el
historial para deshacer, la lista de cambios, el español de cada texto y
las licencias. El análisis de Android (lint) no da errores.

La app se probó además en un Moto g55 con Android 16, por `adb`: el
explorador, el editor de uno y de varios archivos, la vista avanzada, una
portada añadida y hallada byte a byte en el archivo, la numeración de un
Ogg y un Opus (con su sonido comprobado luego en el computador), los dos
patrones, deshacer un guardado y un cambio de nombre (los archivos
volvieron a sus sumas de verificación), un archivo abierto desde otra app,
la interfaz en español y las fechas conservadas con el permiso. Esas
pruebas hallaron cuatro fallos que se corrigieron: el teclado corregía las
claves en bruto, el gesto de volver cerraba el editor sin preguntar, la
lista de nombres de muchos archivos era muy larga y el teclado quedaba
abierto sobre la confirmación. Las carpetas, la búsqueda, el orden y las
flechas del editor se probaron luego sin guardar nada, hasta cada
confirmación, con los archivos de prueba comparados byte a byte después;
las herramientas de Kid3, igual, sobre la música del autor, y una lista de
reproducción escrita, leída y borrada.

## Plataforma

Funciona en Android 10 o posterior, con tema claro u oscuro según el
sistema. No tiene código
nativo. No usa internet ni pide permisos al instalarse; los archivos que
edita son los de una carpeta elegida con el selector del sistema, o los
que otra app le pasa. Para conservar las fechas de los archivos necesita
«Acceso a todos los archivos», que solo se pide si se quiere y que no
existe en Android 10.

## Ambiente

Fue desarrollada en Fedora Linux, con Gradle, el Android Gradle Plugin y
el SDK de Android (plataforma 36), un JDK 17 y Kotlin 2.2. Las pruebas usan
JUnit 4 y, si están instalados, Mutagen, FFmpeg y `flac`. Las herramientas
de publicación, en Python, vienen de py-record.

El código está en GitHub (https://github.com/nivaca/py-tagger). Cada
versión publicada lleva el APK firmado, su firma OpenPGP, `SHA256SUMS` con
su firma y la clave pública; también llega al repositorio de F-Droid del
autor (https://nivaca.codeberg.page/fdroid/repo) y a Zenodo (DOI de
concepto 10.5281/zenodo.25057872, que lleva siempre a la versión más nueva).

Se instala abriendo el APK en el teléfono, o con Obtainium o F-Droid, que
instalan luego cada versión nueva. Para compilarla desde el código:
`./gradlew installDebug`, con el teléfono conectado. Los ajustes (versión
de ID3, confirmar antes de guardar, conservar las fechas, los últimos
patrones) se guardan en las preferencias de la app, y la copia del último
guardado, para deshacerlo, en su carpeta privada (`files/undo`).

Contacto: Nicolas Vaughan, nicolasvaughan@proton.me.
