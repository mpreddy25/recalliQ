// Shared text handling for the Phase 1 embedder and ranker.

const STOP = new Set(('a an the my me i we you your our is are was were be do does did of for from to in on at by with and or '
  + 'it its this that what whats when where who whom whose which how much many show find get give tell please can could '
  + 'have has had will would saved save photographed screenshot photo picture image need want number no details detail about').split(' '));

// Words people use for the same thing. A learned embedding model replaces this in Phase 2.
const CONCEPTS = {
  aircon: 'ac conditioner aircon cooling',
  bill: 'bill invoice receipt tax',
  pay: 'pay paid payment spend spent cost price amount total rupees rs upi gpay phonepe',
  warranty: 'warranty guarantee expiry expire expires claim claims valid validity',
  travel: 'flight pnr plane airline travel trip ticket booking departure depart leave leaves arrival arrive seat boarding fly flying',
  wifi: 'wifi network internet ssid hotspot',
  password: 'password passcode pwd',
  cafe: 'cafe coffee kaapi restaurant',
  contact: 'phone mobile call contact email mail card',
  grocery: 'grocery groceries kirana store shop supermarket',
  electricity: 'electricity electric power current units',
  due: 'due deadline overdue late',
};
const WORD_TO_CONCEPT = new Map(
  Object.entries(CONCEPTS).flatMap(([c, words]) => words.split(' ').map((w) => [w, `#${c}`])));

const normalize = (text) => text.toLowerCase()
  .replace(/wi[\s-]?fi/g, 'wifi').replace(/\bair\s*-?\s*con(ditioner|ditioning)?\b/g, 'ac')
  .replace(/\ba\.c\.?(?=\s|$)/g, 'ac').replace(/['’]s\b/g, '');

const singular = (w) => (w.length > 4 && w.endsWith('s') && !w.endsWith('ss') ? w.slice(0, -1) : w);

/** Meaningful words, in order. */
export const words = (text) =>
  (normalize(text).match(/[a-z0-9]+/g) || []).filter((w) => !STOP.has(w) && (w.length > 1 || /\d/.test(w)));

/** Words mapped to a shared concept where one is known. */
export const terms = (text) => words(text).map((w) => WORD_TO_CONCEPT.get(w) || singular(w));

/** True when the two words are equal, share a long prefix (live typing) or differ by one typo. */
export function similar(a, b) {
  if (a === b) return true;
  if (a[0] === '#' || b[0] === '#' || a.length < 4 || b.length < 4 || /\d/.test(a + b)) return false;
  return b.startsWith(a) || oneEdit(a, b);
}

function oneEdit(a, b) {
  if (a.length < 5 || Math.abs(a.length - b.length) > 1) return false;
  let i = 0;
  while (i < a.length && a[i] === b[i]) i++;
  let j = 0;
  while (j < Math.min(a.length, b.length) - i && a.at(-1 - j) === b.at(-1 - j)) j++;
  return Math.max(a.length, b.length) - i - j <= 1;
}
