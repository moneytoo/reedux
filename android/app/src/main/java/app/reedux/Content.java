package app.reedux;

import java.net.URI;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class Content {
    private static final Set<String> SKIP = Set.of("figure", "figcaption", "picture", "table", "pre", "iframe",
            "audio", "video", "script", "style", "noscript", "svg", "math", "template", "object", "head");
    private static final Set<String> RAW = Set.of("script", "style", "textarea", "title", "xmp", "iframe", "noembed", "noframes");
    private static final Set<String> VOID = Set.of("img", "br", "hr", "input", "meta", "link", "source", "track",
            "wbr", "area", "base", "col", "embed", "param");
    private static final Set<String> BLOCK = Set.of("p", "div", "li", "br", "h1", "h2", "h3", "h4", "h5", "h6",
            "blockquote", "tr", "td", "th", "dt", "dd", "ul", "ol", "section", "article", "header", "footer", "hr");
    private static final Pattern ATTR = Pattern.compile("([^\\s=/>\"']+)(?:\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+)))?");
    private static final Pattern SRCSET = Pattern.compile("(\\S+)(?:\\s+(\\d+(?:\\.\\d+)?)([wx]))?\\s*(?:,|$)");
    private static final Pattern ENTITY = Pattern.compile("&(#[xX][0-9a-fA-F]+|#\\d+|[a-zA-Z][a-zA-Z0-9]*);?");
    private static final Map<String, String> NAMED = new HashMap<>();

    static {
        String[] pairs = {"amp", "&", "lt", "<", "gt", ">", "quot", "\"", "apos", "'", "nbsp", "\u00a0",
                "hellip", "\u2026", "mdash", "\u2014", "ndash", "\u2013", "lsquo", "\u2018", "rsquo", "\u2019",
                "sbquo", "\u201a", "ldquo", "\u201c", "rdquo", "\u201d", "bdquo", "\u201e", "laquo", "\u00ab",
                "raquo", "\u00bb", "copy", "\u00a9", "reg", "\u00ae", "trade", "\u2122", "euro", "\u20ac",
                "pound", "\u00a3", "bull", "\u2022", "middot", "\u00b7", "deg", "\u00b0", "times", "\u00d7",
                "shy", "", "zwj", "\u200d", "zwnj", "\u200c", "thinsp", "\u2009", "ensp", "\u2002", "emsp", "\u2003",
                "prime", "\u2032", "Prime", "\u2033", "minus", "\u2212", "frac12", "\u00bd", "rarr", "\u2192",
                "larr", "\u2190", "sect", "\u00a7", "para", "\u00b6", "iexcl", "\u00a1", "iquest", "\u00bf"};
        for (int i = 0; i < pairs.length; i += 2) NAMED.put(pairs[i], pairs[i + 1]);
    }

    private Content() {
    }

    static void summarize(Entry e) {
        if (e.summarized) return;
        e.summarized = true;
        String s = e.content == null ? "" : e.content;
        StringBuilder text = new StringBuilder();
        StringBuilder caption = null;
        String captionText = null;
        String alt = null;
        String image = e.enclosureImage;
        int skip = 0;
        int i = 0;
        int n = s.length();
        while (i < n) {
            int lt = s.indexOf('<', i);
            int end = lt < 0 ? n : lt;
            if (end > i) {
                String chunk = s.substring(i, end);
                if (skip == 0 && text.length() < 600) text.append(chunk);
                if (caption != null) caption.append(chunk);
            }
            if (lt < 0) break;
            if (s.startsWith("<!--", lt)) {
                int c = s.indexOf("-->", lt + 4);
                i = c < 0 ? n : c + 3;
                continue;
            }
            int gt = tagEnd(s, lt + 1);
            if (gt < 0) break;
            i = gt + 1;
            if (lt + 1 >= n) break;
            char c0 = s.charAt(lt + 1);
            if (c0 == '!' || c0 == '?') continue;
            boolean closing = c0 == '/';
            int ns = closing ? lt + 2 : lt + 1;
            int ne = ns;
            while (ne < gt && !Character.isWhitespace(s.charAt(ne)) && s.charAt(ne) != '/' && s.charAt(ne) != '>') ne++;
            String name = s.substring(ns, ne).toLowerCase(Locale.ROOT);
            if (name.isEmpty()) continue;
            if (BLOCK.contains(name) && skip == 0) text.append(' ');
            if (closing) {
                if (SKIP.contains(name) && skip > 0) skip--;
                if (name.equals("figcaption") && caption != null) {
                    if (captionText == null) captionText = caption.toString();
                    caption = null;
                }
                continue;
            }
            boolean selfClosing = s.charAt(gt - 1) == '/';
            if (name.equals("img")) {
                Map<String, String> attrs = attrs(s, ne, gt);
                if (alt == null && attrs.containsKey("alt")) alt = attrs.get("alt");
                if (image == null) image = pickImage(attrs, e.url);
                continue;
            }
            if (name.equals("figcaption") && captionText == null) caption = new StringBuilder();
            if (RAW.contains(name)) {
                int close = indexOfIgnoreCase(s, "</" + name, i);
                i = close < 0 ? n : close;
                if (!SKIP.contains(name)) continue;
                skip++;
                continue;
            }
            if (SKIP.contains(name) && !selfClosing && !VOID.contains(name)) skip++;
        }
        String snippet = clean(decode(text.toString()));
        if (snippet.isEmpty()) snippet = clean(decode(captionText != null ? captionText : alt != null ? alt : ""));
        e.snippet = snippet.length() > 400 ? snippet.substring(0, 400) : snippet;
        e.image = image;
    }

    private static String clean(String s) {
        return s.replaceAll("[\\s\\u00a0]+", " ").trim();
    }

    private static int tagEnd(String s, int from) {
        char quote = 0;
        for (int i = from; i < s.length(); i++) {
            char c = s.charAt(i);
            if (quote != 0) {
                if (c == quote) quote = 0;
            } else if (c == '"' || c == '\'') {
                if (i > from && (s.charAt(i - 1) == '=' || Character.isWhitespace(s.charAt(i - 1)))) quote = c;
            } else if (c == '>') {
                return i;
            }
        }
        return -1;
    }

    private static int indexOfIgnoreCase(String s, String what, int from) {
        int n = what.length();
        for (int i = from; i <= s.length() - n; i++) if (s.regionMatches(true, i, what, 0, n)) return i;
        return -1;
    }

    private static Map<String, String> attrs(String s, int from, int to) {
        Map<String, String> out = new HashMap<>();
        Matcher m = ATTR.matcher(s.substring(from, to));
        while (m.find()) {
            String k = m.group(1).toLowerCase(Locale.ROOT);
            String v = m.group(2) != null ? m.group(2) : m.group(3) != null ? m.group(3) : m.group(4) != null ? m.group(4) : "";
            out.putIfAbsent(k, decode(v));
        }
        return out;
    }

    private static int number(String v) {
        try {
            return (int) Double.parseDouble(v.trim().replace("px", ""));
        } catch (Exception e) {
            return 0;
        }
    }

    private static String pickImage(Map<String, String> a, String base) {
        int w = number(a.getOrDefault("width", ""));
        int h = number(a.getOrDefault("height", ""));
        if (w > 0 && w < 60 || h > 0 && h < 40) return null;
        String src = fromSrcset(a.get("srcset"));
        if (src == null) src = a.get("src");
        return src == null ? null : resolve(src, base, true);
    }

    private static String fromSrcset(String srcset) {
        if (srcset == null || srcset.isBlank()) return null;
        Matcher m = SRCSET.matcher(srcset);
        String first = null;
        String best = null;
        double bestW = 0;
        String largest = null;
        double largestW = -1;
        while (m.find()) {
            String url = m.group(1);
            if (url == null || url.isEmpty()) continue;
            if (first == null) first = url;
            if (!"w".equals(m.group(3))) continue;
            double size = Double.parseDouble(m.group(2));
            if (size >= 300 && (best == null || size < bestW)) {
                best = url;
                bestW = size;
            }
            if (size > largestW) {
                largest = url;
                largestW = size;
            }
        }
        return best != null ? best : largest != null ? largest : first;
    }

    static String resolve(String value, String base, boolean media) {
        String v = value.trim();
        if (media && v.regionMatches(true, 0, "data:image/", 0, 11)) return v;
        try {
            URI u = base == null || base.isEmpty() ? new URI(v.replace(" ", "%20")) : new URI(base.replace(" ", "%20")).resolve(v.replace(" ", "%20"));
            String scheme = u.getScheme() == null ? "" : u.getScheme().toLowerCase(Locale.ROOT);
            if (scheme.equals("http") || scheme.equals("https")) return u.toString();
        } catch (Exception ignored) {
        }
        return null;
    }

    static String decode(String s) {
        if (s.indexOf('&') < 0) return s;
        Matcher m = ENTITY.matcher(s);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String g = m.group(1);
            String r;
            if (g.charAt(0) == '#') {
                try {
                    int cp = g.length() > 1 && (g.charAt(1) == 'x' || g.charAt(1) == 'X') ? Integer.parseInt(g.substring(2), 16) : Integer.parseInt(g.substring(1));
                    r = Character.isValidCodePoint(cp) && cp != 0 ? new String(Character.toChars(cp)) : "";
                } catch (NumberFormatException e) {
                    r = m.group();
                }
            } else {
                r = NAMED.get(g);
                if (r == null) {
                    String h = android.text.Html.fromHtml("&" + g + ";", android.text.Html.FROM_HTML_MODE_LEGACY).toString();
                    r = h.isEmpty() || h.startsWith("&") ? m.group() : h;
                }
            }
            m.appendReplacement(out, Matcher.quoteReplacement(r));
        }
        m.appendTail(out);
        return out.toString();
    }
}
