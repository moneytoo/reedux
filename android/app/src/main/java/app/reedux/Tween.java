package app.reedux;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.TimeInterpolator;
import android.animation.ValueAnimator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.PathInterpolator;

final class Tween {
    interface Update {
        void on(float v);
    }

    static final TimeInterpolator EASE_OUT = new DecelerateInterpolator(1.5f);
    static final TimeInterpolator EASE_IN_OUT = t -> t < 0.5f ? 4 * t * t * t : 1 - (float) Math.pow(-2 * t + 2, 3) / 2;
    static final TimeInterpolator EMPHASIZED = new PathInterpolator(0.2f, 0, 0, 1);

    private final Update update;
    private ValueAnimator anim;

    Tween(Update update) {
        this.update = update;
    }

    boolean running() {
        return anim != null;
    }

    void run(float from, float to, long ms, Runnable done) {
        run(from, to, ms, EASE_OUT, done);
    }

    void run(float from, float to, long ms, TimeInterpolator ease, Runnable done) {
        stop();
        if (ms <= 0 || from == to) {
            update.on(to);
            if (done != null) done.run();
            return;
        }
        ValueAnimator a = ValueAnimator.ofFloat(from, to);
        a.setDuration(ms);
        a.setInterpolator(ease);
        a.addUpdateListener(x -> {
            if (anim == x) update.on((float) x.getAnimatedValue());
        });
        a.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator x) {
                if (anim != a) return;
                anim = null;
                if (done != null) done.run();
            }
        });
        anim = a;
        a.start();
    }

    void stop() {
        ValueAnimator a = anim;
        anim = null;
        if (a != null) a.cancel();
    }

    static long settle(float distancePx, float velocity) {
        float d = Math.abs(distancePx) / Ui.dp;
        float v = Math.abs(velocity);
        float t = v > 0.05f ? 3 * d / v : 380;
        return (long) Math.max(160, Math.min(380, t));
    }
}
