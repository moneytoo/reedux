package app.reedux;

import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.PointerIcon;
import android.view.View;
import android.view.ViewGroup;

final class Columns extends ViewGroup implements Gestures.Handler {
    private static final float[] MIN = {180, 240, 240};
    private static final float STEP = 16;
    private static final float TWO = 640;
    private static final float THREE = 960;
    private static final float PEEK = 0.3f;

    private final MainActivity app;
    final View[] cols;
    private final SharedPreferences prefs;
    private final Paint line = new Paint();
    private final Tween tween;
    private float r1, r2;
    int W, n;
    float p;
    int pos;
    private int H;
    private int f, e0, e1, a, e;
    private boolean dragging, caught;
    private float p0, u;
    private int resizeCol = -1;
    private float resizeX0;
    private int[] resizeWidths;
    private int resizeLast;
    private float backFrom = -1;

    Columns(MainActivity app, View feeds, View entries, View article) {
        super(app);
        this.app = app;
        cols = new View[]{feeds, entries, article};
        for (View c : cols) addView(c);
        prefs = app.getSharedPreferences("reedux", 0);
        r1 = prefs.getFloat("columns.r1", 0.3f);
        r2 = prefs.getFloat("columns.r2", 0.5f);
        tween = new Tween(v -> {
            p = v;
            apply();
        });
        setWillNotDraw(false);
        Ui.onTheme(() -> {
            line.setColor(Ui.sel);
            invalidate();
        });
        Gestures.on(this, this);
    }

    boolean animating() {
        return tween.running() || dragging;
    }

    int maxPos() {
        return n == 1 ? 2 : n == 2 ? 1 : 0;
    }

    int posFor(int focus) {
        return n == 1 ? focus : n == 2 ? (focus == 0 ? 0 : 1) : 0;
    }

    boolean isVisible(int col) {
        return isVisible(col, pos);
    }

    boolean isVisible(int col, int at) {
        if (n == 3) return true;
        if (n == 2) return at == 0 ? col <= 1 : col >= 1;
        return col == at;
    }

    @Override
    protected void onMeasure(int ws, int hs) {
        int w = MeasureSpec.getSize(ws);
        H = MeasureSpec.getSize(hs);
        if (w != W) relayout(w);
        float[][] geo = geometry(p);
        for (int i = 0; i < 3; i++) {
            cols[i].measure(MeasureSpec.makeMeasureSpec(Math.round(geo[i][1]), MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(H, MeasureSpec.EXACTLY));
        }
        setMeasuredDimension(w, H);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        for (View c : cols) c.layout(0, 0, c.getMeasuredWidth(), c.getMeasuredHeight());
        place(geometry(p));
    }

    private void relayout(int w) {
        int count = w / Ui.dp >= THREE ? 3 : w / Ui.dp >= TWO ? 2 : 1;
        boolean changed = count != n;
        W = w;
        n = count;
        computeWidths();
        tween.stop();
        dragging = false;
        if (n == 1 && app.focus == 2 && app.current == null) app.focus = 1;
        pos = posFor(app.focus);
        p = pos;
        post(() -> app.onLayout(changed));
    }

    private static int[] fit(float[] weights, float[] mins, int total) {
        int k = weights.length;
        boolean[] fixed = new boolean[k];
        float[] w = weights.clone();
        for (int pass = 0; pass < k; pass++) {
            float free = 0;
            float used = 0;
            for (int i = 0; i < k; i++) {
                if (fixed[i]) used += w[i];
                else free += weights[i];
            }
            boolean changed = false;
            for (int i = 0; i < k; i++) {
                if (fixed[i]) continue;
                w[i] = weights[i] / free * (total - used);
                if (w[i] < mins[i]) {
                    w[i] = mins[i];
                    fixed[i] = true;
                    changed = true;
                }
            }
            if (!changed) break;
        }
        int[] r = new int[k];
        int sum = 0;
        for (int i = 0; i < k - 1; i++) {
            r[i] = Math.round(w[i]);
            sum += r[i];
        }
        r[k - 1] = total - sum;
        return r;
    }

    private float min(int i) {
        return MIN[i] * Ui.dp;
    }

    private void computeWidths() {
        if (n == 2) {
            int[] x = fit(new float[]{r1, 1 - r1}, new float[]{min(0), min(1)}, W);
            int[] y = fit(new float[]{r2, 1 - r2}, new float[]{min(1), min(2)}, W);
            f = x[0];
            e0 = x[1];
            e1 = y[0];
            a = y[1];
        } else if (n == 3) {
            int[] x = fit(new float[]{r1 / (1 - r1), 1, (1 - r2) / r2}, new float[]{min(0), min(1), min(2)}, W);
            f = x[0];
            e = x[1];
            a = x[2];
        }
    }

    private float[][] geometry(float p) {
        if (n == 1) return new float[][]{{-p * W, W}, {(1 - p) * W, W}, {(2 - p) * W, W}};
        if (n == 2) {
            float x = -p * f;
            float ew = Math.round(e0 + (e1 - e0) * Ui.clamp(p, 0, 1));
            return new float[][]{{x, f}, {x + f, ew}, {x + f + ew, a}};
        }
        return new float[][]{{0, f}, {f, e}, {f + e, a}};
    }

    void apply() {
        float[][] geo = geometry(p);
        for (int i = 0; i < 3; i++) {
            if (cols[i].getMeasuredWidth() != Math.round(geo[i][1])) {
                requestLayout();
                break;
            }
        }
        place(geo);
    }

    private void place(float[][] geo) {
        for (int i = 0; i < 3; i++) {
            View c = cols[i];
            float x = geo[i][0];
            c.setTranslationX(x);
            boolean hidden = x >= W - 0.5f || x + geo[i][1] <= 0.5f;
            int vis = hidden ? INVISIBLE : VISIBLE;
            if (c.getVisibility() != vis) c.setVisibility(vis);
        }
        app.entries.setReveal(n == 1 ? 1 : n == 3 ? 0 : Ui.clamp(p, 0, 1));
        invalidate();
    }

    @Override
    protected void dispatchDraw(Canvas c) {
        super.dispatchDraw(c);
        if (n < 2) return;
        for (int i = 1; i < 3; i++) {
            float x = cols[i].getTranslationX();
            if (x > 0.5f && x < W - 0.5f) c.drawRect(x, 0, x + 1, getHeight(), line);
        }
    }

    float unit() {
        return n == 1 ? W : f;
    }

    void goTo(int target, float velocity) {
        pos = target;
        caught = false;
        float dist = (target - p) * unit();
        Runnable done = () -> {
            p = target;
            apply();
            app.onColumnsSettled();
        };
        if (Math.abs(dist) < 0.5f) {
            tween.stop();
            done.run();
            return;
        }
        tween.run(p, target, Tween.settle(dist, velocity), done);
    }

    private int limit() {
        int hi = maxPos();
        while (hi > 0 && !app.canShowPos(hi)) hi--;
        return hi;
    }

    @Override
    public int axis() {
        return Gestures.X;
    }

    @Override
    public boolean accept(Gestures.G g) {
        if (n == 3) return false;
        if (caught) return true;
        int target = pos + (g.dx < 0 ? 1 : -1);
        return target >= 0 && target <= limit();
    }

    @Override
    public boolean grab(Gestures.G g) {
        if (!tween.running()) return false;
        tween.stop();
        caught = true;
        return true;
    }

    @Override
    public void release(Gestures.G g) {
        goTo(pos, 0);
    }

    @Override
    public void start(Gestures.G g) {
        caught = false;
        tween.stop();
        dragging = true;
        p0 = p;
        u = unit();
    }

    @Override
    public void move(Gestures.G g) {
        p = Ui.clamp(p0 - g.dx / u, 0, limit());
        apply();
    }

    @Override
    public void end(Gestures.G g) {
        dragging = false;
        int target = Math.round(p);
        if (!g.cancelled && Math.abs(g.vx) > 0.3f) target = g.vx < 0 ? (int) Math.ceil(p - 0.001f) : (int) Math.floor(p + 0.001f);
        target = (int) Ui.clamp(target, 0, limit());
        app.setPos(target, -g.vx);
    }

    void backStart() {
        tween.stop();
        backFrom = p;
    }

    void backProgress(float progress) {
        if (backFrom < 0) return;
        p = Math.max(0, backFrom - progress * PEEK);
        apply();
    }

    void backDone() {
        backFrom = -1;
    }

    private int boundary(float x) {
        if (n < 2 || animating() || Math.abs(p - Math.round(p)) > 1e-3f) return -1;
        float slop = Ui.dp * 6.5f;
        for (int i = 1; i < 3; i++) {
            float b = cols[i].getTranslationX();
            if (b > 0.5f && b < W - 0.5f && Math.abs(x - b) <= slop) return i;
        }
        return -1;
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        if (ev.getActionMasked() != MotionEvent.ACTION_DOWN) return resizeCol >= 0;
        if (ev.isFromSource(android.view.InputDevice.SOURCE_MOUSE) && (ev.getButtonState() & ~MotionEvent.BUTTON_PRIMARY) != 0) return false;
        int col = boundary(ev.getX());
        if (col < 0) return false;
        resizeCol = col;
        resizeX0 = ev.getX();
        float[][] geo = geometry(p);
        resizeWidths = new int[]{Math.round(geo[0][1]), Math.round(geo[1][1]), Math.round(geo[2][1])};
        resizeLast = 0;
        getParent().requestDisallowInterceptTouchEvent(true);
        return true;
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (resizeCol < 0) return false;
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_MOVE -> {
                float step = STEP * Ui.dp;
                int s = Math.round((ev.getX() - resizeX0) / step) * Math.round(step);
                if (s != resizeLast) {
                    resizeLast = s;
                    resize(resizeCol, s, resizeWidths);
                }
            }
            case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                resizeCol = -1;
                prefs.edit().putFloat("columns.r1", r1).putFloat("columns.r2", r2).apply();
            }
            default -> {
            }
        }
        return true;
    }

    @Override
    public PointerIcon onResolvePointerIcon(MotionEvent ev, int index) {
        if (resizeCol >= 0 || boundary(ev.getX(index)) >= 0) {
            return PointerIcon.getSystemIcon(getContext(), PointerIcon.TYPE_HORIZONTAL_DOUBLE_ARROW);
        }
        return super.onResolvePointerIcon(ev, index);
    }

    private void resize(int col, int s, int[] w) {
        int wf = w[0];
        int we = w[1];
        int wa = w[2];
        if (n == 2) {
            if (col == 1) r1 = Ui.clamp(wf + s, min(0), W - min(1)) / W;
            else r2 = Ui.clamp(we + s, min(1), W - min(2)) / W;
        } else if (col == 1) {
            float ff = Ui.clamp(wf + s, min(0), W - wa - min(1));
            float ee = W - wa - ff;
            r1 = ff / (ff + ee);
            r2 = ee / (ee + wa);
        } else {
            float ee = Ui.clamp(we + s, min(1), W - wf - min(2));
            float aa = W - wf - ee;
            r1 = wf / (wf + ee);
            r2 = ee / (ee + aa);
        }
        computeWidths();
        apply();
    }
}
