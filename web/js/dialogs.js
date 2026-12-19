import { h } from "./util.js";
import { icon } from "./icons.js";
import { Scroller } from "./scroll.js";

const PLAY_URL = "https://play.google.com/store/apps/details?id=app.reedux";
const PLAY_BADGE = "https://play.google.com/intl/en_us/badges/static/images/badges/en_badge_web_generic.png";
const SITE_URL = "https://dopita.app";
const GITHUB_URL = "https://github.com/moneytoo/reedux";
const REDDIT_URL = "https://www.reddit.com/r/Reedux";

const BUILT = "";

const CONTROLS = [
  "Articles you interact with stay unread until you mark them as read. To do that, tap [✓] at the bottom of the article preview or [Swipe left] the article in the list of articles. [Swipe right] opens the article URL.",
  "In the multi-column layout, [Swipe left] or [Swipe right] the article preview to navigate to the next or previous article.",
];

const KEYS = [
  [["J", "↓"], "Next article"],
  [["K", "↑"], "Previous article"],
  [["M", "X"], "Mark article as read"],
  [["V"], "Open in the browser"],
  [["N"], "Next feed"],
  [["P"], "Previous feed"],
  [["R"], "Reload"],
  [["Space", "Page Down"], "Scroll article down"],
  [["Shift+Space", "Page Up"], "Scroll article up"],
];

export class Dialogs {
  constructor(app) {
    this.app = app;
    this.current = null;
  }

  get open() {
    return !!this.current;
  }

  show() {
    if (this.current) this.close(true);
    const full = this.app.columns.n === 1;
    const layer = h("div", full ? "layer full" : "layer");
    const scrim = h("div", "scrim");
    const dialog = h("div", "dialog");
    dialog.setAttribute("role", "dialog");
    dialog.setAttribute("aria-modal", "true");
    const bar = h("header", "appbar");
    const back = h("button", "icon-btn");
    back.innerHTML = icon("arrow_back");
    back.title = "Back";
    back.setAttribute("aria-label", "Back");
    back.addEventListener("click", () => this.app.goBack());
    bar.append(back, h("h1", null, "Settings"));
    const main = h("div", "dialog-main");
    const scroll = h("div", "scroller");
    main.append(scroll);
    dialog.append(bar, main);
    layer.append(scrim, dialog);
    scrim.addEventListener("click", () => this.app.goBack());
    document.body.append(layer);
    new Scroller(main, scroll);
    this.current = { layer, dialog, scrim };
    this.settings(bar, scroll);
    this.help(scroll);
    scroll.focus({ preventScroll: true });
    this.animate(this.current, true);
    this.app.nav.sync();
  }

  animate({ layer, dialog, scrim }, opening) {
    const full = layer.classList.contains("full");
    const frames = full
      ? [{ transform: "translateX(100%)" }, { transform: "none" }]
      : [
          { opacity: 0, transform: "scale(0.94)" },
          { opacity: 1, transform: "none" },
        ];
    const opts = { duration: full ? 300 : 200, easing: "cubic-bezier(0.2, 0, 0, 1)", direction: opening ? "normal" : "reverse" };
    const a = dialog.animate(frames, opts);
    if (!full) scrim.animate([{ opacity: 0 }, { opacity: 1 }], opts);
    return a;
  }

  close(instant = false) {
    const cur = this.current;
    if (!cur) return;
    this.current = null;
    if (instant) {
      cur.layer.remove();
      return;
    }
    cur.layer.style.pointerEvents = "none";
    for (const a of cur.layer.getAnimations({ subtree: true })) a.cancel();
    this.animate(cur, false).onfinish = () => cur.layer.remove();
  }

  relayout() {
    this.current?.layer.classList.toggle("full", this.app.columns.n === 1);
  }

  settings(bar, scroll) {
    const save = h("button", "text-btn", "Save");
    bar.append(save);
    const form = h("form");
    form.noValidate = true;
    const group = h("div", "group");
    const field = (label, type, value, attrs) => {
      const wrap = h("label", "tile field");
      const input = h("input");
      input.type = type;
      input.value = value;
      input.placeholder = " ";
      for (const [k, v] of Object.entries(attrs)) input.setAttribute(k, v);
      wrap.append(h("span", null, label), input);
      group.append(wrap);
      return input;
    };
    form.append(h("h2", "section", "Miniflux"), group);
    const own = this.app.isDemo() ? { server: "", key: "" } : this.app.settings;
    const server = field("Server url", "url", own.server, {
      inputmode: "url",
      autocomplete: "url",
      autocapitalize: "off",
      spellcheck: "false",
    });
    const key = field("API key", "password", own.key, { autocomplete: "current-password" });
    const error = h("p", "form-error");
    form.append(error);
    scroll.append(form);
    const submit = async () => {
      if (save.disabled) return;
      save.disabled = true;
      error.textContent = "";
      const message = await this.app.saveSettings(server.value, key.value);
      save.disabled = false;
      if (message) error.textContent = message;
    };
    save.addEventListener("click", submit);
    form.addEventListener("submit", (e) => {
      e.preventDefault();
      submit();
    });
    form.addEventListener("keydown", (e) => {
      if (e.key === "Enter") {
        e.preventDefault();
        submit();
      }
    });
  }

  help(scroll) {
    const badge = h("a", "badge");
    badge.href = PLAY_URL;
    badge.target = "_blank";
    badge.rel = "noopener";
    const img = h("img");
    img.src = PLAY_BADGE;
    img.alt = "Get it on Google Play";
    img.draggable = false;
    badge.append(img);
    const tile = (cls, ...children) => {
      const el = h("div", cls ? `tile ${cls}` : "tile");
      el.append(...children);
      return el;
    };
    const download = h("div", "download");
    download.append(badge);
    const controls = h("div", "group");
    for (const text of CONTROLS) {
      const parts = text.split(/\[(.+?)\]/).map((part, i) => {
        if (i % 2 === 0) return part;
        const cap = h("kbd", null, part === "✓" ? null : part);
        if (part === "✓") cap.innerHTML = icon("check");
        return cap;
      });
      controls.append(tile("text", ...parts));
    }
    const keys = h("div", "group");
    for (const [combo, what] of KEYS) {
      const caps = combo.flatMap((k, i) => (i ? [h("small", null, "or"), h("kbd", null, k)] : [h("kbd", null, k)]));
      keys.append(tile("key", h("span", null, what), ...caps));
    }
    const mail = h("a", null, "m@rcel.cz");
    mail.href = "mailto:m@rcel.cz";
    const site = h("a", null, "dopita.app");
    site.href = SITE_URL;
    site.target = "_blank";
    site.rel = "noopener";
    const social = h("div", "social");
    for (const [name, label, url] of [["github", "GitHub", GITHUB_URL], ["reddit", "Reddit", REDDIT_URL]]) {
      const link = h("a", "icon-btn");
      link.href = url;
      link.target = "_blank";
      link.rel = "noopener";
      link.title = label;
      link.setAttribute("aria-label", label);
      link.innerHTML = icon(name);
      social.append(link);
    }
    const links = h("p");
    if (BUILT) links.append(BUILT, " • ");
    links.append(mail, " • ", site);
    const signature = h("div", "signature");
    signature.append(social, links);
    scroll.append(
      h("h2", "section", "Download"),
      download,
      h("h2", "section", "Controls"),
      controls,
      h("h2", "section", "Keyboard shortcuts"),
      keys,
      signature,
    );
  }
}
