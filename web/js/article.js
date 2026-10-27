import { $, h, clamp, openUrl, rubber } from "./util.js";
import { icon } from "./icons.js";
import { onGesture } from "./gestures.js";
import { Tween, settleDuration } from "./anim.js";
import { Scroller } from "./scroll.js";
import { sanitize, prepareMedia } from "./content.js";
import { longDate } from "./format.js";

const PARALLAX = 0.3;
const DIM = 0.3;

function button(name, label, onClick) {
  const b = h("button", "icon-btn");
  b.innerHTML = icon(name);
  b.title = label;
  b.setAttribute("aria-label", label);
  b.addEventListener("click", onClick);
  return b;
}

export class ArticleView {
  constructor(app) {
    this.app = app;
    this.axis = "x";
    this.el = $("#pager");
    this.pages = { prev: null, cur: null, next: null };
    this.offset = 0;
    this.W = 0;
    this.fresh = true;
    this.tween = new Tween((v) => {
      this.offset = v;
      this.apply();
    });
    this.fab = h("div", "fab fab-pair");
    this.check = button("check", "Mark as read", () => this.entry && this.app.toggleRead(this.entry));
    this.check.classList.add("check");
    this.fab.append(button("open_in_new", "Open in the browser", () => this.entry && openUrl(this.entry.url)), this.check);
    this.el.after(this.fab);
    this.updateFab();
    onGesture(this.el, this);
    new ResizeObserver(() => {
      this.W = this.el.clientWidth;
      this.apply();
    }).observe(this.el);
  }

  get entry() {
    return this.pages.cur?.entry ?? null;
  }

  get scrollEl() {
    return this.pages.cur?.scroll ?? null;
  }

  render(entry) {
    const page = h("div", "page");
    const scroll = h("div", "scroller page-scroll");
    const art = h("article", "article");
    const meta = h("div", "article-meta");
    meta.append(h("span", null, entry.feed?.title ?? ""), h("span", null, longDate(entry.published_at)));
    const title = h("h1");
    const link = h("a", null, entry.title || entry.url);
    link.href = entry.url;
    link.target = "_blank";
    link.rel = "noopener noreferrer";
    title.append(link);
    const content = h("div", "content");
    content.append(sanitize(entry.content || "", entry.url));
    art.append(meta, title, content);
    scroll.append(art);
    page.append(scroll);
    page.style.visibility = "hidden";
    this.el.append(page);
    new Scroller(page, scroll);
    prepareMedia(content);
    return { entry, el: page, scroll, layer: null };
  }

  updateFab(entry = this.entry) {
    this.fab.hidden = !entry;
    const read = !!entry && entry.status !== "unread";
    const unread = read && this.app.mode !== "unread";
    this.fab.classList.toggle("read", read && !unread);
    this.check.inert = read && !unread;
    if (unread === !!this.check._unread) return;
    this.check._unread = unread;
    const label = unread ? "Mark as unread" : "Mark as read";
    this.check.innerHTML = icon(unread ? "circle" : "check");
    this.check.title = label;
    this.check.setAttribute("aria-label", label);
  }

  drop(p) {
    p?.el.remove();
  }

  place(p, x, layer, dim) {
    if (!p) return;
    p.el.style.transform = x ? `translate3d(${x}px,0,0)` : "";
    if (p.layer !== layer) {
      p.layer = layer;
      p.el.className = layer ? `page ${layer}` : "page";
    }
    p.el.style.setProperty("--dim", dim.toFixed(3));
    p.el.style.visibility = "";
  }

  hide(p) {
    if (p) p.el.style.visibility = "hidden";
  }

  apply() {
    const { prev, cur, next } = this.pages;
    const W = this.W;
    const o = this.offset;
    if (o > 0 && next) {
      this.place(cur, -o * W * PARALLAX, "under", o * DIM);
      this.place(next, (1 - o) * W, "top", 0);
      this.hide(prev);
    } else if (o < 0 && prev) {
      this.place(prev, -(1 + o) * W * PARALLAX, "under", (1 + o) * DIM);
      this.place(cur, -o * W, "top", 0);
      this.hide(next);
    } else {
      this.place(cur, -o * W, o ? "top" : "", 0);
      this.hide(prev);
      this.hide(next);
    }
  }

  show(entry) {
    this.tween.stop();
    for (const p of Object.values(this.pages)) this.drop(p);
    this.pages = { prev: null, cur: entry ? this.render(entry) : null, next: null };
    this.offset = 0;
    this.apply();
    this.updateFab();
  }

  refreshEntry(entry) {
    const cur = this.pages.cur;
    if (!cur || cur.entry.id !== entry.id) return;
    if (cur.entry.content !== entry.content || cur.entry.title !== entry.title) {
      this.show(entry);
      return;
    }
    cur.entry = entry;
    this.updateEntry(entry);
  }

  updateEntry(entry) {
    if (this.entry?.id === entry.id) this.updateFab(entry);
  }

  ensure(d) {
    const key = d > 0 ? "next" : "prev";
    const have = this.pages[key];
    if (have && !this.fresh) return;
    const want = this.app.list.neighbor(this.pages.cur.entry, d);
    if (have && want && have.entry.id === want.id) return;
    this.drop(have);
    this.pages[key] = want ? this.render(want) : null;
    if (!want && d > 0 && this.app.list.hasMore) this.app.loadMore();
  }

  accept(g) {
    if (!this.pages.cur || this.app.columns.n === 1) return false;
    const first = Math.abs(this.offset) < 0.001 && this.app.list?.index(this.pages.cur.entry) === 0;
    return !(g.dx > 0 && first && this.app.columns.accept(g));
  }

  catch() {
    if (!this.tween.running) return false;
    this.tween.stop();
    return true;
  }

  release() {
    this.settle(0);
  }

  start() {
    this.tween.stop();
    this.W = this.el.clientWidth;
    this.o0 = this.offset;
    this.fresh = Math.abs(this.offset) < 0.001;
  }

  move(g) {
    let o = this.o0 - g.dx / this.W;
    if (o > 0) this.ensure(1);
    else if (o < 0) this.ensure(-1);
    if (o > 0 && !this.pages.next) o = rubber(o * this.W, this.W) / this.W;
    if (o < 0 && !this.pages.prev) o = -rubber(-o * this.W, this.W) / this.W;
    this.offset = clamp(o, -1, 1);
    this.apply();
  }

  end(g) {
    const o = this.offset;
    const v = g.cancelled ? 0 : g.vx;
    let dir = 0;
    if (!g.cancelled) {
      if (o > 0 && this.pages.next && ((o > 0.5 && v < 0.3) || (v < -0.3 && o > 0.02))) dir = 1;
      if (o < 0 && this.pages.prev && ((o < -0.5 && v > -0.3) || (v > 0.3 && o < -0.02))) dir = -1;
    }
    if (dir) this.commit(dir, v);
    else this.settle(v);
  }

  commit(dir, v) {
    const p = this.pages;
    if (dir > 0) {
      this.drop(p.prev);
      this.pages = { prev: p.cur, cur: p.next, next: null };
      this.offset = clamp(this.offset - 1, -1, 0);
    } else {
      this.drop(p.next);
      this.pages = { prev: null, cur: p.prev, next: p.cur };
      this.offset = clamp(this.offset + 1, 0, 1);
    }
    this.apply();
    this.updateFab();
    this.app.setCurrent(this.pages.cur.entry);
    this.app.syncFocus();
    this.settle(v);
  }

  settle(v) {
    this.tween.run(this.offset, 0, {
      duration: settleDuration(this.offset * this.W, v),
      onDone: () => this.apply(),
    });
  }
}
