import { $, h, haptic, openUrl, rubber } from "./util.js";
import { icon } from "./icons.js";
import { onGesture } from "./gestures.js";
import { Tween, settleDuration, easeInOut } from "./anim.js";
import { Scroller } from "./scroll.js";
import { summarize } from "./content.js";
import { relativeTime, articles } from "./format.js";
import { errorText } from "./api.js";

const THRESHOLD = 80;

const SWIPE_BG =
  `<div class="swipe-tile"></div>` +
  `<div class="swipe-icon b-open">${icon("open_in_new")}</div>` +
  `<div class="swipe-icon b-read">${icon("check")}</div>` +
  `<div class="swipe-icon b-unread">${icon("circle")}</div>`;

export class EntriesView {
  constructor(app) {
    this.app = app;
    this.axis = "x";
    this.col = $("#col-entries");
    this.scroller = new Scroller(this.col, $("#entries-scroll"), { onRefresh: () => app.refresh() });
    this.listEl = $("#entry-list");
    this.footer = $("#entries-footer");
    this.titleEl = $("#entries-title");
    this.backBtn = $("#btn-back");
    this.sortBtn = $("#btn-sort");
    this.els = new Map();
    this.states = new Map();
    this.active = null;
    this.caught = null;
    this.width = 0;
    this.measureRaf = 0;
    this.pendingMeasure = false;
    this.backBtn.addEventListener("click", () => app.goBack());
    this.sortBtn.addEventListener("click", () => app.toggleSort());
    this.listEl.addEventListener("click", (e) => {
      const el = e.target.closest(".entry");
      if (el && !el.classList.contains("removing")) app.openEntry(el._entry);
    });
    this.fab = h("button", "fab");
    this.fab.innerHTML = icon("done_all");
    this.fab.title = "Mark all as read";
    this.fab.setAttribute("aria-label", "Mark all as read");
    this.fab.addEventListener("click", () => app.markAllRead());
    this.fab.inert = true;
    this.fabWanted = false;
    this.col.append(this.fab);
    this.scroller.el.addEventListener("scroll", () => this.checkLoadMore(), { passive: true });
    new ResizeObserver(() => {
      this.updateFab();
      const w = this.listEl.clientWidth;
      if (w === this.width) return;
      this.width = w;
      this.measureSoon();
    }).observe(this.listEl);
    onGesture(this.listEl, this);
    this.setSort(app.dir);
    this.card = this.createCard();
    this.listEl.before(this.card);
  }

  createCard() {
    const card = h("div", "connect");
    const box = h("div", "connect-box");
    const connect = h("button", "filled-btn", "Connect your Miniflux");
    connect.addEventListener("click", () => this.app.dialogs.show());
    const close = h("button", "icon-btn connect-close");
    close.innerHTML = icon("close");
    close.title = "Close";
    close.setAttribute("aria-label", "Close");
    close.addEventListener("click", () => this.app.closeCard());
    box.append(
      h("h2", null, "Welcome to Reedux"),
      h("p", null, "Reedux is an RSS reader for Miniflux. Feel free to explore its interface and gestures."),
      connect,
      close,
    );
    card.append(box);
    return card;
  }

  showCard(shown) {
    this.card.getAnimations().forEach((a) => a.cancel());
    this.card.hidden = !shown;
  }

  closeCard() {
    if (this.card.hidden) return;
    const a = this.card.animate(
      [
        { height: `${this.card.offsetHeight}px`, opacity: 1 },
        { height: "0px", opacity: 0 },
      ],
      { duration: 250, easing: "cubic-bezier(0.2, 0, 0, 1)" },
    );
    a.onfinish = () => this.showCard(false);
  }

  updateTitle() {
    this.titleEl.firstChild.textContent = this.app.listTitle();
    this.titleEl.lastChild.textContent = articles(this.app.listCount());
    this.placeTitle();
  }

  setReveal(k) {
    if (k === this.reveal) return;
    this.reveal = k;
    const back = this.backBtn.style;
    back.visibility = k === 0 ? "hidden" : "";
    back.opacity = k;
    back.transform = `scale(${0.6 + 0.4 * k})`;
    this.titleEl.style.marginLeft = k === 0 ? "-36px" : "4px";
    this.placeTitle();
    this.titleEl.lastChild.style.opacity = k;
  }

  placeTitle() {
    const k = this.reveal ?? 0;
    const down = this.titleEl.lastChild.textContent ? 0.625 * (1 - k) : 0;
    this.titleEl.style.transform = `translate(${k === 0 ? 0 : -40 * (1 - k)}px, ${down}rem)`;
  }

  setSort(dir) {
    this.sortBtn.classList.toggle("asc", dir === "asc");
    this.sortBtn.title = dir === "asc" ? "Oldest first" : "Newest first";
  }

  setList(list, { keepScroll = false } = {}) {
    const anchors = keepScroll ? this.anchors() : [];
    for (const st of this.states.values()) st.tween.stop();
    this.states.clear();
    this.els.clear();
    this.active = null;
    this.caught = null;
    this.listEl.getAnimations().forEach((a) => a.cancel());
    this.listEl.replaceChildren();
    this.updateTitle();
    this.showCard(this.app.showCard());
    this.scroller.stopFling();
    this.scroller.el.scrollTop = 0;
    this.append(list.entries);
    this.renderFooter();
    const anchor = anchors.find((a) => this.els.has(a.id));
    if (anchor) this.scroller.el.scrollTop = this.els.get(anchor.id).offsetTop - anchor.offset;
  }

  anchors() {
    const top = this.scroller.el.scrollTop;
    const out = [];
    for (const [id, el] of this.els) {
      if (el.classList.contains("removing") || el.offsetTop + el.offsetHeight <= top) continue;
      out.push({ id, offset: el.offsetTop - top });
      if (out.length >= 10) break;
    }
    return out;
  }

  append(entries) {
    if (!entries.length) return;
    const frag = document.createDocumentFragment();
    const els = entries.map((e) => this.createEl(e));
    frag.append(...els);
    this.listEl.append(frag);
    this.measure(els);
  }

  createEl(e) {
    const el = h("div", "entry");
    el._entry = e;
    el.dataset.id = e.id;
    if (this.app.current?.id === e.id) el.classList.add("selected");
    const fg = h("div", "entry-fg");
    const body = h("div", "entry-body");
    const meta = h("div", "entry-meta");
    const time = h("span", "time", relativeTime(e.published_at));
    meta.append(h("span", "feed", e.feed?.title ?? ""), time);
    const title = h("div", "entry-title", e.title || e.url);
    const { snippet, image } = summarize(e);
    const snip = h("div", "entry-snippet", snippet);
    if (image) {
      const img = h("img", "thumb");
      img.alt = "";
      img.loading = "lazy";
      img.decoding = "async";
      img.draggable = false;
      img.referrerPolicy = "no-referrer";
      img.addEventListener("error", () => {
        img.remove();
        el._thumb = null;
        el._lines = 2;
        snip.style.removeProperty("--lines");
      });
      img.src = image;
      title.append(img);
      el._thumb = img;
    }
    body.append(meta, title, snip);
    fg.append(this.app.feedIcon(e.feed), body);
    el.append(fg);
    el._fg = fg;
    el._snip = snip;
    el._time = time;
    el._lines = 2;
    this.els.set(e.id, el);
    return el;
  }

  measureSoon() {
    if (this.measureRaf) return;
    this.measureRaf = requestAnimationFrame(() => {
      this.measureRaf = 0;
      if (this.app.columns.animating) this.pendingMeasure = true;
      else this.measureAll();
    });
  }

  onSettle() {
    if (!this.pendingMeasure) return;
    this.pendingMeasure = false;
    this.measureAll();
  }

  measureAll() {
    this.measure([...this.els.values()]);
  }

  measure(els) {
    const items = els.filter((el) => el._thumb && el._snip.textContent);
    if (!items.length) return;
    const lh = parseFloat(getComputedStyle(items[0]._snip).lineHeight) || 20;
    const lines = items.map((el) => {
      const bottom = el._thumb.offsetTop + el._thumb.offsetHeight;
      return Math.max(2, Math.ceil((bottom - el._snip.offsetTop) / lh - 0.05));
    });
    items.forEach((el, i) => {
      if (el._lines === lines[i]) return;
      el._lines = lines[i];
      el._snip.style.setProperty("--lines", lines[i]);
    });
  }

  updateSelection(prev, cur) {
    if (prev) for (const el of this.listEl.querySelectorAll(".entry.selected")) el.classList.remove("selected");
    if (!cur) return;
    const el = this.els.get(cur.id);
    if (!el) return;
    el.classList.add("selected");
    if (this.app.columns.isVisible(1)) this.scroller.scrollIntoView(el, true);
  }

  revealSelection() {
    const el = this.app.current && this.els.get(this.app.current.id);
    if (el) this.scroller.scrollIntoView(el, false);
  }

  updateTimes() {
    const now = Date.now();
    for (const el of this.els.values()) el._time.textContent = relativeTime(el._entry.published_at, now);
  }

  remove(entry, { slide = false } = {}) {
    const el = this.els.get(entry.id);
    if (!el) return;
    this.els.delete(entry.id);
    el.classList.add("removing");
    const st = this.states.get(entry.id);
    if (slide && st) {
      st.w = el.clientWidth;
      st.tween.run(st.x, -st.w, { duration: settleDuration(st.w + st.x, st.v || 0) });
    }
    const height = el.offsetHeight;
    el.style.height = `${height}px`;
    const fade = !slide || !st;
    new Tween((v) => {
      el.style.height = `${height * v}px`;
      if (fade) el.style.opacity = v;
      else if (el._bg) el._bg.style.opacity = v;
    }).run(1, 0, {
      duration: 300,
      easing: easeInOut,
      onDone: () => {
        st?.tween.stop();
        this.states.delete(entry.id);
        el.remove();
        this.checkLoadMore();
      },
    });
  }

  removeAll() {
    const els = [...this.els.values()];
    for (const st of this.states.values()) st.tween.stop();
    this.els.clear();
    this.states.clear();
    for (const el of els) el.classList.add("removing");
    const a = this.listEl.animate([{ opacity: 1 }, { opacity: 0 }], { duration: 200, easing: "ease-out" });
    a.onfinish = () => {
      for (const el of els) el.remove();
    };
  }

  renderFooter() {
    const { list, mode } = this.app;
    let content = null;
    if (list.error && !list.loading) {
      content = h("div", "message", `${errorText(list.error)}. Tap to retry.`);
      content.addEventListener("click", () => this.app.loadMore());
    } else if (list.hasMore) {
      content = h("div", "loading");
    } else if (list.entries.some((e) => e.status === "unread")) {
      content = h("div", "fab-space");
    } else if (!list.entries.length) {
      content = h("div", "message", { unread: "No unread articles", read: "No read articles" }[mode] ?? "No articles");
    }
    this.footer.replaceChildren(...(content ? [content] : []));
    this.fabWanted = content?.className === "fab-space";
    this.updateFab();
  }

  updateFab() {
    const s = this.scroller.el;
    const shown = this.fabWanted && s.scrollHeight - s.scrollTop - s.clientHeight <= 16;
    if (shown === this.fab.classList.contains("shown")) return;
    this.fab.classList.toggle("shown", shown);
    this.fab.inert = !shown;
  }

  checkLoadMore() {
    this.updateFab();
    const list = this.app.list;
    if (!list?.hasMore || list.loading || list.error) return;
    const s = this.scroller.el;
    if (s.scrollTop + s.clientHeight > s.scrollHeight - s.clientHeight * 1.5) this.app.loadMore();
  }

  state(el) {
    const id = el._entry.id;
    let st = this.states.get(id);
    if (!st) {
      st = { x: 0, w: el.clientWidth, armed: false, fired: false };
      st.tween = new Tween((v) => this.setX(el, st, v));
      this.states.set(id, st);
    }
    return st;
  }

  setX(el, st, x) {
    st.x = x;
    el._fg.style.transform = x ? `translateX(${x}px)` : "";
    const dir = x > 0 ? "open" : x < 0 ? (st.unread ? "unread" : "read") : "";
    if ((el.dataset.dir || "") !== dir) el.dataset.dir = dir;
    if (x && !el._bg) {
      el._bg = h("div", "entry-bg");
      el._bg.innerHTML = SWIPE_BG;
      el.prepend(el._bg);
    }
    if (x) {
      const q = Math.min(1, Math.abs(x) / THRESHOLD);
      el.style.setProperty("--icon-x", `${Math.min(Math.abs(x), THRESHOLD) / 2}px`);
      el.style.setProperty("--qn", q);
      el.style.setProperty("--q", `${q * 100}%`);
      el.style.setProperty("--grow", 0.55 + 0.45 * q);
    }
    el.classList.toggle("swiping", x !== 0);
  }

  allowed(el, x) {
    return x > 0 ? !!el._entry.url : el._entry.status === "unread" || this.app.mode !== "unread";
  }

  accept(g) {
    const el = g.target.closest?.(".entry");
    if (!el || el.classList.contains("removing") || !this.listEl.contains(el)) return false;
    this.active = el;
    return true;
  }

  catch(g) {
    const el = g.target.closest?.(".entry");
    if (!el || el.classList.contains("removing")) return false;
    const st = this.states.get(el._entry.id);
    if (!st?.tween.running) return false;
    st.tween.stop();
    this.caught = el;
    return true;
  }

  release() {
    if (this.caught) this.settle(this.caught, 0);
    this.caught = null;
  }

  start() {
    const el = this.active;
    this.caught = null;
    const st = this.state(el);
    st.tween.stop();
    st.x0 = st.x;
    st.w = el.clientWidth;
    st.unread = el._entry.status !== "unread";
    st.fired = false;
    st.pendingOpen = false;
    st.armed = Math.abs(st.x) >= THRESHOLD && this.allowed(el, st.x);
  }

  move(g) {
    const el = this.active;
    const st = el && this.states.get(el._entry.id);
    if (!st || st.fired || el.classList.contains("removing")) return;
    let x = st.x0 + g.dx;
    if (x && !this.allowed(el, x)) x = Math.sign(x) * rubber(Math.abs(x), THRESHOLD);
    this.setX(el, st, x);
    const armed = Math.abs(x) >= THRESHOLD && this.allowed(el, x);
    if (armed !== st.armed) {
      st.armed = armed;
      haptic(armed);
    }
    if (armed && Math.abs(x) >= 2 * THRESHOLD) this.fire(el, st, g, true);
  }

  end(g) {
    const el = this.active;
    this.active = null;
    const st = el && this.states.get(el._entry.id);
    if (!st) return;
    if (st.pendingOpen) {
      st.pendingOpen = false;
      openUrl(el._entry.url);
    }
    if (st.fired || el.classList.contains("removing")) return;
    if (st.armed && !g.cancelled) this.fire(el, st, g, false);
    else this.settle(el, g.vx);
  }

  fire(el, st, g, early) {
    st.fired = true;
    if (st.x > 0) {
      if (early && g.type !== "mouse") st.pendingOpen = true;
      else openUrl(el._entry.url);
      this.settle(el, early ? 0 : g.vx);
      return;
    }
    st.v = early ? 0 : g.vx;
    if (st.unread) this.app.markUnread(el._entry, { slide: true });
    else this.app.markRead(el._entry, { slide: true });
    if (!el.classList.contains("removing")) this.settle(el, 0);
  }

  settle(el, v) {
    const st = this.states.get(el._entry.id);
    if (!st) return;
    st.tween.run(st.x, 0, { duration: settleDuration(st.x, v) });
  }
}
