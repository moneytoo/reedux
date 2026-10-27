package app.reedux;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.Xml;

import org.xmlpull.v1.XmlPullParser;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class Svg {
    private static final Pattern RULE = Pattern.compile("([^{}]+)\\{([^}]*)\\}");
    private static final Pattern TRANSFORM = Pattern.compile("(matrix|translate|scale|rotate|skewX|skewY)\\s*\\(([^)]*)\\)");
    private static final int NONE = 0;

    private static final class Node {
        final String name;
        final Map<String, String> attrs = new HashMap<>();
        final List<Node> children = new ArrayList<>();
        final StringBuilder text = new StringBuilder();

        Node(String name) {
            this.name = name;
        }

        String get(String key) {
            return attrs.get(key);
        }
    }

    private static final class Style {
        int fill = Color.BLACK;
        String fillRef;
        float fillOpacity = 1;
        int stroke = NONE;
        String strokeRef;
        float strokeOpacity = 1;
        float strokeWidth = 1;
        float opacity = 1;
        boolean evenOdd;
        Paint.Cap cap = Paint.Cap.BUTT;
        Paint.Join join = Paint.Join.MITER;
        boolean hidden;

        Style copy() {
            Style s = new Style();
            s.fill = fill;
            s.fillRef = fillRef;
            s.fillOpacity = fillOpacity;
            s.stroke = stroke;
            s.strokeRef = strokeRef;
            s.strokeOpacity = strokeOpacity;
            s.strokeWidth = strokeWidth;
            s.evenOdd = evenOdd;
            s.cap = cap;
            s.join = join;
            return s;
        }
    }

    private final Map<String, Node> ids = new HashMap<>();
    private final Map<String, Map<String, String>> classes = new HashMap<>();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int depth;

    private Svg() {
    }

    static Bitmap render(String xml, int size) throws Exception {
        return new Svg().draw(xml, size);
    }

    private Bitmap draw(String xml, int size) throws Exception {
        Node root = parse(xml);
        if (root == null || !root.name.equals("svg")) return null;
        float[] vb = numbers(root.get("viewBox"));
        float w = length(root.get("width"), 0);
        float h = length(root.get("height"), 0);
        if (vb.length < 4) vb = new float[]{0, 0, w > 0 ? w : 100, h > 0 ? h : 100};
        if (vb[2] <= 0 || vb[3] <= 0) return null;
        Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        float s = Math.min(size / vb[2], size / vb[3]);
        c.translate((size - vb[2] * s) / 2, (size - vb[3] * s) / 2);
        c.scale(s, s);
        c.translate(-vb[0], -vb[1]);
        Style style = apply(root, new Style());
        for (Node n : root.children) node(c, n, style);
        return b;
    }

    private Node parse(String xml) throws Exception {
        XmlPullParser p = Xml.newPullParser();
        p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false);
        p.setInput(new StringReader(xml));
        List<Node> stack = new ArrayList<>();
        Node root = null;
        for (int ev = p.getEventType(); ev != XmlPullParser.END_DOCUMENT; ev = p.next()) {
            if (ev == XmlPullParser.START_TAG) {
                String name = p.getName();
                int colon = name.indexOf(':');
                Node n = new Node(colon >= 0 ? name.substring(colon + 1) : name);
                for (int i = 0; i < p.getAttributeCount(); i++) {
                    String k = p.getAttributeName(i);
                    if (k.startsWith("xlink:")) k = k.substring(6);
                    n.attrs.put(k, p.getAttributeValue(i));
                }
                String id = n.get("id");
                if (id != null) ids.put(id, n);
                if (stack.isEmpty()) root = n;
                else stack.get(stack.size() - 1).children.add(n);
                stack.add(n);
            } else if (ev == XmlPullParser.END_TAG) {
                Node n = stack.remove(stack.size() - 1);
                if (n.name.equals("style")) css(n.text.toString());
            } else if (ev == XmlPullParser.TEXT || ev == XmlPullParser.CDSECT) {
                if (!stack.isEmpty()) stack.get(stack.size() - 1).text.append(p.getText());
            }
        }
        return root;
    }

    private void css(String text) {
        Matcher m = RULE.matcher(text.replaceAll("/\\*.*?\\*/", ""));
        while (m.find()) {
            Map<String, String> decls = declarations(m.group(2));
            for (String sel : m.group(1).split(",")) {
                sel = sel.trim();
                if (sel.startsWith(".") && sel.indexOf(' ') < 0) classes.computeIfAbsent(sel.substring(1), k -> new HashMap<>()).putAll(decls);
            }
        }
    }

    private static Map<String, String> declarations(String text) {
        Map<String, String> out = new HashMap<>();
        for (String d : text.split(";")) {
            int colon = d.indexOf(':');
            if (colon > 0) out.put(d.substring(0, colon).trim(), d.substring(colon + 1).trim());
        }
        return out;
    }

    private Style apply(Node n, Style parent) {
        Style s = parent.copy();
        s.opacity = parent.opacity;
        Map<String, String> props = new HashMap<>(n.attrs);
        String cls = n.get("class");
        if (cls != null) for (String c : cls.trim().split("\\s+")) if (classes.containsKey(c)) props.putAll(classes.get(c));
        String inline = n.get("style");
        if (inline != null) props.putAll(declarations(inline));
        for (Map.Entry<String, String> e : props.entrySet()) {
            String v = e.getValue().trim();
            switch (e.getKey()) {
                case "fill" -> {
                    s.fillRef = ref(v);
                    s.fill = s.fillRef != null ? Color.BLACK : color(v, s.fill);
                }
                case "stroke" -> {
                    s.strokeRef = ref(v);
                    s.stroke = s.strokeRef != null ? Color.BLACK : color(v, s.stroke);
                }
                case "fill-opacity" -> s.fillOpacity = fraction(v);
                case "stroke-opacity" -> s.strokeOpacity = fraction(v);
                case "opacity" -> s.opacity *= fraction(v);
                case "stroke-width" -> s.strokeWidth = length(v, 1);
                case "fill-rule" -> s.evenOdd = v.equals("evenodd");
                case "stroke-linecap" -> s.cap = v.equals("round") ? Paint.Cap.ROUND : v.equals("square") ? Paint.Cap.SQUARE : Paint.Cap.BUTT;
                case "stroke-linejoin" -> s.join = v.equals("round") ? Paint.Join.ROUND : v.equals("bevel") ? Paint.Join.BEVEL : Paint.Join.MITER;
                case "display" -> s.hidden |= v.equals("none");
                case "visibility" -> s.hidden |= v.equals("hidden");
                default -> {
                }
            }
        }
        return s;
    }

    private static String ref(String v) {
        if (!v.startsWith("url(")) return null;
        int hash = v.indexOf('#');
        int end = v.indexOf(')');
        return hash < 0 || end < hash ? "" : v.substring(hash + 1, end).replace("\"", "").replace("'", "").trim();
    }

    private void node(Canvas c, Node n, Style parent) {
        if (++depth > 64) {
            depth--;
            return;
        }
        try {
            switch (n.name) {
                case "defs", "clipPath", "mask", "symbol", "linearGradient", "radialGradient", "pattern", "filter", "style", "title", "desc", "metadata", "text" -> {
                    return;
                }
                default -> {
                }
            }
            Style s = apply(n, parent);
            if (s.hidden) return;
            c.save();
            Matrix m = transform(n.get("transform"));
            if (m != null) c.concat(m);
            switch (n.name) {
                case "g", "a", "svg" -> {
                    for (Node child : n.children) node(c, child, s);
                }
                case "use" -> {
                    Node target = ids.get(String.valueOf(n.get("href")).replace("#", ""));
                    if (target != null) {
                        c.translate(length(n.get("x"), 0), length(n.get("y"), 0));
                        if (target.name.equals("symbol")) {
                            for (Node child : target.children) node(c, child, apply(target, s));
                        } else {
                            node(c, target, s);
                        }
                    }
                }
                default -> {
                    Path path = shape(n);
                    if (path != null) paintPath(c, path, s);
                }
            }
            c.restore();
        } finally {
            depth--;
        }
    }

    private Path shape(Node n) {
        Path p = new Path();
        switch (n.name) {
            case "path" -> {
                String d = n.get("d");
                if (d == null) return null;
                new PathParser(d, p).parse();
            }
            case "rect" -> {
                float x = length(n.get("x"), 0);
                float y = length(n.get("y"), 0);
                float w = length(n.get("width"), 0);
                float h = length(n.get("height"), 0);
                if (w <= 0 || h <= 0) return null;
                float rx = length(n.get("rx"), -1);
                float ry = length(n.get("ry"), -1);
                if (rx < 0) rx = Math.max(ry, 0);
                if (ry < 0) ry = rx;
                rx = Math.min(rx, w / 2);
                ry = Math.min(ry, h / 2);
                if (rx > 0 || ry > 0) p.addRoundRect(new RectF(x, y, x + w, y + h), rx, ry, Path.Direction.CW);
                else p.addRect(x, y, x + w, y + h, Path.Direction.CW);
            }
            case "circle" -> {
                float r = length(n.get("r"), 0);
                if (r <= 0) return null;
                p.addCircle(length(n.get("cx"), 0), length(n.get("cy"), 0), r, Path.Direction.CW);
            }
            case "ellipse" -> {
                float cx = length(n.get("cx"), 0);
                float cy = length(n.get("cy"), 0);
                float rx = length(n.get("rx"), 0);
                float ry = length(n.get("ry"), 0);
                if (rx <= 0 || ry <= 0) return null;
                p.addOval(new RectF(cx - rx, cy - ry, cx + rx, cy + ry), Path.Direction.CW);
            }
            case "line" -> {
                p.moveTo(length(n.get("x1"), 0), length(n.get("y1"), 0));
                p.lineTo(length(n.get("x2"), 0), length(n.get("y2"), 0));
            }
            case "polyline", "polygon" -> {
                float[] pts = numbers(n.get("points"));
                if (pts.length < 4) return null;
                p.moveTo(pts[0], pts[1]);
                for (int i = 2; i + 1 < pts.length; i += 2) p.lineTo(pts[i], pts[i + 1]);
                if (n.name.equals("polygon")) p.close();
            }
            default -> {
                return null;
            }
        }
        return p;
    }

    private void paintPath(Canvas c, Path path, Style s) {
        path.setFillType(s.evenOdd ? Path.FillType.EVEN_ODD : Path.FillType.WINDING);
        if (s.fill != NONE || s.fillRef != null) {
            paint.reset();
            paint.setAntiAlias(true);
            paint.setStyle(Paint.Style.FILL);
            if (setColor(path, s.fillRef, s.fill, s.fillOpacity * s.opacity)) c.drawPath(path, paint);
        }
        if ((s.stroke != NONE || s.strokeRef != null) && s.strokeWidth > 0) {
            paint.reset();
            paint.setAntiAlias(true);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(s.strokeWidth);
            paint.setStrokeCap(s.cap);
            paint.setStrokeJoin(s.join);
            if (setColor(path, s.strokeRef, s.stroke, s.strokeOpacity * s.opacity)) c.drawPath(path, paint);
        }
    }

    private boolean setColor(Path path, String ref, int color, float alpha) {
        if (ref == null) {
            paint.setColor(color);
            paint.setAlpha(Math.round(Color.alpha(color) * Ui.clamp(alpha, 0, 1)));
            return true;
        }
        Node g = ids.get(ref);
        if (g == null) return false;
        List<float[]> stops = stops(g, 0);
        if (stops.isEmpty()) return false;
        int[] colors = new int[stops.size()];
        float[] offsets = new float[stops.size()];
        float last = 0;
        for (int i = 0; i < colors.length; i++) {
            float[] st = stops.get(i);
            last = Math.max(last, Ui.clamp(st[0], 0, 1));
            offsets[i] = last;
            int col = (int) st[1];
            colors[i] = Color.argb(Math.round(Color.alpha(col) * st[2] * Ui.clamp(alpha, 0, 1)), Color.red(col), Color.green(col), Color.blue(col));
        }
        if (colors.length == 1) {
            paint.setColor(colors[0]);
            return true;
        }
        boolean user = "userSpaceOnUse".equals(inherited(g, "gradientUnits", 0));
        RectF box = new RectF();
        path.computeBounds(box, true);
        Shader shader;
        if (g.name.equals("radialGradient")) {
            float cx = coord(inherited(g, "cx", 0), 0.5f, user);
            float cy = coord(inherited(g, "cy", 0), 0.5f, user);
            float r = coord(inherited(g, "r", 0), 0.5f, user);
            shader = new RadialGradient(cx, cy, Math.max(r, 0.0001f), colors, offsets, Shader.TileMode.CLAMP);
        } else {
            shader = new LinearGradient(coord(inherited(g, "x1", 0), 0, user), coord(inherited(g, "y1", 0), 0, user),
                    coord(inherited(g, "x2", 0), 1, user), coord(inherited(g, "y2", 0), 0, user), colors, offsets, Shader.TileMode.CLAMP);
        }
        Matrix m = new Matrix();
        Matrix gt = transform(inherited(g, "gradientTransform", 0));
        if (!user) {
            m.setScale(box.width(), box.height());
            m.postTranslate(box.left, box.top);
        }
        if (gt != null) m.preConcat(gt);
        shader.setLocalMatrix(m);
        paint.setShader(shader);
        return true;
    }

    private String inherited(Node g, String key, int hops) {
        String v = g.get(key);
        if (v != null || hops > 8) return v;
        Node parent = ids.get(String.valueOf(g.get("href")).replace("#", ""));
        return parent == null ? null : inherited(parent, key, hops + 1);
    }

    private List<float[]> stops(Node g, int hops) {
        List<float[]> out = new ArrayList<>();
        for (Node n : g.children) {
            if (!n.name.equals("stop")) continue;
            Map<String, String> props = new HashMap<>(n.attrs);
            String inline = n.get("style");
            if (inline != null) props.putAll(declarations(inline));
            String off = props.getOrDefault("offset", "0").trim();
            float o = off.endsWith("%") ? number(off.substring(0, off.length() - 1)) / 100 : number(off);
            out.add(new float[]{o, color(props.getOrDefault("stop-color", "black"), Color.BLACK), fraction(props.getOrDefault("stop-opacity", "1"))});
        }
        if (out.isEmpty() && hops < 8) {
            Node parent = ids.get(String.valueOf(g.get("href")).replace("#", ""));
            if (parent != null) return stops(parent, hops + 1);
        }
        return out;
    }

    private static float coord(String v, float def, boolean user) {
        if (v == null) return def;
        v = v.trim();
        if (v.endsWith("%")) return number(v.substring(0, v.length() - 1)) / 100;
        return number(v);
    }

    private static Matrix transform(String v) {
        if (v == null || v.isBlank()) return null;
        Matrix m = new Matrix();
        Matcher t = TRANSFORM.matcher(v);
        while (t.find()) {
            float[] a = numbers(t.group(2));
            Matrix x = new Matrix();
            switch (t.group(1)) {
                case "matrix" -> {
                    if (a.length < 6) continue;
                    x.setValues(new float[]{a[0], a[2], a[4], a[1], a[3], a[5], 0, 0, 1});
                }
                case "translate" -> x.setTranslate(a.length > 0 ? a[0] : 0, a.length > 1 ? a[1] : 0);
                case "scale" -> x.setScale(a.length > 0 ? a[0] : 1, a.length > 1 ? a[1] : a.length > 0 ? a[0] : 1);
                case "rotate" -> {
                    if (a.length >= 3) x.setRotate(a.length > 0 ? a[0] : 0, a[1], a[2]);
                    else x.setRotate(a.length > 0 ? a[0] : 0);
                }
                case "skewX" -> x.setSkew((float) Math.tan(Math.toRadians(a.length > 0 ? a[0] : 0)), 0);
                case "skewY" -> x.setSkew(0, (float) Math.tan(Math.toRadians(a.length > 0 ? a[0] : 0)));
                default -> {
                }
            }
            m.preConcat(x);
        }
        return m;
    }

    private static int color(String v, int fallback) {
        v = v.trim().toLowerCase(Locale.ROOT);
        if (v.isEmpty() || v.equals("inherit")) return fallback;
        if (v.equals("none") || v.equals("transparent")) return NONE;
        if (v.equals("currentcolor")) return Color.BLACK;
        try {
            if (v.startsWith("#")) {
                String hex = v.substring(1);
                if (hex.length() == 3 || hex.length() == 4) {
                    StringBuilder b = new StringBuilder();
                    for (char ch : hex.toCharArray()) b.append(ch).append(ch);
                    hex = b.toString();
                }
                if (hex.length() == 6) return 0xff000000 | Integer.parseInt(hex, 16);
                if (hex.length() == 8) {
                    long rgba = Long.parseLong(hex, 16);
                    return (int) ((rgba & 0xff) << 24 | rgba >> 8);
                }
                return fallback;
            }
            if (v.startsWith("rgb")) {
                String[] parts = v.substring(v.indexOf('(') + 1, v.indexOf(')')).split("[,\\s/]+");
                int[] ch = new int[3];
                for (int i = 0; i < 3; i++) {
                    String p = parts[i].trim();
                    ch[i] = p.endsWith("%") ? Math.round(number(p.substring(0, p.length() - 1)) * 2.55f) : Math.round(number(p));
                }
                float a = parts.length > 3 ? fraction(parts[3]) : 1;
                return Color.argb(Math.round(a * 255), clamp(ch[0]), clamp(ch[1]), clamp(ch[2]));
            }
            return Color.parseColor(v);
        } catch (Exception e) {
            return fallback;
        }
    }

    private static int clamp(int v) {
        return Math.max(0, Math.min(255, v));
    }

    private static float fraction(String v) {
        v = v.trim();
        float f = v.endsWith("%") ? number(v.substring(0, v.length() - 1)) / 100 : number(v);
        return Ui.clamp(f, 0, 1);
    }

    private static float length(String v, float def) {
        if (v == null) return def;
        v = v.trim();
        if (v.isEmpty() || v.endsWith("%")) return def;
        int end = 0;
        while (end < v.length() && "+-.0123456789eE".indexOf(v.charAt(end)) >= 0) end++;
        if (end == 0) return def;
        try {
            return Float.parseFloat(v.substring(0, end));
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static float number(String v) {
        return length(v, 0);
    }

    private static float[] numbers(String v) {
        if (v == null) return new float[0];
        PathParser p = new PathParser(v, null);
        List<Float> out = new ArrayList<>();
        while (true) {
            p.skip();
            if (p.done()) break;
            if (!p.atNumber()) {
                p.i++;
                continue;
            }
            out.add(p.num());
        }
        float[] a = new float[out.size()];
        for (int i = 0; i < a.length; i++) a[i] = out.get(i);
        return a;
    }

    private static final class PathParser {
        final String s;
        final Path p;
        int i;
        float cx, cy, sx, sy, qx, qy, kx, ky;
        char last;

        PathParser(String s, Path p) {
            this.s = s;
            this.p = p;
        }

        boolean done() {
            return i >= s.length();
        }

        void skip() {
            while (i < s.length()) {
                char ch = s.charAt(i);
                if (ch == ',' || Character.isWhitespace(ch)) i++;
                else break;
            }
        }

        boolean atNumber() {
            if (done()) return false;
            char ch = s.charAt(i);
            return ch == '-' || ch == '+' || ch == '.' || ch >= '0' && ch <= '9';
        }

        float num() {
            skip();
            int start = i;
            if (i < s.length() && (s.charAt(i) == '-' || s.charAt(i) == '+')) i++;
            boolean dot = false;
            while (i < s.length()) {
                char ch = s.charAt(i);
                if (ch >= '0' && ch <= '9') {
                    i++;
                } else if (ch == '.' && !dot) {
                    dot = true;
                    i++;
                } else {
                    break;
                }
            }
            if (i < s.length() && (s.charAt(i) == 'e' || s.charAt(i) == 'E')) {
                int save = i;
                i++;
                if (i < s.length() && (s.charAt(i) == '-' || s.charAt(i) == '+')) i++;
                int digits = i;
                while (i < s.length() && Character.isDigit(s.charAt(i))) i++;
                if (i == digits) i = save;
            }
            if (start == i) throw new IllegalArgumentException("number");
            return Float.parseFloat(s.substring(start, i));
        }

        boolean flag() {
            skip();
            char ch = s.charAt(i++);
            if (ch != '0' && ch != '1') throw new IllegalArgumentException("flag");
            return ch == '1';
        }

        void parse() {
            char cmd = 0;
            try {
                while (true) {
                    skip();
                    if (done()) break;
                    char ch = s.charAt(i);
                    if (Character.isLetter(ch) && ch != 'e' && ch != 'E') {
                        cmd = ch;
                        i++;
                    } else if (cmd == 0 || cmd == 'Z' || cmd == 'z' || !atNumber()) {
                        break;
                    }
                    command(cmd);
                    if (cmd == 'M') cmd = 'L';
                    else if (cmd == 'm') cmd = 'l';
                }
            } catch (RuntimeException ignored) {
            }
        }

        private void command(char cmd) {
            boolean rel = Character.isLowerCase(cmd);
            float ox = rel ? cx : 0;
            float oy = rel ? cy : 0;
            char up = Character.toUpperCase(cmd);
            switch (up) {
                case 'M' -> {
                    cx = ox + num();
                    cy = oy + num();
                    sx = cx;
                    sy = cy;
                    p.moveTo(cx, cy);
                }
                case 'L' -> {
                    cx = ox + num();
                    cy = oy + num();
                    p.lineTo(cx, cy);
                }
                case 'H' -> {
                    cx = ox + num();
                    p.lineTo(cx, cy);
                }
                case 'V' -> {
                    cy = oy + num();
                    p.lineTo(cx, cy);
                }
                case 'C' -> {
                    float x1 = ox + num(), y1 = oy + num(), x2 = ox + num(), y2 = oy + num();
                    cx = ox + num();
                    cy = oy + num();
                    p.cubicTo(x1, y1, x2, y2, cx, cy);
                    kx = x2;
                    ky = y2;
                }
                case 'S' -> {
                    boolean smooth = last == 'C' || last == 'S';
                    float x1 = smooth ? 2 * cx - kx : cx, y1 = smooth ? 2 * cy - ky : cy;
                    float x2 = ox + num(), y2 = oy + num();
                    cx = ox + num();
                    cy = oy + num();
                    p.cubicTo(x1, y1, x2, y2, cx, cy);
                    kx = x2;
                    ky = y2;
                }
                case 'Q' -> {
                    qx = ox + num();
                    qy = oy + num();
                    cx = ox + num();
                    cy = oy + num();
                    p.quadTo(qx, qy, cx, cy);
                }
                case 'T' -> {
                    boolean smooth = last == 'Q' || last == 'T';
                    qx = smooth ? 2 * cx - qx : cx;
                    qy = smooth ? 2 * cy - qy : cy;
                    cx = ox + num();
                    cy = oy + num();
                    p.quadTo(qx, qy, cx, cy);
                }
                case 'A' -> {
                    float rx = Math.abs(num()), ry = Math.abs(num()), rot = num();
                    boolean large = flag(), sweep = flag();
                    float x = ox + num(), y = oy + num();
                    arc(cx, cy, x, y, rx, ry, rot, large, sweep);
                    cx = x;
                    cy = y;
                }
                case 'Z' -> {
                    p.close();
                    cx = sx;
                    cy = sy;
                }
                default -> throw new IllegalArgumentException("command");
            }
            last = up;
        }

        private void arc(float x0, float y0, float x, float y, float rx, float ry, float angle, boolean large, boolean sweep) {
            if (rx == 0 || ry == 0) {
                p.lineTo(x, y);
                return;
            }
            if (x0 == x && y0 == y) return;
            double phi = Math.toRadians(angle);
            double cos = Math.cos(phi), sin = Math.sin(phi);
            double dx = (x0 - x) / 2.0, dy = (y0 - y) / 2.0;
            double x1 = cos * dx + sin * dy, y1 = -sin * dx + cos * dy;
            double rxs = rx * rx, rys = ry * ry;
            double lambda = x1 * x1 / rxs + y1 * y1 / rys;
            if (lambda > 1) {
                double k = Math.sqrt(lambda);
                rx *= k;
                ry *= k;
                rxs = rx * rx;
                rys = ry * ry;
            }
            double num = rxs * rys - rxs * y1 * y1 - rys * x1 * x1;
            double den = rxs * y1 * y1 + rys * x1 * x1;
            double coef = (large == sweep ? -1 : 1) * Math.sqrt(Math.max(0, num / den));
            double cxp = coef * rx * y1 / ry, cyp = -coef * ry * x1 / rx;
            double ccx = cos * cxp - sin * cyp + (x0 + x) / 2.0;
            double ccy = sin * cxp + cos * cyp + (y0 + y) / 2.0;
            double t1 = Math.atan2((y1 - cyp) / ry, (x1 - cxp) / rx);
            double t2 = Math.atan2((-y1 - cyp) / ry, (-x1 - cxp) / rx);
            double dt = t2 - t1;
            if (sweep && dt < 0) dt += 2 * Math.PI;
            else if (!sweep && dt > 0) dt -= 2 * Math.PI;
            int segs = (int) Math.ceil(Math.abs(dt) / (Math.PI / 2));
            double step = dt / segs;
            double kappa = 4.0 / 3.0 * Math.tan(step / 4);
            double t = t1;
            for (int k = 0; k < segs; k++) {
                double c1 = Math.cos(t), s1 = Math.sin(t), c2 = Math.cos(t + step), s2 = Math.sin(t + step);
                double ax = c1 - kappa * s1, ay = s1 + kappa * c1;
                double bx = c2 + kappa * s2, by = s2 - kappa * c2;
                p.cubicTo(
                        (float) (ccx + rx * (cos * ax) - ry * (sin * ay)), (float) (ccy + rx * (sin * ax) + ry * (cos * ay)),
                        (float) (ccx + rx * (cos * bx) - ry * (sin * by)), (float) (ccy + rx * (sin * bx) + ry * (cos * by)),
                        (float) (ccx + rx * (cos * c2) - ry * (sin * s2)), (float) (ccy + rx * (sin * c2) + ry * (cos * s2)));
                t += step;
            }
        }
    }
}
