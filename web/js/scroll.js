import { onGesture } from "./gestures.js";
import { Tween } from "./anim.js";
import { h, clamp, haptic } from "./util.js";

const PTR_TRIGGER = 64;
const PTR_REST = 60;
const PTR_HIDDEN = -44;

class PullIndicator {
  constructor(parent) {
    this.el = h("div", "ptr");
    this.el.innerHTML = '<svg viewBox="0 0 24 24"><circle cx="12" cy="12" r="8"/></svg>';
    parent.append(this.el);
    this.svg = this.el.firstChild;
    this.circle = this.el.querySelector("circle");
    this.len = 2 * Math.PI * 8;
    this.d = 0;
    this.busy = false;
    this.tween = new Tween((v) => this.set(v));
  }

  set(d) {
    this.d = d;
    const p = clamp(d / PTR_TRIGGER, 0, 1);
    this.el.style.opacity = this.busy ? 1 : Math.min(1, d / 32);
    this.el.style.transform = `translateY(${PTR_HIDDEN + d}px)`;
    if (!this.busy) {
      this.svg.style.transform = `rotate(${-90 + p * 200}deg)`;
      this.circle.style.strokeDasharray = `${Math.max(0.01, p * 0.78) * this.len} ${this.len}`;
      this.el.classList.toggle("armed", p >= 1);
    }
  }

  drag(pull) {
    this.tween.stop();
    const was = this.armed;
    const raw = pull * 0.55;
    this.set(raw > 80 ? 80 + (raw - 80) * 0.25 : raw);
    if (this.armed !== was) haptic(this.armed);
  }

  get armed() {
    return this.d >= PTR_TRIGGER;
  }

  retract() {
    this.tween.run(this.d, 0, { duration: 200 });
  }

  spin() {
    this.busy = true;
    this.circle.style.strokeDasharray = `${0.72 * this.len} ${this.len}`;
    this.svg.style.transform = "";
    this.el.classList.add("spinning");
    this.tween.run(this.d, PTR_REST, { duration: 200 });
  }

  finish() {
    const from = this.el.style.transform;
    const a = this.el.animate(
      [
        { transform: `${from} scale(1)`, opacity: 1 },
        { transform: `${from} scale(0)`, opacity: 0 },
      ],
      { duration: 180, easing: "ease-in" },
    );
    a.onfinish = () => {
      this.tween.stop();
      this.busy = false;
      this.el.classList.remove("spinning");
      this.set(0);
    };
  }
}

export class Scroller {
  constructor(wrapper, el, { onRefresh } = {}) {
    this.axis = "y";
    this.wrapper = wrapper;
    this.el = el;
    this.onRefresh = onRefresh;
    this.thumb = h("div", "scrollbar");
    wrapper.append(this.thumb);
    this.hideTimer = 0;
    this.flingRaf = 0;
    this.thumbActive = false;
    this.pull = 0;
    this.ptr = onRefresh ? new PullIndicator(wrapper) : null;
    el.tabIndex = -1;
    el.addEventListener("scroll", () => this.onScroll(), { passive: true });
    el.addEventListener("wheel", () => this.stopFling(), { passive: true });
    this.thumb.addEventListener("pointerdown", (e) => this.dragThumb(e));
    this.thumb.addEventListener("pointerenter", () => (this.thumbActive = true));
    this.thumb.addEventListener("pointerleave", () => {
      this.thumbActive = false;
      this.scheduleHide();
    });
    this.updateTouchAction();
    onGesture(el, this);
  }

  onScroll() {
    this.showThumb();
    this.updateTouchAction();
  }

  updateTouchAction() {
    if (!this.ptr) return;
    const top = this.el.scrollTop <= 0;
    if (top === this.atTop) return;
    this.atTop = top;
    this.el.style.touchAction = top ? "pan-down" : "pan-y";
  }

  showThumb() {
    const { scrollTop, scrollHeight, clientHeight } = this.el;
    if (scrollHeight <= clientHeight + 1) {
      this.thumb.classList.remove("visible");
      return;
    }
    const size = Math.max(32, (clientHeight * clientHeight) / scrollHeight);
    const y = clamp(scrollTop / (scrollHeight - clientHeight), 0, 1) * (clientHeight - size);
    this.thumb.style.height = `${size}px`;
    this.thumb.style.transform = `translateY(${y}px)`;
    this.thumb.classList.add("visible");
    this.scheduleHide();
  }

  scheduleHide() {
    clearTimeout(this.hideTimer);
    this.hideTimer = setTimeout(() => {
      if (!this.thumbActive) this.thumb.classList.remove("visible");
    }, 900);
  }

  dragThumb(e) {
    if (e.button !== 0) return;
    e.stopPropagation();
    e.preventDefault();
    this.stopFling();
    const startY = e.clientY;
    const startTop = this.el.scrollTop;
    const { scrollHeight, clientHeight } = this.el;
    const ratio = (scrollHeight - clientHeight) / Math.max(1, clientHeight - this.thumb.offsetHeight);
    const thumb = this.thumb;
    try {
      thumb.setPointerCapture(e.pointerId);
    } catch {}
    this.thumbActive = true;
    const move = (ev) => (this.el.scrollTop = startTop + (ev.clientY - startY) * ratio);
    const up = () => {
      thumb.removeEventListener("pointermove", move);
      thumb.removeEventListener("pointerup", up);
      thumb.removeEventListener("pointercancel", up);
      this.thumbActive = thumb.matches(":hover");
      this.scheduleHide();
    };
    thumb.addEventListener("pointermove", move);
    thumb.addEventListener("pointerup", up);
    thumb.addEventListener("pointercancel", up);
  }

  accept(g) {
    if (g.type === "mouse") return true;
    return !!this.ptr && g.dy > 0 && this.el.scrollTop <= 0;
  }

  catch() {
    if (!this.flingRaf) return false;
    this.stopFling();
    return true;
  }

  start() {
    this.stopFling();
    this.startTop = this.el.scrollTop;
    this.pull = 0;
  }

  move(g) {
    const top = this.startTop - g.dy;
    if (top < 0 && this.ptr && !this.ptr.busy) {
      this.el.scrollTop = 0;
      this.pull = -top;
      this.ptr.drag(this.pull);
      return;
    }
    if (this.pull) {
      this.pull = 0;
      this.ptr.drag(0);
    }
    this.el.scrollTop = Math.max(0, top);
  }

  end(g) {
    if (this.pull > 0) {
      this.pull = 0;
      if (this.ptr.armed && !g.cancelled) this.refresh(this.onRefresh());
      else this.ptr.retract();
      return;
    }
    if (!g.cancelled) this.fling(-g.vy);
  }

  refresh(promise) {
    if (!this.ptr || this.ptr.busy) return promise;
    this.ptr.spin();
    return Promise.resolve(promise).finally(() => this.ptr.finish());
  }

  fling(v) {
    if (Math.abs(v) < 0.1) return;
    let last = performance.now();
    let pos = this.el.scrollTop;
    const max = this.el.scrollHeight - this.el.clientHeight;
    const step = (now) => {
      const dt = Math.min(32, now - last);
      last = now;
      v *= Math.exp(-dt / 325);
      pos = clamp(pos + v * dt, 0, max);
      this.el.scrollTop = pos;
      if (Math.abs(v) < 0.02 || pos <= 0 || pos >= max) {
        this.flingRaf = 0;
        return;
      }
      this.flingRaf = requestAnimationFrame(step);
    };
    this.flingRaf = requestAnimationFrame(step);
  }

  stopFling() {
    if (this.flingRaf) cancelAnimationFrame(this.flingRaf);
    this.flingRaf = 0;
  }

  scrollIntoView(el, smooth) {
    const top = el.offsetTop;
    const bottom = top + el.offsetHeight;
    const st = this.el.scrollTop;
    const view = this.el.clientHeight;
    const padTop = parseFloat(getComputedStyle(this.el).paddingTop) || 0;
    let target = null;
    if (top < st + padTop) target = top - padTop;
    else if (bottom > st + view) target = bottom - view;
    if (target != null) this.el.scrollTo({ top: Math.max(0, target), behavior: smooth ? "smooth" : "instant" });
  }
}
