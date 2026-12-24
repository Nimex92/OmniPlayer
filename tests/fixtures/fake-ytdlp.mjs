#!/usr/bin/env node
// yt-dlp falso para las pruebas: nunca sale a internet.
// - «ytsearchN:<artista> - <título>»: candidatos en JSON, uno por línea (versión en directo + audio oficial).
// - una URL «watch?v=ID»: genera un M4A de 2 s (tono distinto por ID) en la plantilla de -o e imprime la ruta.
//   Los ID «roto-…» fallan como cuando YouTube cambia algo, hasta que se ejecuta «-U».
// - «-U»: «actualiza» (marca el estado como arreglado).
// FAKE_YTDLP_LOG: si existe, apunta cada llamada; FAKE_YTDLP_STATE: archivo de estado.
// FAKE_YTDLP_BROKEN=1: toda descarga falla hasta «-U»; =siempre: falla aunque se actualice.
// «Self Esteem» no está en YouTube (para probar «no encontrada»).
// Videoclips: «… official video» da dos candidatos: «clip-otra-…» (otra grabación, para que la comparación del sonido
// lo rechace) y «clip-…» (la misma grabación con 1,5 s de intro). «Going Under» no tiene clip.
// El audio es un tono que se enciende y apaga de forma irregular según la canción (20 s), para poder sincronizar.
import { appendFileSync, existsSync, readFileSync, writeFileSync } from 'node:fs';
import { execFileSync } from 'node:child_process';

const args = process.argv.slice(2);
if (process.env.FAKE_YTDLP_LOG) appendFileSync(process.env.FAKE_YTDLP_LOG, JSON.stringify(args) + '\n');
const state = process.env.FAKE_YTDLP_STATE;
const fixed = () => !!state && existsSync(state) && readFileSync(state, 'utf8') === 'actualizado';

if (args.includes('-U')) {
  if (state) writeFileSync(state, 'actualizado');
  console.log('Updated yt-dlp to stable@2099.01.01');
  process.exit(0);
}

const DURATIONS = { 'bring me to life': 236, 'going under': 214, 'last resort': 199, 'the kids aren’t alright': 180, 'roto': 200 };
const slug = (s) => s.toLowerCase().normalize('NFD').replace(/\p{M}/gu, '').replace(/[^a-z0-9]+/g, '-').replace(/^-|-$/g, '');
const target = args[args.length - 1];

if (target.startsWith('ytsearch')) {
  let q = target.slice(target.indexOf(':') + 1);
  const clips = q.endsWith(' official video');
  if (clips) q = q.slice(0, -' official video'.length);
  const [artist, ...rest] = q.split(' - ');
  const title = rest.join(' - ');
  const d = DURATIONS[title.toLowerCase()];
  if (d === undefined) process.exit(0); // nada encontrado
  if (clips) {
    if (title.toLowerCase() === 'going under') process.exit(0);
    const vevo = artist.replace(/ /g, '') + 'VEVO';
    console.log(JSON.stringify({ id: 'clip-otra-' + slug(title), title: `${artist} - ${title} (Official Video)`, channel: artist, duration: d + 3 }));
    console.log(JSON.stringify({ id: 'clip-' + slug(title), title: `${title} (Official Music Video)`, channel: vevo, duration: d + 10 }));
    process.exit(0);
  }
  const id = (title.toLowerCase() === 'roto' ? 'roto-' : 'yt-') + slug(title);
  const out = [
    { id: 'live-' + slug(title), title: `${artist} - ${title} (Live)`, channel: artist, duration: d + 2 },
    { id, title, channel: `${artist} - Topic`, duration: d + 1 },
  ];
  for (const o of out) console.log(JSON.stringify(o));
  process.exit(0);
}

const m = /[?&]v=([\w-]+)/.exec(target);
if (!m) {
  console.error('ERROR: argumentos inesperados ' + JSON.stringify(args));
  process.exit(2);
}
const id = m[1];
const broken = process.env.FAKE_YTDLP_BROKEN;
if (broken === 'siempre' || ((id.startsWith('roto-') || broken === '1') && !fixed())) {
  console.error(`ERROR: [youtube] ${id}: Sign in to confirm you’re not a bot`);
  process.exit(1);
}
const tpl = args[args.indexOf('-o') + 1];
const format = args[args.indexOf('-f') + 1] ?? '';
const video = format.startsWith('136');
const file = tpl.replace('%(id)s', id).replace('%(ext)s', video ? 'mp4' : 'm4a');
const base = id.replace(/^(clip-otra-|clip-|yt-|roto-|live-)/, '');
let seed = 1;
for (const ch of base) seed = (seed * 31 + ch.charCodeAt(0)) % 997;
if (id.startsWith('clip-otra-') || id.startsWith('live-')) seed = (seed + 517) % 997; // otro ritmo, no solo otro tono
const delay = id.startsWith('clip') ? 1500 : 0;
if (video) {
  execFileSync('ffmpeg', ['-v', 'error', '-y', '-f', 'lavfi', '-i', 'testsrc=size=320x180:rate=10:d=21.5', '-c:v', 'libx264', '-pix_fmt', 'yuv420p', '-an', '-movflags', '+faststart', file]);
} else {
  const f = (k) => (0.5 + ((seed * k) % 100) / 60).toFixed(3);
  const expr = `0.6*sin(2*PI*${300 + seed}*t)*gt(sin(2*PI*${f(7)}*t)+sin(2*PI*${f(13)}*t)+sin(2*PI*0.31*t),0.4)`;
  const chain = [`aevalsrc='${expr}':s=44100:d=20`, ...(delay ? [`adelay=${delay}:all=1`] : [])].join(',');
  execFileSync('ffmpeg', ['-v', 'error', '-y', '-filter_complex', chain, '-c:a', 'aac', '-b:a', '96k', file]);
}
for (const p of ['12.5%', '57.0%', '100.0%']) console.log(`descarga ${p}`);
console.log(file);
