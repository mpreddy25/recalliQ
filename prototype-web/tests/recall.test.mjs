import test from 'node:test';
import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { MemoryPipeline } from '../web/js/core/pipeline.js';
import { HashEmbedder } from '../web/js/index/hashEmbedder.js';
import { rank } from '../web/js/index/ranker.js';
import { FieldAnswerer } from '../web/js/ai/fieldAnswerer.js';
import { amountInWords, extract } from '../web/js/ai/extractor.js';

class MemoryStore {
  items = [];
  async put(item) { this.items.push(item); }
  async search(vector, query, limit) { return rank(this.items, vector, query, limit); }
}

async function seeded() {
  const pipeline = new MemoryPipeline({ embedder: new HashEmbedder(), store: new MemoryStore(), answerer: new FieldAnswerer() });
  const seed = JSON.parse(await readFile(new URL('../web/samples/seed.json', import.meta.url)));
  for (const item of seed) await pipeline.index(item);
  return pipeline;
}

const ELECTRICITY = `DECCAN POWER\nElectricity Bill\nConsumer No 1042 77391\nBill Month November 2026\nUnits Consumed 286
Bill Date 05-Dec-2026\nAmount Due Rs. 2,316\nDue Date 22-Dec-2026\nPay on time to avoid late fee`;

const CASES = [
  ['When does my AC warranty expire?', 'ac-bill', '13-Apr-2027'],
  ['Show me my AC warranty bill', 'ac-bill', '13-Apr-2027'],
  ['how much did the air conditioner cost', 'ac-bill', '₹42,990'],
  ['compressor warranty', 'ac-bill', '10 years'],
  ['How much did I pay Lakshmi Kirana?', 'upi-receipt', '₹1,840'],
  ['how much did I spend on groceries', 'upi-receipt', '₹1,840'],
  ["What's my flight PNR?", 'flight-pnr', 'SB4KRT'],
  ['What flight PNR did I save?', 'flight-pnr', 'SB4KRT'],
  ['when is my flight to Bengaluru', 'flight-pnr', '6:45 AM'],
  ['what is my seat number', 'flight-pnr', '14C'],
  ['What was the Wi-Fi password at the cafe?', 'wifi-password', 'kaapi@2026'],
  ['wifi password', 'wifi-password', 'kaapi@2026'],
  ["What is Priya's phone number?", 'business-card', '+91 98765 43210'],
  ['email of Priya Nair', 'business-card', 'priya@nilgiri.example'],
  ['who works at Nilgiri Robotics', 'business-card', 'Priya Nair'],
  ['lakshmi kirna payment', 'upi-receipt', '₹1,840'],
];

for (const [query, id, value] of CASES) {
  test(query, async () => {
    const { answer } = await (await seeded()).ask(query);
    assert.equal(answer.item?.id, id);
    assert.equal(answer.value, value);
  });
}

for (const query of ['passport number', 'When is my electricity bill due?', 'how much did I pay for petrol', 'Rahul address']) {
  test(`not found: ${query}`, async () => {
    assert.equal((await (await seeded()).ask(query)).answer.found, false);
  });
}

test('a newly indexed bill becomes answerable', async () => {
  const pipeline = await seeded();
  await pipeline.index({ id: 'new', source: 'photo', savedAt: '2026-12-15', ocr: { text: ELECTRICITY, words: [] } });
  assert.equal((await pipeline.ask('When is my electricity bill due?')).answer.value, '22-Dec-2026');
  assert.equal((await pipeline.ask('how much is the electricity bill')).answer.value, '₹2,316');
  assert.equal((await pipeline.ask('when does my AC warranty expire')).answer.item.id, 'ac-bill');
});

test('amount in words corrects a misread rupee sign', () => {
  assert.equal(amountInWords('Rupees One Lakh Twenty Thousand Five Hundred Only'), 120500);
  const { fields } = extract('Paid to\nRavi\n71,840\nRupees One Thousand Eight Hundred Forty Only\nUPI Ref No 634600018402');
  assert.equal(fields.find((f) => f.key === 'amount').value, '₹1,840');
});
