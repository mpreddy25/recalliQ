// Lays the voice lines end to end, writes work/timeline.json for the picture, captions, and
// work/mix.wav with a generated music bed and interface sounds (no third-party audio).
// Set FFMPEG if ffmpeg is not on the PATH.
import { execFileSync } from 'node:child_process';
import { existsSync, readFileSync, writeFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { cues } from './cues.js';

const RATE = 44100;
const MUSIC = Number(process.env.MUSIC || 2.8); // music level
const FFMPEG = process.env.FFMPEG || 'ffmpeg';
const here = fileURLToPath(new URL('.', import.meta.url));
const script = JSON.parse(readFileSync(`${here}lines.json`));
const { typed } = JSON.parse(readFileSync(`${here}work/app/shots.json`));

function decode(id) {
  const file = ['mp3', 'wav'].map((e) => `${here}work/voice/${id}.${e}`).find(existsSync);
  if (!file) throw new Error(`No voice file for "${id}" in video/work/voice`);
  const raw = execFileSync(FFMPEG, ['-v', 'error', '-i', file, '-ac', '1', '-ar', String(RATE), '-f', 'f32le', '-'], { maxBuffer: 1 << 28 });
  const a = new Float32Array(raw.buffer.slice(raw.byteOffset, raw.byteOffset + raw.length));
  let from = 0, to = a.length - 1;
  while (from < to && Math.abs(a[from]) < 0.008) from++;
  while (to > from && Math.abs(a[to]) < 0.008) to--;
  const cut = a.slice(Math.max(0, from - 900), Math.min(a.length, to + 2600));
  const rms = Math.sqrt(cut.reduce((s, x) => s + x * x, 0) / cut.length);
  return cut.map((x) => Math.tanh((x * 0.13) / rms));
}

let t = 0.7;
const lines = script.map((l) => {
  const audio = decode(l.id);
  const line = { id: l.id, text: l.text, start: t, end: t + audio.length / RATE, audio };
  t = line.end + l.gap;
  return line;
});
const duration = Math.ceil(t * 30) / 30;
const C = cues(lines, typed);
const N = Math.round(duration * RATE);
const left = new Float32Array(N), right = new Float32Array(N);

// ---- music bed: slow pads, then a soft pluck once the product appears ----
const duck = new Float32Array(N).fill(1);
for (const l of lines) for (let i = Math.max(0, (l.start - 0.2) * RATE | 0); i < Math.min(N, (l.end + 0.15) * RATE); i++) duck[i] = 0.4;
const note = (n) => 440 * 2 ** ((n - 69) / 12);
const CHORDS = [[45, 57, 60, 64, 71], [41, 57, 60, 65, 67], [48, 55, 60, 64, 71], [43, 55, 59, 62, 69]];
const BAR = 2.5;
for (let bar = 0; bar * BAR < duration; bar++) {
  const chord = CHORDS[bar % 4];
  const start = bar * BAR * RATE | 0, len = (BAR + 1.2) * RATE | 0;
  chord.forEach((n, k) => {
    const f = note(n);
    for (let i = 0; i < len && start + i < N; i++) {
      const s = i / RATE;
      const env = Math.min(1, s / 0.9) * Math.min(1, (BAR + 1.2 - s) / 1.2);
      const v = (w) => Math.sin(w) + 0.28 * Math.sin(2 * w) + 0.1 * Math.sin(3 * w);
      const gain = (k ? 0.026 : 0.03) * env;
      left[start + i] += gain * v(2 * Math.PI * f * 0.9985 * s);
      right[start + i] += gain * v(2 * Math.PI * f * 1.0015 * s);
    }
  });
  if ((bar + 1) * BAR < C.L.meet.start) continue;
  [1, 2, 3, 4, 3, 2, 4, 3].forEach((k, step) => {
    const at = start + step * (BAR / 8) * RATE | 0;
    const f = note(chord[k] + 12), pan = step % 2 ? 0.75 : 0.35;
    for (let i = 0; i < RATE * 0.7 && at + i < N; i++) {
      const s = i / RATE, x = 0.05 * Math.exp(-6 * s) * Math.min(1, s * 300) * (Math.sin(2 * Math.PI * f * s) + 0.3 * Math.sin(4 * Math.PI * f * s));
      left[at + i] += x * (1 - pan); right[at + i] += x * pan;
    }
  });
}
// A soft beat and bass from the moment the product appears until the closing line.
const BEAT = BAR / 4;
const hit = (at, seconds, fn) => { const i0 = at * RATE | 0; for (let i = 0; i < seconds * RATE && i0 + i < N; i++) { const x = fn(i / RATE); left[i0 + i] += x; right[i0 + i] += x; } };
let grain = 11;
const hiss = () => ((grain = (grain * 16807) % 2147483647) / 1073741823) - 1;
for (let beat = Math.ceil(C.L.meet.start / BEAT); beat * BEAT < C.L.tag.start; beat++) {
  const at = beat * BEAT, root = note(CHORDS[Math.floor(beat / 4) % 4][0] - (CHORDS[Math.floor(beat / 4) % 4][0] > 45 ? 12 : 0));
  if (beat % 2 === 0) hit(at, 0.32, (x) => 0.17 * Math.exp(-11 * x) * Math.sin(2 * Math.PI * (48 * x + 5 * (1 - Math.exp(-28 * x)))));
  hit(at + BEAT / 2, 0.06, (x) => 0.016 * hiss() * Math.exp(-70 * x));
  hit(at, BEAT * 0.9, (x) => 0.05 * Math.min(1, x * 80) * Math.exp(-3 * x) * (Math.sin(2 * Math.PI * root * x) + 0.45 * Math.sin(4 * Math.PI * root * x) + 0.2 * Math.sin(6 * Math.PI * root * x)));
}
const bedOnly = () => Math.sqrt(left.reduce((sum, x) => sum + x * x, 0) / N);
let g = 1;
for (let i = 0; i < N; i++) {
  g += (duck[i] - g) * 0.00012;
  const s = i / RATE, fade = Math.min(1, s / 1.2, (duration - s) / 2);
  left[i] *= g * fade * MUSIC; right[i] *= g * fade * MUSIC;
}
const bed = bedOnly();

// ---- interface sounds ----
let seed = 7;
const noise = () => ((seed = (seed * 16807) % 2147483647) / 1073741823) - 1;
const add = (at, seconds, fn) => {
  const i0 = at * RATE | 0;
  for (let i = 0; i < seconds * RATE && i0 + i < N; i++) { const x = fn(i / RATE); if (i0 + i >= 0) { left[i0 + i] += x; right[i0 + i] += x; } }
};
for (const c of C.typing) for (let k = 0; k < c.keys; k += c.keys / (c.to - c.from) > 20 ? 2 : 1) {
  add(c.from + ((c.to - c.from) * k) / c.keys, 0.03, (s) => 0.05 * noise() * Math.exp(-190 * s));
}
for (const at of C.swooshes) {
  let low = 0;
  add(at, 0.7, (s) => { const e = Math.sin(Math.PI * s / 0.7) ** 2; low += (noise() - low) * (0.03 + 0.12 * e); return 0.13 * e * low; });
}
for (const at of C.answers) for (const [n, d] of [[76, 0], [83, 0.09]]) {
  add(at + d - 0.05, 0.9, (s) => 0.06 * Math.exp(-5 * s) * Math.min(1, s * 400) * Math.sin(2 * Math.PI * note(n) * s));
}
add(C.tap, 0.12, (s) => 0.16 * Math.exp(-45 * s) * Math.sin(2 * Math.PI * 320 * s));
add(C.miss, 0.5, (s) => 0.09 * Math.exp(-9 * s) * Math.sin(2 * Math.PI * 196 * s));

if (!process.env.NO_VOICE) for (const l of lines) l.audio.forEach((x, i) => { const at = (l.start * RATE | 0) + i; if (at < N) { left[at] += x * 0.85; right[at] += x * 0.85; } });

const pcm = Buffer.alloc(44 + N * 4);
pcm.write('RIFF', 0); pcm.writeUInt32LE(36 + N * 4, 4); pcm.write('WAVEfmt ', 8); pcm.writeUInt32LE(16, 16);
pcm.writeUInt16LE(1, 20); pcm.writeUInt16LE(2, 22); pcm.writeUInt32LE(RATE, 24); pcm.writeUInt32LE(RATE * 4, 28);
pcm.writeUInt16LE(4, 32); pcm.writeUInt16LE(16, 34); pcm.write('data', 36); pcm.writeUInt32LE(N * 4, 40);
let peak = 0;
for (let i = 0; i < N; i++) peak = Math.max(peak, Math.abs(left[i]), Math.abs(right[i]));
const scale = 0.94 / Math.max(1, peak);
for (let i = 0; i < N; i++) { pcm.writeInt16LE(left[i] * scale * 32767 | 0, 44 + i * 4); pcm.writeInt16LE(right[i] * scale * 32767 | 0, 46 + i * 4); }
writeFileSync(`${here}work/mix.wav`, pcm);

const timed = lines.map(({ audio, ...l }) => l);
writeFileSync(`${here}work/timeline.json`, JSON.stringify({ duration, lines: timed, typed }));
const stamp = (s) => new Date(s * 1000).toISOString().slice(11, 23).replace('.', ',');
writeFileSync(`${here}../docs/recalliQ_demo.srt`, timed.map((l, i) => `${i + 1}\n${stamp(l.start)} --> ${stamp(l.end)}\n${l.text}\n`).join('\n'));
console.log(`${duration.toFixed(1)} s, peak ${peak.toFixed(2)}, music ${(20 * Math.log10(bed)).toFixed(1)} dB`);
