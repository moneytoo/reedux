import { Api, normalizeServer, errorText } from "./api.js";
import { Store } from "./store.js";
import { EntryList } from "./list.js";
import { Gestures } from "./gestures.js";
import { Columns } from "./columns.js";
import { Nav } from "./nav.js";
import { FeedsView, MODES } from "./feeds.js";
import { EntriesView } from "./entries.js";
import { ArticleView } from "./article.js";
import { Dialogs } from "./dialogs.js";
import { installIcons } from "./icons.js";
import { h, storage, openUrl, snackbar } from "./util.js";

const DEMO = { server: "https://miniflux.reedux.app", key: "demo" };
const ALL = { type: "all", id: null };
const REFRESH_AFTER = 10 * 60 * 1000;

class App {
  constructor() {
    this.settings = { ...DEMO, ...storage.get("reedux.settings", {}) };
    this.dir = storage.get("reedux.sort", "desc");
    this.mode = "unread";
    this.selection = ALL;
    this.focus = 1;
    this.current = null;
    this.cardClosed = false;
    this.list = null;
    this.refreshing = null;
    this.refreshed = 0;
    this.skipped = new Set();
  }

  init() {
    installIcons();
    this.gestures = new Gestures(document.body);
    this.connect(this.settings);
    this.columns = new Columns(this);
    this.feeds = new FeedsView(this);
    this.entries = new EntriesView(this);
    this.article = new ArticleView(this);
    this.dialogs = new Dialogs(this);
    this.nav = new Nav(this);
    this.columns.layout();
    this.refreshed = Date.now();
    this.openList(ALL);
    this.loadMeta();
    document.addEventListener("keydown", (e) => this.onKey(e));
    document.addEventListener("visibilitychange", () => this.resumed());
    addEventListener("pageshow", (e) => e.persisted && this.resumed());
    setInterval(() => this.entries.updateTimes(), 60000);
    document.fonts?.ready.then(() => this.entries.measureAll());
  }

  connect(settings) {
    this.api = new Api(settings.server, settings.key);
    this.store = new Store(normalizeServer(settings.server));
  }

  get multi() {
    return this.columns.n > 1;
  }

  feedIcon(feed) {
    const img = h("img", "ficon");
    img.alt = "";
    img.draggable = false;
    img.decoding = "async";
    const id = feed?.icon?.icon_id;
    if (!id) return img;
    const loaded = () => img.classList.add("loaded");
    img.addEventListener("load", loaded, { once: true });
    const url = this.store.icon(this.api, id);
    if (typeof url === "string") img.src = url;
    else url.then((u) => u && (img.src = u));
    return img;
  }

  listTitle(sel = this.selection) {
    if (sel.type === "all") return MODES[this.mode];
    if (sel.type === "category") return this.store.categories.find((c) => c.id === sel.id)?.title ?? "";
    return this.store.feedById.get(sel.id)?.title ?? "";
  }

  listCount() {
    const { selection: sel, store, mode } = this;
    if (sel.type === "all") return store.total(mode);
    if (sel.type === "feed") return store.count(sel.id, mode);
    return store.feeds.reduce((n, f) => (f.category?.id === sel.id ? n + store.count(f.id, mode) : n), 0);
  }

  newList(sel) {
    return new EntryList({ api: this.api, sel, mode: this.mode, dir: this.dir });
  }

  openList(sel, { keepCurrent = false } = {}) {
    this.selection = sel;
    this.list = this.newList(sel);
    this.list.autoSelect = !keepCurrent;
    this.feeds.updateSelection(true);
    this.entries.setList(this.list);
    this.loadMore();
  }

  skipEmpty() {
    const { list, selection } = this;
    if (list.entries.length || list.hasMore || list.loading || list.error) return false;
    if (selection.type === "all") {
      if (this.multi && this.article.entry) this.select(null);
      return false;
    }
    this.skipped.add(`${selection.type}:${selection.id}`);
    this.openList(this.feeds.nextAvailable(selection, this.skipped));
    return true;
  }

  async loadMore() {
    const list = this.list;
    if (!list.hasMore || list.loading) return;
    let added;
    try {
      const p = list.loadMore();
      this.entries.renderFooter();
      added = await p;
    } catch (e) {
      if (list === this.list) this.entries.renderFooter();
      return;
    }
    if (list !== this.list) return;
    this.entries.updateTitle();
    this.entries.append(added);
    if (list.entries.length) this.skipped.clear();
    else if (this.skipEmpty()) return;
    if (list.autoSelect) {
      list.autoSelect = false;
      this.autoSelect();
    } else if (this.multi && !this.current && list.entries.length) {
      this.select(list.entries[0]);
    }
    this.entries.renderFooter();
    this.entries.checkLoadMore();
  }

  autoSelect() {
    const first = this.list.entries[0] || null;
    if (this.multi || this.focus === 2) {
      this.select(first);
      if (!first && this.focus === 2) this.navigate(1);
    } else {
      this.select(null);
    }
  }

  select(entry) {
    this.setCurrent(entry);
    this.article.show(entry);
    this.syncFocus();
  }

  setCurrent(entry) {
    const prev = this.current;
    this.current = entry;
    this.entries.updateSelection(prev, entry);
    if (entry && this.list.index(entry) >= this.list.entries.length - 3) this.loadMore();
  }

  openEntry(entry) {
    if (this.current?.id !== entry.id) this.select(entry);
    this.navigate(2);
  }

  selectRow(sel) {
    this.skipped.clear();
    if (sel.type !== this.selection.type || sel.id !== this.selection.id) this.openList(sel);
    this.navigate(this.columns.n === 2 ? 0 : 1);
  }

  navigate(focus, velocity = 0) {
    this.focus = focus;
    const wasVisible = this.columns.isVisible(1);
    this.columns.goTo(this.columns.posFor(focus), velocity);
    if (!wasVisible && this.columns.isVisible(1)) this.entries.revealSelection();
    this.syncFocus();
    this.nav.sync();
  }

  setPos(pos, velocity = 0) {
    const n = this.columns.n;
    const focus = n === 1 ? pos : pos === 0 ? 0 : this.focus === 0 ? 1 : this.focus;
    this.navigate(focus, velocity);
  }

  canShowPos(pos) {
    return !(this.columns.n === 1 && pos === 2 && !this.current);
  }

  canGoBack() {
    return this.dialogs.open || this.columns.pos > 0;
  }

  back() {
    if (this.dialogs.open) {
      this.dialogs.close();
      this.syncFocus();
      return;
    }
    if (this.columns.pos > 0) this.setPos(this.columns.pos - 1);
  }

  goBack() {
    this.back();
    this.nav.sync();
  }

  onLayout(changed) {
    if (!this.entries) return;
    this.entries.setReveal(this.columns.reveal);
    if (!changed) return;
    if (this.multi && !this.current && this.list?.entries.length) this.select(this.list.entries[0]);
    else if (this.list) this.skipEmpty();
    this.dialogs.relayout();
    this.nav.sync();
  }

  onColumnsSettled() {
    this.entries?.onSettle();
    if (!this.current && this.article?.entry && !this.columns.isVisible(2)) this.article.show(null);
  }

  setMode(mode) {
    if (mode === this.mode) return;
    this.mode = mode;
    this.feeds.render();
    this.openList(this.selection, { keepCurrent: true });
    this.article.updateFab();
  }

  toggleSort() {
    this.dir = this.dir === "desc" ? "asc" : "desc";
    storage.set("reedux.sort", this.dir);
    this.entries.setSort(this.dir);
    this.openList(this.selection, { keepCurrent: true });
  }

  async loadMeta() {
    const store = this.store;
    try {
      await store.load(this.api);
    } catch (e) {
      if (store === this.store) this.refreshed = 0;
      snackbar(errorText(e));
      return;
    }
    if (store !== this.store) return;
    this.refreshed = Date.now();
    this.feeds.render();
    this.entries.updateTitle();
  }

  resumed() {
    if (document.visibilityState !== "visible" || Date.now() - this.refreshed < REFRESH_AFTER) return;
    this.refresh();
  }

  refresh() {
    if (!this.refreshing) {
      this.refreshing = Promise.allSettled([this.loadMeta(), this.reloadList()]).finally(() => (this.refreshing = null));
    }
    return this.refreshing;
  }

  async reloadList() {
    const sel = this.selection;
    const list = this.newList(sel);
    try {
      await list.loadMore();
    } catch (e) {
      snackbar(errorText(e));
      return;
    }
    if (this.selection !== sel || this.list.mode !== list.mode || this.list.dir !== list.dir || list.api !== this.api) return;
    this.list = list;
    this.entries.setList(list, { keepScroll: true });
    const fresh = this.current && list.entries.find((e) => e.id === this.current.id);
    if (fresh) {
      this.current = fresh;
      this.article.refreshEntry(fresh);
    }
    if (this.skipEmpty()) return;
    if (this.multi && !this.current) this.select(list.entries[0] || null);
    this.entries.checkLoadMore();
  }

  markRead(entry, opts) {
    this.setStatus(entry, "read", opts);
  }

  markUnread(entry, opts) {
    if (this.mode !== "unread") this.setStatus(entry, "unread", opts);
  }

  setStatus(entry, status, { slide = false } = {}) {
    entry = this.list.entries.find((e) => e.id === entry?.id) || entry;
    if (!entry || entry.status === status) return;
    const removing = this.mode !== "all" && this.mode !== status;
    const isCurrent = this.current?.id === entry.id;
    const next = removing && isCurrent ? this.list.successor(entry) : null;
    if (status === "read") this.store.markRead(this.api, [entry]);
    else this.store.markUnread(this.api, [entry]);
    this.feeds.render();
    if (removing) {
      this.list.remove(entry);
      this.entries.remove(entry, { slide });
      if (isCurrent) this.advanceTo(next);
    }
    this.entries.updateTitle();
    if (isCurrent && (removing || status === "read") && this.columns.n === 1 && this.focus === 2) this.navigate(1);
    this.article.updateEntry(entry);
    this.entries.renderFooter();
    this.skipEmpty();
  }

  toggleRead(entry) {
    if (entry?.status === "unread") this.markRead(entry);
    else this.markUnread(entry);
  }

  advanceTo(next) {
    if (this.multi) this.select(next);
    else this.setCurrent(null);
  }

  markAllRead() {
    const list = this.list;
    const unread = list.entries.filter((e) => e.status === "unread");
    if (!unread.length) return;
    const hadCurrent = !!this.current && unread.some((e) => e.id === this.current.id);
    this.store.markRead(this.api, unread);
    this.feeds.render();
    this.entries.updateTitle();
    if (this.mode === "unread") {
      list.entries = [];
      this.entries.removeAll();
      if (hadCurrent) {
        this.select(null);
        if (this.columns.n === 1 && this.focus === 2) this.navigate(1);
      }
    } else if (this.current) {
      this.article.updateEntry(this.current);
    }
    this.entries.renderFooter();
    this.skipEmpty();
  }

  step(d) {
    const list = this.list;
    if (!this.current || list.index(this.current) < 0) {
      if (list.entries.length) this.select(list.entries[d > 0 ? 0 : list.entries.length - 1]);
      return;
    }
    const next = list.neighbor(this.current, d);
    if (!next) {
      if (d > 0 && list.hasMore) this.loadMore();
      return;
    }
    this.select(next);
  }

  stepFeed(d) {
    const rows = this.feeds.rows();
    const i = rows.findIndex((r) => r.type === this.selection.type && r.id === this.selection.id);
    const next = rows[i + d];
    if (!next) return;
    this.skipped.clear();
    this.openList(next);
  }

  syncFocus() {
    if (this.dialogs.open || document.activeElement?.closest?.("input, textarea, select")) return;
    const el = this.columns.isVisible(2) ? this.article.scrollEl : this.entries.scroller.el;
    if (el && document.activeElement !== el) el.focus({ preventScroll: true });
  }

  isDemo() {
    return normalizeServer(this.settings.server) === DEMO.server && this.settings.key === DEMO.key;
  }

  showCard() {
    return !this.cardClosed && this.isDemo();
  }

  closeCard() {
    this.cardClosed = true;
    this.entries.closeCard();
  }

  async saveSettings(server, key) {
    server = normalizeServer(server);
    key = key.trim();
    if (!server) return "Enter the server address";
    if (!key) return "Enter the API key";
    const api = new Api(server, key);
    try {
      await api.me();
    } catch (e) {
      return errorText(e);
    }
    this.settings = { server, key };
    storage.set("reedux.settings", this.settings);
    this.connect(this.settings);
    this.mode = "unread";
    this.feeds.modeSwitch.reset();
    this.select(null);
    this.feeds.render();
    this.openList(ALL);
    this.loadMeta();
    this.goBack();
    return null;
  }

  onKey(e) {
    if (e.defaultPrevented || e.ctrlKey || e.metaKey || e.altKey) return;
    if (e.target.closest?.("input, textarea, select")) {
      if (e.key === "Escape") {
        e.target.blur();
        this.goBack();
      }
      return;
    }
    if (this.dialogs.open) {
      if (e.key === "Escape") {
        e.preventDefault();
        this.goBack();
      }
      return;
    }
    switch (e.key.length === 1 ? e.key.toLowerCase() : e.key) {
      case "j":
      case "ArrowDown":
        this.step(1);
        break;
      case "k":
      case "ArrowUp":
        this.step(-1);
        break;
      case "m":
      case "x":
        this.toggleRead(this.current);
        break;
      case "v":
        openUrl(this.current?.url);
        break;
      case "n":
        this.stepFeed(1);
        break;
      case "p":
        this.stepFeed(-1);
        break;
      case "r":
        this.refresh();
        break;
      case " ":
      case "PageDown":
      case "PageUp":
        this.syncFocus();
        return;
      case "Escape":
        this.goBack();
        break;
      default:
        return;
    }
    e.preventDefault();
  }
}

new App().init();
