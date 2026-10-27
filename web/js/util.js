export const $ = (sel, root = document) => root.querySelector(sel);

export function h(tag, cls, text) {
  const el = document.createElement(tag);
  if (cls) el.className = cls;
  if (text != null) el.textContent = text;
  return el;
}

export const clamp = (v, lo, hi) => Math.min(hi, Math.max(lo, v));

export const lerp = (a, b, t) => a + (b - a) * t;

export function rubber(overshoot, range) {
  return (overshoot * range * 0.5) / (range * 0.5 + Math.abs(overshoot));
}

export function haptic(strong = true) {
  if (navigator.userActivation && !navigator.userActivation.hasBeenActive) return;
  try {
    navigator.vibrate?.(strong ? 14 : 6);
  } catch {}
}

export function openUrl(url) {
  if (url) window.open(url, "_blank", "noopener,noreferrer");
}

export const storage = {
  get(key, fallback = null) {
    try {
      const v = localStorage.getItem(key);
      return v == null ? fallback : JSON.parse(v);
    } catch {
      return fallback;
    }
  },
  set(key, value) {
    try {
      localStorage.setItem(key, JSON.stringify(value));
    } catch {}
  },
  raw(key) {
    try {
      return localStorage.getItem(key);
    } catch {
      return null;
    }
  },
  setRaw(key, value) {
    try {
      localStorage.setItem(key, value);
    } catch {}
  },
};

let snackTimer = 0;

export function snackbar(text) {
  let el = $(".snackbar");
  if (!el) {
    el = h("div", "snackbar hidden");
    el.setAttribute("role", "status");
    document.body.append(el);
  }
  el.textContent = text;
  requestAnimationFrame(() => el.classList.remove("hidden"));
  clearTimeout(snackTimer);
  snackTimer = setTimeout(() => el.classList.add("hidden"), 3500);
}
