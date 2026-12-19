package app.reedux;

import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.style.ReplacementSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class Dialogs {
    private static final String[] CONTROLS = {
            "Articles you interact with stay unread until you mark them as read. To do that, tap [✓] at the bottom of the article preview or [Swipe left] the article in the list of articles. [Swipe right] opens the article URL.",
            "In the multi-column layout, [Swipe left] or [Swipe right] the article preview to navigate to the next or previous article.",
    };
    private static final Pattern CAP = Pattern.compile("\\[(.+?)]");
    private static final String SITE_URL = "https://dopita.app";
    private static final String GITHUB_URL = "https://github.com/moneytoo/reedux";
    private static final String REDDIT_URL = "https://www.reddit.com/r/Reedux";

    private static final String[][] KEYS = {
            {"J|↓", "Next article"},
            {"K|↑", "Previous article"},
            {"M|X", "Mark article as read"},
            {"V", "Open in the browser"},
            {"N", "Next feed"},
            {"P", "Previous feed"},
            {"R", "Reload"},
            {"Space|Page Down", "Scroll article down"},
            {"Shift+Space|Page Up", "Scroll article up"},
    };

    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    private final MainActivity app;
    private Layer current;
    private int insetTop, insetBottom, ime;

    Dialogs(MainActivity app) {
        this.app = app;
        Ui.onTheme(() -> {
            if (current != null) for (Runnable r : current.themed) r.run();
        });
    }

    boolean open() {
        return current != null;
    }

    private final class Layer extends FrameLayout {
        final View scrim;
        final LinearLayout dialog;
        final Bar bar;
        final Gestures.VScroll scroll;
        final List<Runnable> themed = new ArrayList<>();
        boolean full;
        boolean closing;

        Layer() {
            super(app);
            Ui.collect(themed);
            scrim = new View(app);
            scrim.setOnClickListener(v -> app.goBack());
            addView(scrim, new LayoutParams(MATCH, MATCH));
            dialog = new LinearLayout(app);
            dialog.setOrientation(LinearLayout.VERTICAL);
            dialog.setOnClickListener(this::blur);
            dialog.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), full ? 0 : Ui.dp(8));
                }
            });
            dialog.setClipToOutline(true);
            bar = new Bar(app, "Settings");
            bar.lead(Ui.iconButton(app, R.drawable.ic_arrow_back, "Back", v -> app.goBack()));
            dialog.addView(bar);
            scroll = new Gestures.VScroll(app);
            scroll.setFillViewport(false);
            dialog.addView(scroll, new LinearLayout.LayoutParams(MATCH, WRAP));
            addView(dialog, new LayoutParams(MATCH, WRAP));
            Ui.onTheme(() -> {
                scrim.setBackgroundColor(Ui.scrim);
                setStyle();
            });
            settings();
            Ui.collect(null);
        }

        void setStyle() {
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(full ? Ui.bg : Ui.surface);
            dialog.setBackground(bg);
            dialog.setElevation(full ? 0 : Ui.dp(24));
            scrim.setVisibility(full ? GONE : VISIBLE);
            bar.setInset(full ? insetTop : 0);
            int pad = Ui.rem(0.75f);
            scroll.setPadding(pad, 0, pad, Ui.rem(1.5f) + (full ? Math.max(insetBottom, ime) : 0));
            dialog.invalidateOutline();
        }

        void setFull(boolean f) {
            full = f;
            for (Runnable r : themed) r.run();
            requestLayout();
        }

        @Override
        protected void onMeasure(int ws, int hs) {
            int w = MeasureSpec.getSize(ws);
            int h = MeasureSpec.getSize(hs);
            scrim.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
            if (full) {
                dialog.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
            } else {
                int dw = Math.min(Ui.dp(520), w - Ui.dp(32));
                int avail = h - Math.max(insetBottom, ime) - insetTop;
                int dh = Math.min(Ui.dp(720), avail - Ui.dp(64));
                dialog.measure(MeasureSpec.makeMeasureSpec(dw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(Math.max(0, dh), MeasureSpec.AT_MOST));
            }
            setMeasuredDimension(w, h);
        }

        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int w = r - l;
            int h = b - t;
            scrim.layout(0, 0, w, h);
            int dw = dialog.getMeasuredWidth();
            int dh = dialog.getMeasuredHeight();
            if (full) {
                dialog.layout(0, 0, dw, dh);
            } else {
                int top = insetTop;
                int avail = h - Math.max(insetBottom, ime) - top;
                int x = (w - dw) / 2;
                int y = top + (avail - dh) / 2;
                dialog.layout(x, y, x + dw, y + dh);
            }
        }

        private void settings() {
            TextView save = new TextView(app);
            save.setText("Save");
            save.setTypeface(Ui.medium);
            save.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            save.setGravity(Gravity.CENTER);
            save.setPadding(Ui.dp(12), 0, Ui.dp(12), 0);
            save.setClickable(true);
            Ui.onTheme(() -> {
                save.setTextColor(new android.content.res.ColorStateList(new int[][]{{-android.R.attr.state_enabled}, {}}, new int[]{Ui.text2, Ui.text}));
                save.setBackground(Ui.pressable(false, Ui.dp(20)));
            });
            bar.trail(save);
            LinearLayout box = new LinearLayout(app);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setOnClickListener(this::blur);
            box.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);

            LinearLayout miniflux = group(box, "Miniflux", true);
            String[] own = app.isDemo() ? new String[]{"", ""} : app.settings;
            EditText server = field(miniflux, "Server url", own[0], InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
            server.setImeOptions(EditorInfo.IME_ACTION_NEXT);
            EditText key = field(miniflux, "API key", own[1], InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            key.setImeOptions(EditorInfo.IME_ACTION_DONE);
            paint(miniflux);
            TextView error = text(14, Ui.regular, false);
            error.setPadding(Ui.rem(1), Ui.rem(0.5f), Ui.rem(1), 0);
            error.setVisibility(GONE);
            Ui.onTheme(() -> error.setTextColor(Ui.error));
            box.addView(error, new LinearLayout.LayoutParams(MATCH, WRAP));

            LinearLayout controls = group(box, "Controls", false);
            for (String c : CONTROLS) {
                LinearLayout t = tile(controls, LinearLayout.VERTICAL);
                TextView p = text(15, Ui.regular, false);
                p.setLineHeight(Ui.rem(1.75f));
                p.setText(caps(c));
                Ui.onTheme(p::invalidate);
                t.addView(p, new LinearLayout.LayoutParams(MATCH, WRAP));
            }
            paint(controls);

            LinearLayout keys = group(box, "Keyboard shortcuts", false);
            for (String[] k : KEYS) {
                LinearLayout t = tile(keys, LinearLayout.HORIZONTAL);
                t.setGravity(Gravity.CENTER_VERTICAL);
                TextView what = text(15, Ui.regular, false);
                what.setText(k[1]);
                t.addView(what, new LinearLayout.LayoutParams(0, WRAP, 1));
                String[] parts = k[0].split("\\|");
                for (int i = 0; i < parts.length; i++) {
                    if (i > 0) {
                        TextView or = text(14, Ui.regular, true);
                        or.setText("or");
                        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(WRAP, WRAP);
                        olp.leftMargin = Ui.dp(6);
                        t.addView(or, olp);
                    }
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(WRAP, WRAP);
                    lp.leftMargin = Ui.dp(i > 0 ? 6 : 4);
                    t.addView(kbd(parts[i]), lp);
                }
            }
            paint(keys);
            signature(box);
            scroll.addView(box);

            Runnable submit = () -> {
                if (!save.isEnabled()) return;
                save.setEnabled(false);
                error.setText("");
                error.setVisibility(GONE);
                app.saveSettings(server.getText().toString(), key.getText().toString(), message -> {
                    save.setEnabled(true);
                    if (message == null) return;
                    error.setText(message);
                    error.setVisibility(VISIBLE);
                });
            };
            save.setOnClickListener(v -> submit.run());
            key.setOnEditorActionListener((v, action, ev) -> {
                if (action == EditorInfo.IME_ACTION_DONE || ev != null && ev.getKeyCode() == KeyEvent.KEYCODE_ENTER) {
                    submit.run();
                    return true;
                }
                return false;
            });
        }

        private void signature(LinearLayout box) {
            LinearLayout sign = new LinearLayout(app);
            sign.setOrientation(LinearLayout.VERTICAL);
            sign.setGravity(Gravity.CENTER_HORIZONTAL);
            sign.setPadding(0, Ui.rem(1), 0, 0);
            int line = Ui.rem(1.25f), pad = Ui.dp(4);
            LinearLayout social = new LinearLayout(app);
            social.addView(Ui.iconButton(app, R.drawable.ic_github, "GitHub", v -> app.openUrl(GITHUB_URL)), new LinearLayout.LayoutParams(Ui.dp(48), Ui.dp(48)));
            social.addView(Ui.iconButton(app, R.drawable.ic_reddit, "Reddit", v -> app.openUrl(REDDIT_URL)), new LinearLayout.LayoutParams(Ui.dp(48), Ui.dp(48)));
            sign.addView(social, new LinearLayout.LayoutParams(WRAP, WRAP));
            LinearLayout row = new LinearLayout(app);
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView date = text(14, Ui.regular, false);
            date.setText(BuildConfig.BUILD_DATE);
            date.setPadding(pad, 0, pad, 0);
            row.addView(date);
            row.addView(dot());
            row.addView(link("m@rcel.cz", "mailto:m@rcel.cz", pad), new LinearLayout.LayoutParams(WRAP, line + 2 * pad));
            row.addView(dot());
            row.addView(link("dopita.app", SITE_URL, pad), new LinearLayout.LayoutParams(WRAP, line + 2 * pad));
            sign.addView(row, new LinearLayout.LayoutParams(WRAP, WRAP));
            box.addView(sign, new LinearLayout.LayoutParams(MATCH, WRAP));
        }

        private TextView dot() {
            TextView t = text(14, Ui.regular, false);
            t.setText("•");
            return t;
        }

        private TextView link(String label, String url, int pad) {
            TextView t = text(14, Ui.regular, false);
            t.setText(label);
            t.setPadding(pad, pad, pad, pad);
            t.setOnClickListener(v -> app.openUrl(url));
            Ui.onTheme(() -> t.setBackground(Ui.pressable(false, Ui.dp(4))));
            return t;
        }

        private LinearLayout group(LinearLayout box, String title, boolean first) {
            TextView t = text(14, Ui.medium, true);
            t.setText(title);
            t.setPadding(Ui.rem(1), first ? Ui.rem(0.5f) : Ui.rem(1.5f), Ui.rem(1), Ui.rem(0.5f));
            box.addView(t, new LinearLayout.LayoutParams(MATCH, WRAP));
            LinearLayout g = new LinearLayout(app);
            g.setOrientation(LinearLayout.VERTICAL);
            box.addView(g, new LinearLayout.LayoutParams(MATCH, WRAP));
            return g;
        }

        private LinearLayout tile(LinearLayout group, int orientation) {
            LinearLayout t = new LinearLayout(app);
            t.setOrientation(orientation);
            t.setPadding(Ui.rem(1), Ui.rem(0.75f), Ui.rem(1), Ui.rem(0.75f));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, WRAP);
            if (group.getChildCount() > 0) lp.topMargin = Ui.dp(2);
            group.addView(t, lp);
            return t;
        }

        private void paint(LinearLayout group) {
            Ui.onTheme(() -> repaint(group));
        }

        private void repaint(LinearLayout group) {
            int n = group.getChildCount();
            float big = Ui.rem(1.25f);
            float small = Ui.dp(4);
            for (int i = 0; i < n; i++) {
                View c = group.getChildAt(i);
                float t = i == 0 ? big : small;
                float b = i == n - 1 ? big : small;
                GradientDrawable bg = new GradientDrawable();
                bg.setCornerRadii(new float[]{t, t, t, t, b, b, b, b});
                bg.setColor(c.hasFocus() ? Ui.sel : Ui.hover);
                c.setBackground(bg);
            }
        }

        private TextView text(float sizeSp, android.graphics.Typeface face, boolean secondary) {
            TextView t = Ui.label(app, face, sizeSp, secondary);
            t.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            t.setLineHeight(sizeSp >= 15 ? Ui.rem(1.5f) : Ui.rem(1.25f));
            return t;
        }

        private void blur(View v) {
            View f = findFocus();
            if (!(f instanceof EditText)) return;
            app.getSystemService(InputMethodManager.class).hideSoftInputFromWindow(f.getWindowToken(), 0);
            f.clearFocus();
        }

        private EditText field(LinearLayout group, String label, String value, int type) {
            LinearLayout t = tile(group, LinearLayout.VERTICAL);
            t.setPadding(Ui.rem(1), Ui.rem(0.625f), Ui.rem(1), Ui.rem(0.625f));
            TextView l = text(14, Ui.regular, true);
            l.setText(label);
            t.addView(l);
            EditText e = new EditText(app);
            e.setSingleLine(true);
            e.setInputType(type);
            e.setText(value);
            e.setTypeface(Ui.regular);
            e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            e.setPadding(0, 0, 0, 0);
            e.setBackground(null);
            e.setGravity(Gravity.CENTER_VERTICAL);
            e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
            Ui.onTheme(() -> {
                e.setTextColor(Ui.text);
                GradientDrawable cursor = new GradientDrawable();
                cursor.setColor(Ui.text);
                cursor.setSize(Ui.dp(2), 0);
                e.setTextCursorDrawable(cursor);
            });
            float down = Ui.rem(0.75f), grow = 15f / 14;
            boolean empty = value.isEmpty();
            l.setPivotX(0);
            l.setPivotY(0);
            l.setTranslationY(empty ? down : 0);
            l.setScaleX(empty ? grow : 1);
            l.setScaleY(empty ? grow : 1);
            e.setOnFocusChangeListener((v, focused) -> {
                boolean up = focused || e.length() > 0;
                l.animate().translationY(up ? 0 : down).scaleX(up ? 1 : grow).scaleY(up ? 1 : grow).setDuration(150);
                repaint(group);
            });
            t.addView(e, new LinearLayout.LayoutParams(MATCH, Ui.rem(1.5f)));
            t.setOnClickListener(v -> {
                e.requestFocus();
                e.setSelection(e.length());
                app.getSystemService(InputMethodManager.class).showSoftInput(e, 0);
            });
            return e;
        }

        private CharSequence caps(String text) {
            SpannableStringBuilder s = new SpannableStringBuilder();
            Matcher m = CAP.matcher(text);
            int from = 0;
            while (m.find()) {
                s.append(text, from, m.start());
                int start = s.length();
                s.append(m.group(1));
                s.setSpan(new Cap(m.group(1)), start, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                from = m.end();
            }
            return s.append(text, from, text.length());
        }

        private final class Cap extends ReplacementSpan {
            private final String label;
            private final Drawable icon;
            private final TextPaint paint = Ui.paint(Ui.medium, 13);
            private final RectF rect = new RectF();

            Cap(String label) {
                this.label = label;
                icon = "✓".equals(label) ? app.getDrawable(R.drawable.ic_check).mutate() : null;
            }

            private float content() {
                return icon != null ? Ui.sp(18) : paint.measureText(label);
            }

            @Override
            public int getSize(Paint p, CharSequence text, int start, int end, Paint.FontMetricsInt fm) {
                return Math.round(Math.max(Ui.sp(13) * 1.75f, content() + 2 * Ui.dp(6)));
            }

            @Override
            public void draw(Canvas c, CharSequence text, int start, int end, float x, int top, int y, int bottom, Paint p) {
                float w = getSize(p, text, start, end, null);
                float h = paint.getFontSpacing() + 2 * Ui.dp(2);
                float cy = y + (p.ascent() + p.descent()) / 2;
                float stroke = Math.max(1, Ui.dp(0.5f));
                rect.set(x + stroke / 2, cy - h / 2, x + w - stroke / 2, cy + h / 2);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(full ? Ui.bg : Ui.surface);
                c.drawRoundRect(rect, Ui.dp(4), Ui.dp(4), paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(stroke);
                paint.setColor(Ui.sel);
                c.drawRoundRect(rect, Ui.dp(4), Ui.dp(4), paint);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(Ui.text);
                float cx = x + w / 2;
                if (icon != null) {
                    int s = Math.round(content());
                    icon.setTint(Ui.text);
                    icon.setBounds(Math.round(cx - s / 2f), Math.round(cy - s / 2f), Math.round(cx + s / 2f), Math.round(cy + s / 2f));
                    icon.draw(c);
                } else {
                    c.drawText(label, cx - paint.measureText(label) / 2, cy - (paint.ascent() + paint.descent()) / 2, paint);
                }
            }
        }

        private TextView kbd(String key) {
            TextView t = Ui.label(app, Ui.medium, 13, false);
            t.setText(key);
            t.setGravity(Gravity.CENTER);
            t.setMinWidth(Math.round(Ui.sp(13) * 1.75f));
            t.setPadding(Ui.dp(6), Ui.dp(2), Ui.dp(6), Ui.dp(2));
            Ui.onTheme(() -> {
                GradientDrawable bg = new GradientDrawable();
                bg.setCornerRadius(Ui.dp(4));
                bg.setColor(full ? Ui.bg : Ui.surface);
                bg.setStroke(Math.max(1, Ui.dp(0.5f)), Ui.sel);
                t.setBackground(bg);
            });
            return t;
        }
    }

    void show() {
        if (current != null) close(true);
        Layer layer = new Layer();
        layer.setFull(app.columns.n == 1);
        current = layer;
        app.root.addView(layer, app.root.indexOfChild(app.statusScrim));
        layer.scroll.requestFocus();
        animate(layer, true, null);
        app.syncBack();
    }

    private void animate(Layer layer, boolean opening, Runnable done) {
        View d = layer.dialog;
        long ms = layer.full ? 300 : 200;
        d.animate().cancel();
        layer.scrim.animate().cancel();
        if (layer.full) {
            float w = layer.getWidth() == 0 ? app.root.getWidth() : layer.getWidth();
            if (opening) {
                d.setTranslationX(w);
                d.setScaleX(1);
                d.setScaleY(1);
            }
            d.animate().translationX(opening ? 0 : w).scaleX(1).scaleY(1).alpha(1).setDuration(ms)
                    .setInterpolator(Tween.EMPHASIZED).withEndAction(done).start();
        } else {
            if (opening) {
                d.setAlpha(0);
                d.setScaleX(0.94f);
                d.setScaleY(0.94f);
                layer.scrim.setAlpha(0);
            }
            d.animate().alpha(opening ? 1 : 0).scaleX(opening ? 1 : 0.94f).scaleY(opening ? 1 : 0.94f).translationX(0)
                    .setDuration(ms).setInterpolator(Tween.EMPHASIZED).withEndAction(done).start();
            layer.scrim.animate().alpha(opening ? 1 : 0).setDuration(ms).setInterpolator(Tween.EMPHASIZED).start();
        }
    }

    void close(boolean instant) {
        Layer layer = current;
        if (layer == null) return;
        current = null;
        View focus = layer.findFocus();
        if (focus != null) {
            InputMethodManager imm = app.getSystemService(InputMethodManager.class);
            imm.hideSoftInputFromWindow(focus.getWindowToken(), 0);
        }
        layer.closing = true;
        if (instant) {
            app.root.removeView(layer);
            return;
        }
        layer.setEnabled(false);
        animate(layer, false, () -> app.root.removeView(layer));
    }

    void backProgress(float p) {
        Layer layer = current;
        if (layer == null) return;
        View d = layer.dialog;
        float s = 1 - 0.1f * p;
        d.setScaleX(s);
        d.setScaleY(s);
        if (layer.full) d.setTranslationX(p * Ui.dp(24));
    }

    void backCancel() {
        Layer layer = current;
        if (layer == null) return;
        layer.dialog.animate().scaleX(1).scaleY(1).translationX(0).setDuration(200).setInterpolator(Tween.EMPHASIZED).start();
    }

    void relayout() {
        if (current != null) current.setFull(app.columns.n == 1);
    }

    void setInsets(int top, int bottom, int ime) {
        insetTop = top;
        insetBottom = bottom;
        this.ime = ime;
        if (current != null) {
            current.setStyle();
            current.requestLayout();
        }
    }
}
