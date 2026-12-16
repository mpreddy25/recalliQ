// Drives the real app in Chrome with the network switched off and saves what it shows.
// Needs `npm install`, Google Chrome, and `npm start` running in another window.
import { mkdir, writeFile } from 'node:fs/promises';
import { fileURLToPath } from 'node:url';
import { chromium } from 'playwright-core';

const dir = fileURLToPath(new URL('./work/app/', import.meta.url));
const bill = fileURLToPath(new URL('../prototype-web/web/samples/electricity-bill.jpg', import.meta.url));
await mkdir(dir, { recursive: true });

const browser = await chromium.launch({ channel: 'chrome' });
const context = await browser.newContext({ viewport: { width: 412, height: 892 }, deviceScaleFactor: 2.5, hasTouch: true, isMobile: true });
const page = await context.newPage();
const shots = [];
const shot = async (name) => { await page.screenshot({ path: `${dir}${name}.jpg`, type: 'jpeg', quality: 90 }); shots.push(name); };
const network = (text) => page.waitForFunction((t) => document.getElementById('network').textContent.includes(t), text, { timeout: 60000 });

await page.goto('http://localhost:5173/');
await network('Ready');
await page.waitForTimeout(500);
await shot('home-online');
await context.setOffline(true);
await network('No network');
await shot('home');

/** One picture per keystroke, then the settled answer. */
async function type(name, text) {
  await page.click('#home');
  await page.waitForTimeout(250);
  await page.click('#query');
  for (let i = 1; i <= text.length; i++) {
    await page.keyboard.type(text[i - 1]);
    await page.waitForTimeout(30); // faster than the app's typing pause, so it answers once
    await shot(`${name}-${i}`);
  }
  await page.keyboard.press('Enter');
  await page.waitForTimeout(500);
  await shot(`${name}-answer`);
  return text.length;
}

const typed = {};
typed.warranty = await type('warranty', 'When does my AC warranty expire?');
await page.click('.source');
await page.waitForTimeout(500);
await shot('warranty-source');
await page.click('.close');
typed.pnr = await type('pnr', "What's my flight PNR?");
typed.upi = await type('upi', 'How much did I pay Lakshmi Kirana?');
typed.miss = await type('miss', 'When is my electricity bill due?');
await page.click('#add');
await page.waitForTimeout(300);
await shot('add');
await page.locator('#sheet').evaluate((d) => d.close());
await page.setInputFiles('#pick-file', bill);
await page.waitForSelector('.scan');
await page.waitForTimeout(120);
await shot('reading');
await page.waitForFunction(() => /searchable/.test(document.getElementById('answer').textContent));
await page.waitForTimeout(300);
await shot('saved');
const words = await page.evaluate(() => new Promise((ok) => {
  indexedDB.open('recalliq').onsuccess = (e) => {
    e.target.result.transaction('items').objectStore('items').getAll().onsuccess = (r) => ok(r.target.result.find((i) => i.blob).ocr.words);
  };
}));
typed.due = await type('due', 'When is my electricity bill due?');
await page.click('#privacy');
await page.waitForTimeout(300);
await shot('privacy');
await browser.close();
await writeFile(`${dir}shots.json`, JSON.stringify({ typed, shots, words }));
console.log(shots.length, 'screens', typed);
