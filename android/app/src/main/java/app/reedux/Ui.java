package app.reedux;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.graphics.text.LineBreaker;
import android.text.Layout;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.text.style.LineHeightSpan;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

final class Ui {
    static float dp;
    static float remPx;
    static DisplayMetrics metrics;
    static boolean dark;
    static int bg, surface, text, text2, sel, hover, link, fab, error, scrim;
    static Typeface regular, medium, semibold;
    private static final List<Runnable> themed = new ArrayList<>();

    private Ui() {
    }

    static void init(Context c) {
        metrics = c.getResources().getDisplayMetrics();
        dp = metrics.density;
        remPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 16, metrics);
        Typeface base = Typeface.create("sans-serif", Typeface.NORMAL);
        regular = Typeface.create(base, 400, false);
        medium = Typeface.create(base, 500, false);
        semibold = Typeface.create(base, 600, false);
        themed.clear();
        target = themed;
        setTheme(c.getResources().getConfiguration());
    }

    static boolean setTheme(Configuration cfg) {
        boolean d = (cfg.uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        boolean changed = d != dark || bg == 0;
        dark = d;
        bg = d ? 0xff111111 : 0xffffffff;
        surface = d ? 0xff1b1b1b : 0xffffffff;
        text = d ? 0xffffffff : 0xff111111;
        text2 = 0xff888888;
        sel = d ? 0xff454545 : 0xffececec;
        hover = d ? 0xff2b2b2b : 0xfff5f5f5;
        link = d ? 0xffc5dafc : 0xff204078;
        fab = d ? 0xff2b2b2b : 0xffffffff;
        error = d ? 0xffffb4ab : 0xffba1a1a;
        scrim = d ? 0x99000000 : 0x52000000;
        return changed;
    }

    private static List<Runnable> target = themed;

    static void onTheme(Runnable r) {
        target.add(r);
        r.run();
    }

    static void collect(List<Runnable> list) {
        target = list == null ? themed : list;
    }

    static void retheme() {
        for (Runnable r : new ArrayList<>(themed)) r.run();
    }

    static int dp(float v) {
        return Math.round(v * dp);
    }

    static int rem(float v) {
        return Math.round(v * remPx);
    }

    static float sp(float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, metrics);
    }

    static String css(int color) {
        return String.format("#%06x", color & 0xffffff);
    }

    static int mix(int a, int b, float t) {
        float u = 1 - t;
        return Color.argb(
                Math.round(Color.alpha(a) * u + Color.alpha(b) * t),
                Math.round(Color.red(a) * u + Color.red(b) * t),
                Math.round(Color.green(a) * u + Color.green(b) * t),
                Math.round(Color.blue(a) * u + Color.blue(b) * t));
    }

    static int alpha(int color, float a) {
        return (color & 0xffffff) | (Math.round(a * 255) << 24);
    }

    static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    static float rubber(float overshoot, float range) {
        return overshoot * range * 0.5f / (range * 0.5f + Math.abs(overshoot));
    }

    static TextPaint paint(Typeface face, float sizeSp) {
        TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        p.setTypeface(face);
        p.setTextSize(sp(sizeSp));
        return p;
    }

    static float baseline(Paint p, float top, float lineHeight) {
        Paint.FontMetrics fm = p.getFontMetrics();
        return top + (lineHeight - (fm.descent - fm.ascent)) / 2 - fm.ascent;
    }

    static final class FixedLineHeight implements LineHeightSpan {
        private final int height;

        FixedLineHeight(int height) {
            this.height = height;
        }

        @Override
        public void chooseHeight(CharSequence text, int start, int end, int spanstartv, int lineHeight, Paint.FontMetricsInt fm) {
            int extra = height - (fm.descent - fm.ascent);
            int top = Math.floorDiv(extra, 2);
            fm.ascent -= top;
            fm.descent += extra - top;
            fm.top = fm.ascent;
            fm.bottom = fm.descent;
        }
    }

    static StaticLayout layout(CharSequence text, TextPaint paint, int width, int lineHeight, int maxLines, int[] rightIndents) {
        SpannableString s = new SpannableString(text);
        s.setSpan(new FixedLineHeight(lineHeight), 0, s.length(), Spanned.SPAN_INCLUSIVE_INCLUSIVE);
        StaticLayout.Builder b = StaticLayout.Builder.obtain(s, 0, s.length(), paint, Math.max(1, width))
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setIncludePad(false)
                .setLineSpacing(0, 1)
                .setBreakStrategy(LineBreaker.BREAK_STRATEGY_HIGH_QUALITY)
                .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE);
        if (maxLines > 0) b.setMaxLines(maxLines).setEllipsize(TextUtils.TruncateAt.END);
        if (rightIndents != null) b.setIndents(null, rightIndents);
        return b.build();
    }

    static String ellipsize(String s, TextPaint p, float width) {
        return TextUtils.ellipsize(s, p, Math.max(0, width), TextUtils.TruncateAt.END).toString();
    }

    static final class Rounded {
        private Bitmap bitmap;
        private BitmapShader shader;
        private final Matrix matrix = new Matrix();
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

        void draw(Canvas c, Bitmap b, RectF dst, float radius) {
            if (b != bitmap) {
                bitmap = b;
                shader = new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                paint.setShader(shader);
            }
            float scale = Math.max(dst.width() / b.getWidth(), dst.height() / b.getHeight());
            matrix.setScale(scale, scale);
            matrix.postTranslate(dst.left + (dst.width() - b.getWidth() * scale) / 2, dst.top + (dst.height() - b.getHeight() * scale) / 2);
            shader.setLocalMatrix(matrix);
            c.drawRoundRect(dst, radius, radius, paint);
        }
    }

    static Drawable icon(Context c, int res, int color) {
        Drawable d = c.getDrawable(res).mutate();
        d.setTintList(ColorStateList.valueOf(color));
        return d;
    }

    static Drawable pressable(boolean circle, float radius) {
        return pressable(circle, radius, sel, hover);
    }

    static Drawable pressable(boolean circle, float radius, int ripple, int hoverColor) {
        GradientDrawable hovered = new GradientDrawable();
        hovered.setColor(hoverColor);
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        if (circle) {
            hovered.setShape(GradientDrawable.OVAL);
            mask.setShape(GradientDrawable.OVAL);
        } else {
            hovered.setCornerRadius(radius);
            mask.setCornerRadius(radius);
        }
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_hovered}, hovered);
        states.setExitFadeDuration(150);
        return new RippleDrawable(ColorStateList.valueOf(ripple), states, mask);
    }

    static ImageView iconButton(Context c, int res, String label, View.OnClickListener click) {
        ImageView b = new ImageView(c);
        b.setScaleType(ImageView.ScaleType.CENTER);
        b.setContentDescription(label);
        b.setTooltipText(label);
        b.setClickable(true);
        b.setFocusable(false);
        b.setOnClickListener(click);
        onTheme(() -> {
            b.setImageDrawable(icon(c, res, text));
            b.setBackground(pressable(true, 0));
        });
        return b;
    }

    static TextView label(Context c, Typeface face, float sizeSp, boolean secondary) {
        TextView t = new TextView(c);
        t.setTypeface(face);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        t.setIncludeFontPadding(false);
        t.setGravity(Gravity.CENTER_VERTICAL);
        onTheme(() -> t.setTextColor(secondary ? text2 : text));
        return t;
    }

    static void section(TextView t) {
        t.setAllCaps(true);
        t.setLetterSpacing(0.04f);
    }
}
