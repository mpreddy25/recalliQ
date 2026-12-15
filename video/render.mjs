// Renders the film to docs/recalliQ_demo.mp4.
//   node video/render.mjs                  full render
//   node video/render.mjs --stills 3 12.5  check single moments (work/still-*.jpg)
// Set FFMPEG if ffmpeg is not on the PATH.
import { spawn } from 'node:child_process';
import { once } from 'node:events';
import { createServer } from 'node:http';
import { readFile } from 'node:fs/promises';
import { extname, resolve, sep } from 'node:path';
import { fileURLToPath } from 'node:url';
import { chromium } from 'playwright-core';

const FPS = 30, WORKERS = 4;
const root = resolve(fileURLToPath(new URL('..', import.meta.url)));
const TYPES = { '.html': 'text/html', '.js': 'text/javascript', '.json': 'application/json', '.jpg': 'image/jpeg' };
const server = createServer(async (req, res) => {
  const file = resolve(root, `.${decodeURIComponent(new URL(req.url, 'http://x').pathname)}`);
  if (!file.startsWith(root + sep)) return res.writeHead(403).end();
  try {
    const body = await readFile(file);
    res.writeHead(200, { 'Content-Type': TYPES[extname(file)] || 'application/octet-stream' }).end(body);
  } catch { res.writeHead(404).end(); }
}).listen(0, '127.0.0.1');
await once(server, 'listening');

const browser = await chromium.launch({ channel: 'chrome' });
const open = async () => {
  const page = await browser.newPage({ viewport: { width: 1920, height: 1080 } });
  page.on('pageerror', (e) => console.error(e));
  await page.goto(`http://127.0.0.1:${server.address().port}/video/index.html`);
  await page.waitForFunction(() => window.ready, null, { timeout: 60000 });
  return page;
};
const frame = async (page, t) => {
  await page.evaluate((s) => window.seek(s), t);
  return page.screenshot({ type: 'jpeg', quality: 94 });
};

const stills = process.argv.indexOf('--stills');
if (stills > 0) {
  const page = await open();
  for (const t of process.argv.slice(stills + 1)) {
    await page.evaluate((s) => window.seek(s), Number(t));
    await page.screenshot({ type: 'jpeg', path: `${root}/video/work/still-${t}.jpg` });
  }
} else {
  const pages = await Promise.all(Array.from({ length: WORKERS }, open));
  const total = Math.round(await pages[0].evaluate(() => window.duration) * FPS);
  const ffmpeg = spawn(process.env.FFMPEG || 'ffmpeg', ['-y', '-v', 'error', '-f', 'image2pipe', '-c:v', 'mjpeg', '-framerate', String(FPS), '-i', '-',
    '-i', `${root}/video/work/mix.wav`, '-vf', 'scale=in_range=full:out_range=tv,format=yuv420p', '-c:v', 'libx264', '-preset', 'medium', '-crf', '22',
    '-c:a', 'aac', '-b:a', '192k', '-movflags', '+faststart', '-shortest', `${root}/docs/recalliQ_demo.mp4`], { stdio: ['pipe', 'inherit', 'inherit'] });
  for (let i = 0; i < total; i += WORKERS) {
    const batch = await Promise.all(pages.map((page, k) => (i + k < total ? frame(page, (i + k) / FPS) : null)));
    for (const image of batch) if (image && !ffmpeg.stdin.write(image)) await once(ffmpeg.stdin, 'drain');
    if (i % 300 < WORKERS) console.log(`${i}/${total}`);
  }
  ffmpeg.stdin.end();
  const [code] = await once(ffmpeg, 'close');
  if (code) process.exitCode = code;
}
await browser.close();
server.close();
