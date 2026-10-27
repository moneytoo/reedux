package app.reedux;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Insets;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.net.http.HttpResponseCache;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.animation.PathInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.window.BackEvent;
import android.window.OnBackAnimationCallback;
import android.window.OnBackInvokedDispatcher;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

public final class MainActivity extends Activity {
    private static final String DEMO_SERVER = "https://miniflux.reedux.app";
    private static final String DEMO_KEY = "android";
    private static final long REFRESH_AFTER = 10 * 60 * 1000;
    private static final String LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK";
    private static final int REQUEST_LOCAL_NETWORK = 1;
    private static final float STATUS_FADE_SCALE = 1.2f;
    private static final float STATUS_FADE_ALPHA = 0.75f;

    String[] settings;
    String dir;
    static final String[] MODES = {"unread", "all", "read"};
    String mode = "unread";
    Selection selection = Selection.EVERYTHING;
    int focus = 1;
    Entry current;
    EntryList list;
    Api api;
    Store store;
    final Set<String> skipped = new HashSet<>();

    Gestures.Root root;
    Columns columns;
    FeedsView feeds;
    EntriesView entries;
    ArticleView article;
    Dialogs dialogs;
    View statusScrim;
    private TextView snack;
    private View custom;
    private boolean cardClosed;
    private SharedPreferences prefs;
    private List<Runnable> refreshing;
    private boolean backRegistered;
    private boolean iconsQueued;
    private boolean askedLocalNetwork;
    private int insetBottom;
    private long refreshed;
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            entries.updateTimes();
            root.postDelayed(this, 60000);
        }
    };

    private final OnBackAnimationCallback back = new OnBackAnimationCallback() {
        @Override
        public void onBackStarted(BackEvent e) {
            if (custom == null && !dialogs.open()) columns.backStart();
        }

        @Override
        public void onBackProgressed(BackEvent e) {
            if (custom != null) return;
            if (dialogs.open()) dialogs.backProgress(e.getProgress());
            else columns.backProgress(e.getProgress());
        }

        @Override
        public void onBackCancelled() {
            if (custom != null) return;
            if (dialogs.open()) {
                dialogs.backCancel();
            } else {
                columns.backDone();
                columns.goTo(columns.pos, 0);
            }
        }

        @Override
        public void onBackInvoked() {
            columns.backDone();
            goBack();
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Ui.init(this);
        Format.init(this);
        try {
            HttpResponseCache.install(new File(getCacheDir(), "http"), 64L << 20);
        } catch (Exception ignored) {
        }
        prefs = getSharedPreferences("reedux", MODE_PRIVATE);
        settings = new String[]{prefs.getString("server", DEMO_SERVER), prefs.getString("key", DEMO_KEY)};
        dir = prefs.getString("sort", "desc");
        updateLocalNetwork();
        Api.onLocalNetworkBlocked = this::askLocalNetwork;
        connect();

        root = new Gestures.Root(this);
        feeds = new FeedsView(this);
        entries = new EntriesView(this);
        article = new ArticleView(this);
        columns = new Columns(this, feeds, entries, article);
        root.addView(columns, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        statusScrim = new View(this);
        root.addView(statusScrim, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, Gravity.TOP));
        dialogs = new Dialogs(this);
        getWindow().setDecorFitsSystemWindows(false);
        setContentView(root);
        Ui.onTheme(this::themeWindow);

        root.setOnApplyWindowInsetsListener((v, insets) -> {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            Insets ime = insets.getInsets(WindowInsets.Type.ime());
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) columns.getLayoutParams();
            if (lp.leftMargin != bars.left || lp.rightMargin != bars.right) {
                lp.leftMargin = bars.left;
                lp.rightMargin = bars.right;
                columns.setLayoutParams(lp);
            }
            ViewGroup.LayoutParams sp = statusScrim.getLayoutParams();
            int fade = Math.round(bars.top * STATUS_FADE_SCALE);
            if (sp.height != fade) {
                sp.height = fade;
                statusScrim.setLayoutParams(sp);
            }
            insetBottom = bars.bottom;
            feeds.setInsets(bars.top, bars.bottom);
            entries.setInsets(bars.top, bars.bottom);
            article.setInsets(bars.top, bars.bottom);
            dialogs.setInsets(bars.top, bars.bottom, ime.bottom);
            return WindowInsets.CONSUMED;
        });

        store.onIcon = this::iconsChanged;
        refreshed = SystemClock.elapsedRealtime();
        openList(Selection.EVERYTHING, false);
        loadMeta(null);
        root.postDelayed(tick, 60000);
    }

    private void themeWindow() {
        getWindow().setBackgroundDrawable(new ColorDrawable(Ui.bg));
        root.setBackgroundColor(Ui.bg);
        statusScrim.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, statusFade(Ui.bg)));
        WindowInsetsController c = getWindow().getInsetsController();
        if (c != null) {
            int light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            c.setSystemBarsAppearance(Ui.dark ? 0 : light, light);
        }
        getWindow().setNavigationBarContrastEnforced(false);
    }

    private static int[] statusFade(int color) {
        PathInterpolator easeOut = new PathInterpolator(0f, 0f, 0.58f, 1f);
        int[] c = new int[33];
        for (int i = 0; i < c.length; i++) {
            c[i] = Ui.alpha(color, STATUS_FADE_ALPHA * (1 - easeOut.getInterpolation(i / (float) (c.length - 1))));
        }
        return c;
    }

    @Override
    public void onConfigurationChanged(Configuration cfg) {
        super.onConfigurationChanged(cfg);
        if (Ui.setTheme(cfg)) {
            getTheme().rebase();
            Ui.retheme();
            article.rerender();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateLocalNetwork();
        if (refreshed == 0 || SystemClock.elapsedRealtime() - refreshed > REFRESH_AFTER) refresh(null);
    }

    private void updateLocalNetwork() {
        Api.localNetwork = Build.VERSION.SDK_INT < 37 || checkSelfPermission(LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED;
    }

    private void askLocalNetwork() {
        if (askedLocalNetwork || Api.localNetwork) return;
        askedLocalNetwork = true;
        requestPermissions(new String[]{LOCAL_NETWORK}, REQUEST_LOCAL_NETWORK);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code != REQUEST_LOCAL_NETWORK) return;
        updateLocalNetwork();
        if (Api.localNetwork) refresh(null);
    }

    @Override
    protected void onDestroy() {
        root.removeCallbacks(tick);
        super.onDestroy();
    }

    private void connect() {
        api = new Api(settings[0], settings[1]);
        store = new Store(this, api.server);
        store.onIcon = this::iconsChanged;
    }

    private void iconsChanged() {
        if (iconsQueued) return;
        iconsQueued = true;
        root.postOnAnimation(() -> {
            iconsQueued = false;
            feeds.invalidateRows();
            entries.invalidateRows();
        });
    }

    boolean multi() {
        return columns.n > 1;
    }

    static String modeTitle(String mode) {
        return switch (mode) {
            case "unread" -> "All unread";
            case "read" -> "All read";
            default -> "All articles";
        };
    }

    String listTitle() {
        Selection sel = selection;
        if (sel.type == Selection.ALL) return modeTitle(mode);
        if (sel.type == Selection.CATEGORY) {
            for (Category c : store.categories) if (c.id == sel.id) return c.title;
            return "";
        }
        Feed f = store.feedById.get(sel.id);
        return f == null ? "" : f.title;
    }

    int listCount() {
        Selection sel = selection;
        if (sel.type == Selection.ALL) return store.total(mode);
        if (sel.type == Selection.FEED) return store.count(sel.id, mode);
        int n = 0;
        for (Feed f : store.feeds) if (f.categoryId == sel.id) n += store.count(f.id, mode);
        return n;
    }

    private EntryList newList(Selection sel) {
        return new EntryList(api, sel, mode, dir);
    }

    void openList(Selection sel, boolean keepCurrent) {
        if (!keepCurrent && multi() && current != null) select(null);
        selection = sel;
        list = newList(sel);
        list.autoSelect = !keepCurrent;
        feeds.updateSelection(true);
        entries.setList(list);
        loadMore();
    }

    private boolean skipEmpty() {
        EntryList l = list;
        if (!l.entries.isEmpty() || l.hasMore || l.loading || l.error != null) return false;
        if (selection.type == Selection.ALL) {
            if (multi() && article.entry() != null) select(null);
            return false;
        }
        skipped.add(selection.key());
        openList(feeds.nextAvailable(selection, skipped), false);
        return true;
    }

    void loadMore() {
        EntryList l = list;
        if (!l.hasMore || l.loading) return;
        l.loadMore((added, error) -> {
            if (l != list) return;
            if (error != null) {
                entries.renderFooter();
                return;
            }
            entries.updateTitle();
            entries.append(added);
            if (!l.entries.isEmpty()) skipped.clear();
            else if (skipEmpty()) return;
            if (l.autoSelect) {
                l.autoSelect = false;
                autoSelect();
            } else if (multi() && current == null && !l.entries.isEmpty()) {
                select(l.entries.get(0));
            }
            entries.renderFooter();
            entries.checkLoadMore();
        });
        entries.renderFooter();
    }

    private void autoSelect() {
        Entry first = list.entries.isEmpty() ? null : list.entries.get(0);
        if (multi() || focus == 2) {
            select(first);
            if (first == null && focus == 2) navigate(1, 0);
        } else {
            select(null);
        }
    }

    void select(Entry e) {
        setCurrent(e);
        article.show(e);
        syncFocus();
    }

    void setCurrent(Entry e) {
        current = e;
        entries.updateSelection(e);
        if (e != null && list.index(e) >= list.entries.size() - 3) loadMore();
    }

    void openEntry(Entry e) {
        if (current == null || current.id != e.id) select(e);
        navigate(2, 0);
    }

    void selectRow(Selection sel) {
        skipped.clear();
        if (!sel.same(selection)) openList(sel, false);
        navigate(columns.n == 2 ? 0 : 1, 0);
    }

    void navigate(int f, float velocity) {
        focus = f;
        boolean wasVisible = columns.isVisible(1);
        columns.goTo(columns.posFor(f), velocity);
        if (!wasVisible && columns.isVisible(1)) entries.revealSelection();
        syncFocus();
        syncBack();
    }

    void setPos(int pos, float velocity) {
        int n = columns.n;
        int f = n == 1 ? pos : pos == 0 ? 0 : focus == 0 ? 1 : focus;
        navigate(f, velocity);
    }

    boolean canShowPos(int pos) {
        return !(columns.n == 1 && pos == 2 && current == null);
    }

    boolean canGoBack() {
        return custom != null || dialogs.open() || columns.pos > 0;
    }

    void goBack() {
        if (article.hideCustom()) {
            syncBack();
            return;
        }
        if (dialogs.open()) {
            dialogs.close(false);
            syncFocus();
        } else if (columns.pos > 0) {
            setPos(columns.pos - 1, 0);
        }
        syncBack();
    }

    void syncBack() {
        boolean want = canGoBack();
        if (want == backRegistered) return;
        backRegistered = want;
        OnBackInvokedDispatcher d = getOnBackInvokedDispatcher();
        if (want) d.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, back);
        else d.unregisterOnBackInvokedCallback(back);
    }

    void onLayout(boolean changed) {
        if (changed) {
            if (multi() && current == null && list != null && !list.entries.isEmpty()) select(list.entries.get(0));
            else if (list != null) skipEmpty();
            dialogs.relayout();
        }
        syncBack();
    }

    void onColumnsSettled() {
        if (current == null && article.entry() != null && !columns.isVisible(2)) article.show(null);
        syncBack();
    }

    void setMode(String m) {
        if (m.equals(mode)) return;
        mode = m;
        feeds.render();
        openList(selection, true);
        article.updateFab();
    }

    void toggleSort() {
        dir = "desc".equals(dir) ? "asc" : "desc";
        prefs.edit().putString("sort", dir).apply();
        entries.setSort(dir);
        openList(selection, true);
    }

    private void loadMeta(Runnable done) {
        Store s = store;
        s.load(api, (v, e) -> {
            if (s == store) {
                if (e != null) {
                    refreshed = 0;
                    snackbar(Api.errorText(e));
                } else {
                    refreshed = SystemClock.elapsedRealtime();
                    feeds.render();
                    entries.updateTitle();
                }
            }
            if (done != null) done.run();
        });
    }

    void refresh(Runnable done) {
        if (refreshing != null) {
            refreshing.add(done);
            return;
        }
        List<Runnable> waiters = new ArrayList<>();
        waiters.add(done);
        refreshing = waiters;
        int[] left = {2};
        Runnable one = () -> {
            if (--left[0] > 0) return;
            if (refreshing == waiters) refreshing = null;
            for (Runnable r : waiters) if (r != null) r.run();
        };
        loadMeta(one);
        reloadList(one);
    }

    private void reloadList(Runnable done) {
        Selection sel = selection;
        EntryList l = newList(sel);
        l.loadMore((added, e) -> {
            if (e != null) {
                snackbar(Api.errorText(e));
            } else if (selection == sel && list.mode.equals(l.mode) && list.dir.equals(l.dir) && l.api == api) {
                list = l;
                entries.setList(l, true);
                int at = l.index(current);
                if (at >= 0) {
                    current = l.entries.get(at);
                    article.refreshEntry(current);
                }
                if (!skipEmpty()) {
                    if (multi() && current == null) select(l.entries.isEmpty() ? null : l.entries.get(0));
                    entries.checkLoadMore();
                }
            }
            done.run();
        });
    }

    void markRead(Entry e, boolean slide) {
        setStatus(e, true, slide);
    }

    void markUnread(Entry e, boolean slide) {
        if (!"unread".equals(mode)) setStatus(e, false, slide);
    }

    private void setStatus(Entry e, boolean read, boolean slide) {
        int at = list.index(e);
        if (at >= 0) e = list.entries.get(at);
        if (e == null || e.unread() != read) return;
        boolean removing = read ? "unread".equals(mode) : "read".equals(mode);
        boolean isCurrent = current != null && current.id == e.id;
        Entry next = removing && isCurrent ? list.successor(e) : null;
        List<Entry> one = new ArrayList<>();
        one.add(e);
        if (read) store.markRead(api, one);
        else store.markUnread(api, one);
        feeds.render();
        if (removing) {
            list.remove(e);
            entries.remove(e, slide);
            if (isCurrent) advanceTo(next);
        }
        entries.updateTitle();
        if (isCurrent && (removing || read) && columns.n == 1 && focus == 2) navigate(1, 0);
        article.updateEntry(e);
        entries.renderFooter();
        skipEmpty();
    }

    void toggleRead(Entry e) {
        if (e != null && e.unread()) markRead(e, false);
        else markUnread(e, false);
    }

    private void advanceTo(Entry next) {
        if (multi()) select(next);
        else setCurrent(null);
    }

    void markAllRead() {
        EntryList l = list;
        List<Entry> unread = new ArrayList<>();
        for (Entry e : l.entries) if (e.unread()) unread.add(e);
        if (unread.isEmpty()) return;
        boolean hadCurrent = false;
        for (Entry e : unread) if (current != null && e.id == current.id) hadCurrent = true;
        store.markRead(api, unread);
        feeds.render();
        entries.updateTitle();
        if ("unread".equals(mode)) {
            l.entries.clear();
            entries.removeAll();
            if (hadCurrent) {
                select(null);
                if (columns.n == 1 && focus == 2) navigate(1, 0);
            }
        } else if (current != null) {
            article.updateEntry(current);
        }
        entries.renderFooter();
        skipEmpty();
    }

    private void step(int d) {
        EntryList l = list;
        if (current == null || l.index(current) < 0) {
            if (!l.entries.isEmpty()) select(l.entries.get(d > 0 ? 0 : l.entries.size() - 1));
            return;
        }
        Entry next = l.neighbor(current, d);
        if (next == null) {
            if (d > 0 && l.hasMore) loadMore();
            return;
        }
        select(next);
    }

    private void stepFeed(int d) {
        List<Selection> rows = feeds.rows();
        int i = -1;
        for (int k = 0; k < rows.size(); k++) if (rows.get(k).same(selection)) i = k;
        int j = i + d;
        if (j < 0 || j >= rows.size()) return;
        skipped.clear();
        openList(rows.get(j), false);
    }

    void syncFocus() {
        if (dialogs == null || dialogs.open() || getCurrentFocus() instanceof EditText) return;
        View el = columns.isVisible(2) ? article.focusTarget() : entries.list;
        if (el != null && !el.hasFocus()) el.requestFocus();
    }

    boolean isDemo() {
        return DEMO_SERVER.equals(Api.normalizeServer(settings[0])) && DEMO_KEY.equals(settings[1]);
    }

    boolean showCard() {
        return !cardClosed && isDemo();
    }

    void closeCard() {
        cardClosed = true;
        entries.closeCard();
    }

    void saveSettings(String server, String key, Consumer<String> result) {
        String s = Api.normalizeServer(server);
        String k = key.trim();
        if (s.isEmpty()) {
            result.accept("Enter the server address");
            return;
        }
        if (k.isEmpty()) {
            result.accept("Enter the API key");
            return;
        }
        Api test = new Api(s, k);
        test.me((v, e) -> {
            if (e != null) {
                result.accept(Api.errorText(e));
                return;
            }
            settings = new String[]{s, k};
            prefs.edit().putString("server", s).putString("key", k).apply();
            connect();
            mode = "unread";
            feeds.all.reset();
            select(null);
            feeds.render();
            openList(Selection.EVERYTHING, false);
            loadMeta(null);
            result.accept(null);
            goBack();
        });
    }

    void openUrl(String url) {
        if (url == null || url.isEmpty()) return;
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            Bundle session = new Bundle();
            session.putBinder("android.support.customtabs.extra.SESSION", null);
            i.putExtras(session);
            i.putExtra("androidx.browser.customtabs.extra.COLOR_SCHEME", Ui.dark ? 2 : 1);
            i.putExtra("android.support.customtabs.extra.TOOLBAR_COLOR", Ui.bg);
            i.putExtra("androidx.browser.customtabs.extra.NAVIGATION_BAR_COLOR", Ui.bg);
            i.putExtra("android.support.customtabs.extra.TITLE_VISIBILITY", 1);
            startActivity(i);
        } catch (ActivityNotFoundException e) {
            snackbar("No app can open this link");
        }
    }

    void showCustom(View v) {
        custom = v;
        v.setBackgroundColor(0xff000000);
        root.addView(v, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        WindowInsetsController c = getWindow().getInsetsController();
        if (c != null) {
            c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            c.hide(WindowInsets.Type.systemBars());
        }
        syncBack();
    }

    void hideCustom(View v) {
        root.removeView(v);
        if (custom == v) custom = null;
        WindowInsetsController c = getWindow().getInsetsController();
        if (c != null) c.show(WindowInsets.Type.systemBars());
        syncBack();
    }

    void snackbar(String text) {
        if (snack == null) {
            snack = new TextView(this);
            snack.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            snack.setTypeface(Ui.regular);
            snack.setPadding(Ui.rem(1), Ui.rem(0.75f), Ui.rem(1), Ui.rem(0.75f));
            snack.setAlpha(0);
            root.addView(snack, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
        }
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(Ui.dp(4));
        bg.setColor(Ui.text);
        snack.setBackground(bg);
        snack.setTextColor(Ui.bg);
        snack.setText(text);
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) snack.getLayoutParams();
        lp.bottomMargin = Ui.rem(1) + insetBottom;
        lp.leftMargin = lp.rightMargin = Ui.dp(16);
        snack.setLayoutParams(lp);
        snack.bringToFront();
        snack.animate().cancel();
        snack.setTranslationY(snack.getAlpha() > 0 ? 0 : Ui.dp(8));
        snack.animate().alpha(1).translationY(0).setDuration(200).start();
        snack.removeCallbacks(hideSnack);
        snack.postDelayed(hideSnack, 3500);
    }

    private final Runnable hideSnack = () -> snack.animate().alpha(0).translationY(Ui.dp(8)).setDuration(200).start();

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getAction() != KeyEvent.ACTION_DOWN || e.isCtrlPressed() || e.isAltPressed() || e.isMetaPressed()) {
            return super.dispatchKeyEvent(e);
        }
        int code = e.getKeyCode();
        if (getCurrentFocus() instanceof EditText || dialogs.open() || custom != null) {
            if (code == KeyEvent.KEYCODE_ESCAPE) {
                goBack();
                return true;
            }
            return super.dispatchKeyEvent(e);
        }
        switch (code) {
            case KeyEvent.KEYCODE_J, KeyEvent.KEYCODE_DPAD_DOWN -> step(1);
            case KeyEvent.KEYCODE_K, KeyEvent.KEYCODE_DPAD_UP -> step(-1);
            case KeyEvent.KEYCODE_M, KeyEvent.KEYCODE_X -> toggleRead(current);
            case KeyEvent.KEYCODE_V -> {
                if (current != null) openUrl(current.url);
            }
            case KeyEvent.KEYCODE_N -> stepFeed(1);
            case KeyEvent.KEYCODE_P -> stepFeed(-1);
            case KeyEvent.KEYCODE_R -> refresh(null);
            case KeyEvent.KEYCODE_ESCAPE -> goBack();
            case KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_PAGE_UP -> {
                syncFocus();
                return super.dispatchKeyEvent(e);
            }
            default -> {
                return super.dispatchKeyEvent(e);
            }
        }
        return true;
    }
}
