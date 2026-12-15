/**
 * Measures cloud traffic instead of asserting it. The page's Content Security Policy blocks
 * every other origin; this counts any request to one that the browser reports.
 */
export class TrafficMeter {
  cloudBytes = 0;
  cloudRequests = 0;

  constructor(onChange) {
    new PerformanceObserver((list) => {
      for (const e of list.getEntries()) {
        if (!/^https?:/.test(e.name) || new URL(e.name).origin === location.origin) continue;
        this.cloudRequests++;
        this.cloudBytes += e.transferSize || 0;
      }
      onChange();
    }).observe({ type: 'resource', buffered: true });
    addEventListener('online', onChange);
    addEventListener('offline', onChange);
  }

  get offline() { return !navigator.onLine; }
  get label() { return `${Math.ceil(this.cloudBytes / 1024)} KB`; }
}
