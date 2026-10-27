import { $, h, clamp } from "./util.js";
import { onGesture } from "./gestures.js";
import { Tween, settleDuration } from "./anim.js";
import { Scroller } from "./scroll.js";
import { count } from "./format.js";

export const MODES = { unread: "All unread", all: "All articles", read: "All read" };
const ORDER = Object.keys(MODES);
const shift = (mode, d) => ORDER[(ORDER.indexOf(mode) + d + ORDER.length) % ORDER.length];

class ModeSwitch {
  constructor(app, el) {
    this.axis = "x";
    this.app = app;
    this.el = el;
    this.box = el.querySelector(".modes");
    this.labels = [...el.querySelectorAll(".mode")];
    this.x = 0;
    this.w = 0;
    this.tween = new Tween((v) => {
      this.x = v;
      this.apply();
    });
    onGesture(el, this);
    this.reset();
  }

  reset() {
    this.tween.stop();
    this.base = this.app.mode;
    this.update();
    this.x = 0;
    this.apply();
  }

  update() {
    const { store } = this.app;
    [0, 1, -1].forEach((d, i) => {
      const mode = shift(this.base, d);
      const [name, n] = this.labels[i].children;
      name.textContent = MODES[mode];
      n.textContent = store ? count(store.total(mode)) : "";
    });
    const n = store ? count(store.total(this.app.mode)) : "";
    document.title = n ? `Reedux (${n})` : "Reedux";
  }

  apply() {
    const [cur, next, prev] = this.labels;
    cur.style.transform = this.x ? `translateX(${this.x}px)` : "";
    next.style.transform = `translateX(${this.x + this.w}px)`;
    next.style.visibility = this.x < 0 ? "" : "hidden";
    prev.style.transform = `translateX(${this.x - this.w}px)`;
    prev.style.visibility = this.x > 0 ? "" : "hidden";
  }

  accept() {
    return true;
  }

  catch() {
    if (!this.tween.running) return false;
    this.tween.stop();
    return true;
  }

  release() {
    this.settle(Math.abs(this.x) > this.w / 2 ? Math.sign(this.x) * this.w : 0, 0);
  }

  start() {
    this.tween.stop();
    this.w = this.box.clientWidth;
    this.x0 = this.x;
  }

  move(g) {
    this.x = clamp(this.x0 + g.dx, -this.w, this.w);
    this.apply();
  }

  end(g) {
    let target = 0;
    const flung = Math.abs(g.vx) > 0.3 && Math.sign(g.vx) === Math.sign(this.x);
    if (!g.cancelled && (Math.abs(this.x) > this.w * 0.35 || flung)) target = Math.sign(this.x) * this.w;
    this.settle(target, g.vx);
  }

  settle(target, v) {
    const mode = shift(this.base, -Math.sign(target));
    this.app.setMode(mode);
    this.tween.run(this.x, target, {
      duration: settleDuration(target - this.x, v),
      onDone: () => {
        if (target) this.reset();
      },
    });
  }
}

export class FeedsView {
  constructor(app) {
    this.app = app;
    this.col = $("#col-feeds");
    this.scroller = new Scroller(this.col, $("#feeds-scroll"), { onRefresh: () => app.refresh() });
    this.listEl = $("#feed-list");
    this.allEl = $("#all-item");
    this.modeSwitch = new ModeSwitch(app, this.allEl);
    this.allEl.addEventListener("click", () => app.selectRow({ type: "all", id: null }));
    this.listEl.addEventListener("click", (e) => {
      const row = e.target.closest(".row");
      if (row) app.selectRow({ type: row.dataset.type, id: +row.dataset.id });
    });
    $("#btn-settings").addEventListener("click", () => app.dialogs.show());
  }

  tree() {
    const { store, mode } = this.app;
    return store.categories.map((cat) => {
      const feeds = store.feeds
        .filter((f) => f.category?.id === cat.id)
        .map((feed) => ({ feed, visible: mode !== "unread" || store.unreadOf(feed.id) > 0 }));
      return { cat, feeds, visible: feeds.some((f) => f.visible) };
    });
  }

  nextAvailable(sel, skip) {
    const tree = this.tree();
    const rows =
      sel.type === "category"
        ? tree.map((c) => ({ id: c.cat.id, visible: c.visible }))
        : tree.flatMap((c) => c.feeds.map((f) => ({ id: f.feed.id, visible: f.visible })));
    const ok = (r) => r.visible && !skip.has(`${sel.type}:${r.id}`);
    const i = rows.findIndex((r) => r.id === sel.id);
    const row = rows.slice(i + 1).find(ok) || rows.slice(0, Math.max(0, i)).reverse().find(ok);
    return row ? { type: sel.type, id: row.id } : { type: "all", id: null };
  }

  render() {
    const { store } = this.app;
    this.modeSwitch.update();
    const frag = document.createDocumentFragment();
    for (const { cat, feeds: all, visible } of this.tree()) {
      if (!visible) continue;
      const feeds = all.filter((f) => f.visible).map((f) => f.feed);
      const row = h("div", "row cat");
      row.dataset.type = "category";
      row.dataset.id = cat.id;
      row.append(h("span", "name", cat.title));
      frag.append(row);
      for (const f of feeds) {
        const r = h("div", "row feed");
        r.dataset.type = "feed";
        r.dataset.id = f.id;
        r.append(this.app.feedIcon(f), h("span", "name", f.title), h("span", "count", count(store.count(f.id, this.app.mode))));
        frag.append(r);
      }
    }
    this.listEl.replaceChildren(frag);
    this.updateSelection();
  }

  updateSelection(reveal = false) {
    const sel = this.app.selection;
    this.allEl.classList.toggle("selected", sel.type === "all");
    let selected = sel.type === "all" ? this.allEl : null;
    for (const row of this.listEl.children) {
      const on = row.dataset.type === sel.type && +row.dataset.id === sel.id;
      row.classList.toggle("selected", on);
      if (on) selected = row;
    }
    if (reveal && selected && this.app.columns.isVisible(0)) this.scroller.scrollIntoView(selected, true);
  }

  rows() {
    return [
      { type: "all", id: null },
      ...[...this.listEl.children].map((row) => ({ type: row.dataset.type, id: +row.dataset.id })),
    ];
  }
}
