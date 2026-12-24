# Fase 6: perfil y listas públicas — diseño

Aprobado por Nimex el 2026-12-24.

## Por qué

En la web, el círculo con la inicial (arriba a la derecha, `src/ui/TopBar.tsx`) es solo un adorno: no hace nada. Nimex quiere que abra un perfil como el de Spotify. El servidor va a tener más de un usuario, así que además las listas tienen que poder compartirse: se hacen públicas y salen en el perfil de su dueño. Todo esto, en la web y en la app de Android.

## Objetivos

- Pulsar el círculo de la web abre **tu perfil**. En la app hay un círculo igual arriba en Inicio, junto al saludo, que lleva al mismo perfil.
- Cada persona puede **editar su nombre y su foto**.
- Una lista se puede marcar como **pública**. Las listas públicas salen en el perfil de su dueño, y los demás usuarios pueden abrirlas, escucharlas y **guardarlas en su biblioteca**.
- Se puede **visitar el perfil de otra persona**.

## Fuera de esta fase

- Listas colaborativas, en las que otros añaden o quitan canciones.
- Seguir a personas o tener seguidores.
- Ver lo que escuchan los demás: lo más escuchado, me gusta e historial siguen siendo privados.
- Compartir con personas concretas o por enlace fuera del servidor.

## Lo que no puede pasar

- Que alguien vea lo que escucha otra persona, sus me gusta o sus listas privadas.
- Que alguien cambie una lista que no es suya.
- Que una lista que ya existía se vuelva pública sola. Todas empiezan privadas, también las de antes de esta fase.
- Usar el verde o la marca de Spotify. OmniPlayer mantiene su violeta.

## Lo que se ve

**Tu perfil**
- Cabecera: foto o inicial, la palabra «Perfil», tu nombre y la línea «N listas públicas · M escuchas este mes». El botón «Editar perfil» abre un diálogo con nombre y foto, en el que se puede subir, cambiar o quitar la foto.
- «Tus artistas más escuchados este mes» y «Tus canciones más escuchadas este mes». Solo los ves tú, y lo pone con la nota «Solo lo ves tú». Se reutilizan `/me/top/artists` y `/me/top/tracks` con el rango de 30 días.
- «Listas públicas»: tus listas públicas.
- «Cuenta»: correo, servidor y «Cerrar sesión». En la app sustituye a la sección «Tu cuenta» de Descargas y ajustes. En la web, el botón de salir de la barra de arriba puede quedarse.

**El perfil de otra persona**
- Su foto o inicial, su nombre, «N listas públicas» y sus listas públicas. Nada más.

**Una lista**
- Si es tuya: un interruptor «Pública», en el menú o la cabecera de la lista. Al hacerla pública, aviso: «La verán todas las personas de este servidor».
- Si es de otro y es pública: la cabecera dice «de <nombre>», con el nombre enlazado a su perfil. Botones «Reproducir» y «Guardar en tu biblioteca» / «Quitar de tu biblioteca». Sin editar, renombrar, borrar ni reordenar.
- Una lista guardada sale en Biblioteca junto a las tuyas con «de <nombre>», y siempre muestra el contenido actual de la lista original.
- Si su dueño vuelve a hacerla privada o la borra, desaparece de las bibliotecas de los demás, y abrirla responde como si no existiera.

**Buscar**
- Los resultados incluyen también **personas** (por nombre) y **listas públicas** (por nombre de lista). Tus propias listas privadas no salen en la búsqueda de nadie.

## Datos y servidor

- **Usuarios:** columna nueva para la foto, por ejemplo `avatar_updated_at`, que sirve para invalidar caché. La foto se guarda en un archivo bajo `DATA_DIR` (p. ej. `avatars/<user_id>.jpg`), nunca en la carpeta de música. El servidor la recorta en cuadrado y la reduce con el ffmpeg que ya usa (`server/ffmpeg.ts`), por ejemplo a 512 px en JPEG. Límite de tamaño de subida razonable (p. ej. 10 MB). Solo se aceptan imágenes.
- **Listas:** columna `is_public` (0 por defecto) en `playlists`.
- **Listas guardadas:** tabla nueva (usuario, lista, fecha). Se borra en cascada con el usuario y con la lista. No se puede guardar una lista propia.
- **Migración 7** (o la siguiente que toque), aplicada como las anteriores, con copia de la base de datos antes de desplegar.
- **Endpoints:** los concreta el plan. Necesitan:
  - leer y editar tu perfil (nombre y foto);
  - leer el perfil público de alguien por id;
  - servir la foto de cualquier usuario a usuarios con sesión;
  - marcar una lista como pública o privada;
  - leer una lista pública ajena;
  - guardar y dejar de guardar una lista;
  - listar las listas guardadas;
  - ampliar la búsqueda.

  Lo que no es tuyo y no es público responde 404, igual que ahora. Todo exige sesión, y un usuario desactivado no aparece en ninguna parte.
- **El resumen de una lista** (`Playlist`) gana el dueño (id y nombre), si es pública y si la tienes guardada, para que web y app pinten «de <nombre>» y los botones adecuados.
- **Los administradores** pueden seguir cambiando nombres desde Administración, como ahora.

## Web

- Ruta nueva para tu perfil y para el de otros (p. ej. `/perfil` y `/perfil/:id`). El círculo de `TopBar` se convierte en un enlace a `/perfil` y muestra la foto si la hay. En móvil web, donde no está la barra de arriba, se llega al perfil desde donde el plan vea más natural.
- La página de lista distingue entre propia y ajena. Biblioteca muestra las guardadas.
- La página de búsqueda tiene secciones de personas y listas.

## App Android

- Círculo con foto o inicial en Inicio, junto al saludo, que lleva a la pantalla de perfil. Pantalla de perfil de otros.
- La pantalla de lista distingue entre propia y ajena (interruptor «Pública», «Guardar en tu biblioteca»).
- Biblioteca y la caché sin conexión (Room) incluyen las listas guardadas. Android Auto, en su pestaña «Listas», también.
- Buscar muestra personas y listas.
- La sección «Tu cuenta» sale de Descargas y ajustes y pasa al perfil.

## Enfoques considerados

1. **Pública en el perfil (elegido por Nimex).** La lista sale en el perfil de su dueño; los demás la escuchan y la guardan, y solo la cambia su dueño. Es lo que pide tener un perfil, y se puede ampliar a colaborativa más adelante sin rehacer nada.
2. **Colaborativa.** Otros pueden añadir y quitar canciones. Obliga a decidir permisos; queda para después.
3. **Compartida con personas concretas.** No encaja con un perfil visitable.

## Decisiones tomadas por mí y aceptadas por Nimex

- Lo más escuchado del mes sale en tu perfil y solo lo ves tú.
- Cada uno edita su propio nombre y su foto. El correo solo lo cambia un administrador.
- A los perfiles ajenos se llega desde la búsqueda y desde el nombre del dueño en una lista pública.

## Lo que decide quien lo construya

- Nombres exactos de rutas, endpoints y tablas.
- Tamaño final de la foto y formato de subida (multipart o cuerpo binario).
- Dónde va el acceso al perfil en la web en móvil.
- Si al quitar la foto se borra el archivo enseguida o al reemplazarla.
