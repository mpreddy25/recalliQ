// The whole film as a pure function of time: seek(t) lays out one frame.
// Every phone screen is a capture of the real app (capture.mjs). The quick-settings panel is drawn.
import { cues } from './cues.js';

const json = async (path) => (await fetch(path)).json();
const { duration, lines, typed } = await json('work/timeline.json');
const { shots, words } = await json('work/app/shots.json');
const { L, typing, tap, miss } = cues(lines, typed);

// ---------- helpers ----------
const clamp = (x, a = 0, b = 1) => Math.min(b, Math.max(a, x));
const out = (x) => 1 - (1 - x) ** 4;
const inOut = (x) => (x < 0.5 ? 8 * x ** 4 : 1 - (-2 * x + 2) ** 4 / 2);
const back = (x) => 1 + 2.4 * (x - 1) ** 3 + 1.4 * (x - 1) ** 2;
/** 0 to 1 between two moments. */
const p = (t, from, seconds, ease = out) => ease(clamp((t - from) / seconds));
const mix = (a, b, k) => a + (b - a) * k;
/** Visible between two moments, with soft edges. */
const span = (t, from, to, fade = 0.35) => Math.min(p(t, from, fade), 1 - p(t, to - fade, fade));
/** Keyframes of number lists: [time, values, seconds to arrive]. */
function keys(t, frames) {
  let v = frames[0][1];
  for (const [at, next, seconds = 0.9] of frames.slice(1)) { const k = p(t, at, seconds, inOut); v = v.map((x, i) => mix(x, next[i], k)); }
  return v;
}
const stage = document.getElementById('stage');
function el(html, parent = stage) {
  const holder = document.createElement('template');
  holder.innerHTML = html.trim();
  return parent.appendChild(holder.content.firstElementChild);
}
function set(node, opacity, transform = '') {
  node.style.visibility = opacity > 0.002 ? 'visible' : 'hidden';
  node.style.opacity = opacity;
  node.style.transform = transform;
}
const load = async (src) => { const img = new Image(); img.src = src; await img.decode(); return img; };

// ---------- assets ----------
const SAMPLES = ['ac-bill', 'flight-pnr', 'wifi-password', 'upi-receipt', 'business-card', 'electricity-bill'];
const art = Object.fromEntries(await Promise.all(SAMPLES.map(async (n) => [n, await load(`../prototype-web/web/samples/${n}.jpg`)])));
const screens = Object.fromEntries(await Promise.all(shots.map(async (n) => [n, await load(`work/app/${n}.jpg`)])));
const LENS = '<circle cx="10.5" cy="10.5" r="6.5"/><path d="M15.5 15.500L21 21"/>';
const PLANE = '<path d="M21 15.5v-2l-7.5-4.500V4a1.5 1.5 0 0 0-3 0v5L3 13.500v2l7.5-2v4.500L8 19.800V21l4-1 4 1v-1.200L13.5 18v-4.500z"/>';
const WIFI = '<path d="M2.5 9a14 14 0 0 1 19 0M5.5 12.500a9.5 9.5 0 0 1 13 0M8.7 16a5 5 0 0 1 6.6 0M12 19.500v.01"/>';
const DATA = '<path d="M5 20v-4M10 20v-8M15 20V8M20 20V4"/>';
const icon = (d, size = 30, color = 'currentColor') => `<svg class="ic" viewBox="0 0 24 24" style="width:${size}px;height:${size}px;color:${color}">${d}</svg>`;

// ---------- background ----------
const glowA = el('<div class="glow"></div>');
const glowB = el('<div class="glow" style="opacity:.6"></div>');

// ---------- 1 and 2: the pile, and the cloud ----------
const COLS = 15, ROWS = 6, TILE = { w: 118, h: 158, gap: 12 };
const tiles = [];
for (let r = 0; r < ROWS; r++) for (let c = 0; c < COLS; c++) {
  const name = SAMPLES[(c * 5 + r * 3 + ((c * r) % 4)) % 6];
  const node = el(`<div class="card" style="width:${TILE.w}px;height:${TILE.h}px;border-radius:12px;box-shadow:none"><img src="${art[name].src}"></div>`);
  const x = 960 + (c - (COLS - 1) / 2) * (TILE.w + TILE.gap) - TILE.w / 2;
  const y = 540 + (r - (ROWS - 1) / 2) * (TILE.h + TILE.gap) - TILE.h / 2;
  tiles.push({ node, x, y, far: Math.hypot(c - 7, r - 2.5), rand: ((c * 37 + r * 91) % 100) / 100 });
}
const heroes = [['ac-bill', 'AC bill', 'bill'], ['flight-pnr', 'Flight PNR', 'pnr'], ['wifi-password', 'Wi-Fi password', 'wifi']].map(([name, label, cue], i) => ({
  at: L[cue].start, x: 270 + i * 480, target: tiles[2 * COLS + 5 + i * 2],
  node: el(`<div class="card" style="width:420px;height:562px"><img src="${art[name].src}"></div>`),
  label: el(`<div class="abs mid" style="left:${270 + i * 480}px;top:800px;width:420px;text-align:center;color:var(--text)">${label}</div>`),
}));
const buried = el('<div class="center big" style="top:425px">Buried under<br><span class="hl">thousands of screenshots</span></div>');
const cloud = el(`<svg viewBox="0 0 24 24" style="left:660px;top:60px;width:600px;height:600px;fill:#171a1fee;stroke:#a3a9b3;stroke-width:.5"><path d="M7 18.500a4.5 4.5 0 0 1-.6-8.96 6 6 0 0 1 11.5-1.200A5.1 5.1 0 0 1 17.5 18.500z"/></svg>`);
const cloudText = el('<div class="center mid" style="top:392px;color:var(--text)">Cloud AI</div>');
const doubts = ['bills?', 'payments?', 'passwords?'].map((w, i) => el(`<div class="big" style="left:${[235, 585, 1145][i]}px;top:770px;font-size:104px"><span class="hl">${w}</span></div>`));
const would = el('<div class="center big" style="top:640px;font-size:104px">Would you upload your</div>');

// ---------- 3: logo ----------
const logo = el(`<div style="left:0;top:0;width:1920px;height:1080px"><svg class="abs" viewBox="0 0 24 24" style="left:450px;top:420px;width:200px;height:200px;fill:none;stroke-linecap:round;stroke-width:2.5"><g stroke="#ff9d42">${LENS.split('<path')[0]}</g><path d="M15.5 15.5L21 21" stroke="#f3f1ec"/></svg><div class="abs wordmark" style="left:690px;top:395px;font-size:196px;line-height:1.15">ReCall<b>iQ</b></div></div>`);
const ring = logo.querySelector('circle'), handle = logo.querySelector('path'), word = logo.querySelector('.wordmark');
ring.style.strokeDasharray = 41; handle.style.strokeDasharray = 8;
const tagline = el('<div class="center mid" style="top:690px;font-size:54px"></div>');
const event = el('<div class="center mid" style="top:800px;font-size:34px">iQOO Builders Cup · Productivity</div>');

// ---------- phone ----------
const phone = el(`<div id="phone"><canvas id="screen" width="1030" height="2230"></canvas><div id="panel" class="abs"><h4>Quick settings</h4><div class="tiles">
<div class="tile">${icon(WIFI)}<span>Wi-Fi</span></div><div class="tile">${icon(DATA)}<span>Mobile data</span></div><div class="tile" style="grid-column:1/3">${icon(PLANE)}<span>Airplane mode</span></div></div></div><div class="finger abs"></div></div>`);
const ctx = phone.querySelector('canvas').getContext('2d');
const panel = phone.querySelector('#panel'), finger = phone.querySelector('.finger');
const [tWifi, tData, tPlane] = panel.querySelectorAll('.tile');

/** Which app screen is showing, with a short crossfade between different views. */
const track = [[0, 'home-online'], [tap + 0.25, 'home']];
const typingTrack = typing.flatMap((c) => Array.from({ length: c.keys }, (_, k) => [c.from + ((c.to - c.from) * k) / c.keys, `${c.name}-${k + 1}`]));
track.push(...typingTrack,
  [L.ans1.start - 0.1, 'warranty-answer'], [L.ask2.start - 0.3, 'home'],
  [L.ans2.start - 0.1, 'pnr-answer'], [L.ask3.start - 0.3, 'home'],
  [L.ans3.start - 0.1, 'upi-answer'], [L.ask4.start - 0.2, 'home'],
  [miss, 'miss-answer'], [L.add.start + 0.1, 'add'], [L.read.start, 'reading'], [L.read.end - 0.1, 'saved'],
  [L.ans4.start - 0.1, 'due-answer'], [L.traffic.start + 0.1, 'privacy']);
track.sort((a, b) => a[0] - b[0]);
const isKey = (name) => /-\d+$/.test(name);
function drawScreen(t) {
  let i = track.length - 1;
  while (i > 0 && track[i][0] > t) i--;
  const [at, name] = track[i];
  ctx.globalAlpha = 1;
  const k = isKey(name) || i === 0 ? 1 : p(t, at, 0.25);
  if (k < 1) ctx.drawImage(screens[track[i - 1][1]], 0, 0);
  ctx.globalAlpha = k;
  ctx.drawImage(screens[name], 0, 0);
}

// ---------- side copy ----------
/** A question with its answer, beside the phone. */
const side = (x, small, big, size = 150) => ({
  small: el(`<div class="mid" style="left:${x}px;top:370px;width:900px;font-size:50px">${small}</div>`),
  big: el(`<div class="big" style="left:${x}px;top:470px;width:1050px;font-size:${size}px">${big}</div>`),
});
const airText = side(150, 'First', 'Airplane Mode', 136);
airText.small.textContent = 'Switch on';
const off1 = el(`<div class="mid" style="left:150px;top:660px;display:flex;gap:22px;align-items:center;color:var(--accent)">${icon(WIFI, 52)}No Wi-Fi</div>`);
const off2 = el(`<div class="mid" style="left:470px;top:660px;display:flex;gap:22px;align-items:center;color:var(--accent)">${icon(DATA, 52)}No mobile data</div>`);
const just = el('<div class="big" style="left:150px;top:450px;font-size:170px">Just ask.</div>');
const q1 = side(150, 'When does my AC warranty expire?', '13 April<br><span class="hl">2027</span>', 176);
const q1src = el('<div class="mid" style="left:150px;top:880px;width:800px">From the bill itself</div>');
const q2 = side(900, "What's my flight PNR?", '<span class="hl">SB4KRT</span>', 196);
const q2src = el('<div class="mid" style="left:900px;top:720px;width:900px">Hyderabad to Bengaluru, 25 December</div>');
const q3 = side(150, 'How much did I pay Lakshmi Kirana?', '<span class="hl">₹1,840</span>', 210);
const q3src = el('<div class="mid" style="left:150px;top:740px;width:900px">From a UPI screenshot</div>');
const q4 = side(150, 'When is my electricity bill due?', 'Not found', 170);
const q4src = el('<div class="mid" style="left:150px;top:690px;width:850px">Not saved yet, so it does not guess.</div>');
const q5 = side(150, 'When is my electricity bill due?', '22 December<br><span class="hl">2026</span>', 150);
const note = el('<div class="note">Real app screens, captured with the network off. Sample data is fictional.</div>');

// ---------- the bill being read ----------
const BILL = { w: 560, h: Math.round((560 * art['electricity-bill'].naturalHeight) / art['electricity-bill'].naturalWidth) };
const bill = el(`<div class="card" style="width:${BILL.w}px;height:${BILL.h}px"><img src="${art['electricity-bill'].src}"></div>`);
const ratio = BILL.w / art['electricity-bill'].naturalWidth;
const boxes = words.map((w) => el(`<div class="box abs" style="left:${w.x * ratio - 3}px;top:${w.y * ratio - 3}px;width:${w.w * ratio + 6}px;height:${w.h * ratio + 6}px"></div>`, bill));
const beam = el('<div class="abs" style="left:0;width:100%;height:5px;background:#ff9d42;box-shadow:0 0 34px 9px #ff9d42aa"></div>', bill);
const readText = el('<div class="mid" style="left:150px;top:130px;color:var(--text)">Reading on the device</div>');

// ---------- zero, roadmap ----------
const zero = el('<div class="big" style="left:140px;top:330px;font-size:400px;line-height:.95;white-space:nowrap">0 <span class="ok" style="font-size:210px">KB</span></div>');
const zeroText = el('<div class="mid" style="left:160px;top:750px;font-size:56px">sent to the cloud</div>');
const next = el('<div class="center big" style="top:150px;font-size:104px">Next: <span class="hl">native on Android</span></div>');
const rows = [['Read text', 'ML Kit'], ['Search', 'Learned embeddings'], ['Answer', 'On-device language model']].map(([k, v], i) => {
  const node = el(`<div class="row" style="top:${345 + i * 145}px"><span class="k">${k}</span><span>${v}</span></div>`);
  return { node, to: node.children[1] };
});
const built = el('<div class="center mid" style="top:850px;font-size:50px">Designed for the iQOO 16</div>');

const slide = (node, t, from, to, dy = 50) => {
  const a = p(t, from, 0.6), z = p(t, to - 0.35, 0.35, (x) => x * x);
  set(node, a * (1 - z), `translateY(${(1 - a) * dy - z * 30}px)`);
};
const pop = (node, t, from, to) => {
  const z = p(t, to - 0.35, 0.35, (x) => x * x);
  set(node, p(t, from, 0.2) * (1 - z), `translateY(${-z * 30}px) scale(${mix(0.8, 1, p(t, from, 0.55, back))})`);
  node.style.transformOrigin = 'left center';
};

// ---------- one frame ----------
function seek(t) {
  set(glowA, 0.9, `translate(${300 + 260 * Math.sin(t * 0.21)}px,${-700 + 130 * Math.cos(t * 0.27)}px)`);
  set(glowB, 0.6, `translate(${-600 + 220 * Math.cos(t * 0.17)}px,${350 + 120 * Math.sin(t * 0.23)}px)`);

  // Pile
  const gather = L.buried.start, rise = L.cloud.start, halt = L.upload.start, drop = L.meet.start - 0.75;
  for (const h of heroes) {
    const a = p(t, h.at - 0.08, 0.65, back), g = p(t, gather, 0.9, inOut);
    const x = mix(h.x, h.target.x - (420 - TILE.w) / 2, g), y = mix(190, h.target.y - (562 - TILE.h) / 2, g);
    const bob = Math.sin(t * 1.6 + h.x) * 7 * (1 - g);
    set(h.node, p(t, h.at - 0.08, 0.2) * (1 - p(t, gather + 0.75, 0.2)), `translate(${x}px,${y + (1 - a) * 240 + bob}px) rotate(${(1 - a) * 9 + (h.x - 750) / 160 * (1 - g)}deg) scale(${mix(1, TILE.w / 420, g)})`);
    set(h.label, p(t, h.at + 0.1, 0.4) * (1 - p(t, gather, 0.25)), `translateY(${(1 - a) * 40}px)`);
  }
  const stopped = clamp(t, rise, halt);
  for (const b of tiles) {
    const a = p(t, gather + 0.25 + b.far * 0.07, 0.5);
    const up = clamp((stopped - rise - b.rand * 0.5) / 2.6) ** 1.6;
    const fall = clamp((t - drop - b.rand * 0.2) / 0.75) ** 2;
    const dim = mix(mix(1, 0.34, p(t, gather + 0.9, 0.6)), 0.6, p(t, rise, 0.4)) * mix(1, 0.25, p(t, halt, 0.4));
    const x = mix(b.x, 901, up * 0.75), y = mix(b.y, 320, up * 0.75);
    set(b.node, a * dim * (1 - fall), `translate(${x}px,${y + fall * 900}px) scale(${a * mix(1, 0.35, up)}) rotate(${fall * (b.rand - 0.5) * 70}deg)`);
  }
  slide(buried, t, gather + 0.9, rise + 0.1);
  const cloudIn = span(t, rise, drop + 0.4);
  set(cloud, cloudIn, `translateY(${(1 - p(t, rise, 0.8)) * -160 + Math.sin(t * 1.3) * 8}px)`);
  set(cloudText, cloudIn * p(t, rise + 0.3, 0.4));
  slide(would, t, halt, drop + 0.2);
  const asked = L.upload.end - L.upload.start;
  doubts.forEach((d, i) => pop(d, t, halt + asked * [0.42, 0.58, 0.76][i], drop + 0.25));

  // Logo: opening reveal and closing card
  const closing = t > L.next.start;
  const at = closing ? L.end.start - 0.25 : L.meet.start - 0.15;
  const gone = closing ? 1 : 1 - p(t, L.airplane.start - 0.5, 0.4, (x) => x * x);
  const shown = p(t, at, 0.15) * gone;
  set(logo, shown, `translateY(${mix(0, -70, p(t, closing ? L.tag.start : L.private.start, 0.7, inOut))}px) scale(${1 + 0.012 * Math.max(0, t - at)})`);
  ring.style.strokeDashoffset = 41 * (1 - p(t, at, 0.8, inOut));
  handle.style.strokeDashoffset = 8 * (1 - p(t, at + 0.6, 0.3));
  word.style.clipPath = `inset(0 ${100 * (1 - p(t, at + 0.35, 0.8, inOut))}% 0 0)`;
  tagline.textContent = closing ? 'Your phone remembers, and keeps it to itself.' : 'Private memory, right on your phone';
  set(tagline, p(t, closing ? L.tag.start : L.private.start, 0.6) * gone);
  set(event, closing ? p(t, L.tag.start + 1, 0.7) : 0);
  if (closing) stage.style.filter = `brightness(${1 - p(t, duration - 0.6, 0.6, (x) => x)})`; else stage.style.filter = '';

  // Phone: [x, y, scale, rotateY, rotateX, rotateZ]
  const R = [470, 0, 1, -13, 3, 0], LEFT = [-470, 0, 1, 13, 3, 0];
  const pose = keys(t, [
    [0, [470, 1150, 1, -38, 18, 6]],
    [L.airplane.start - 0.45, [440, 250, 1.5, -11, 3, 0], 1],
    [L.ask1.start - 0.35, R, 0.9],
    [L.src1.start - 0.1, [430, 190, 1.55, -5, 1, 0], 1.1],
    [L.ask2.start - 0.45, LEFT, 0.9],
    [L.ans2.start, [-450, 130, 1.3, 7, 1, 0], 0.9],
    [L.ask3.start - 0.45, R, 0.9],
    [L.ans3.start, [450, 130, 1.3, -7, 1, 0], 0.9],
    [L.ask4.start - 0.45, R, 0.9],
    [L.ans4.start, [450, 60, 1.2, -7, 1, 0], 0.9],
    [L.traffic.start - 0.2, [470, -150, 1.25, -9, 2, 0], 1],
    [L.next.start - 0.45, [900, 1200, 0.9, -40, 10, 10], 0.8],
  ]);
  const sway = Math.sin(t * 0.8);
  const on = t > L.airplane.start - 0.5 && t < L.next.start + 0.5;
  set(phone, on ? 1 : 0, `translate3d(${pose[0]}px,${pose[1] + sway * 6}px,0) rotateY(${pose[3] + sway * 1.5}deg) rotateX(${pose[4]}deg) rotateZ(${pose[5]}deg) scale(${pose[2]})`);
  if (on) drawScreen(t);

  // Quick settings
  const down = p(t, L.airplane.start + 0.1, 0.5) * (1 - p(t, L.nonet.end - 0.15, 0.5, inOut));
  set(panel, down > 0 ? 1 : 0);
  panel.style.clipPath = `inset(0 0 ${100 * (1 - down)}% 0 round 46px)`;
  const flip = p(t, tap, 0.2), lost = p(t, tap + 0.2, 0.3);
  tPlane.style.background = flip > 0.5 ? '#ff9d42' : '#272c35';
  tPlane.style.color = flip > 0.5 ? '#1c0f02' : '#a3a9b3';
  tPlane.style.transform = `scale(${1 - 0.05 * Math.sin(Math.PI * flip)})`;
  for (const n of [tWifi, tData]) { n.style.background = lost > 0.5 ? '#272c35' : '#1d6b46'; n.style.color = lost > 0.5 ? '#6d747f' : '#eafff3'; }
  const reach = p(t, tap - 0.6, 0.6, inOut);
  set(finger, span(t, tap - 0.6, tap + 0.6, 0.25), `translate(${mix(330, 190, reach)}px,${mix(560, 238, reach)}px) scale(${1 - 0.25 * Math.sin(Math.PI * p(t, tap - 0.08, 0.3, (x) => x))})`);

  // Copy beside the phone
  slide(airText.small, t, L.airplane.start, L.ask1.start - 0.1);
  slide(airText.big, t, L.airplane.start + 0.1, L.ask1.start - 0.1);
  slide(off1, t, L.nonet.start, L.ask1.start - 0.1);
  slide(off2, t, L.nonet.start + (L.nonet.end - L.nonet.start) * 0.5, L.ask1.start - 0.1);
  slide(just, t, L.ask1.start - 0.05, typing[0].from + 0.1);
  const qa = (q, src, from, answer, srcAt, to) => {
    slide(q.small, t, from, to);
    pop(q.big, t, answer - 0.05, to);
    if (src) slide(src, t, srcAt, to);
  };
  qa(q1, q1src, typing[0].from + 0.1, L.ans1.start, L.src1.start, L.ask2.start - 0.2);
  qa(q2, q2src, L.ask2.start, L.ans2.start, L.ans2.start + 0.6, L.ask3.start - 0.2);
  qa(q3, q3src, L.ask3.start, L.ans3.start, L.ans3.start + 0.8, L.ask4.start - 0.2);
  qa(q4, q4src, L.ask4.start, miss, miss + 0.7, L.add.start + 0.05);
  qa(q5, null, L.again.start + 0.15, L.ans4.start, 0, L.traffic.start - 0.1);
  const aside = t > L.ask2.start - 0.4 && t < L.ask3.start - 0.4;
  set(note, aside ? span(t, L.ask2.start, L.ask3.start - 0.45) : span(t, L.ask1.start, L.ask2.start - 0.45) + span(t, L.ask3.start, L.next.start - 0.2), `translateX(${aside ? 820 : 0}px)`);

  // The new bill
  const enter = p(t, L.add.start - 0.05, 0.8), fly = p(t, L.read.end - 0.15, 0.6, inOut);
  set(bill, p(t, L.add.start - 0.05, 0.25) * (1 - p(t, L.read.end + 0.3, 0.15)),
    `translate(${mix(mix(-700, 250, enter), 1150, fly)}px,${mix(235, 260, fly)}px) rotate(${mix(-14, -2, enter)}deg) scale(${mix(1, 0.25, fly)})`);
  const scan = p(t, L.read.start, (L.read.end - L.read.start) * 0.85, (x) => x);
  beam.style.top = `${scan * 100}%`;
  beam.style.opacity = scan > 0 && scan < 1 ? 1 : 0;
  boxes.forEach((b, i) => { b.style.opacity = clamp((scan * BILL.h - words[i].y * ratio) / 25); });
  slide(readText, t, L.read.start, L.read.end + 0.1);

  // Zero, then the roadmap
  const zeroAt = L.traffic.start + (L.traffic.end - L.traffic.start) * 0.5;
  pop(zero, t, zeroAt, L.next.start - 0.2);
  slide(zeroText, t, zeroAt + 0.3, L.next.start - 0.2);
  const roadEnd = L.end.start - 0.2;
  slide(next, t, L.next.start - 0.1, roadEnd);
  rows.forEach((r, i) => {
    const at = L.next.start + 0.35 + i * 0.25;
    slide(r.node, t, at, roadEnd);
    const k = p(t, at + 0.15, 0.6);
    set(r.to, k, `translateX(${(1 - k) * 80}px)`);
  });
  slide(built, t, L.next.start + 1.35, roadEnd);
}

await Promise.all([...document.images].map((i) => i.decode()));
seek(0);
Object.assign(window, { seek, duration, ready: true });

// Open index.html?play in a browser to watch it without sound.
if (location.search === '?play') { const t0 = performance.now(); (function loop() { seek(((performance.now() - t0) / 1000) % duration); requestAnimationFrame(loop); })(); }
