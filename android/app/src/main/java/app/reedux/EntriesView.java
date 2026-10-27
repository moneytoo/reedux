package app.reedux;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class EntriesView extends FrameLayout implements Gestures.Handler {
    private static final float THRESHOLD = 80;
    private static final Interpolator EASE = new PathInterpolator(0.25f, 0.1f, 0.25f, 1f);
    private static final Interpolator FAB_IN = new PathInterpolator(0.3f, 1.4f, 0.5f, 1f);

    private final MainActivity app;
    final Gestures.VList list;
    final Refresh refresh;
    final Bar bar;
    private final ImageView back;
    private final ImageView sort;
    private final Card card;
    private final FrameLayout footer;
    private final ProgressBar spinner;
    private final View fabSpace;
    private final FrameLayout fab;
    private final ImageView fabIcon;
    private boolean fabWanted, fabShown;
    private final TextView message;
    private final List<Entry> items = new ArrayList<>();
    private final Map<Long, Swipe> states = new HashMap<>();
    private final Adapter adapter = new Adapter();
    private Entry active;
    private Entry caught;
    private float fadeAll = 1;
    private boolean fadeIn;
    private int bottomInset;

    final TextPaint meta = Ui.paint(Ui.regular, 14);
    final TextPaint title = Ui.paint(Ui.medium, 16);
    final TextPaint snippet = Ui.paint(Ui.regular, 14);
    final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint lifted = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint tileFar = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint tileNear = new Paint(Paint.ANTI_ALIAS_FLAG);
    Drawable openIcon, readIcon, unreadIcon;

    static final class Swipe {
        float x, x0, w, v;
        boolean armed, fired, removing, unread;
        float collapse = 1;
        float alpha = 1;
        Tween tween;
    }

    EntriesView(MainActivity app) {
        super(app);
        this.app = app;
        list = new Gestures.VList(app);
        bar = new Bar(app, "");
        back = Ui.iconButton(app, R.drawable.ic_arrow_back, "Back", v -> app.goBack());
        bar.lead(back);
        sort = Ui.iconButton(app, R.drawable.ic_sort, "Newest first", v -> app.toggleSort());
        bar.trail(sort);
        list.addHeaderView(bar, null, false);
        card = new Card();
        list.addHeaderView(card, null, false);
        footer = new FrameLayout(app);
        footer.setMinimumHeight(Ui.rem(1));
        spinner = new ProgressBar(app);
        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(Ui.dp(24), Ui.dp(24), Gravity.CENTER);
        slp.topMargin = slp.bottomMargin = Ui.rem(1.5f);
        footer.addView(spinner, slp);
        fabSpace = new View(app);
        footer.addView(fabSpace, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(88)));
        message = Ui.label(app, Ui.regular, 14, true);
        message.setGravity(Gravity.CENTER);
        message.setPadding(Ui.rem(1), Ui.rem(2), Ui.rem(1), Ui.rem(2));
        message.setOnClickListener(v -> app.loadMore());
        footer.addView(message, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        list.addFooterView(footer, null, false);
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, position, id) -> {
            int i = position - list.getHeaderViewsCount();
            if (i < 0 || i >= items.size()) return;
            Entry e = items.get(i);
            Swipe st = states.get(e.id);
            if (st != null && st.removing) return;
            app.openEntry(e);
        });
        fab = new FrameLayout(app);
        fabIcon = new ImageView(app);
        fabIcon.setScaleType(ImageView.ScaleType.CENTER);
        fab.addView(fabIcon, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        fab.setContentDescription("Mark all as read");
        fab.setTooltipText("Mark all as read");
        fab.setOnClickListener(v -> app.markAllRead());
        fab.setElevation(Ui.dp(6));
        list.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(AbsListView view, int state) {
            }

            @Override
            public void onScroll(AbsListView view, int first, int visible, int total) {
                checkLoadMore();
                updateFab();
            }
        });
        addView(list);
        refresh = new Refresh(app, list, app::refresh);
        addView(refresh, new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL));
        LayoutParams flp = new LayoutParams(Ui.dp(56), Ui.dp(56), Gravity.BOTTOM | Gravity.END);
        flp.rightMargin = flp.bottomMargin = Ui.dp(16);
        addView(fab, flp);
        Gestures.on(list, this);
        Ui.onTheme(() -> {
            setBackgroundColor(Ui.bg);
            fabIcon.setImageDrawable(Ui.icon(app, R.drawable.ic_done_all, Ui.text));
            GradientDrawable fabShape = new GradientDrawable();
            fabShape.setShape(GradientDrawable.OVAL);
            fabShape.setColor(Ui.fab);
            fab.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(Ui.alpha(Ui.text, 0.1f)), fabShape, null));
            title.setColor(Ui.text);
            meta.setColor(Ui.text2);
            snippet.setColor(Ui.text2);
            openIcon = app.getDrawable(R.drawable.ic_open_in_new).mutate();
            readIcon = app.getDrawable(R.drawable.ic_check).mutate();
            unreadIcon = app.getDrawable(R.drawable.ic_circle).mutate();
            lifted.setShadowLayer(Ui.dp(8), 0, 0, Ui.dark ? 0x1affffff : 0x1a000000);
            tileFar.setColor(Ui.fab);
            tileNear.setColor(Ui.fab);
            if (Ui.dark) {
                tileFar.setShadowLayer(Ui.dp(6), 0, Ui.dp(2), 0xb3000000);
                tileNear.clearShadowLayer();
            } else {
                tileFar.setShadowLayer(Ui.dp(9.5f), 0, Ui.dp(4), 0x1f000000);
                tileNear.setShadowLayer(Ui.dp(1.75f), 0, Ui.dp(1), 0x24000000);
            }
            spinner.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(Ui.text2));
            invalidateRows();
        });
        fab.setScaleX(0.4f);
        fab.setScaleY(0.4f);
        fab.setAlpha(0);
        fab.setVisibility(INVISIBLE);
        setSort(app.dir);
    }

    void setInsets(int top, int bottom) {
        bar.setInset(top);
        refresh.setInsetTop(top);
        bottomInset = bottom;
        list.setPadding(0, 0, 0, bottom);
        ((LayoutParams) fab.getLayoutParams()).bottomMargin = Ui.dp(16) + bottom;
        fab.requestLayout();
    }

    private void updateFab() {
        boolean show = fabWanted && !list.canScrollVertically(1);
        if (show == fabShown) return;
        fabShown = show;
        fab.setClickable(show);
        fab.animate().cancel();
        if (show) {
            fab.setVisibility(VISIBLE);
            fab.animate().scaleX(1).scaleY(1).alpha(1).setDuration(200).setInterpolator(FAB_IN).start();
        } else {
            fab.animate().scaleX(0.4f).scaleY(0.4f).alpha(0).setDuration(150).setInterpolator(EASE)
                    .withEndAction(() -> fab.setVisibility(INVISIBLE)).start();
        }
    }

    void updateTitle() {
        bar.title.setText(app.listTitle());
        bar.setSubtitle(Format.articles(app.listCount()));
    }

    void setReveal(float k) {
        bar.setLeadReveal(k);
        bar.setSubtitleReveal(k);
    }

    void setSort(String dir) {
        boolean asc = "asc".equals(dir);
        sort.animate().scaleY(asc ? -1 : 1).setDuration(250).start();
        String label = asc ? "Oldest first" : "Newest first";
        sort.setContentDescription(label);
        sort.setTooltipText(label);
    }

    void setList(EntryList l) {
        setList(l, false);
    }

    void setList(EntryList l, boolean keepScroll) {
        List<long[]> anchors = new ArrayList<>();
        if (keepScroll) {
            for (int i = 0; i < list.getChildCount() && anchors.size() < 10; i++) {
                View v = list.getChildAt(i);
                if (v instanceof Row r && r.entry != null && v.getBottom() > 0) anchors.add(new long[]{r.entry.id, v.getTop()});
            }
        }
        boolean headerShown = list.getFirstVisiblePosition() == 0 && list.getChildCount() > 0;
        int headerTop = headerShown ? list.getChildAt(0).getTop() : 0;
        for (Swipe st : states.values()) if (st.tween != null) st.tween.stop();
        states.clear();
        active = null;
        caught = null;
        fadeAll = 1;
        items.clear();
        items.addAll(l.entries);
        fadeIn = items.isEmpty();
        updateTitle();
        card.show(app.showCard());
        adapter.notifyDataSetChanged();
        int position = 0;
        int top = keepScroll && headerShown ? headerTop : 0;
        for (long[] a : anchors) {
            int at = positionOf(a[0]);
            if (at >= 0) {
                position = at;
                top = (int) a[1];
                break;
            }
        }
        list.setSelectionFromTop(position, top);
        renderFooter();
    }

    void append(List<Entry> added) {
        if (added.isEmpty()) return;
        boolean first = items.isEmpty() && fadeIn;
        fadeIn = false;
        items.addAll(added);
        if (first) {
            fadeAll = 0;
            new Tween(v -> {
                fadeAll = v;
                for (int i = 0; i < list.getChildCount(); i++) {
                    if (list.getChildAt(i) instanceof Row r) {
                        Swipe st = states.get(r.entry.id);
                        r.setAlpha((st == null ? 1 : st.alpha) * v);
                    }
                }
            }).run(0, 1, 150, null);
        }
        adapter.notifyDataSetChanged();
    }

    void closeCard() {
        card.close();
    }

    private final class Card extends FrameLayout {
        private final LinearLayout box;
        private final ImageView close;
        private float k = 1;
        private Tween tween;

        Card() {
            super(app);
            box = new LinearLayout(app);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setPadding(Ui.rem(1), Ui.rem(1), Ui.rem(1), Ui.rem(1));
            TextView title = Ui.label(app, Ui.semibold, 16, false);
            title.setText("Welcome to Reedux");
            title.setGravity(Gravity.START);
            title.setLineHeight(Ui.rem(1.5f));
            title.setPaddingRelative(0, 0, Ui.dp(28), 0);
            box.addView(title);
            TextView text = Ui.label(app, Ui.regular, 14, true);
            text.setText("Reedux is an RSS reader for Miniflux. Feel free to explore its interface and gestures.");
            text.setGravity(Gravity.START);
            text.setLineHeight(Ui.rem(1.25f));
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tlp.topMargin = Ui.rem(0.5f);
            box.addView(text, tlp);
            TextView connect = Ui.label(app, Ui.medium, 14, false);
            connect.setText("Connect your Miniflux");
            connect.setGravity(Gravity.CENTER);
            connect.setPadding(Ui.dp(24), 0, Ui.dp(24), 0);
            connect.setClickable(true);
            connect.setOnClickListener(v -> app.dialogs.show());
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(40));
            clp.topMargin = Ui.rem(0.75f);
            box.addView(connect, clp);
            LayoutParams blp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            blp.setMargins(Ui.rem(1), Ui.rem(0.25f), Ui.rem(1), Ui.rem(1));
            addView(box, blp);
            close = Ui.iconButton(app, R.drawable.ic_close, "Close", v -> app.closeCard());
            LayoutParams xlp = new LayoutParams(Ui.dp(48), Ui.dp(48), Gravity.TOP | Gravity.END);
            xlp.topMargin = Ui.rem(0.25f) + Ui.dp(4);
            xlp.setMarginEnd(Ui.rem(1) + Ui.dp(4));
            addView(close, xlp);
            Ui.onTheme(() -> {
                GradientDrawable bg = new GradientDrawable();
                bg.setCornerRadius(Ui.rem(1.25f));
                bg.setColor(Ui.link);
                box.setBackground(bg);
                title.setTextColor(Ui.bg);
                text.setTextColor(Ui.alpha(Ui.bg, 0.8f));
                close.setImageDrawable(Ui.icon(app, R.drawable.ic_close, Ui.bg));
                close.setBackground(Ui.pressable(true, 0, Ui.alpha(Ui.bg, 0.24f), Ui.alpha(Ui.bg, 0.12f)));
                GradientDrawable pill = new GradientDrawable();
                pill.setCornerRadius(Ui.dp(20));
                pill.setColor(Ui.bg);
                connect.setBackground(new android.graphics.drawable.RippleDrawable(
                        android.content.res.ColorStateList.valueOf(Ui.alpha(Ui.link, 0.16f)), pill, null));
                connect.setTextColor(Ui.link);
            });
        }

        void show(boolean shown) {
            if (tween != null) tween.stop();
            set(1);
            int v = shown ? VISIBLE : GONE;
            box.setVisibility(v);
            close.setVisibility(v);
        }

        void close() {
            if (box.getVisibility() != VISIBLE) return;
            if (tween != null) tween.stop();
            tween = new Tween(this::set);
            tween.run(1, 0, 250, () -> show(false));
        }

        private void set(float v) {
            k = v;
            box.setAlpha(v);
            close.setAlpha(v);
            requestLayout();
        }

        @Override
        protected void onMeasure(int ws, int hs) {
            super.onMeasure(ws, hs);
            if (k < 1) setMeasuredDimension(getMeasuredWidth(), Math.round(getMeasuredHeight() * k));
        }
    }

    void invalidateRows() {
        for (int i = 0; i < list.getChildCount(); i++) list.getChildAt(i).invalidate();
    }

    void relayoutRows() {
        for (int i = 0; i < list.getChildCount(); i++) {
            View v = list.getChildAt(i);
            if (v instanceof Row r) r.laidWidth = -1;
        }
        list.requestLayout();
    }

    Row rowOf(Entry e) {
        if (e == null) return null;
        for (int i = 0; i < list.getChildCount(); i++) {
            View v = list.getChildAt(i);
            if (v instanceof Row r && r.entry != null && r.entry.id == e.id) return r;
        }
        return null;
    }

    private int positionOf(Entry e) {
        return positionOf(e.id);
    }

    private int positionOf(long id) {
        for (int i = 0; i < items.size(); i++) if (items.get(i).id == id) return i + list.getHeaderViewsCount();
        return -1;
    }

    void updateSelection(Entry cur) {
        invalidateRows();
        if (cur != null && app.columns.isVisible(1)) reveal(cur, true);
    }

    void revealSelection() {
        if (app.current != null) reveal(app.current, false);
    }

    private void reveal(Entry e, boolean smooth) {
        int position = positionOf(e);
        if (position < 0 || list.getHeight() == 0) return;
        int top = bar.getPaddingTop();
        int bottom = list.getHeight() - bottomInset;
        View child = list.getChildAt(position - list.getFirstVisiblePosition());
        if (child != null) {
            if (child.getTop() < top) {
                if (smooth) list.smoothScrollBy(child.getTop() - top, 200);
                else list.setSelectionFromTop(position, top);
            } else if (child.getBottom() > bottom) {
                int dy = Math.min(child.getBottom() - bottom, child.getTop() - top);
                if (smooth) list.smoothScrollBy(dy, 200);
                else list.setSelectionFromTop(position, child.getTop() - dy);
            }
            return;
        }
        boolean above = position < list.getFirstVisiblePosition();
        if (smooth && !above) list.smoothScrollToPosition(position);
        else if (smooth) list.smoothScrollToPositionFromTop(position, top, 200);
        else list.setSelectionFromTop(position, above ? top : Math.max(top, bottom - Ui.rem(6)));
    }

    void updateTimes() {
        invalidateRows();
    }

    void remove(Entry e, boolean slide) {
        Swipe st = states.get(e.id);
        Row row = rowOf(e);
        if (row == null) {
            if (st != null && st.tween != null) st.tween.stop();
            states.remove(e.id);
            dropItem(e);
            return;
        }
        if (st == null) {
            st = new Swipe();
            states.put(e.id, st);
        }
        Swipe s = st;
        s.removing = true;
        if (slide && s.tween != null) {
            s.w = row.getWidth();
            s.tween.run(s.x, -s.w, Tween.settle(s.w + s.x, s.v), null);
        }
        boolean fade = !slide || s.tween == null;
        new Tween(v -> {
            s.collapse = v;
            if (fade) s.alpha = v;
            Row r = rowOf(e);
            if (r != null) {
                r.setAlpha(s.alpha * fadeAll);
                r.requestLayout();
            }
        }).run(1, 0, 300, Tween.EASE_IN_OUT, () -> {
            if (s.tween != null) s.tween.stop();
            states.remove(e.id);
            dropItem(e);
            checkLoadMore();
        });
    }

    private void dropItem(Entry e) {
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).id == e.id) {
                items.remove(i);
                adapter.notifyDataSetChanged();
                return;
            }
        }
    }

    void removeAll() {
        List<Entry> gone = new ArrayList<>(items);
        for (Swipe st : states.values()) if (st.tween != null) st.tween.stop();
        states.clear();
        for (Entry e : gone) {
            Swipe st = new Swipe();
            st.removing = true;
            states.put(e.id, st);
        }
        new Tween(v -> {
            fadeAll = v;
            for (int i = 0; i < list.getChildCount(); i++) {
                if (list.getChildAt(i) instanceof Row r) r.setAlpha(v);
            }
        }).run(1, 0, 200, () -> {
            items.removeAll(gone);
            for (Entry e : gone) states.remove(e.id);
            fadeAll = 1;
            adapter.notifyDataSetChanged();
        });
    }

    void renderFooter() {
        EntryList l = app.list;
        View show = null;
        if (l == null) {
            show = null;
        } else if (l.error != null && !l.loading) {
            message.setText(Api.errorText(l.error) + ". Tap to retry.");
            message.setClickable(true);
            show = message;
        } else if (l.hasMore) {
            show = spinner;
        } else if (l.hasUnread()) {
            show = fabSpace;
        } else if (l.entries.isEmpty()) {
            message.setText(switch (app.mode) {
                case "unread" -> "No unread articles";
                case "read" -> "No read articles";
                default -> "No articles";
            });
            message.setClickable(false);
            show = message;
        }
        for (View v : new View[]{spinner, fabSpace, message}) v.setVisibility(v == show ? VISIBLE : GONE);
        fabWanted = show == fabSpace;
        updateFab();
        post(this::updateFab);
    }

    void checkLoadMore() {
        EntryList l = app.list;
        if (l == null || !l.hasMore || l.loading || l.error != null) return;
        if (list.getLastVisiblePosition() >= list.getCount() - 13) app.loadMore();
    }

    private boolean allowed(Entry e, float x) {
        return x > 0 ? e.url != null && !e.url.isEmpty() : e.unread() || !"unread".equals(app.mode);
    }

    private Swipe state(Entry e) {
        Swipe st = states.get(e.id);
        if (st == null) {
            st = new Swipe();
            Swipe s = st;
            st.tween = new Tween(v -> setX(e, s, v));
            states.put(e.id, st);
        } else if (st.tween == null) {
            Swipe s = st;
            st.tween = new Tween(v -> setX(e, s, v));
        }
        return st;
    }

    private void setX(Entry e, Swipe st, float x) {
        st.x = x;
        Row r = rowOf(e);
        if (r != null) r.invalidate();
    }

    @Override
    public int axis() {
        return Gestures.X;
    }

    @Override
    public boolean accept(Gestures.G g) {
        Row r = g.find(Row.class);
        if (r == null || r.entry == null) return false;
        Swipe st = states.get(r.entry.id);
        if (st != null && st.removing) return false;
        active = r.entry;
        return true;
    }

    @Override
    public boolean grab(Gestures.G g) {
        Row r = g.find(Row.class);
        if (r == null || r.entry == null) return false;
        Swipe st = states.get(r.entry.id);
        if (st == null || st.removing || st.tween == null || !st.tween.running()) return false;
        st.tween.stop();
        caught = r.entry;
        return true;
    }

    @Override
    public void release(Gestures.G g) {
        if (caught != null) settle(caught, 0);
        caught = null;
    }

    @Override
    public void start(Gestures.G g) {
        caught = null;
        Entry e = active;
        Swipe st = state(e);
        st.tween.stop();
        st.x0 = st.x;
        Row r = rowOf(e);
        st.w = r != null ? r.getWidth() : getWidth();
        st.unread = !e.unread();
        st.fired = false;
        st.armed = Math.abs(st.x) >= THRESHOLD * Ui.dp && allowed(e, st.x);
    }

    @Override
    public void move(Gestures.G g) {
        Entry e = active;
        Swipe st = e == null ? null : states.get(e.id);
        if (st == null || st.fired || st.removing) return;
        float t = THRESHOLD * Ui.dp;
        float x = st.x0 + g.dx;
        if (x != 0 && !allowed(e, x)) x = Math.signum(x) * Ui.rubber(Math.abs(x), t);
        setX(e, st, x);
        boolean armed = Math.abs(x) >= t && allowed(e, x);
        if (armed != st.armed) {
            st.armed = armed;
            performHapticFeedback(armed ? HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE : HapticFeedbackConstants.GESTURE_THRESHOLD_DEACTIVATE);
        }
        if (armed && Math.abs(x) >= 2 * t) fire(e, st, g, true);
    }

    @Override
    public void end(Gestures.G g) {
        Entry e = active;
        active = null;
        Swipe st = e == null ? null : states.get(e.id);
        if (st == null || st.fired || st.removing) return;
        if (st.armed && !g.cancelled) fire(e, st, g, false);
        else settle(e, g.vx);
    }

    private void fire(Entry e, Swipe st, Gestures.G g, boolean early) {
        st.fired = true;
        if (st.x > 0) {
            app.openUrl(e.url);
            settle(e, early ? 0 : g.vx);
            return;
        }
        st.v = early ? 0 : g.vx;
        if (st.unread) app.markUnread(e, true);
        else app.markRead(e, true);
        if (!st.removing) settle(e, 0);
    }

    private void settle(Entry e, float v) {
        Swipe st = states.get(e.id);
        if (st == null || st.tween == null) return;
        st.tween.run(st.x, 0, Tween.settle(st.x, v), null);
    }

    private final class Adapter extends BaseAdapter {
        @Override
        public int getCount() {
            return items.size();
        }

        @Override
        public Object getItem(int position) {
            return items.get(position);
        }

        @Override
        public long getItemId(int position) {
            return items.get(position).id;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(int position, View convert, ViewGroup parent) {
            Row r = convert instanceof Row row ? row : new Row();
            r.bind(items.get(position));
            return r;
        }
    }

    final class Row extends View {
        Entry entry;
        int laidWidth = -1;
        private StaticLayout titleLayout, snippetLayout;
        private int titleTop, snipTop, thumbTop, fullHeight;
        private boolean thumb;
        private String layoutImage;
        private final RectF rect = new RectF();
        private final Ui.Rounded iconDraw = new Ui.Rounded();
        private final Ui.Rounded thumbDraw = new Ui.Rounded();

        Row() {
            super(app);
        }

        void bind(Entry e) {
            if (entry == null || entry.id != e.id) {
                laidWidth = -1;
                requestLayout();
            }
            entry = e;
            Content.summarize(e);
            Swipe st = states.get(e.id);
            setAlpha((st == null ? 1 : st.alpha) * fadeAll);
            if (e.image != null && Images.cached(e.image) == null && !Images.failed(e.image)) {
                Images.load(e.image, Ui.dp(93), Ui.dp(62), b -> {
                    if (entry != e) return;
                    if (b == null) {
                        laidWidth = -1;
                        requestLayout();
                    }
                    invalidate();
                });
            }
        }

        private String image() {
            return entry.image != null && !Images.failed(entry.image) ? entry.image : null;
        }

        private void build(int width) {
            laidWidth = width;
            layoutImage = image();
            int cw = width - Ui.rem(3) - Ui.rem(1);
            int titleLH = Ui.rem(1.4f);
            int snipLH = Math.round(1.3f * Ui.remPx);
            int tw = Ui.dp(93);
            int th = Ui.dp(62);
            int gap = Ui.rem(0.75f);
            titleTop = Ui.rem(0.75f) + Ui.rem(1.25f) + Ui.rem(0.25f);
            titleLayout = Ui.layout(entry.title, title, cw, titleLH, 0, null);
            int lines = titleLayout.getLineCount();
            int titleBottom = titleTop + lines * titleLH;
            thumb = layoutImage != null;
            if (thumb) {
                float last = titleLayout.getLineWidth(lines - 1);
                thumbTop = last + gap + tw <= cw ? titleTop + (lines - 1) * titleLH : titleBottom;
            }
            snipTop = titleBottom + Ui.rem(0.25f);
            int bottom = snipTop;
            snippetLayout = null;
            if (entry.snippet != null && !entry.snippet.isEmpty()) {
                int n = 2;
                if (thumb) n = Math.max(2, (int) Math.ceil((thumbTop + th - snipTop) / (float) snipLH - 0.05f));
                int[] indents = new int[n];
                for (int i = 0; i < n; i++) indents[i] = thumb && snipTop + i * snipLH < thumbTop + th ? tw + gap : 0;
                snippetLayout = Ui.layout(entry.snippet, snippet, cw, snipLH, n, indents);
                bottom = snipTop + snippetLayout.getLineCount() * snipLH;
            }
            if (thumb) bottom = Math.max(bottom, thumbTop + th);
            fullHeight = bottom + Ui.rem(0.75f);
        }

        @Override
        protected void onMeasure(int ws, int hs) {
            int w = MeasureSpec.getSize(ws);
            if (w != laidWidth || !java.util.Objects.equals(layoutImage, image())) build(w);
            Swipe st = states.get(entry.id);
            float c = st == null ? 1 : st.collapse;
            setMeasuredDimension(w, Math.round(fullHeight * c));
        }

        @Override
        protected void onDraw(Canvas c) {
            if (entry == null || titleLayout == null) return;
            int w = getWidth();
            int h = getHeight();
            Swipe st = states.get(entry.id);
            float x = st == null ? 0 : st.x;
            c.save();
            c.clipRect(0, 0, w, h);
            if (x != 0) {
                fill.setColor(Ui.bg);
                c.drawRect(x > 0 ? 0 : w + x, 0, x > 0 ? x : w, h, fill);
                drawAction(c, st, x, w, h, Math.min(h, fullHeight) / 2f);
                c.translate(x, 0);
            }
            boolean selected = app.current != null && app.current.id == entry.id;
            Paint face = x != 0 ? lifted : fill;
            face.setColor(selected ? Ui.sel : Ui.bg);
            c.drawRect(0, 0, w, h, face);
            float pad = Ui.rem(1);
            float left = Ui.rem(3);
            float size = Ui.rem(1.25f);
            float iconTop = Ui.rem(0.75f) + Ui.rem(1.25f) + Ui.rem(0.25f) + (Ui.rem(1.4f) - size) / 2;
            rect.set(pad, iconTop, pad + size, iconTop + size);
            FeedsView.drawIcon(c, app, entry.iconId, rect, iconDraw);
            float metaTop = Ui.rem(0.75f);
            float metaLH = Ui.rem(1.25f);
            String time = Format.relativeTime(entry.published, System.currentTimeMillis());
            float tw = meta.measureText(time);
            float right = w - pad;
            float base = Ui.baseline(meta, metaTop, metaLH);
            c.drawText(time, right - tw, base, meta);
            c.drawText(Ui.ellipsize(entry.feedTitle, meta, right - tw - Ui.rem(0.75f) - left), left, base, meta);
            c.save();
            c.translate(left, titleTop);
            titleLayout.draw(c);
            c.restore();
            if (thumb) {
                rect.set(right - Ui.dp(93), thumbTop, right, thumbTop + Ui.dp(62));
                Bitmap b = Images.cached(layoutImage);
                float radius = Ui.dp(4);
                if (b != null) {
                    thumbDraw.draw(c, b, rect, radius);
                } else {
                    fill.setColor(Ui.sel);
                    c.drawRoundRect(rect, radius, radius, fill);
                }
            }
            if (snippetLayout != null) {
                c.save();
                c.translate(left, snipTop);
                snippetLayout.draw(c);
                c.restore();
            }
            c.restore();
        }

        private void drawAction(Canvas c, Swipe st, float x, int w, int h, float cy) {
            float t = THRESHOLD * Ui.dp;
            float a = Math.abs(x);
            float q = Math.min(1, a / t);
            float left = x > 0 ? 0 : w + x;
            float right = x > 0 ? x : w;
            float cx = x > 0 ? Math.min(a, t) / 2 : w - Math.min(a, t) / 2;
            boolean fade = st.removing && st.collapse < 1;
            if (fade) c.saveLayerAlpha(left, 0, right, h, Math.round(st.collapse * 255));
            float r = Ui.dp(16);
            float top = Math.max(Ui.dp(8), cy - t / 2);
            float bottom = Math.min(h - Ui.dp(8), cy + t / 2);
            if (x > 0) rect.set(-r, top, t, bottom);
            else rect.set(w - t, top, w + r, bottom);
            if (q > 0 && rect.height() > 0) {
                float m = Ui.dp(16);
                c.saveLayerAlpha(rect.left - m, rect.top - m, rect.right + m, rect.bottom + m, Math.round(q * 255));
                c.drawRoundRect(rect, r, r, tileFar);
                c.drawRoundRect(rect, r, r, tileNear);
                c.restore();
            }
            float scale = 0.55f + 0.45f * q;
            int s = Ui.dp(24);
            Drawable icon = x > 0 ? openIcon : st.unread ? unreadIcon : readIcon;
            icon.setBounds(0, 0, s, s);
            icon.setTint(Ui.mix(Ui.text2, Ui.text, q));
            c.save();
            c.translate(cx, cy);
            c.scale(scale, scale);
            c.translate(-s / 2f, -s / 2f);
            icon.draw(c);
            c.restore();
            if (fade) c.restore();
        }
    }
}
