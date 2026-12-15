// Moments shared by the picture (scene.js) and the sound (mix.mjs), derived from the voiceover.
export function cues(lines, typed) {
  const L = Object.fromEntries(lines.map((l) => [l.id, l]));
  const typing = [
    { name: 'warranty', from: L.ask1.start + (L.ask1.end - L.ask1.start) * 0.36, to: L.ask1.end },
    { name: 'pnr', from: L.ask2.start, to: L.ask2.end },
    { name: 'upi', from: L.ask3.start, to: L.ask3.end },
    { name: 'miss', from: L.ask4.start + 0.2, to: L.ask4.end },
    { name: 'due', from: L.again.start, to: L.again.end + 0.35 },
  ].map((c) => ({ ...c, keys: typed[c.name] }));
  return {
    L, typing,
    tap: L.airplane.start + 1.15,
    miss: L.miss.start + (L.miss.end - L.miss.start) * 0.42,
    answers: [L.ans1.start, L.ans2.start, L.ans3.start, L.ans4.start],
    swooshes: [L.buried.start, L.meet.start - 0.35, L.airplane.start - 0.3, L.ask2.start - 0.35, L.ask3.start - 0.35,
      L.ask4.start - 0.35, L.add.start - 0.1, L.traffic.start - 0.3, L.next.start - 0.4, L.end.start - 0.4],
  };
}
