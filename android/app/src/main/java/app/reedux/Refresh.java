package app.reedux;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.animation.LinearInterpolator;

import java.util.function.Consumer;

final class Refresh extends View implements Gestures.Handler {
    private static final float TRIGGER = 64;
    private static final float REST = 60;
    private static final float HIDDEN = -44;
    private static final float SIZE = 40;

    private final View scroller;
    private final Consumer<Runnable> task;
    private final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();
    private final Tween tween;
    private ValueAnimator spinner;
    private float d;
    private float pull;
    private boolean busy;
    private float rotation;
    private float sweep;
    int top;

    Refresh(Context c, View scroller, Consumer<Runnable> task) {
        super(c);
        this.scroller = scroller;
        this.task = task;
        tween = new Tween(this::set);
        arc.setStyle(Paint.Style.STROKE);
        arc.setStrokeCap(Paint.Cap.ROUND);
        arc.setStrokeWidth(Ui.dp * 2.5f);
        setElevation(Ui.dp * 3);
        setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setOval(0, 0, view.getWidth(), view.getHeight());
            }
        });
        Ui.onTheme(() -> {
            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.OVAL);
            bg.setColor(Ui.surface);
            setBackground(bg);
            arc.setColor(Ui.text);
            invalidate();
        });
        Gestures.on(scroller, this);
        set(0);
    }

    @Override
    protected void onMeasure(int ws, int hs) {
        int s = Ui.dp(SIZE);
        setMeasuredDimension(s, s);
    }

    private void set(float v) {
        d = v;
        float p = Ui.clamp(d / TRIGGER, 0, 1);
        float alpha = busy ? 1 : Math.min(1, d / 32);
        setAlpha(alpha);
        setScaleX(1);
        setScaleY(1);
        setVisibility(alpha <= 0 ? INVISIBLE : VISIBLE);
        setTranslationY(top + (HIDDEN + d) * Ui.dp);
        if (!busy) {
            rotation = -90 + p * 200;
            sweep = Math.max(0.01f, p * 0.78f) * 360;
        }
        invalidate();
    }

    void setInsetTop(int inset) {
        top = inset;
        set(d);
    }

    @Override
    protected void onDraw(Canvas c) {
        float r = Ui.dp * 8;
        float cx = getWidth() / 2f;
        float cy = getHeight() / 2f;
        oval.set(cx - r, cy - r, cx + r, cy + r);
        c.drawArc(oval, rotation, sweep, false, arc);
    }

    boolean busy() {
        return busy;
    }

    void refresh(Consumer<Runnable> work) {
        if (busy) return;
        spin();
        work.accept(this::finish);
    }

    private void spin() {
        busy = true;
        sweep = 0.72f * 360;
        spinner = ValueAnimator.ofFloat(0, 360);
        spinner.setDuration(900);
        spinner.setRepeatCount(ValueAnimator.INFINITE);
        spinner.setInterpolator(new LinearInterpolator());
        spinner.addUpdateListener(a -> {
            rotation = (float) a.getAnimatedValue() - 90;
            invalidate();
        });
        spinner.start();
        tween.run(d, REST, 200, null);
    }

    private void finish() {
        if (!busy) return;
        tween.stop();
        animate().scaleX(0).scaleY(0).alpha(0).setDuration(180).setInterpolator(android.view.animation.AnimationUtils
                .loadInterpolator(getContext(), android.R.interpolator.accelerate_cubic)).withEndAction(() -> {
            if (spinner != null) spinner.cancel();
            spinner = null;
            busy = false;
            set(0);
        }).start();
    }

    private void drag(float distance) {
        tween.stop();
        boolean was = d >= TRIGGER;
        float raw = distance / Ui.dp * 0.55f;
        set(raw > 80 ? 80 + (raw - 80) * 0.25f : raw);
        boolean armed = d >= TRIGGER;
        if (armed != was) performHapticFeedback(armed ? HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE : HapticFeedbackConstants.GESTURE_THRESHOLD_DEACTIVATE);
    }

    @Override
    public int axis() {
        return Gestures.Y;
    }

    @Override
    public boolean accept(Gestures.G g) {
        return !busy && g.dy > 0 && !scroller.canScrollVertically(-1);
    }

    @Override
    public void start(Gestures.G g) {
        pull = 0;
    }

    @Override
    public void move(Gestures.G g) {
        pull = Math.max(0, g.dy);
        drag(pull);
    }

    @Override
    public void end(Gestures.G g) {
        if (d >= TRIGGER && !g.cancelled) refresh(task);
        else tween.run(d, 0, 200, null);
    }
}
