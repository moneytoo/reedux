const parser = new DOMParser();

const DROP = new Set([
  "script", "style", "noscript", "template", "object", "embed", "applet", "form", "input", "button",
  "select", "textarea", "option", "link", "meta", "base", "head", "title", "svg", "math", "frame",
  "frameset", "canvas", "dialog", "map", "area",
]);

const KEEP = new Set([
  "p", "br", "b", "strong", "i", "em", "u", "s", "strike", "del", "ins", "mark", "small", "big", "sub",
  "sup", "code", "pre", "kbd", "samp", "var", "tt", "blockquote", "q", "cite", "abbr", "dfn", "time",
  "h1", "h2", "h3", "h4", "h5", "h6", "ul", "ol", "li", "dl", "dt", "dd", "table", "thead", "tbody",
  "tfoot", "tr", "td", "th", "caption", "colgroup", "col", "figure", "figcaption", "hr", "a", "img",
  "picture", "source", "video", "audio", "track", "iframe", "div", "span", "section", "article", "aside",
  "header", "footer", "main", "nav", "details", "summary", "center", "wbr", "ruby", "rt", "rp", "bdi",
  "bdo", "address",
]);

const ATTRS = {
  a: ["href", "title"],
  img: ["src", "srcset", "alt", "title", "width", "height"],
  source: ["src", "srcset", "type", "media"],
  video: ["src", "poster", "width", "height", "loop", "muted", "playsinline"],
  audio: ["src", "loop"],
  track: ["src", "kind", "srclang", "label", "default"],
  iframe: ["src", "width", "height", "title"],
  td: ["colspan", "rowspan"],
  th: ["colspan", "rowspan", "scope"],
  col: ["span"],
  colgroup: ["span"],
  ol: ["start", "type", "reversed"],
  li: ["value"],
  blockquote: ["cite"],
  q: ["cite"],
  time: ["datetime"],
  abbr: ["title"],
  details: ["open"],
};

const URL_ATTRS = new Set(["href", "src", "poster", "cite"]);

function safeUrl(value, base, media) {
  try {
    const u = new URL(value.trim(), base);
    if (u.protocol === "http:" || u.protocol === "https:") return u.href;
    if (!media && u.protocol === "mailto:") return u.href;
    if (media && u.protocol === "data:" && /^data:image\//i.test(value.trim())) return value.trim();
  } catch {}
  return null;
}

function parseSrcset(value) {
  const out = [];
  for (const m of (value || "").matchAll(/(\S+)(?:\s+(\d+(?:\.\d+)?)([wx]))?\s*(?:,|$)/g)) {
    if (m[1]) out.push({ url: m[1], size: m[2] ? +m[2] : 1, unit: m[3] || "x" });
  }
  return out;
}

function cleanSrcset(value, base) {
  return parseSrcset(value)
    .map((c) => {
      const url = safeUrl(c.url, base, true);
      return url && `${url} ${c.size}${c.unit}`;
    })
    .filter(Boolean)
    .join(", ");
}

function clean(root, base) {
  for (const el of [...root.querySelectorAll("*")]) {
    if (!el.isConnected) continue;
    const tag = el.localName;
    if (DROP.has(tag)) {
      el.remove();
      continue;
    }
    if (!KEEP.has(tag)) {
      el.replaceWith(...el.childNodes);
      continue;
    }
    const allowed = ATTRS[tag] || [];
    for (const { name, value } of [...el.attributes]) {
      if (!allowed.includes(name)) {
        el.removeAttribute(name);
      } else if (URL_ATTRS.has(name)) {
        const url = safeUrl(value, base, tag !== "a");
        if (url) el.setAttribute(name, url);
        else el.removeAttribute(name);
      } else if (name === "srcset") {
        el.setAttribute(name, cleanSrcset(value, base));
      }
    }
    if (tag === "a") {
      el.setAttribute("target", "_blank");
      el.setAttribute("rel", "noopener noreferrer");
    } else if (tag === "img") {
      el.setAttribute("loading", "lazy");
      el.setAttribute("decoding", "async");
      el.setAttribute("referrerpolicy", "no-referrer");
      el.setAttribute("draggable", "false");
      if (el.hasAttribute("srcset")) el.setAttribute("sizes", "(max-width: 1080px) 100vw, 1080px");
    } else if (tag === "iframe") {
      if (!el.getAttribute("src")?.startsWith("https:")) {
        el.remove();
        continue;
      }
      el.setAttribute("sandbox", "allow-scripts allow-same-origin allow-popups allow-presentation");
      el.setAttribute("allow", "fullscreen; picture-in-picture; encrypted-media");
      el.setAttribute("allowfullscreen", "");
      el.setAttribute("loading", "lazy");
      el.setAttribute("referrerpolicy", "strict-origin-when-cross-origin");
      const w = +el.getAttribute("width");
      const h = +el.getAttribute("height");
      if (w && h) el.style.aspectRatio = `${w} / ${h}`;
    } else if (tag === "video" || tag === "audio") {
      el.setAttribute("controls", "");
      el.setAttribute("preload", "metadata");
    }
  }
}

export function sanitize(html, base) {
  const doc = parser.parseFromString(html, "text/html");
  clean(doc.body, base);
  const frag = document.createDocumentFragment();
  for (const node of [...doc.body.childNodes]) frag.append(document.adoptNode(node));
  return frag;
}

const isWide = (w, h, file = w) => w > h && file >= 400;

function srcsetWidth(img) {
  const sets = img.closest("picture")?.querySelectorAll("[srcset]") || [img];
  const list = [...sets].flatMap((el) => parseSrcset(el.getAttribute("srcset")));
  return Math.max(0, ...list.filter((c) => c.unit === "w").map((c) => c.size));
}

export function prepareMedia(root) {
  for (const img of root.querySelectorAll("img")) {
    if (img.closest("blockquote, li, td, th, pre, table")) continue;
    const w = +img.getAttribute("width");
    const h = +img.getAttribute("height");
    if (w && h) {
      if (isWide(w, h)) img.classList.add("wide");
    } else {
      const file = srcsetWidth(img) || undefined;
      const check = () => isWide(img.naturalWidth, img.naturalHeight, file) && img.classList.add("wide");
      if (img.complete && img.naturalWidth) check();
      else img.addEventListener("load", check, { once: true });
    }
  }
  requestAnimationFrame(() => {
    for (const el of root.querySelectorAll("pre, table")) {
      el.classList.toggle("hscroll", el.scrollWidth > el.clientWidth + 1);
    }
  });
}

function pickFromSrcset(srcset) {
  const list = parseSrcset(srcset);
  if (!list.length) return null;
  const widths = list.filter((c) => c.unit === "w").sort((a, b) => a.size - b.size);
  if (widths.length) return (widths.find((c) => c.size >= 300) || widths[widths.length - 1]).url;
  return list[0].url;
}

function pickImage(entry, doc) {
  const enclosure = (entry.enclosures || []).find((e) => e.url && (e.mime_type || "").startsWith("image/"));
  if (enclosure) return enclosure.url;
  for (const img of doc.querySelectorAll("img")) {
    const w = +img.getAttribute("width");
    const h = +img.getAttribute("height");
    if ((w && w < 60) || (h && h < 40)) continue;
    const src = pickFromSrcset(img.getAttribute("srcset")) || img.getAttribute("src");
    const url = src && safeUrl(src, entry.url, true);
    if (url) return url;
  }
  return null;
}

const summaries = new Map();

export function summarize(entry) {
  let s = summaries.get(entry.id);
  if (s) return s;
  const doc = parser.parseFromString(entry.content || "", "text/html");
  const image = pickImage(entry, doc);
  const caption = doc.querySelector("figcaption")?.textContent || doc.querySelector("img[alt]")?.getAttribute("alt") || "";
  for (const el of doc.querySelectorAll("figure, figcaption, img, picture, table, pre, iframe, audio, video, script, style, noscript")) {
    el.remove();
  }
  for (const el of doc.querySelectorAll("p, div, li, br, h1, h2, h3, h4, h5, h6, blockquote, tr, dt, dd")) el.after(" ");
  let text = doc.body.textContent.replace(/\s+/g, " ").trim();
  if (!text) text = caption.replace(/\s+/g, " ").trim();
  s = { image, snippet: text.slice(0, 400) };
  summaries.set(entry.id, s);
  return s;
}
