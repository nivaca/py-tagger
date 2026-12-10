# Registro de cambios

Los cambios de py-tagger, un editor de las etiquetas de los archivos de
música para Android. El código está en
[GitHub](https://github.com/nivaca/py-tagger).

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
