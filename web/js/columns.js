import { onGesture } from "./gestures.js";
import { Tween, settleDuration } from "./anim.js";
import { $, clamp, lerp, storage } from "./util.js";

const MIN = [180, 240, 240];
const STEP = 16;
const TWO = 640;
const THREE = 960;

function fit(weights, mins, total) {
  const n = weights.length;
  const fixed = new Array(n).fill(false);
  const w = weights.slice();
  for (let pass = 0; pass < n; pass++) {
    let free = 0;
    let used = 0;
    for (let i = 0; i < n; i++) {
      if (fixed[i]) used += w[i];
      else free += weights[i];
    }
    let changed = false;
    for (let i = 0; i < n; i++) {
      if (fixed[i]) continue;
      w[i] = (weights[i] / free) * (total - used);
      if (w[i] < mins[i]) {
        w[i] = mins[i];
        fixed[i] = true;
        changed = true;
      }
    }
    if (!changed) break;
  }
  const r = w.map(Math.round);
  r[n - 1] = total - r.slice(0, -1).reduce((a, b) => a + b, 0);
  return r;
}

export class Columns {
  constructor(app) {
    this.app = app;
    this.axis = "x";
    this.viewport = $("#viewport");
    this.track = $("#track");
    this.cols = [...this.track.children];
    this.resizers = [...document.querySelectorAll(".resizer")];
    const saved = storage.get("reedux.columns", {});
    this.r1 = saved.r1 ?? 0.3;
    this.r2 = saved.r2 ?? 0.5;
    this.W = 0;
    this.n = 0;
    this.p = 0;
    this.pos = 0;
    this.dragging = false;
    this.caught = false;
    this.tween = new Tween((v) => {
      this.p = v;
      this.apply();
    });
    onGesture(this.track, this);
    for (const r of this.resizers) r.addEventListener("pointerdown", (e) => this.startResize(e, r));
    new ResizeObserver(() => {
      if (this.viewport.clientWidth !== this.W) this.layout();
    }).observe(this.viewport);
  }

  get animating() {
    return this.tween.running || this.dragging;
  }

  get maxPos() {
    return this.n === 1 ? 2 : this.n === 2 ? 1 : 0;
  }

  posFor(focus) {
    return this.n === 1 ? focus : this.n === 2 ? (focus === 0 ? 0 : 1) : 0;
  }

  isVisible(col, pos = this.pos) {
    if (this.n === 3) return true;
    if (this.n === 2) return pos === 0 ? col <= 1 : col >= 1;
    return col === pos;
  }

  layout() {
    const W = this.viewport.clientWidth;
    const n = W >= THREE ? 3 : W >= TWO ? 2 : 1;
    const changed = n !== this.n;
    this.W = W;
    this.n = n;
    this.viewport.classList.toggle("multi", n > 1);
    document.documentElement.dataset.cols = n;
    this.computeWidths();
    this.tween.stop();
    this.dragging = false;
    if (n === 1 && this.app.focus === 2 && !this.app.current) this.app.focus = 1;
    this.pos = this.posFor(this.app.focus);
    this.p = this.pos;
    this.apply();
    this.app.onLayout(changed);
  }

  computeWidths() {
    const W = this.W;
    if (this.n === 2) {
      const [f, e0] = fit([this.r1, 1 - this.r1], [MIN[0], MIN[1]], W);
      const [e1, a] = fit([this.r2, 1 - this.r2], [MIN[1], MIN[2]], W);
      this.w = { f, e0, e1, a };
    } else if (this.n === 3) {
      const [f, e, a] = fit([this.r1 / (1 - this.r1), 1, (1 - this.r2) / this.r2], MIN, W);
      this.w = { f, e, a };
    } else {
      this.w = {};
    }
  }

  geometry(p) {
    const W = this.W;
    if (this.n === 1) return [0, 1, 2].map((i) => ({ x: (i - p) * W, w: W }));
    if (this.n === 2) {
      const { f, e0, e1, a } = this.w;
      const x = -p * f;
      const e = lerp(e0, e1, p);
      return [
        { x, w: f },
        { x: x + f, w: e },
        { x: x + f + e, w: a },
      ];
    }
    const { f, e, a } = this.w;
    return [
      { x: 0, w: f },
      { x: f, w: e },
      { x: f + e, w: a },
    ];
  }

  get reveal() {
    return this.n === 1 ? 1 : this.n === 3 ? 0 : clamp(this.p, 0, 1);
  }

  apply() {
    const geo = this.geometry(this.p);
    const W = this.W;
    this.app.entries?.setReveal(this.reveal);
    geo.forEach((g, i) => {
      const s = this.cols[i].style;
      s.transform = `translate3d(${g.x}px,0,0)`;
      s.width = `${g.w}px`;
      s.visibility = g.x >= W - 0.5 || g.x + g.w <= 0.5 ? "hidden" : "";
    });
    const settled = !this.animating && Math.abs(this.p - Math.round(this.p)) < 1e-3;
    const bounds = [];
    if (this.n > 1 && settled) {
      for (let i = 1; i < 3; i++) if (geo[i].x > 0.5 && geo[i].x < W - 0.5) bounds.push({ col: i, x: geo[i].x });
    }
    this.resizers.forEach((r, k) => {
      const b = bounds[k];
      r.classList.toggle("on", !!b);
      if (b) {
        r.style.transform = `translateX(${b.x}px)`;
        r.dataset.col = b.col;
      }
    });
  }

  unit() {
    return this.n === 1 ? this.W : this.w.f;
  }

  goTo(pos, velocity = 0) {
    this.pos = pos;
    this.caught = false;
    const dist = (pos - this.p) * this.unit();
    const done = () => {
      this.p = pos;
      this.apply();
      this.app.onColumnsSettled();
    };
    if (Math.abs(dist) < 0.5) {
      this.tween.stop();
      done();
      return;
    }
    this.tween.run(this.p, pos, { duration: settleDuration(dist, velocity), onDone: done });
  }

  limit() {
    let hi = this.maxPos;
    while (hi > 0 && !this.app.canShowPos(hi)) hi--;
    return hi;
  }

  accept(g) {
    if (this.n === 3) return false;
    if (this.caught) return true;
    const target = this.pos + (g.dx < 0 ? 1 : -1);
    return target >= 0 && target <= this.limit();
  }

  catch() {
    if (!this.tween.running) return false;
    this.tween.stop();
    this.caught = true;
    return true;
  }

  release() {
    this.goTo(this.pos);
  }

  start() {
    this.caught = false;
    this.tween.stop();
    this.dragging = true;
    this.p0 = this.p;
    this.u = this.unit();
  }

  move(g) {
    this.p = clamp(this.p0 - g.dx / this.u, 0, this.limit());
    this.apply();
  }

  end(g) {
    this.dragging = false;
    let target = Math.round(this.p);
    if (!g.cancelled && Math.abs(g.vx) > 0.3) target = g.vx < 0 ? Math.ceil(this.p - 0.001) : Math.floor(this.p + 0.001);
    target = clamp(target, 0, this.limit());
    this.app.setPos(target, -g.vx);
  }

  startResize(e, r) {
    if (e.button !== 0) return;
    e.stopPropagation();
    e.preventDefault();
    const col = +r.dataset.col;
    const x0 = e.clientX;
    const widths = this.geometry(this.p).map((g) => g.w);
    try {
      r.setPointerCapture(e.pointerId);
    } catch {}
    document.documentElement.classList.add("resizing");
    let last = 0;
    const move = (ev) => {
      const s = Math.round((ev.clientX - x0) / STEP) * STEP;
      if (s === last) return;
      last = s;
      this.resize(col, s, widths);
    };
    const up = () => {
      r.removeEventListener("pointermove", move);
      r.removeEventListener("pointerup", up);
      r.removeEventListener("pointercancel", up);
      document.documentElement.classList.remove("resizing");
      storage.set("reedux.columns", { r1: this.r1, r2: this.r2 });
    };
    r.addEventListener("pointermove", move);
    r.addEventListener("pointerup", up);
    r.addEventListener("pointercancel", up);
  }

  resize(col, s, [wf, we, wa]) {
    const W = this.W;
    if (this.n === 2) {
      if (col === 1) this.r1 = clamp(wf + s, MIN[0], W - MIN[1]) / W;
      else this.r2 = clamp(we + s, MIN[1], W - MIN[2]) / W;
    } else if (col === 1) {
      const f = clamp(wf + s, MIN[0], W - wa - MIN[1]);
      const e = W - wa - f;
      this.r1 = f / (f + e);
      this.r2 = e / (e + wa);
    } else {
      const e = clamp(we + s, MIN[1], W - wf - MIN[2]);
      const a = W - wf - e;
      this.r1 = wf / (wf + e);
      this.r2 = e / (e + a);
    }
    this.computeWidths();
    this.apply();
  }
}
