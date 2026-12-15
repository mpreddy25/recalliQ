const squash = (s) => s.toLowerCase().replace(/[^a-z0-9@]/g, '');

/** Box around the words that spell `value`, in image pixels, or null. */
export function locate(words, value) {
  const target = squash(value || '');
  if (!target) return null;
  for (let i = 0; i < words.length; i++) {
    let joined = '';
    for (let j = i; j < words.length && joined.length < target.length; j++) {
      joined += squash(words[j].text);
      if (joined === target) return union(words.slice(i, j + 1));
      if (!target.startsWith(joined)) break;
    }
  }
  return null;
}

function union(ws) {
  const x = Math.min(...ws.map((w) => w.x)), y = Math.min(...ws.map((w) => w.y));
  return { x, y, w: Math.max(...ws.map((w) => w.x + w.w)) - x, h: Math.max(...ws.map((w) => w.y + w.h)) - y };
}
