// Phase 1 answer engine: works out which fact the question asks for and reads it from the
// best match. An SLM prompted with the same hits takes over in Phase 2.

const MIN_COVERAGE = 0.5;

// [question pattern, field keys to try in order]
const INTENTS = [
  [/compressor/i, ['compressor']],
  [/pass(word|code)|\bpwd\b/i, ['password']],
  [/\bpnr\b|booking (ref|code|number)/i, ['pnr']],
  [/\bseat\b/i, ['seat']],
  [/\b(arriv\w*|land|reach)\b/i, ['arrival']],
  [/(when|what time|time).*(flight|depart|fly|leave)|departure/i, ['departure']],
  [/flight (number|no)\b|which flight/i, ['flight']],
  [/\bdue\b|deadline|last date|pay by/i, ['dueDate', 'amount']],
  [/(how much|amount|cost|price|spen[dt]|total|paid|pay)/i, ['amount']],
  [/warranty|guarantee|expir/i, ['warrantyEnd']],
  [/e-?mail/i, ['email']],
  [/phone|mobile|contact|call|number of/i, ['phone', 'email']],
  [/upi ref|reference|transaction|utr/i, ['upiRef']],
  [/invoice/i, ['invoice']],
  [/consumer/i, ['consumer']],
  [/units/i, ['units']],
  [/\bwho\b/i, ['person', 'payee']],
  [/network|ssid|wi-?fi/i, ['password', 'network']],
  [/\bwhen\b|\bdate\b/i, ['date', 'dueDate']],
];
const HEADLINE = {
  travel: ['pnr'], wifi: ['password'], receipt: ['amount'], bill: ['amount'], contact: ['phone', 'email'], note: [],
};

export class FieldAnswerer {
  name = 'Field extraction';

  async answer(query, hits) {
    const top = hits[0];
    if (!top || top.coverage < MIN_COVERAGE) {
      return { found: false, sentence: 'Nothing saved on this phone matches that.' };
    }
    const { item } = top;
    const asked = INTENTS.find(([pattern]) => pattern.test(query))?.[1] || [];
    const pick = (keys) => keys.map((k) => item.fields.find((f) => f.key === k)).find(Boolean);
    const direct = pick(asked);
    const field = direct || pick(HEADLINE[item.kind]);
    if (!field) return { found: true, value: item.title, label: 'Best match', sentence: 'Here is the closest match.', item };
    return {
      found: true, value: field.value, label: field.label, item,
      sentence: direct || !asked.length ? sentenceFor(field, item) : `I could not read that detail, but this is the closest match.`,
    };
  }
}

function sentenceFor({ key, value }, item) {
  const get = (k) => item.fields.find((f) => f.key === k)?.value;
  switch (key) {
    case 'amount':
      if (item.kind === 'receipt') return `You paid ${value} to ${get('payee') || item.title}${get('date') ? ` on ${get('date')}` : ''}.`;
      return get('dueDate') ? `${item.title}: ${value}, due on ${get('dueDate')}.` : `${item.title}: ${value} in total.`;
    case 'warrantyEnd': return `Your ${item.title.replace(/ (warranty )?bill$/i, '')} warranty is valid till ${value}.`;
    case 'compressor': return `The compressor is covered for ${value}.`;
    case 'pnr': return `${item.title}${get('date') ? ` on ${get('date')}` : ''}${get('departure') ? `, departing ${get('departure')}` : ''}.`;
    case 'departure': return `Your flight leaves at ${value}${get('date') ? ` on ${get('date')}` : ''}.`;
    case 'arrival': return `Your flight lands at ${value}.`;
    case 'seat': return `You are in seat ${value}.`;
    case 'password': return get('network') ? `For the network ${get('network')}.` : `From ${item.title}.`;
    case 'dueDate': return `${item.title} is due on ${value}${get('amount') ? `. Amount: ${get('amount')}` : ''}.`;
    case 'phone': case 'email': case 'person': return [get('person'), get('company')].filter(Boolean).join(', ') || item.title;
    default: return `From ${item.title}.`;
  }
}
