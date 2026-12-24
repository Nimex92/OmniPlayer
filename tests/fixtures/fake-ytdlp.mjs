#!/usr/bin/env node
// yt-dlp falso para las pruebas: nunca sale a internet.
// - «ytsearchN:<artista> - <título>»: candidatos en JSON, uno por línea (versión en directo + audio oficial).
// - una URL «watch?v=ID»: genera un M4A de 2 s (tono distinto por ID) en la plantilla de -o e imprime la ruta.
//   Los ID «roto-…» fallan como cuando YouTube cambia algo, hasta que se ejecuta «-U».
// - «-U»: «actualiza» (marca el estado como arreglado).
// FAKE_YTDLP_LOG: si existe, apunta cada llamada; FAKE_YTDLP_STATE: archivo de estado.
// FAKE_YTDLP_BROKEN=1: toda descarga falla hasta «-U»; =siempre: falla aunque se actualice.
// «Self Esteem» no está en YouTube (para probar «no encontrada»).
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
  const q = target.slice(target.indexOf(':') + 1);
  const [artist, ...rest] = q.split(' - ');
  const title = rest.join(' - ');
  const d = DURATIONS[title.toLowerCase()];
  if (d === undefined) process.exit(0); // nada encontrado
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
const file = tpl.replace('%(id)s', id).replace('%(ext)s', 'm4a');
let freq = 200;
for (const ch of id) freq = (freq * 31 + ch.charCodeAt(0)) % 1500;
execFileSync('ffmpeg', ['-v', 'error', '-y', '-f', 'lavfi', '-i', `sine=frequency=${300 + freq}:duration=2`, '-c:a', 'aac', '-b:a', '96k', file]);
for (const p of ['12.5%', '57.0%', '100.0%']) console.log(`descarga ${p}`);
console.log(file);
