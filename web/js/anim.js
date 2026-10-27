export const easeOut = (t) => 1 - (1 - t) ** 3;

export const easeInOut = (t) => (t < 0.5 ? 4 * t * t * t : 1 - (-2 * t + 2) ** 3 / 2);

export function settleDuration(distance, velocity) {
  const d = Math.abs(distance);
  const v = Math.abs(velocity);
  const t = v > 0.05 ? (3 * d) / v : 380;
  return Math.max(160, Math.min(380, t));
}

export class Tween {
  constructor(onUpdate) {
    this.onUpdate = onUpdate;
    this.raf = 0;
  }

  get running() {
    return this.raf !== 0;
  }

  run(from, to, { duration = 300, easing = easeOut, onDone } = {}) {
    this.stop();
    if (duration <= 0 || from === to) {
      this.onUpdate(to);
      onDone?.();
      return;
    }
    const start = performance.now();
    const step = (now) => {
      const t = Math.min(1, Math.max(0, (now - start) / duration));
      this.onUpdate(from + (to - from) * easing(t));
      if (t < 1) {
        this.raf = requestAnimationFrame(step);
      } else {
        this.raf = 0;
        onDone?.();
      }
    };
    this.raf = requestAnimationFrame(step);
  }

  stop() {
    if (this.raf) cancelAnimationFrame(this.raf);
    this.raf = 0;
  }
}
