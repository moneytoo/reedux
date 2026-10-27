const LIMIT = 50;

export class EntryList {
  constructor({ api, sel, mode, dir }) {
    this.api = api;
    this.sel = sel;
    this.mode = mode;
    this.dir = dir;
    this.entries = [];
    this.ids = new Set();
    this.hasMore = true;
    this.loading = null;
    this.error = null;
    this.cursor = null;
    this.offset = 0;
    this.removedAt = -1;
  }

  path() {
    if (this.sel.type === "category") return `/categories/${this.sel.id}/entries`;
    if (this.sel.type === "feed") return `/feeds/${this.sel.id}/entries`;
    return "/entries";
  }

  params() {
    const p = new URLSearchParams();
    if (this.mode !== "read") p.append("status", "unread");
    if (this.mode !== "unread") p.append("status", "read");
    if (this.sel.type === "all") p.set("globally_visible", "true");
    p.set("order", "published_at");
    p.set("direction", this.dir);
    p.set("limit", LIMIT);
    if (this.cursor != null) p.set(this.dir === "desc" ? "published_before" : "published_after", this.cursor);
    if (this.offset) p.set("offset", this.offset);
    return p;
  }

  loadMore() {
    if (!this.hasMore) return Promise.resolve([]);
    if (!this.loading) {
      this.error = null;
      this.loading = this.fetchPage().finally(() => (this.loading = null));
    }
    return this.loading;
  }

  async fetchPage() {
    let res;
    try {
      res = await this.api.entries(this.path(), this.params());
    } catch (e) {
      this.error = e;
      throw e;
    }
    const page = res.entries || [];
    const added = page.filter((e) => !this.ids.has(e.id));
    for (const e of added) this.ids.add(e.id);
    if (page.length < LIMIT) {
      this.hasMore = false;
    } else if (!added.length) {
      this.offset += LIMIT;
    } else {
      const t = Math.floor(Date.parse(page[page.length - 1].published_at) / 1000);
      this.cursor = this.dir === "desc" ? t + 1 : t - 1;
      this.offset = 0;
    }
    this.entries.push(...added);
    return added;
  }

  index(entry) {
    return entry ? this.entries.findIndex((e) => e.id === entry.id) : -1;
  }

  neighbor(entry, d) {
    const i = this.index(entry);
    return i < 0 ? null : this.entries[i + d] || null;
  }

  successor(entry) {
    const i = this.index(entry);
    const d = i >= 0 && this.removedAt > i ? -1 : 1;
    return this.neighbor(entry, d) || this.neighbor(entry, -d);
  }

  remove(entry) {
    const i = this.index(entry);
    if (i < 0) return;
    this.entries.splice(i, 1);
    this.removedAt = i;
  }
}
