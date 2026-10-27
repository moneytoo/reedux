const SLOP = 8;
const handlers = new WeakMap();

export function onGesture(el, handler) {
  const list = handlers.get(el) || [];
  list.push(handler);
  handlers.set(el, list);
}

function velocity(samples) {
  const last = samples[samples.length - 1];
  let first = last;
  for (let i = samples.length - 2; i >= 0; i--) {
    if (last.t - samples[i].t > 100) break;
    first = samples[i];
  }
  const dt = last.t - first.t;
  return dt > 0 ? { x: (last.x - first.x) / dt, y: (last.y - first.y) / dt } : { x: 0, y: 0 };
}

export class Gestures {
  constructor(root) {
    this.root = root;
    this.g = null;
    this.suppress = false;
    this.suppressTimer = 0;
    root.addEventListener("pointerdown", (e) => this.down(e));
    addEventListener("pointermove", (e) => this.move(e));
    addEventListener("pointerup", (e) => this.up(e, false));
    addEventListener("pointercancel", (e) => this.up(e, true));
    root.addEventListener("click", (e) => this.click(e), true);
    root.addEventListener("dragstart", (e) => e.preventDefault());
    root.addEventListener("mousedown", (e) => {
      if (e.target.closest("input, textarea, select, video, audio")) return;
      e.preventDefault();
      const field = document.activeElement;
      if (field?.matches("input, textarea") && !e.target.closest("label")) field.blur();
    });
  }

  down(e) {
    if (this.g) {
      if (this.g.type !== "mouse" && e.pointerType !== "mouse") return;
      this.finish(this.g, true);
    }
    if (e.button !== 0) return;
    if (e.target.closest("input, textarea, select, video, audio")) return;
    this.suppress = false;
    const chain = [];
    for (let el = e.target; el; el = el.parentElement) {
      const list = handlers.get(el);
      if (list) chain.push(...list);
    }
    const g = {
      id: e.pointerId,
      type: e.pointerType,
      target: e.target,
      x0: e.clientX,
      y0: e.clientY,
      x: e.clientX,
      y: e.clientY,
      dx: 0,
      dy: 0,
      vx: 0,
      vy: 0,
      samples: [{ t: e.timeStamp, x: e.clientX, y: e.clientY }],
      chain,
      caught: [],
      handler: null,
      decided: false,
      cancelled: false,
    };
    for (const h of chain) if (h.catch?.(g)) g.caught.push(h);
    this.g = g;
  }

  move(e) {
    const g = this.g;
    if (!g || e.pointerId !== g.id) return;
    g.x = e.clientX;
    g.y = e.clientY;
    g.samples.push({ t: e.timeStamp, x: g.x, y: g.y });
    if (g.samples.length > 24) g.samples.shift();
    if (!g.decided) {
      const dx = g.x - g.x0;
      const dy = g.y - g.y0;
      if (dx * dx + dy * dy < SLOP * SLOP) return;
      g.decided = true;
      g.axis = Math.abs(dx) > Math.abs(dy) ? "x" : "y";
      g.dx = dx;
      g.dy = dy;
      g.handler = g.chain.find((h) => h.axis === g.axis && h.accept(g)) || null;
      for (const h of g.caught) if (h !== g.handler) h.release?.(g);
      if (!g.handler) return;
      const k = SLOP / Math.hypot(dx, dy);
      g.x0 += dx * k;
      g.y0 += dy * k;
      if (g.type === "mouse") {
        try {
          this.root.setPointerCapture(g.id);
        } catch {}
      }
      g.handler.start(g);
    }
    if (!g.handler) return;
    g.dx = g.x - g.x0;
    g.dy = g.y - g.y0;
    g.handler.move(g);
  }

  up(e, cancelled) {
    const g = this.g;
    if (!g || e.pointerId !== g.id) return;
    if (!cancelled) g.samples.push({ t: e.timeStamp, x: e.clientX, y: e.clientY });
    this.finish(g, cancelled);
  }

  finish(g, cancelled) {
    this.g = null;
    g.cancelled = cancelled;
    const v = cancelled ? { x: 0, y: 0 } : velocity(g.samples);
    g.vx = v.x;
    g.vy = v.y;
    if (g.handler) g.handler.end(g);
    else for (const h of g.caught) h.release?.(g);
    if (g.decided || g.caught.length) this.suppressClicks();
  }

  suppressClicks() {
    this.suppress = true;
    clearTimeout(this.suppressTimer);
    this.suppressTimer = setTimeout(() => (this.suppress = false), 400);
  }

  click(e) {
    if (!this.suppress) return;
    this.suppress = false;
    e.preventDefault();
    e.stopPropagation();
  }
}
