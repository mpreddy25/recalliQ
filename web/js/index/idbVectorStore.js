import { rank } from './ranker.js';

const asPromise = (request) => new Promise((ok, fail) => {
  request.onsuccess = () => ok(request.result);
  request.onerror = () => fail(request.error);
});

/** IndexedDB for persistence, in-memory scan for search. Not encrypted yet (Phase 2). */
export class IdbVectorStore {
  name = 'IndexedDB + cosine scan';
  #db;
  #items = new Map();

  async open() {
    const request = indexedDB.open('recalliq', 1);
    request.onupgradeneeded = () => request.result.createObjectStore('items', { keyPath: 'id' });
    this.#db = await asPromise(request);
    for (const item of await asPromise(this.#store('readonly').getAll())) this.#items.set(item.id, item);
  }

  #store(mode) { return this.#db.transaction('items', mode).objectStore('items'); }

  async put(item) {
    await asPromise(this.#store('readwrite').put(item));
    this.#items.set(item.id, item);
  }

  async all() {
    return [...this.#items.values()].sort((a, b) => b.savedAt.localeCompare(a.savedAt));
  }

  async search(vector, query, limit) { return rank([...this.#items.values()], vector, query, limit); }

  async clear() {
    await asPromise(this.#store('readwrite').clear());
    this.#items.clear();
  }
}
