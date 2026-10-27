package app.reedux;

import android.content.Context;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

final class Bar extends LinearLayout {
    final TextView title;
    private final TextView subtitle;
    private final Heading heading;
    private View leading;
    private float lead = 1;
    private float sub = -1;
    private int top;

    Bar(Context c, String text) {
        super(c);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        title = Ui.label(c, Ui.semibold, 20, false);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setText(text);
        subtitle = Ui.label(c, Ui.regular, 14, true);
        subtitle.setSingleLine(true);
        subtitle.setEllipsize(TextUtils.TruncateAt.END);
        heading = new Heading(c);
        addView(heading, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        setSubtitleReveal(0);
        updateMargins();
        setInset(0);
    }

    void setSubtitle(String text) {
        subtitle.setText(text);
        placeHeading();
    }

    void setSubtitleReveal(float k) {
        if (k == sub) return;
        sub = k;
        subtitle.setAlpha(k);
        placeHeading();
    }

    private void placeHeading() {
        float k = subtitle.length() == 0 ? 0 : sub;
        heading.setTranslationY(Ui.rem(1.25f) / 2f * (1 - k));
    }

    View lead(View v) {
        leading = v;
        addView(v, 0, new LayoutParams(Ui.dp(48), Ui.dp(48)));
        lead = 1;
        updateMargins();
        return v;
    }

    View trail(View v) {
        addView(v, new LayoutParams(v instanceof TextView ? LayoutParams.WRAP_CONTENT : Ui.dp(48), Ui.dp(v instanceof TextView ? 40 : 48)));
        return v;
    }

    void setLeadingVisible(boolean visible) {
        setLeadReveal(visible ? 1 : 0);
    }

    void setLeadReveal(float k) {
        if (leading == null || k == lead) return;
        boolean layout = (k == 0) != (lead == 0);
        lead = k;
        float scale = 0.6f + 0.4f * k;
        leading.setAlpha(k);
        leading.setScaleX(scale);
        leading.setScaleY(scale);
        leading.setVisibility(k == 0 ? INVISIBLE : VISIBLE);
        heading.setTranslationX(k == 0 ? 0 : -Ui.dp(40) * (1 - k));
        if (layout) updateMargins();
    }

    private void updateMargins() {
        LayoutParams lp = (LayoutParams) heading.getLayoutParams();
        lp.leftMargin = leading == null ? Ui.dp(12) : Ui.dp(lead == 0 ? -36 : 4);
        lp.rightMargin = Ui.dp(12);
        heading.setLayoutParams(lp);
    }

    void setInset(int inset) {
        top = inset;
        setPadding(Ui.dp(4), inset, Ui.dp(4), 0);
        requestLayout();
    }

    @Override
    protected void onMeasure(int ws, int hs) {
        super.onMeasure(ws, MeasureSpec.makeMeasureSpec(Ui.dp(64) + top, MeasureSpec.EXACTLY));
    }

    private final class Heading extends ViewGroup {
        Heading(Context c) {
            super(c);
            addView(title);
            addView(subtitle);
        }

        @Override
        protected void onMeasure(int ws, int hs) {
            int w = MeasureSpec.getSize(ws);
            int width = MeasureSpec.makeMeasureSpec(w, MeasureSpec.AT_MOST);
            title.measure(width, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            subtitle.measure(width, MeasureSpec.makeMeasureSpec(Ui.rem(1.25f), MeasureSpec.EXACTLY));
            setMeasuredDimension(w, Ui.rem(1.75f) + Ui.rem(1.25f));
        }

        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int row = Ui.rem(1.75f);
            int y = (row - title.getMeasuredHeight()) / 2;
            title.layout(0, y, title.getMeasuredWidth(), y + title.getMeasuredHeight());
            subtitle.layout(0, row, subtitle.getMeasuredWidth(), row + subtitle.getMeasuredHeight());
        }
    }
}
