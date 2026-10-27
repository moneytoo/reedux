import { storage } from "./util.js";

const BATCH = 500;

const byTitle = (a, b) => a.title.localeCompare(b.title, undefined, { sensitivity: "base" });

export class Store {
  constructor(server) {
    this.server = server;
    this.categories = [];
    this.feeds = [];
    this.feedById = new Map();
    this.unread = new Map();
    this.read = new Map();
    this.iconMem = new Map();
    this.iconPending = new Map();
    this.pushing = Promise.resolve();
  }

  async load(api) {
    const [categories, feeds, counters] = await Promise.all([api.categories(), api.feeds(), api.counters()]);
    this.categories = categories.sort(byTitle);
    this.feeds = feeds.sort(byTitle);
    this.feedById = new Map(feeds.map((f) => [f.id, f]));
    const of = (counts, f) => counts?.[String(f.id)] ?? 0;
    this.unread = new Map(feeds.map((f) => [f.id, of(counters.unreads, f)]));
    this.read = new Map(feeds.map((f) => [f.id, of(counters.reads, f)]));
  }

  adjust(feedId, d) {
    if (!this.unread.has(feedId)) return;
    this.unread.set(feedId, Math.max(0, this.unread.get(feedId) + d));
    this.read.set(feedId, Math.max(0, this.read.get(feedId) - d));
  }

  unreadOf(feedId) {
    return this.unread.get(feedId) ?? 0;
  }

  count(feedId, mode) {
    const unread = this.unreadOf(feedId);
    const read = this.read.get(feedId) ?? 0;
    return mode === "unread" ? unread : mode === "read" ? read : unread + read;
  }

  total(mode) {
    let n = 0;
    for (const f of this.feeds) if (!f.hide_globally && !f.category?.hide_globally) n += this.count(f.id, mode);
    return n;
  }

  markRead(api, entries) {
    return this.mark(api, entries, "read");
  }

  markUnread(api, entries) {
    return this.mark(api, entries, "unread");
  }

  mark(api, entries, status) {
    const list = entries.filter((e) => e.status !== status);
    if (!list.length) return Promise.resolve();
    for (const e of list) {
      e.status = status;
      this.adjust(e.feed_id, status === "read" ? -1 : 1);
    }
    const ids = list.map((e) => e.id);
    this.pushing = this.pushing.then(() => this.send(api, ids, status));
    return this.pushing;
  }

  async send(api, ids, status) {
    for (let i = 0; i < ids.length; i += BATCH) {
      try {
        await api.setStatus(ids.slice(i, i + BATCH), status);
      } catch {}
    }
  }

  icon(api, id) {
    if (this.iconMem.has(id)) return this.iconMem.get(id);
    const key = `reedux.icon:${this.server}:${id}`;
    const cached = storage.raw(key);
    if (cached) {
      this.iconMem.set(id, cached);
      return cached;
    }
    if (!this.iconPending.has(id)) {
      const p = api
        .icon(id)
        .then((icon) => {
          const url = `data:${icon.data}`;
          this.iconMem.set(id, url);
          storage.setRaw(key, url);
          return url;
        })
        .catch(() => null);
      this.iconPending.set(id, p);
    }
    return this.iconPending.get(id);
  }
}
