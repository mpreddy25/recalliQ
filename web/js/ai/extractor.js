// Turns OCR text into a kind, a title and labelled facts. Runs once, at index time.

const DATE = String.raw`\d{1,2}[-/ ](?:[A-Za-z]{3,9}|\d{1,2})[-/ ,]+\d{2,4}`;
const MONEY = String.raw`(?:Rs\.?|INR|₹)?\s*([\d,]*\d(?:\.\d{2})?)`;

// [key, label, pattern]. Group 1 is the value. First match wins per key.
const PATTERNS = [
  ['pnr', 'PNR', /\bPNR(?:\s*(?:no|number))?\.?[\s:-]*([A-Z0-9]{6}|\d{10})\b/],
  ['flight', 'Flight', /\bFlight(?:\s*no)?\.?[\s:]*([A-Z0-9]{2}[\s-]?\d{3,4})\b/i],
  ['seat', 'Seat', /\bSeat(?:\s*no)?\.?[\s:]*(\d{1,2}[A-K])\b/i],
  ['departure', 'Departure', /\bDepart(?:ure|s)?[\s:]*(\d{1,2}:\d{2}(?:\s*[AP]M)?)/i],
  ['arrival', 'Arrival', /\bArriv(?:al|es)[\s:]*(\d{1,2}:\d{2}(?:\s*[AP]M)?)/i],
  ['password', 'Wi-Fi password', /\b(?:Password|Passcode|Pwd)[\s:]*(\S{4,})/i],
  ['network', 'Wi-Fi network', /\b(?:Network|SSID)(?:\s*name)?[\s:]*(\S{3,})/i],
  ['warrantyEnd', 'Warranty valid till', new RegExp(String.raw`warranty[^\n]*?(?:till|until|upto|up to|expires?(?: on)?)[\s:]*(${DATE})`, 'i')],
  ['compressor', 'Compressor warranty', /Compressor(?:\s*warranty)?[\s:]*(\d+\s*years?)/i],
  ['dueDate', 'Due date', new RegExp(String.raw`\bDue\s*(?:date|on|by)[\s:]*(${DATE})`, 'i')],
  ['amount', 'Amount', new RegExp(String.raw`\b(?:Grand Total|Total Paid|Amount Due|Amount Payable|Amount Paid|Net Payable|Total)[\s:]*${MONEY}`, 'i')],
  ['amount', 'Amount', /(?:Rs\.?|INR|₹)\s*([\d,]*\d(?:\.\d{2})?)/i],
  ['amount', 'Amount', /^\s*(\d{1,3}(?:,\d{2,3})+(?:\.\d{2})?)\s*$/m],
  ['payee', 'Paid to', /\bPaid to[\s:]*([^\n]+)/i],
  ['upiRef', 'UPI reference', /\b(?:UPI Ref(?:erence)?|UTR)(?:\s*(?:no|id))?\.?[\s:]*(\d{8,})/i],
  ['email', 'Email', /([\w.+-]+@[\w-]+\.[\w.-]*\w)/],
  ['phone', 'Phone', /((?:\+91[\s-]?)?[6-9]\d{4}[\s-]?\d{5})\b/],
  ['invoice', 'Invoice number', /\bInvoice\s*(?:no|number)\.?[\s:]*([A-Z0-9/-]+)/i],
  ['consumer', 'Consumer number', /\bConsumer\s*(?:no|number)\.?[\s:]*([\d ]+\d)/i],
  ['units', 'Units consumed', /\bUnits(?:\s*consumed)?[\s:]*(\d+)/i],
  ['date', 'Date', new RegExp(`(${DATE})`)],
];

const KINDS = [
  ['travel', 'Flight booking', /\bPNR\b|boarding|departure/i],
  ['wifi', 'Wi-Fi details', /\bwi-?fi\b|\bSSID\b/i],
  ['receipt', 'UPI receipt', /\bUPI\b|payment successful/i],
  ['bill', 'Bill', /invoice|\bbill\b|warranty|amount due/i],
];

const NUMBER_WORDS = Object.fromEntries(
  ('zero one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen '
    + 'seventeen eighteen nineteen').split(' ').map((w, i) => [w, i])
    .concat('twenty thirty forty fifty sixty seventy eighty ninety'.split(' ').map((w, i) => [w, (i + 2) * 10])));

/**
 * UPI apps print the amount in words too. OCR often misreads the rupee sign as a digit,
 * so the words are the safer source when they are present.
 */
export function amountInWords(text) {
  const match = text.match(/Rupees\s+([A-Za-z\s-]+?)\s+Only/i);
  if (!match) return null;
  let total = 0, part = 0;
  for (const w of match[1].toLowerCase().split(/[\s-]+/)) {
    if (w in NUMBER_WORDS) part += NUMBER_WORDS[w];
    else if (w === 'hundred') part *= 100;
    else if (w === 'thousand') { total += part * 1e3; part = 0; }
    else if (w === 'lakh' || w === 'lakhs') { total += part * 1e5; part = 0; }
    else if (w === 'crore' || w === 'crores') { total += part * 1e7; part = 0; }
    else if (w !== 'and') return null;
  }
  return total + part || null;
}

/** @returns {{kind: string, title: string, fields: import('../core/contracts.js').Field[]}} */
export function extract(text) {
  const fields = [];
  const value = (key) => fields.find((f) => f.key === key)?.value;
  for (const [key, label, pattern] of PATTERNS) {
    const match = !value(key) && text.match(pattern);
    if (match) fields.push({ key, label, value: match[1].trim() });
  }
  const amount = fields.find((f) => f.key === 'amount');
  const spelled = amountInWords(text);
  if (spelled && amount) amount.value = spelled.toLocaleString('en-IN');
  if (amount) amount.value = `₹${amount.value}`;

  const lines = text.split('\n').map((l) => l.trim()).filter((l) => /[A-Za-z]{3}/.test(l));
  let [kind, title] = KINDS.find(([, , pattern]) => pattern.test(text)) || [];
  if (!kind && (value('phone') || value('email'))) {
    kind = 'contact';
    title = lines[0];
    fields.push({ key: 'person', label: 'Name', value: lines[0] });
    if (lines[2]) fields.push({ key: 'company', label: 'Company', value: lines[2] });
  }
  const place = lines[0] || 'Untitled';
  if (kind === 'receipt' && value('payee')) title = value('payee');
  if (kind === 'wifi') title = `${place} Wi-Fi`;
  if (kind === 'bill') title = billTitle(text, place);
  if (kind === 'travel') title = text.match(/^(.+? to .+)$/im)?.[1] || title;
  return { kind: kind || 'note', title: title || place, fields };
}

function billTitle(text, seller) {
  if (/\bAC\b|air conditioner/.test(text) && /warranty/i.test(text)) return 'AC warranty bill';
  const named = text.match(/^\s*((?:\w+ )?(?:electricity|water|gas|mobile|broadband|internet) bill)\s*$/im);
  return named ? named[1] : `${seller} bill`;
}
