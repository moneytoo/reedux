(() => {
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
  const base = window.BASE || "about:blank";
  const page = base.split("#")[0];

  function safeUrl(value, media) {
    try {
      const u = new URL(value.trim(), base);
      if (u.protocol === "http:" || u.protocol === "https:") return u.href;
      if (!media && u.protocol === "mailto:") return u.href;
      if (media && u.protocol === "data:" && /^data:image\//i.test(value.trim())) return value.trim();
    } catch {}
    return null;
  }

  function cleanSrcset(value) {
    const out = [];
    for (const m of (value || "").matchAll(/(\S+)(?:\s+(\d+(?:\.\d+)?)([wx]))?\s*(?:,|$)/g)) {
      const url = m[1] && safeUrl(m[1], true);
      if (url) out.push(`${url} ${m[2] || 1}${m[3] || "x"}`);
    }
    return out.join(", ");
  }

  function clean(root) {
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
          let url = safeUrl(value, tag !== "a");
          if (url && tag === "a" && url.startsWith(`${page}#`)) url = url.slice(page.length);
          if (url) el.setAttribute(name, url);
          else el.removeAttribute(name);
        } else if (name === "srcset") {
          el.setAttribute(name, cleanSrcset(value));
        }
      }
      if (tag === "img") {
        el.setAttribute("loading", "lazy");
        el.setAttribute("decoding", "async");
        el.setAttribute("referrerpolicy", "no-referrer");
        if (el.hasAttribute("srcset")) el.setAttribute("sizes", "(max-width: 1080px) 100vw, 1080px");
      } else if (tag === "iframe") {
        if (!el.getAttribute("src")?.startsWith("https:")) {
          el.remove();
          continue;
        }
        el.setAttribute(
          "sandbox",
          "allow-scripts allow-same-origin allow-popups allow-presentation allow-top-navigation-by-user-activation",
        );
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

  const isWide = (w, h, file = w) => w > h && file >= 400;

  function srcsetWidth(img) {
    const sets = img.closest("picture")?.querySelectorAll("[srcset]") || [img];
    const list = [...sets].flatMap((el) => [...(el.getAttribute("srcset") || "").matchAll(/ ([\d.]+)w(?=,|$)/g)]);
    return Math.max(0, ...list.map((m) => +m[1]));
  }

  function report() {
    const rects = [];
    for (const el of document.querySelectorAll(".content pre, .content table")) {
      const wide = el.scrollWidth > el.clientWidth + 1;
      el.classList.toggle("hscroll", wide);
      if (!wide) continue;
      const r = el.getBoundingClientRect();
      const toStart = el.scrollLeft > 0;
      const toEnd = el.scrollLeft + el.clientWidth < el.scrollWidth - 1;
      rects.push([r.left, r.top + scrollY, r.right, r.bottom + scrollY, +toStart, +toEnd]);
    }
    try {
      Reedux.rects(JSON.stringify(rects));
    } catch {}
  }

  let pending = 0;
  function reportSoon() {
    if (pending) return;
    pending = requestAnimationFrame(() => {
      pending = 0;
      report();
    });
  }

  function prepare(root) {
    for (const img of root.querySelectorAll("img")) {
      img.addEventListener("load", reportSoon, { once: true });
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
  }

  const doc = new DOMParser().parseFromString(window.CONTENT || "", "text/html");
  clean(doc.body);
  const content = document.querySelector(".content");
  for (const node of [...doc.body.childNodes]) content.append(document.adoptNode(node));
  prepare(content);
  addEventListener("resize", reportSoon);
  addEventListener("scroll", (e) => e.target !== document && reportSoon(), { capture: true, passive: true });
  reportSoon();

  window.reedux = {
    setInsets(top, bottom) {
      document.documentElement.style.setProperty("--top", `${top}px`);
      document.documentElement.style.setProperty("--bottom", `${bottom}px`);
      reportSoon();
    },
  };
})();
