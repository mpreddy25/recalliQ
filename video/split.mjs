// Cuts one narration recording of docs/voiceover.txt into work/voice/<id>.wav, one per line.
//   node video/split.mjs path/to/narration.mp3
// The script has a long break after every line, so the longest silences are the cut points.
import { execFileSync } from 'node:child_process';
import { mkdirSync, readFileSync, rmSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

const FFMPEG = process.env.FFMPEG || 'ffmpeg';
const RATE = 44100, STEP = 441; // 10 ms
const here = fileURLToPath(new URL('.', import.meta.url));
const lines = JSON.parse(readFileSync(`${here}lines.json`));
const raw = execFileSync(FFMPEG, ['-v', 'error', '-i', process.argv[2], '-ac', '1', '-ar', String(RATE), '-f', 'f32le', '-'], { maxBuffer: 1 << 29 });
const a = new Float32Array(raw.buffer.slice(raw.byteOffset, raw.byteOffset + raw.length));

const silences = [];
let from = null, heard = false;
for (let i = 0; i + STEP <= a.length; i += STEP) {
  let peak = 0;
  for (let k = 0; k < STEP; k++) peak = Math.max(peak, Math.abs(a[i + k]));
  if (peak < 0.012) from ??= i;
  else { if (from !== null && heard) silences.push([from, i]); from = null; heard = true; }
}
const cuts = silences.sort((x, y) => (y[1] - y[0]) - (x[1] - x[0])).slice(0, lines.length - 1).sort((x, y) => x[0] - y[0]);
if (cuts.length < lines.length - 1) throw new Error(`Found ${cuts.length + 1} lines, expected ${lines.length}`);
const edges = [0, ...cuts.map(([x, y]) => (x + y) / 2), a.length].map((x) => x / RATE);
rmSync(`${here}work/voice`, { recursive: true, force: true });
mkdirSync(`${here}work/voice`, { recursive: true });
lines.forEach((l, i) => {
  execFileSync(FFMPEG, ['-v', 'error', '-y', '-i', process.argv[2], '-ss', String(edges[i]), '-to', String(edges[i + 1]), '-ac', '1', `${here}work/voice/${l.id}.wav`]);
  console.log(`${l.id.padEnd(9)} ${(edges[i + 1] - edges[i]).toFixed(2)} s  ${l.say || l.text}`);
});
console.log(`Shortest break used: ${(Math.min(...cuts.map(([x, y]) => y - x)) / RATE).toFixed(2)} s`);
