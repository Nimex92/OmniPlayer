# Fase 7: dispositivos y mando a distancia — diseño

Aprobado por Nimex el 2026-12-24.

## Por qué

Nimex escucha en el PC (web) y en el móvil (app Android, también en el coche). Quiere que, si suena en el móvil, al cambiar de canción desde el PC cambie en el móvil, y al revés. También quiere un selector de dispositivos activos, como el de Spotify, para elegir dónde suena.

## Objetivos

- Suena **un solo dispositivo a la vez** por cuenta. Los demás dispositivos abiertos de esa cuenta hacen de **mando a distancia**.
- Un **selector de dispositivos** en la web y en la app: lista los dispositivos activos de tu cuenta, marca cuál está sonando y permite pasar la música a otro.
- Desde un dispositivo que no suena se puede:
  - reproducir y pausar;
  - pasar a la siguiente o volver a la anterior;
  - saltar a un punto de la canción;
  - poner otra canción, álbum o lista;
  - activar aleatorio o repetición;
  - cambiar el volumen.

  Lo ejecuta el que suena, y todos ven el estado actual (canción, posición, pausa) casi al instante.

## Fuera de esta fase

- Que suenen varios dispositivos a la vez, sincronizados.
- Ver o controlar dispositivos de otras personas.
- Despertar a distancia una app cerrada o un navegador cerrado.
- Elegir otro dispositivo desde la pantalla de Android Auto. Desde el PC sí se puede controlar el móvil mientras suena en el coche.

## Lo que no puede pasar

- Que suenen dos dispositivos de la misma cuenta a la vez por culpa de esta función.
- Que un dispositivo vea u ordene algo a dispositivos de otra cuenta.
- Que se pierda la cola o el punto por donde iba al cambiar de dispositivo, o si el que sonaba se corta. «Seguir por donde iba» (`/me/playback`) sigue funcionando como hasta ahora.
- Que la app de Android gaste batería con la conexión abierta cuando no está ni abierta ni sonando.
- Romper el funcionamiento sin conexión del móvil: sin red, la app suena sola como ahora.

## Lo que se ve

- **Botón de dispositivos:** un altavoz junto a los controles del reproductor, en la web (barra de abajo y reproductor a pantalla completa) y en la app (mini reproductor y pantalla del reproductor).
- **Un dispositivo es un equipo, no una pestaña** (decisión de Nimex): el móvil, el PC de sobremesa, el portátil. Todas las pestañas de OmniPlayer abiertas en el mismo navegador de un equipo cuentan como un solo dispositivo en la lista. Las órdenes que van a ese equipo las ejecuta la pestaña que está sonando, o si no suena ninguna, la última que se usó. Cambiar de pestaña dentro del mismo equipo no cambia de dispositivo. (Un navegador no puede saber en qué equipo está: dos navegadores distintos en el mismo PC salen como dos dispositivos, y se distinguen por el nombre.)
- **Nombre del dispositivo:** al principio uno automático: en el móvil el de Ajustes («Xiaomi 14T»); en el PC no se puede leer el nombre del equipo desde el navegador, así que empieza como «Chrome en Linux». Desde el selector, en la fila «Este dispositivo», «Cambiar nombre» permite llamarlo «Sobremesa-PC», «Portátil»… El nombre se guarda en ese equipo y se mantiene entre sesiones.
- **Selector:** al pulsar el botón se abre la lista «Dispositivos». Cada fila lleva un icono (ordenador o móvil) y el nombre del equipo. El que suena se marca y el propio dispositivo lleva «Este dispositivo». Elegir otro pasa la música allí: misma cola, mismo punto y mismo estado de pausa; el anterior se calla.
- **Aviso en los mandos:** cuando suena en otro dispositivo, el reproductor local enseña una franja violeta, «Escuchando en <nombre>». Los controles mandan órdenes en vez de tocar el audio local, y la barra de progreso avanza según el estado que llega del que suena.
- **Si el que suena desaparece** (se cierra, se apaga o pierde la red): sale de la lista. Los mandos vuelven a mostrar la canción y la posición guardadas, en pausa, y le das al play para seguir en ese dispositivo.
- **Al empezar a reproducir en un dispositivo que no estaba sonando** (le das al play aquí mientras suena en otro, sin pasar por el selector): la música pasa a este dispositivo y el otro se calla. Es lo que hace Spotify; así nunca suenan dos.

## Servidor

- **Canal en tiempo real autenticado con la sesión de siempre:** cookie en la web, `Bearer` en la app.
  - Lo que se espera: WebSocket.
  - Plan B: SSE para recibir y POST para mandar.
  - Requisito: tiene que pasar por el túnel de Cloudflare y por Traefik.
- **Cada conexión** anuncia un dispositivo: id estable por equipo (por instalación de la app o por navegador, compartido por todas sus pestañas), nombre y tipo. Varias conexiones con el mismo id son un único dispositivo en la lista. El servidor:
  - lleva en memoria la lista de dispositivos conectados de cada cuenta y cuál suena;
  - reparte entre los dispositivos de la misma cuenta los cambios de estado y las órdenes;
  - nunca mezcla cuentas.
- **El estado vive en el dispositivo que suena,** que lo publica cuando cambia y cada pocos segundos mientras suena. El servidor solo lo reparte y no reproduce nada.
- **«Seguir por donde iba»** sigue guardándose en `/me/playback` como ahora. Al pasar la música a otro dispositivo, el nuevo arranca desde el último estado publicado.
- **Dispositivos que dejan de responder:** si no da señales en un tiempo corto (decenas de segundos), el servidor lo quita y avisa a los demás.
- **Límites:** tamaño de los mensajes y número de conexiones por cuenta razonables.

## Web

- Un módulo de conexión que se abre al iniciar sesión y se reconecta solo.
- El estado del reproductor distingue entre «suena aquí» y «suena en otro». En el segundo caso, los controles de la barra y del reproductor grande mandan órdenes.
- Al pulsar play en otra canción desde cualquier página (álbum, lista, búsqueda) mientras suena en otro dispositivo, esa canción suena en el dispositivo que está sonando. Es el caso que pidió Nimex: cambiar la canción del móvil desde el PC.

## App Android

- La conexión está abierta mientras la app está en primer plano o el servicio de reproducción está sonando, y hasta 5 minutos después de una pausa si el servicio sigue vivo (para que «pausar el móvil desde el PC y volver a darle al play» siga sonando en el móvil). Pasado eso, o sin ninguna de esas cosas, se cierra. (Cambio de la revisión final, 2026-12-24.)
- Si suena en el móvil, la app ejecuta las órdenes que llegan a través de su `MediaSession` / reproductor de siempre. Así se ven también en la pantalla de bloqueo y en Android Auto.
- Si suena en otro dispositivo, el mini reproductor y la pantalla del reproductor hacen de mando y enseñan «Escuchando en <nombre>».
- Sin red, todo funciona como ahora, solo en local.

## Enfoques considerados

1. **Un solo dispositivo suena y los demás mandan (elegido).** Es el modelo de Spotify y lo que describe Nimex. Es sencillo de razonar y nunca suenan dos.
2. **Todos suenan sincronizados.** Es complicado (relojes, retardos) y no es lo que pidió.
3. **Solo transferir, sin mando a distancia.** No cubre «cambiar la canción del móvil desde el PC».

## Lo que decide quien lo construya

- Protocolo exacto (WebSocket o SSE con POST), formato de los mensajes y cada cuánto se publica el estado.
- Cómo se genera y se guarda el id de cada dispositivo, y los nombres automáticos.
- Tiempo de corte para dar por perdido un dispositivo.
- Detalles visuales del selector dentro del estilo violeta de OmniPlayer, sin verde ni marca de Spotify.
