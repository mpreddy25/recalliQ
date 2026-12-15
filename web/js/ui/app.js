import { createEngines } from '../engines.js';
import { MemoryPipeline } from '../core/pipeline.js';
import { shrink } from '../ocr/tesseractOcr.js';
import { LocalVoice } from '../voice/localVoice.js';
import { TrafficMeter } from '../privacy/trafficMeter.js';
import { locate } from './highlight.js';

const $ = (id) => document.getElementById(id);
const SUGGESTIONS = [
  'When does my AC warranty expire?', "What's my flight PNR?",
  'Wi-Fi password at the cafe', 'How much did I pay Lakshmi Kirana?',
];

/** Tiny element builder. Text always goes in as text, never as HTML (OCR output is untrusted). */
function el(tag, props = {}, ...children) {
  const node = Object.assign(document.createElement(tag), props);
  node.append(...children);
  return node;
}

const engines = createEngines();
const pipeline = new MemoryPipeline(engines);
const voice = new LocalVoice();
const stats = { answer: null, ocr: null };
let ready = false;
const meter = new TrafficMeter(() => renderPrivacy());

// ---------- images ----------
const urls = new Map();
function imageUrl(item) {
  if (item.image) return item.image;
  if (!urls.has(item.id)) urls.set(item.id, URL.createObjectURL(item.blob));
  return urls.get(item.id);
}

/** The item's image with the answer boxed. `crop` shifts it so the box is in view. */
function pageView(item, value, crop) {
  const img = el('img', { alt: `Saved ${item.source}: ${item.title}`, src: imageUrl(item) });
  const page = el('span', { className: 'page' }, img);
  const box = locate(item.ocr.words, value);
  if (box) img.decode().then(() => {
    const pad = 10;
    const mark = el('span', { className: 'mark' });
    const percent = (n, of) => `${(100 * n) / of}%`;
    Object.assign(mark.style, {
      left: percent(box.x - pad, img.naturalWidth), width: percent(box.w + 2 * pad, img.naturalWidth),
      top: percent(box.y - pad, img.naturalHeight), height: percent(box.h + 2 * pad, img.naturalHeight),
    });
    page.append(mark);
    if (!crop || !page.parentElement) return;
    const scale = page.clientWidth / img.naturalWidth;
    const view = page.parentElement.clientHeight;
    const furthest = Math.max(0, img.naturalHeight * scale - view);
    page.style.top = `${-Math.min(furthest, Math.max(0, (box.y + box.h / 2) * scale - view / 2))}px`;
  }, () => {});
  return page;
}

// ---------- rendering ----------
const when = (iso) => new Date(iso).toLocaleDateString('en-IN', { day: 'numeric', month: 'short', year: 'numeric' });
const describe = (item) => `${item.source === 'photo' ? 'Photo' : 'Screenshot'}, ${when(item.savedAt)}`;

function renderPrivacy() {
  $('privacy').classList.toggle('leak', meter.cloudRequests > 0);
  $('privacy-text').textContent = `${meter.label} Cloud Traffic · ${meter.cloudRequests ? 'Check connections' : '100% Offline'}`;
  $('network').classList.toggle('off', meter.offline);
  if (!ready) $('network').textContent = 'Loading the on-device text reader…';
  else $('network').textContent = meter.offline ? '✈ No network. Everything still works.' : 'Ready. You can turn on Airplane Mode now.';
}

function renderItems(items, title) {
  $('list-title').textContent = title;
  $('items').replaceChildren(...items.map((item) => el('li', {},
    el('button', { type: 'button', onclick: () => openViewer(item) },
      el('img', { src: imageUrl(item), alt: '' }),
      el('span', {},
        el('span', { className: 't', textContent: item.title }),
        el('span', { className: 'm', textContent: describe(item) }))))));
}

async function renderAllItems() {
  const items = await engines.store.all();
  renderItems(items, `${items.length} items saved on this phone`);
}

function showAnswer(...nodes) {
  $('answer').replaceChildren(...nodes);
  $('answer').hidden = false;
  $('intro').hidden = true;
  $('main').scrollTop = 0;
}

function renderHome() {
  $('answer').hidden = true;
  $('intro').hidden = false;
  return renderAllItems();
}

const paragraph = (className, textContent) => el('p', { className, textContent });

function renderAnswer(query, { answer, hits, ms }) {
  const asked = paragraph('asked', query);
  const timing = paragraph('timing', `Answered on this device in ${ms < 1 ? 'under 1' : Math.round(ms)} ms`);
  if (!answer.found) {
    showAnswer(asked, paragraph('value long', 'Not found'), paragraph('', answer.sentence), timing);
    renderItems([], '');
    return;
  }
  const { item, value } = answer;
  showAnswer(
    asked,
    paragraph('label', answer.label),
    paragraph(`value${value.length > 18 ? ' long' : ''}`, value),
    paragraph('', answer.sentence),
    el('button', { type: 'button', className: 'source', onclick: () => openViewer(item, value) },
      el('span', { className: 'crop' }, pageView(item, value, true)),
      el('span', { className: 'foot' }, el('b', { textContent: item.title }), el('span', { textContent: describe(item) }))),
    timing,
  );
  const others = hits.filter((h) => h.item !== item && h.coverage >= 0.4).map((h) => h.item);
  renderItems(others, others.length ? 'Other matches' : '');
}

const facts = (rows) => el('dl', { className: 'facts' },
  ...rows.flatMap(([k, v]) => [el('dt', { textContent: k }), el('dd', { textContent: v })]));

function openViewer(item, value) {
  const viewer = $('viewer');
  viewer.replaceChildren(
    el('button', { type: 'button', className: 'close', textContent: 'Close', onclick: () => viewer.close() }),
    pageView(item, value, false),
    facts(item.fields.map((f) => [f.label, f.value])),
  );
  viewer.showModal();
  viewer.scrollTop = 0;
}

// ---------- asking ----------
let latest = 0;
let settle;
let typing;

async function ask(query, final) {
  clearTimeout(settle);
  const turn = ++latest;
  if (!query.trim()) return renderHome();
  const result = await pipeline.ask(query);
  if (turn !== latest) return;
  stats.answer = result.ms;
  // While typing, wait for a pause before saying something was not found.
  if (result.answer.found || final) renderAnswer(query, result);
  else settle = setTimeout(() => renderAnswer(query, result), 900);
}

function submit(query) {
  clearTimeout(typing);
  hint('');
  $('query').value = query;
  $('query').blur();
  ask(query, true);
}

$('query').oninput = (e) => {
  hint('');
  clearTimeout(typing);
  typing = setTimeout(() => ask(e.target.value, false), 350);
};
$('ask').onsubmit = (e) => { e.preventDefault(); submit($('query').value); };
$('home').onclick = () => submit('');
$('chips').append(...SUGGESTIONS.map((q) => el('button', { type: 'button', textContent: q, onclick: () => submit(q) })));

// ---------- voice ----------
function hint(text) { $('hint').textContent = text; $('hint').hidden = !text; }

const VOICE_ERRORS = {
  'not-allowed': 'Allow the microphone to ask by voice.',
  'no-speech': 'I did not hear anything. Tap the mic to try again.',
};

$('mic').onclick = async () => {
  if (voice.listening) return voice.stop();
  const status = await voice.status();
  if (status === 'ready') {
    let problem = '';
    $('mic').classList.add('on');
    hint('Listening on this device…');
    voice.listen({
      onText: (text, final) => { $('query').value = text; ask(text, final); },
      onError: (code) => { problem = VOICE_ERRORS[code] || `Voice stopped (${code}). You can type instead.`; },
      onEnd: () => { $('mic').classList.remove('on'); hint(problem); },
    });
  } else if (status === 'installable' && !meter.offline) {
    hint('Downloading the offline speech pack, one time only…');
    const ok = await voice.install().catch(() => false);
    hint(ok ? 'Offline voice is ready. Tap the mic.' : 'The speech pack did not install. Use the mic on your keyboard.');
  } else {
    $('query').value = '';
    $('query').focus();
    hint('Tap the mic on your keyboard to speak.');
  }
};

// ---------- sheets ----------
function openSheet(...nodes) { $('sheet').replaceChildren(...nodes); $('sheet').showModal(); }

const action = (textContent, run) => el('button', {
  type: 'button', className: 'action', textContent, onclick: () => { $('sheet').close(); run?.(); },
});

$('add').onclick = () => openSheet(
  el('h3', { textContent: 'Add to memory' }),
  paragraph('', 'Text is read on this phone. The image never leaves it.'),
  action('Take a photo', () => $('pick-camera').click()),
  action('Choose a screenshot or photo', () => $('pick-file').click()),
);

$('privacy').onclick = async () => openSheet(
  el('h3', { textContent: 'On-device privacy and performance' }),
  facts([
    ['Cloud traffic', meter.label],
    ['Cloud requests', String(meter.cloudRequests)],
    ['Network', meter.offline ? 'Off' : 'On, not used'],
    ['Items on this phone', String((await engines.store.all()).length)],
    ['Last answer', stats.answer === null ? 'None yet' : `${stats.answer.toFixed(1)} ms`],
    ['Last image read', stats.ocr === null ? 'None yet' : `${(stats.ocr / 1000).toFixed(1)} s`],
    ['Text reader', engines.ocr.name],
    ['Search', engines.embedder.name],
    ['Answers', engines.answerer.name],
  ]),
  action('Reset to the 5 sample items', async () => { await engines.store.clear(); await seed(); submit(''); }),
  action('Close'),
);

for (const id of ['sheet', 'viewer']) $(id).onclick = (e) => { if (e.target === $(id)) $(id).close(); };

// ---------- import ----------
$('pick-camera').onchange = (e) => importFrom(e.target, 'photo');
$('pick-file').onchange = (e) => importFrom(e.target, 'screenshot');

async function importFrom(input, source) {
  const file = input.files[0];
  input.value = '';
  if (!file) return;
  latest++;
  clearTimeout(settle);
  $('query').value = '';
  try {
    const blob = await shrink(file);
    const preview = URL.createObjectURL(blob);
    showAnswer(el('div', { className: 'reading' },
      el('div', { className: 'scan' }, el('img', { src: preview, alt: '' })),
      el('div', {}, paragraph('label', 'Reading text'), paragraph('', 'On this device, no upload'))));
    const { item, ocrMs } = await pipeline.importImage(blob, source);
    URL.revokeObjectURL(preview);
    stats.ocr = ocrMs;
    if (!item) {
      showAnswer(paragraph('value long', 'No readable text'), paragraph('', 'Try again closer up, with more light.'));
      return;
    }
    showAnswer(
      paragraph('label', 'Saved and searchable'),
      paragraph('value long', item.title),
      facts(item.fields.slice(0, 6).map((f) => [f.label, f.value])),
      paragraph('timing', `Read on this device in ${(ocrMs / 1000).toFixed(1)} s`),
    );
    await renderAllItems();
  } catch (error) {
    console.error(error);
    showAnswer(paragraph('value long', 'Could not read that image'), paragraph('', 'Use a JPG or PNG and try again.'));
  }
}

// ---------- start ----------
let samples;
async function seed() { for (const item of samples) await pipeline.index(item); }

async function start() {
  renderPrivacy();
  // Kept in memory because "Reset" has to work offline too.
  samples = await (await fetch('samples/seed.json')).json();
  await engines.store.open();
  if (!(await engines.store.all()).length) await seed();
  await renderHome();
  await engines.ocr.init();
  if ('serviceWorker' in navigator) {
    await navigator.serviceWorker.register('sw.js');
    await navigator.serviceWorker.ready; // resolves once every file is cached
  }
  ready = true;
  renderPrivacy();
}

start().catch((error) => {
  console.error(error);
  $('network').textContent = 'ReCalliQ could not start. Reload the page while connected.';
});
