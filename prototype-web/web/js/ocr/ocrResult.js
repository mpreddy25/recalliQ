/**
 * Flattens Tesseract's block tree into the app's OcrResult (see core/contracts.js).
 * Word boxes are in image pixels.
 */
export function toOcrResult(data) {
  const lines = (data.blocks || []).flatMap((b) => b.paragraphs.flatMap((p) => p.lines));
  return {
    text: data.text.trim(),
    confidence: Math.round(data.confidence),
    words: lines.flatMap((line) => line.words.map(({ text, bbox }) => ({
      text, x: bbox.x0, y: bbox.y0, w: bbox.x1 - bbox.x0, h: bbox.y1 - bbox.y0,
    }))),
  };
}
