# Registro de cambios

Los cambios de py-tagger, un editor de las etiquetas de los archivos de
música para Android. El código está en
[GitHub](https://github.com/nivaca/py-tagger).

## Sin publicar

- El depósito de Zenodo lleva el código de la etiqueta en un `.zip`
  (`py-tagger-VERSIÓN-source.zip`, hecho con `git archive`), con su firma,
  un `SHA256SUMS` firmado y la clave pública; antes era un `.tar.gz`.
  `tools/zenodo.py` sigue aceptando un depósito con `.tar.gz`, como los
  borradores de antes.

## 1.1 — 2026-12-10

- Las carpetas se pueden seleccionar como los archivos: una carpeta
  elegida vale por todos los archivos de audio que tiene, también en sus
  subcarpetas (hasta 1000 archivos de una vez).
- La numeración empieza en 1 en cada carpeta, con el total de esa carpeta.
- En Nombre → etiquetas, cada «/» del patrón es una carpeta de las que hay
  encima del archivo, como en `%artist%/%album%/%track% - %title%`.
- Buscar y reemplazar en un campo o en todos los de texto, con texto
  normal o una expresión regular, y después un cambio de mayúsculas (como
  en un título, como en una oración, minúsculas, mayúsculas); una vista
  previa muestra lo que cambia.
- La lista se puede filtrar por nombre, artista o título, y ordenar por
  nombre, título, artista, número de pista o fecha. Los números de los
  nombres se ordenan por su valor («No.2» antes de «No.10»).
- Copiar las etiquetas de un archivo y pegar los campos elegidos (y la
  portada) en otros archivos o carpetas.
- Llenar campos con otros: el número de pista desde un título como
  «01 Intro», un «Artista - Título» separado en dos, el artista copiado en
  el artista del álbum, o una manera propia.
- Títulos de una lista de pistas pegada como texto, sin los números ni
  las duraciones que los acompañan.
- Nombrar las carpetas seleccionadas según las etiquetas de sus archivos,
  como en `%albumartist% - %album%[ (%year%)]`.
- Escribir una lista de reproducción `.m3u` de los archivos o carpetas
  seleccionados.
- La numeración puede empezar en otro número, escribir dos cifras (01) o
  poner solo los totales.
- «Mostrar», en el menú, deja solo los archivos con etiquetas incompletas,
  o los que no tienen portada.
- En Etiquetas → nombre, el texto entre corchetes aparece solo si sus
  marcadores tienen valor; todos los campos de «Más campos» (menos la
  letra) son ahora marcadores.
- Estas ideas vienen de Kid3, de Urs Fleisch.
- Para subir: una flecha en la barra sube una carpeta, y las carpetas de
  la ruta, bajo el título, se pueden tocar para volver directo a ellas.
- Un archivo abierto desde la lista muestra su lugar en ella («3 de 12»), y
  dos flechas pasan al anterior o al siguiente, preguntando antes si hay
  cambios sin guardar.

## 1.0 — 2026-12-10

La primera versión.

- Lee y escribe las etiquetas de MP3 (ID3v2.2, 2.3 y 2.4, e ID3v1 donde el
  archivo la tiene), M4A (AAC y ALAC), FLAC, Ogg Vorbis y Opus, con código
  propio.
- Nunca reescribe el audio: tras cada guardado vuelve a leer el archivo y
  comprueba que el sonido sea el mismo, bit a bit, o deja el archivo como
  estaba.
- Un explorador de una carpeta elegida una vez; los archivos también se
  pueden abrir desde otras apps («Abrir con», «Compartir»).
- Los campos de siempre y diez más, varios valores en un campo, la portada
  (añadirla, guardarla como imagen, quitarla) y una vista avanzada de todas
  las etiquetas en bruto de un archivo, para editarlas, borrarlas o añadir
  otras.
- Varios archivos a la vez: editar sus campos comunes, numerar sus pistas,
  llenar sus etiquetas a partir de sus nombres o nombrarlos a partir de sus
  etiquetas.
- Una lista de los cambios antes de cada guardado, y deshacer el último
  guardado o cambio de nombre.
- ID3v2.3 o 2.4 al escribir MP3, según el ajuste; las fechas de los
  archivos se conservan si la app tiene acceso a todos los archivos.
- En inglés y en español; claro y oscuro.
