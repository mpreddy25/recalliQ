/**
 * Voice input that never uses cloud speech recognition. Browsers may send audio to a server
 * by default, so this only starts when on-device recognition is available. Otherwise the
 * UI points to the keyboard's own offline voice typing. Phase 2: Android SpeechRecognizer.
 */
const Recognition = globalThis.SpeechRecognition || globalThis.webkitSpeechRecognition;
const LANGS = ['en-IN', 'en-US'];

export class LocalVoice {
  #active;
  #lang;

  /** @returns {Promise<'ready'|'installable'|'unavailable'>} */
  async status() {
    if (!Recognition?.available) return 'unavailable';
    let installable = false;
    for (const lang of LANGS) {
      const state = await Recognition.available({ langs: [lang], processLocally: true }).catch(() => 'unavailable');
      if (state === 'available') { this.#lang = lang; return 'ready'; }
      if (state === 'downloadable' && !installable) { this.#lang = lang; installable = true; }
    }
    return installable ? 'installable' : 'unavailable';
  }

  /** Downloads the browser's speech pack. Needs a connection, once. */
  install() { return Recognition.install({ langs: [this.#lang], processLocally: true }); }

  listen({ onText, onEnd, onError }) {
    const r = this.#active = new Recognition();
    r.lang = this.#lang;
    r.processLocally = true;
    r.interimResults = true;
    r.onresult = (e) => {
      const results = [...e.results];
      onText(results.map((x) => x[0].transcript).join('').trim(), results.every((x) => x.isFinal));
    };
    r.onerror = (e) => onError(e.error);
    r.onend = () => { this.#active = null; onEnd(); };
    r.start();
  }

  stop() { this.#active?.stop(); }
  get listening() { return Boolean(this.#active); }
}
