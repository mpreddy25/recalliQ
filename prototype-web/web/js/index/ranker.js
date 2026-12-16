import { similar, terms } from './text.js';

/**
 * Cosine similarity plus rarity-weighted term coverage. Coverage is also what lets the
 * app say "not found" instead of guessing: a rare query word missing from an item counts
 * heavily against it.
 * @returns {import('../core/contracts.js').Hit[]}
 */
export function rank(items, vector, query, limit = 5) {
  const wanted = [...new Set(terms(query))];
  if (!wanted.length) return [];
  const itemTerms = items.map((it) => [...new Set(terms(`${it.title} ${it.kind} ${it.ocr.text}`))]);
  const weights = wanted.map((w) => {
    const df = itemTerms.filter((ts) => ts.some((t) => similar(w, t))).length;
    return Math.log(1 + (items.length + 1) / (df + 0.5));
  });
  const total = weights.reduce((a, b) => a + b, 0);
  return items.map((item, i) => {
    const coverage = wanted.reduce((sum, w, k) => sum + (itemTerms[i].some((t) => similar(w, t)) ? weights[k] : 0), 0) / total;
    let cosine = 0;
    for (let d = 0; d < vector.length; d++) cosine += vector[d] * item.vector[d];
    return { item, coverage, score: 0.35 * cosine + 0.65 * coverage };
  }).filter((h) => h.coverage > 0).sort((a, b) => b.score - a.score).slice(0, limit);
}
