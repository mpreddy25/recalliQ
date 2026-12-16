import { terms } from './text.js';

const DIMS = 256;

function hash(s) {
  let h = 2166136261;
  for (let i = 0; i < s.length; i++) h = Math.imul(h ^ s.charCodeAt(i), 16777619);
  return h >>> 0;
}

/** Feature-hashed vectors of words, concepts and character trigrams. Small and model-free. */
export class HashEmbedder {
  name = 'Hashed concept vectors';
  dims = DIMS;

  async embed(text) {
    const v = new Float32Array(DIMS);
    const add = (feature, weight) => {
      const h = hash(feature);
      v[h % DIMS] += h & 0x10000 ? weight : -weight;
    };
    for (const t of terms(text)) {
      add(t, 1);
      if (t[0] !== '#') for (let i = 0; i + 3 <= t.length; i++) add(`~${t.slice(i, i + 3)}`, 0.25);
    }
    const norm = Math.hypot(...v) || 1;
    return v.map((x) => x / norm);
  }
}
