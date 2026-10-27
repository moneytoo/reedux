const relative = new Intl.RelativeTimeFormat(undefined, { style: "narrow", numeric: "always" });
const relativeAuto = new Intl.RelativeTimeFormat(undefined, { style: "narrow", numeric: "auto" });
const full = new Intl.DateTimeFormat(undefined, { dateStyle: "long", timeStyle: "short" });
const number = new Intl.NumberFormat();

const UNITS = [
  ["year", 31536000],
  ["month", 2592000],
  ["week", 604800],
  ["day", 86400],
  ["hour", 3600],
  ["minute", 60],
];

export function relativeTime(iso, now = Date.now()) {
  const sec = Math.max(0, (now - Date.parse(iso)) / 1000);
  for (const [unit, size] of UNITS) if (sec >= size) return relative.format(-Math.floor(sec / size), unit);
  return relativeAuto.format(0, "second");
}

export const longDate = (iso) => full.format(new Date(iso));

export const count = (n) => (n > 0 ? number.format(n) : "");

export const articles = (n) => (n > 0 ? `${number.format(n)} ${n === 1 ? "article" : "articles"}` : "");
