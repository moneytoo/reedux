package app.reedux;

import android.app.ActivityManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.text.TextPaint;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

final class FeedsView extends FrameLayout {
    static final Paint FILL = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final TextPaint NAME = Ui.paint(Ui.regular, 16);
    private final TextPaint COUNT = Ui.paint(Ui.regular, 14);
    private final TextPaint CAT = Ui.paint(Ui.semibold, 12);

    private final MainActivity app;
    final Gestures.VScroll scroll;
    final Refresh refresh;
    final Bar bar;
    final AllRow all;
    private final LinearLayout list;
    private final Map<String, FeedRow> rows = new HashMap<>();
    private String title;

    FeedsView(MainActivity app) {
        super(app);
        this.app = app;
        CAT.setLetterSpacing(0.04f);
        scroll = new Gestures.VScroll(app);
        LinearLayout content = new LinearLayout(app);
        content.setOrientation(LinearLayout.VERTICAL);
        bar = new Bar(app, "Reedux");
        bar.trail(Ui.iconButton(app, R.drawable.ic_settings, "Settings", v -> app.dialogs.show()));
        content.addView(bar);
        all = new AllRow();
        content.addView(all);
        list = new LinearLayout(app);
        list.setOrientation(LinearLayout.VERTICAL);
        content.addView(list);
        scroll.addView(content);
        addView(scroll);
        refresh = new Refresh(app, scroll, app::refresh);
        addView(refresh, new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, android.view.Gravity.CENTER_HORIZONTAL));
        Ui.onTheme(() -> {
            setBackgroundColor(Ui.bg);
            NAME.setColor(Ui.text);
            COUNT.setColor(Ui.text2);
            CAT.setColor(Ui.text2);
            invalidateRows();
        });
    }

    void setInsets(int top, int bottom) {
        bar.setInset(top);
        refresh.setInsetTop(top);
        scroll.setPadding(0, 0, 0, bottom);
    }

    void invalidateRows() {
        all.invalidate();
        for (int i = 0; i < list.getChildCount(); i++) list.getChildAt(i).invalidate();
    }

    static final class Group {
        final Category cat;
        final List<Feed> feeds = new ArrayList<>();
        final List<Boolean> visible = new ArrayList<>();
        boolean any;

        Group(Category cat) {
            this.cat = cat;
        }
    }

    List<Group> tree() {
        Store store = app.store;
        boolean everything = !"unread".equals(app.mode);
        List<Group> out = new ArrayList<>();
        for (Category c : store.categories) {
            Group g = new Group(c);
            for (Feed f : store.feeds) {
                if (f.categoryId != c.id) continue;
                boolean v = everything || store.unreadOf(f.id) > 0;
                g.feeds.add(f);
                g.visible.add(v);
                g.any |= v;
            }
            out.add(g);
        }
        return out;
    }

    Selection nextAvailable(Selection sel, Set<String> skip) {
        List<long[]> rowsOf = new ArrayList<>();
        for (Group g : tree()) {
            if (sel.type == Selection.CATEGORY) {
                rowsOf.add(new long[]{g.cat.id, g.any ? 1 : 0});
            } else {
                for (int i = 0; i < g.feeds.size(); i++) rowsOf.add(new long[]{g.feeds.get(i).id, g.visible.get(i) ? 1 : 0});
            }
        }
        int at = -1;
        for (int i = 0; i < rowsOf.size(); i++) if (rowsOf.get(i)[0] == sel.id) at = i;
        for (int i = at + 1; i < rowsOf.size(); i++) if (ok(rowsOf.get(i), sel.type, skip)) return new Selection(sel.type, rowsOf.get(i)[0]);
        for (int i = Math.min(at, rowsOf.size()) - 1; i >= 0; i--) if (ok(rowsOf.get(i), sel.type, skip)) return new Selection(sel.type, rowsOf.get(i)[0]);
        return Selection.EVERYTHING;
    }

    private static boolean ok(long[] row, int type, Set<String> skip) {
        return row[1] == 1 && !skip.contains(type + ":" + row[0]);
    }

    void render() {
        all.invalidate();
        String n = Format.count(app.store.total(app.mode));
        String t = n.isEmpty() ? "Reedux" : "Reedux (" + n + ")";
        if (!t.equals(title)) {
            title = t;
            app.setTaskDescription(new ActivityManager.TaskDescription.Builder().setLabel(t).build());
        }
        List<View> views = new ArrayList<>();
        Map<String, FeedRow> keep = new HashMap<>();
        for (Group g : tree()) {
            if (!g.any) continue;
            views.add(row(keep, Selection.CATEGORY, g.cat.id, g.cat.title.toUpperCase(Locale.getDefault()), null));
            for (int i = 0; i < g.feeds.size(); i++) {
                if (!g.visible.get(i)) continue;
                Feed f = g.feeds.get(i);
                views.add(row(keep, Selection.FEED, f.id, f.title, f));
            }
        }
        rows.clear();
        rows.putAll(keep);
        boolean same = views.size() == list.getChildCount();
        for (int i = 0; same && i < views.size(); i++) same = list.getChildAt(i) == views.get(i);
        if (!same) {
            list.removeAllViews();
            for (View v : views) list.addView(v);
        }
        updateSelection(false);
    }

    private FeedRow row(Map<String, FeedRow> keep, int type, long id, String title, Feed feed) {
        String key = type + ":" + id;
        FeedRow r = rows.get(key);
        if (r == null) r = new FeedRow(new Selection(type, id));
        r.title = title;
        r.feed = feed;
        r.invalidate();
        keep.put(key, r);
        return r;
    }

    void updateSelection(boolean reveal) {
        Selection sel = app.selection;
        View selected = null;
        boolean onAll = sel.type == Selection.ALL;
        if (all.selected != onAll) {
            all.selected = onAll;
            all.invalidate();
        }
        if (onAll) selected = all;
        for (FeedRow r : rows.values()) {
            boolean on = r.sel.same(sel);
            if (r.selected != on) {
                r.selected = on;
                r.invalidate();
            }
            if (on) selected = r;
        }
        if (reveal && selected != null && app.columns.isVisible(0)) reveal(selected);
    }

    private void reveal(View v) {
        if (v.getParent() == null || scroll.getHeight() == 0) return;
        Rect r = new Rect(0, 0, v.getWidth(), v.getHeight());
        scroll.offsetDescendantRectToMyCoords(v, r);
        int st = scroll.getScrollY();
        int topPad = bar.getPaddingTop();
        int view = scroll.getHeight() - scroll.getPaddingBottom();
        if (r.top < st + topPad) scroll.smoothScrollTo(0, Math.max(0, r.top - topPad));
        else if (r.bottom > st + view) scroll.smoothScrollTo(0, r.bottom - view);
    }

    List<Selection> rows() {
        List<Selection> out = new ArrayList<>();
        out.add(Selection.EVERYTHING);
        for (int i = 0; i < list.getChildCount(); i++) out.add(((FeedRow) list.getChildAt(i)).sel);
        return out;
    }

    private final class FeedRow extends View {
        final Selection sel;
        String title = "";
        Feed feed;
        boolean selected;
        private final RectF icon = new RectF();
        private final Ui.Rounded rounded = new Ui.Rounded();

        FeedRow(Selection sel) {
            super(app);
            this.sel = sel;
            setClickable(true);
            setOnClickListener(v -> app.selectRow(sel));
        }

        @Override
        protected void onMeasure(int ws, int hs) {
            setMeasuredDimension(MeasureSpec.getSize(ws), Ui.rem(2.5f));
        }

        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth();
            int h = getHeight();
            if (selected) c.drawColor(Ui.sel);
            float pad = Ui.rem(1);
            if (sel.type == Selection.CATEGORY) {
                float top = Ui.rem(1.25f);
                c.drawText(Ui.ellipsize(title, CAT, w - 2 * pad), pad, Ui.baseline(CAT, top, h - top), CAT);
                return;
            }
            float size = Ui.rem(1.25f);
            icon.set(pad, (h - size) / 2, pad + size, (h + size) / 2);
            drawIcon(c, app, feed == null ? 0 : feed.iconId, icon, rounded);
            String count = Format.count(app.store.count(sel.id, app.mode));
            float right = w - pad;
            if (!count.isEmpty()) {
                float cw = COUNT.measureText(count);
                c.drawText(count, right - cw, Ui.baseline(COUNT, 0, h), COUNT);
                right -= cw + Ui.rem(0.75f);
            }
            float x = icon.right + Ui.rem(0.75f);
            c.drawText(Ui.ellipsize(title, NAME, right - x), x, Ui.baseline(NAME, 0, h), NAME);
        }
    }

    static void drawIcon(Canvas c, MainActivity app, long iconId, RectF dst, Ui.Rounded rounded) {
        Bitmap b = app.store.icon(app.api, iconId);
        float radius = dst.width() * 0.2f;
        if (b != null) {
            rounded.draw(c, b, dst, radius);
        } else {
            FILL.setColor(Ui.sel);
            c.drawRoundRect(dst, radius, radius, FILL);
        }
    }

    final class AllRow extends View implements Gestures.Handler {
        boolean selected = true;
        private float x;
        private float w;
        private float x0;
        private String base;
        private final Tween tween;

        AllRow() {
            super(app);
            setClickable(true);
            setOnClickListener(v -> app.selectRow(Selection.EVERYTHING));
            tween = new Tween(v -> {
                x = v;
                invalidate();
            });
            Gestures.on(this, this);
            reset();
        }

        void reset() {
            tween.stop();
            base = app.mode;
            x = 0;
            invalidate();
        }

        private String label(String mode) {
            return MainActivity.modeTitle(mode);
        }

        private String shift(String mode, int d) {
            int n = MainActivity.MODES.length;
            return MainActivity.MODES[(Arrays.asList(MainActivity.MODES).indexOf(mode) + d + n) % n];
        }

        @Override
        protected void onMeasure(int ws, int hs) {
            setMeasuredDimension(MeasureSpec.getSize(ws), Ui.rem(2.5f));
        }

        @Override
        protected void onDraw(Canvas c) {
            if (selected) c.drawColor(Ui.sel);
            int w = getWidth();
            drawMode(c, base, x);
            if (x != 0) drawMode(c, shift(base, x < 0 ? 1 : -1), x + (x < 0 ? w : -w));
        }

        private void drawMode(Canvas c, String mode, float dx) {
            int h = getHeight();
            float pad = Ui.rem(1);
            float right = getWidth() - pad;
            String count = Format.count(app.store.total(mode));
            if (!count.isEmpty()) {
                float cw = COUNT.measureText(count);
                c.drawText(count, dx + right - cw, Ui.baseline(COUNT, 0, h), COUNT);
                right -= cw + Ui.rem(0.75f);
            }
            c.drawText(Ui.ellipsize(label(mode), NAME, right - pad), dx + pad, Ui.baseline(NAME, 0, h), NAME);
        }

        @Override
        public int axis() {
            return Gestures.X;
        }

        @Override
        public boolean accept(Gestures.G g) {
            return true;
        }

        @Override
        public boolean grab(Gestures.G g) {
            if (!tween.running()) return false;
            tween.stop();
            return true;
        }

        @Override
        public void release(Gestures.G g) {
            settle(Math.abs(x) > w / 2 ? Math.signum(x) * w : 0, 0);
        }

        @Override
        public void start(Gestures.G g) {
            tween.stop();
            w = getWidth();
            x0 = x;
        }

        @Override
        public void move(Gestures.G g) {
            x = Ui.clamp(x0 + g.dx, -w, w);
            invalidate();
        }

        @Override
        public void end(Gestures.G g) {
            float target = 0;
            boolean flung = Math.abs(g.vx) > 0.3f && Math.signum(g.vx) == Math.signum(x);
            if (!g.cancelled && (Math.abs(x) > w * 0.35f || flung)) target = Math.signum(x) * w;
            settle(target, g.vx);
        }

        private void settle(float target, float v) {
            app.setMode(shift(base, -(int) Math.signum(target)));
            tween.run(x, target, Tween.settle(target - x, v), () -> {
                if (target != 0) reset();
            });
        }
    }
}
