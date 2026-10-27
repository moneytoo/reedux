package app.reedux;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.PathInterpolator;
import android.webkit.JavascriptInterface;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

final class ArticleView extends FrameLayout implements Gestures.Handler {
    private static final float PARALLAX = 0.3f;
    private static final float DIM = 0.3f;

    private final MainActivity app;
    private final List<Page> pool = new ArrayList<>();
    private final Tween tween;
    private Page prev, cur, next, leaving;
    private float offset;
    private float o0;
    private boolean fresh = true;
    private String css, js;
    private int insetTop, insetBottom;
    private View custom;
    private WebChromeClient.CustomViewCallback customCallback;
    private final LinearLayout fab;
    private final ImageView fabCheck;
    private ValueAnimator fabAnim;
    private float fabRead = -1;
    private boolean fabUnread;

    ArticleView(MainActivity app) {
        super(app);
        this.app = app;
        tween = new Tween(v -> {
            offset = v;
            apply();
        });
        try {
            css = Api.read(app.getAssets().open("article.css"));
            js = Api.read(app.getAssets().open("article.js"));
        } catch (IOException e) {
            css = "";
            js = "";
        }
        Gestures.on(this, this);
        fab = new LinearLayout(app);
        fab.setGravity(Gravity.CENTER_VERTICAL);
        fab.setPadding(Ui.dp(4), 0, Ui.dp(4), 0);
        fab.setElevation(Ui.dp(6));
        fab.setTranslationZ(Ui.dp(1));
        ImageView open = Ui.iconButton(app, R.drawable.ic_open_in_new, "Open in the browser", v -> {
            Entry e = entry();
            if (e != null) app.openUrl(e.url);
        });
        fabCheck = Ui.iconButton(app, R.drawable.ic_check, "Mark as read", v -> {
            Entry e = entry();
            if (e != null) app.toggleRead(e);
        });
        fab.addView(open, new LinearLayout.LayoutParams(Ui.dp(48), Ui.dp(48)));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(Ui.dp(48), Ui.dp(48));
        clp.leftMargin = Ui.dp(8);
        fab.addView(fabCheck, clp);
        LayoutParams flp = new LayoutParams(LayoutParams.WRAP_CONTENT, Ui.dp(56), Gravity.BOTTOM | Gravity.END);
        flp.rightMargin = flp.bottomMargin = Ui.dp(16);
        addView(fab, flp);
        fab.setVisibility(GONE);
        Ui.onTheme(() -> {
            setBackgroundColor(Ui.bg);
            GradientDrawable pill = new GradientDrawable();
            pill.setCornerRadius(Ui.dp(28));
            pill.setColor(Ui.fab);
            fab.setBackground(pill);
            setFabIcon();
        });
    }

    void updateFab() {
        updateFab(entry());
    }

    private void updateFab(Entry e) {
        fab.setVisibility(e == null ? GONE : VISIBLE);
        if (e == null) return;
        boolean unread = !e.unread() && !"unread".equals(app.mode);
        if (unread != fabUnread) {
            fabUnread = unread;
            setFabIcon();
        }
        float read = e.unread() || unread ? 0 : 1;
        fabCheck.setClickable(read == 0);
        if (read == fabRead) return;
        if (fabAnim != null) fabAnim.cancel();
        if (fabRead < 0) {
            setFabRead(read);
            return;
        }
        fabAnim = ValueAnimator.ofFloat(fabRead, read);
        fabAnim.setDuration(200);
        fabAnim.setInterpolator(new PathInterpolator(0.25f, 0.1f, 0.25f, 1f));
        fabAnim.addUpdateListener(a -> setFabRead((float) a.getAnimatedValue()));
        fabAnim.start();
    }

    private void setFabIcon() {
        String label = fabUnread ? "Mark as unread" : "Mark as read";
        fabCheck.setImageDrawable(Ui.icon(app, fabUnread ? R.drawable.ic_circle : R.drawable.ic_check, Ui.text));
        fabCheck.setContentDescription(label);
        fabCheck.setTooltipText(label);
    }

    private void setFabRead(float read) {
        fabRead = read;
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) fabCheck.getLayoutParams();
        lp.width = Math.round(Ui.dp(48) * (1 - read));
        lp.leftMargin = Math.round(Ui.dp(8) * (1 - read));
        fabCheck.setLayoutParams(lp);
    }

    Entry entry() {
        return cur == null ? null : cur.entry;
    }

    View focusTarget() {
        return cur == null ? null : cur;
    }

    final class Page extends WebView {
        Entry entry;
        boolean ready;
        boolean wanted;
        boolean fade;
        float[][] rects = new float[0][];
        int layer;

        @SuppressLint("SetJavaScriptEnabled")
        Page() {
            super(app);
            WebSettings s = getSettings();
            s.setJavaScriptEnabled(true);
            s.setDomStorageEnabled(false);
            s.setAllowFileAccess(false);
            s.setAllowContentAccess(false);
            s.setMediaPlaybackRequiresUserGesture(true);
            s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
            s.setSupportZoom(false);
            s.setBuiltInZoomControls(false);
            s.setDisplayZoomControls(false);
            s.setSupportMultipleWindows(false);
            s.setTextZoom(Math.round(app.getResources().getConfiguration().fontScale * 100));
            setVerticalScrollBarEnabled(true);
            setHorizontalScrollBarEnabled(false);
            setScrollbarFadingEnabled(true);
            setDefaultFocusHighlightEnabled(false);
            setFocusableInTouchMode(true);
            setOverScrollMode(OVER_SCROLL_IF_CONTENT_SCROLLS);
            setOutlineProvider(android.view.ViewOutlineProvider.BOUNDS);
            setVisibility(INVISIBLE);
            addJavascriptInterface(new Bridge(this), "Reedux");
            setWebViewClient(new Client());
            setWebChromeClient(new Chrome());
        }

        @Override
        public boolean dispatchTouchEvent(MotionEvent e) {
            if (!e.isFromSource(InputDevice.SOURCE_MOUSE) || e.getToolType(0) != MotionEvent.TOOL_TYPE_MOUSE) {
                return super.dispatchTouchEvent(e);
            }
            int n = e.getPointerCount();
            MotionEvent.PointerProperties[] props = new MotionEvent.PointerProperties[n];
            MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[n];
            for (int i = 0; i < n; i++) {
                props[i] = new MotionEvent.PointerProperties();
                e.getPointerProperties(i, props[i]);
                props[i].toolType = MotionEvent.TOOL_TYPE_FINGER;
                coords[i] = new MotionEvent.PointerCoords();
                e.getPointerCoords(i, coords[i]);
            }
            MotionEvent t = MotionEvent.obtain(e.getDownTime(), e.getEventTime(), e.getAction(), n, props, coords,
                    e.getMetaState(), 0, 1, 1, e.getDeviceId(), e.getEdgeFlags(), InputDevice.SOURCE_TOUCHSCREEN, e.getFlags());
            boolean r = super.dispatchTouchEvent(t);
            t.recycle();
            return r;
        }

        void load(Entry e) {
            entry = e;
            ready = false;
            rects = new float[0][];
            setBackgroundColor(Ui.bg);
            scrollTo(0, 0);
            loadDataWithBaseURL("https://" + app.getPackageName() + "/", html(e), "text/html", "utf-8", null);
        }

        void script(String code) {
            if (ready) evaluateJavascript(code, null);
        }

        final class Client extends WebViewClient {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest r) {
                if (!r.isForMainFrame()) return false;
                app.openUrl(r.getUrl().toString());
                return true;
            }

            @Override
            public void onPageCommitVisible(WebView view, String url) {
                if (ready) return;
                ready = true;
                script("reedux.setInsets(" + insetTop / Ui.dp + "," + insetBottom / Ui.dp + ")");
                if (Page.this == cur) {
                    dropLeaving();
                    if (fade) {
                        fade = false;
                        setAlpha(0);
                        animate().alpha(1).setDuration(150).start();
                    }
                }
                apply();
                if (Page.this == cur) postDelayed(ArticleView.this::prerender, 250);
            }

            @Override
            public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
                Page p = Page.this;
                boolean wasCurrent = p == cur;
                Entry e = p.entry;
                if (p == prev) prev = null;
                if (p == next) next = null;
                if (p == cur) cur = null;
                if (p == leaving) leaving = null;
                pool.remove(p);
                removeView(p);
                p.destroy();
                if (wasCurrent && e != null) show(e);
                return true;
            }
        }

        final class Chrome extends WebChromeClient {
            @Override
            public void onShowCustomView(View view, CustomViewCallback callback) {
                hideCustom();
                custom = view;
                customCallback = callback;
                app.showCustom(view);
            }

            @Override
            public void onHideCustomView() {
                hideCustom();
            }
        }
    }

    boolean hideCustom() {
        if (custom == null) return false;
        View v = custom;
        WebChromeClient.CustomViewCallback cb = customCallback;
        custom = null;
        customCallback = null;
        app.hideCustom(v);
        if (cb != null) cb.onCustomViewHidden();
        return true;
    }

    static final class Bridge {
        private final Page page;

        Bridge(Page page) {
            this.page = page;
        }

        @JavascriptInterface
        public void rects(String json) {
            float[][] out;
            try {
                JSONArray a = new JSONArray(json);
                out = new float[Math.min(a.length(), 200)][];
                for (int i = 0; i < out.length; i++) {
                    JSONArray r = a.getJSONArray(i);
                    out[i] = new float[6];
                    for (int j = 0; j < 6; j++) out[i][j] = (float) r.getDouble(j);
                }
            } catch (Exception e) {
                out = new float[0][];
            }
            float[][] result = out;
            page.post(() -> page.rects = result);
        }
    }

    private String html(Entry e) {
        String nonce = UUID.randomUUID().toString().replace("-", "");
        String url = TextUtils.htmlEncode(e.url == null ? "" : e.url);
        StringBuilder h = new StringBuilder(e.content == null ? 4096 : e.content.length() + 8192);
        h.append("<!doctype html><html><head><meta charset=\"utf-8\">")
                .append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">")
                .append("<meta name=\"referrer\" content=\"no-referrer\">")
                .append("<meta http-equiv=\"Content-Security-Policy\" content=\"script-src 'nonce-").append(nonce)
                .append("'; object-src 'none'; base-uri 'none'\">")
                .append("<style>:root{color-scheme:").append(Ui.dark ? "dark" : "light")
                .append(";--bg:").append(Ui.css(Ui.bg))
                .append(";--text:").append(Ui.css(Ui.text))
                .append(";--text2:").append(Ui.css(Ui.text2))
                .append(";--sel:").append(Ui.css(Ui.sel))
                .append(";--hover:").append(Ui.css(Ui.hover))
                .append(";--link:").append(Ui.css(Ui.link))
                .append(";--top:").append(insetTop / Ui.dp).append("px")
                .append(";--bottom:").append(insetBottom / Ui.dp).append("px}")
                .append(css).append("</style></head><body>")
                .append("<article class=\"article\"><div class=\"article-meta\"><span>")
                .append(TextUtils.htmlEncode(e.feedTitle)).append("</span><span>")
                .append(TextUtils.htmlEncode(Format.longDate(e.published))).append("</span></div>")
                .append("<h1><a href=\"").append(url).append("\">").append(TextUtils.htmlEncode(e.title)).append("</a></h1>")
                .append("<div class=\"content\"></div></article><script nonce=\"").append(nonce).append("\">window.BASE=")
                .append(JSONObject.quote(e.url == null ? "" : e.url)).append(";window.CONTENT=")
                .append(JSONObject.quote(e.content == null ? "" : e.content)).append(";</script><script nonce=\"")
                .append(nonce).append("\">").append(js).append("</script></body></html>");
        return h.toString();
    }

    private Page render(Entry e) {
        Page p = null;
        for (Page x : pool) {
            if (x != prev && x != cur && x != next && x != leaving) {
                p = x;
                break;
            }
        }
        if (p == null) {
            p = new Page();
            pool.add(p);
            addView(p, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        }
        p.wanted = false;
        p.fade = false;
        p.animate().cancel();
        p.setAlpha(1);
        p.setVisibility(INVISIBLE);
        p.load(e);
        return p;
    }

    private void drop(Page p) {
        if (p == null) return;
        p.entry = null;
        p.ready = false;
        p.wanted = false;
        p.setVisibility(INVISIBLE);
        p.stopLoading();
    }

    private void place(Page p, float x, int layer, float dim) {
        if (p == null) return;
        p.setTranslationX(x);
        if (p.layer != layer) {
            p.layer = layer;
            p.setElevation(layer == 2 ? Ui.dp(6) : 0);
            p.setTranslationZ(layer == 2 ? 1 : 0);
        }
        if (dim > 0) {
            ColorDrawable d = p.getForeground() instanceof ColorDrawable c ? c : new ColorDrawable(0xff000000);
            d.setAlpha(Math.round(dim * 255));
            if (p.getForeground() != d) p.setForeground(d);
        } else if (p.getForeground() != null) {
            p.setForeground(null);
        }
        p.wanted = true;
        int vis = p.ready ? VISIBLE : INVISIBLE;
        if (p.getVisibility() != vis) p.setVisibility(vis);
    }

    private void hide(Page p) {
        if (p == null) return;
        p.wanted = false;
        if (p.getVisibility() != INVISIBLE) p.setVisibility(INVISIBLE);
    }

    private void apply() {
        float w = getWidth();
        float o = offset;
        if (o > 0 && next != null) {
            place(cur, -o * w * PARALLAX, 1, o * DIM);
            place(next, (1 - o) * w, 2, 0);
            hide(prev);
        } else if (o < 0 && prev != null) {
            place(prev, -(1 + o) * w * PARALLAX, 1, (1 + o) * DIM);
            place(cur, -o * w, 2, 0);
            hide(next);
        } else {
            place(cur, -o * w, o != 0 ? 2 : 0, 0);
            hide(prev);
            hide(next);
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        apply();
    }

    void show(Entry e) {
        tween.stop();
        drop(prev);
        drop(next);
        prev = null;
        next = null;
        if (cur != null && e != null && cur.entry != null && cur.entry.id == e.id && cur.ready) {
            offset = 0;
            apply();
            updateFab(e);
            return;
        }
        Page old = cur != null && cur.ready && cur.isShown() ? cur : null;
        dropLeaving();
        if (old == null || e == null) drop(cur);
        else leaving = old;
        cur = e == null ? null : render(e);
        if (cur != null) cur.fade = old == null;
        offset = 0;
        apply();
        updateFab(e);
    }

    private void dropLeaving() {
        if (leaving == null) return;
        Page p = leaving;
        leaving = null;
        drop(p);
    }

    void rerender() {
        Entry e = entry();
        drop(cur);
        cur = null;
        show(e);
    }

    void refreshEntry(Entry e) {
        if (cur == null || cur.entry == null || cur.entry.id != e.id) return;
        if (!java.util.Objects.equals(cur.entry.content, e.content) || !java.util.Objects.equals(cur.entry.title, e.title)) {
            cur.entry = null;
            show(e);
            return;
        }
        cur.entry = e;
        updateEntry(e);
    }

    void updateEntry(Entry e) {
        if (cur != null && cur.entry != null && cur.entry.id == e.id) updateFab(e);
    }

    void setInsets(int top, int bottom) {
        if (top == insetTop && bottom == insetBottom) return;
        insetTop = top;
        insetBottom = bottom;
        ((LayoutParams) fab.getLayoutParams()).bottomMargin = Ui.dp(16) + bottom;
        fab.requestLayout();
        for (Page p : pool) p.script("reedux.setInsets(" + top / Ui.dp + "," + bottom / Ui.dp + ")");
    }

    private void prerender() {
        if (cur == null || tween.running() || Math.abs(offset) > 0.001f || app.list == null || app.columns.n == 1) return;
        fresh = true;
        ensure(1);
        ensure(-1);
    }

    private void ensure(int d) {
        Page have = d > 0 ? next : prev;
        if (have != null && !fresh) return;
        Entry want = app.list.neighbor(cur.entry, d);
        if (have != null && want != null && have.entry != null && have.entry.id == want.id) return;
        drop(have);
        if (d > 0) next = null;
        else prev = null;
        Page p = want == null ? null : render(want);
        if (d > 0) next = p;
        else prev = p;
        if (want == null && d > 0 && app.list.hasMore) app.loadMore();
    }

    @Override
    public int axis() {
        return Gestures.X;
    }

    @Override
    public boolean accept(Gestures.G g) {
        if (cur == null || cur.entry == null || app.columns.n == 1) return false;
        return !(g.dx > 0 && Math.abs(offset) < 0.001f && app.list != null && app.list.index(cur.entry) == 0 && app.columns.accept(g));
    }

    @Override
    public boolean scrolls(Gestures.G g) {
        float[] loc = cur == null ? null : g.localOf(cur);
        if (loc == null) return false;
        float x = loc[0] / Ui.dp;
        float y = (loc[1] + cur.getScrollY()) / Ui.dp;
        for (float[] r : cur.rects) if (x >= r[0] && x <= r[2] && y >= r[1] && y <= r[3]) return (g.dx > 0 ? r[4] : r[5]) > 0;
        return false;
    }

    @Override
    public boolean grab(Gestures.G g) {
        if (!tween.running()) return false;
        tween.stop();
        return true;
    }

    @Override
    public void release(Gestures.G g) {
        settle(0);
    }

    @Override
    public void start(Gestures.G g) {
        tween.stop();
        dropLeaving();
        o0 = offset;
        fresh = Math.abs(offset) < 0.001f;
    }

    @Override
    public void move(Gestures.G g) {
        float w = getWidth();
        float o = o0 - g.dx / w;
        if (o > 0) ensure(1);
        else if (o < 0) ensure(-1);
        if (o > 0 && next == null) o = Ui.rubber(o * w, w) / w;
        if (o < 0 && prev == null) o = -Ui.rubber(-o * w, w) / w;
        offset = Ui.clamp(o, -1, 1);
        apply();
    }

    @Override
    public void end(Gestures.G g) {
        float o = offset;
        float v = g.cancelled ? 0 : g.vx;
        int dir = 0;
        if (!g.cancelled) {
            if (o > 0 && next != null && (o > 0.5f && v < 0.3f || v < -0.3f && o > 0.02f)) dir = 1;
            if (o < 0 && prev != null && (o < -0.5f && v > -0.3f || v > 0.3f && o < -0.02f)) dir = -1;
        }
        if (dir != 0) commit(dir, v);
        else settle(v);
    }

    private void commit(int dir, float v) {
        if (dir > 0) {
            drop(prev);
            prev = cur;
            cur = next;
            next = null;
            offset = Ui.clamp(offset - 1, -1, 0);
        } else {
            drop(next);
            next = cur;
            cur = prev;
            prev = null;
            offset = Ui.clamp(offset + 1, 0, 1);
        }
        apply();
        updateFab(cur.entry);
        app.setCurrent(cur.entry);
        app.syncFocus();
        settle(v);
    }

    private void settle(float v) {
        tween.run(offset, 0, Tween.settle(offset * getWidth(), v), () -> {
            apply();
            postDelayed(this::prerender, 100);
        });
    }
}
