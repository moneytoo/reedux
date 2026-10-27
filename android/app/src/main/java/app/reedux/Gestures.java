package app.reedux;

import android.content.Context;
import android.graphics.Matrix;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ListView;
import android.widget.ScrollView;

import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;

final class Gestures {
    static final int X = 0;
    static final int Y = 1;

    interface Handler {
        int axis();

        boolean accept(G g);

        default boolean scrolls(G g) {
            return false;
        }

        default boolean grab(G g) {
            return false;
        }

        default void release(G g) {
        }

        void start(G g);

        void move(G g);

        void end(G g);
    }

    static final class G {
        final List<View> path = new ArrayList<>();
        final List<float[]> local = new ArrayList<>();
        float x0, y0, x, y, dx, dy, vx, vy;
        boolean cancelled, mouse;
        int axis = -1;

        @SuppressWarnings("unchecked")
        <T> T find(Class<T> type) {
            for (int i = path.size() - 1; i >= 0; i--) if (type.isInstance(path.get(i))) return (T) path.get(i);
            return null;
        }

        float[] localOf(View v) {
            int i = path.indexOf(v);
            return i < 0 ? null : local.get(i);
        }
    }

    private static final WeakHashMap<View, List<Handler>> handlers = new WeakHashMap<>();

    private Gestures() {
    }

    static void on(View v, Handler h) {
        handlers.computeIfAbsent(v, k -> new ArrayList<>()).add(h);
    }

    static final class Root extends FrameLayout {
        private final int slop;
        private final Matrix inverse = new Matrix();
        private final float[] pt = new float[2];
        private G g;
        private final List<Handler> chain = new ArrayList<>();
        private final List<Handler> grabbed = new ArrayList<>();
        private Handler handler;
        private boolean decided;
        private int pointer;
        private long lastTime = -1;
        private int lastAction = -1;
        private VelocityTracker tracker;

        Root(Context c) {
            super(c);
            slop = ViewConfiguration.get(c).getScaledTouchSlop();
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent e) {
            return process(e);
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            process(e);
            return true;
        }

        private boolean process(MotionEvent e) {
            int action = e.getActionMasked();
            if (e.getEventTime() == lastTime && action == lastAction) return handler != null;
            lastTime = e.getEventTime();
            lastAction = action;
            if (action == MotionEvent.ACTION_DOWN) {
                begin(e);
                return false;
            }
            if (g == null) return false;
            if (tracker != null) tracker.addMovement(e);
            if (action == MotionEvent.ACTION_POINTER_DOWN) {
                if (!decided) abandon();
                return handler != null;
            }
            if (action == MotionEvent.ACTION_POINTER_UP && e.getPointerId(e.getActionIndex()) == pointer) {
                boolean had = handler != null;
                finish(true);
                return had;
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                boolean consume = handler != null || (!decided && !grabbed.isEmpty())
                        || (decided && g.axis == Gestures.X && g.find(android.webkit.WebView.class) == null);
                finish(action == MotionEvent.ACTION_CANCEL);
                return consume;
            }
            if (action != MotionEvent.ACTION_MOVE) return handler != null;
            int i = e.findPointerIndex(pointer);
            if (i < 0) return handler != null;
            g.x = e.getX(i);
            g.y = e.getY(i);
            if (!decided) {
                float dx = g.x - g.x0;
                float dy = g.y - g.y0;
                if (dx * dx + dy * dy < slop * slop) return false;
                decided = true;
                g.axis = Math.abs(dx) > Math.abs(dy) ? Gestures.X : Gestures.Y;
                g.dx = dx;
                g.dy = dy;
                handler = null;
                for (Handler h : chain) {
                    if (h.axis() != g.axis) continue;
                    if (h.scrolls(g)) break;
                    if (h.accept(g)) {
                        handler = h;
                        break;
                    }
                }
                for (Handler h : grabbed) if (h != handler) h.release(g);
                if (handler == null) return false;
                float k = slop / (float) Math.hypot(dx, dy);
                g.x0 += dx * k;
                g.y0 += dy * k;
                handler.start(g);
            }
            if (handler == null) return false;
            g.dx = g.x - g.x0;
            g.dy = g.y - g.y0;
            handler.move(g);
            return true;
        }

        private void begin(MotionEvent e) {
            if (g != null) finish(true);
            boolean mouse = e.isFromSource(InputDevice.SOURCE_MOUSE);
            if (mouse && (e.getButtonState() & ~MotionEvent.BUTTON_PRIMARY) != 0) return;
            g = new G();
            g.mouse = mouse;
            g.x0 = g.x = e.getX();
            g.y0 = g.y = e.getY();
            pointer = e.getPointerId(0);
            decided = false;
            handler = null;
            hitTest(g.x, g.y);
            chain.clear();
            for (int i = g.path.size() - 1; i >= 0; i--) {
                List<Handler> list = handlers.get(g.path.get(i));
                if (list != null) chain.addAll(list);
            }
            grabbed.clear();
            for (Handler h : chain) if (h.grab(g)) grabbed.add(h);
            if (tracker == null) tracker = VelocityTracker.obtain();
            tracker.clear();
            tracker.addMovement(e);
        }

        private void abandon() {
            for (Handler h : grabbed) h.release(g);
            grabbed.clear();
            g = null;
        }

        private void finish(boolean cancelled) {
            G cur = g;
            g = null;
            if (cur == null) return;
            cur.cancelled = cancelled;
            if (!cancelled && tracker != null) {
                tracker.computeCurrentVelocity(1);
                cur.vx = tracker.getXVelocity(pointer) / Ui.dp;
                cur.vy = tracker.getYVelocity(pointer) / Ui.dp;
            }
            Handler h = handler;
            handler = null;
            if (h != null) h.end(cur);
            else if (!decided) for (Handler x : grabbed) x.release(cur);
            grabbed.clear();
        }

        private void hitTest(float x, float y) {
            View v = this;
            float px = x;
            float py = y;
            while (true) {
                g.path.add(v);
                g.local.add(new float[]{px, py});
                if (!(v instanceof ViewGroup vg)) return;
                View hit = null;
                float hx = 0;
                float hy = 0;
                float bestZ = -Float.MAX_VALUE;
                for (int i = vg.getChildCount() - 1; i >= 0; i--) {
                    View c = vg.getChildAt(i);
                    if (c.getVisibility() != VISIBLE || c.getZ() <= bestZ && hit != null) continue;
                    float cx = px + vg.getScrollX() - c.getLeft();
                    float cy = py + vg.getScrollY() - c.getTop();
                    Matrix m = c.getMatrix();
                    if (!m.isIdentity()) {
                        m.invert(inverse);
                        pt[0] = cx;
                        pt[1] = cy;
                        inverse.mapPoints(pt);
                        cx = pt[0];
                        cy = pt[1];
                    }
                    if (cx >= 0 && cy >= 0 && cx < c.getWidth() && cy < c.getHeight()) {
                        hit = c;
                        hx = cx;
                        hy = cy;
                        bestZ = c.getZ();
                    }
                }
                if (hit == null) return;
                v = hit;
                px = hx;
                py = hy;
            }
        }
    }

    static final class AxisLock {
        private final int slop;
        private float x0, y0;
        private boolean decided, horizontal;

        AxisLock(Context c) {
            slop = ViewConfiguration.get(c).getScaledTouchSlop();
        }

        boolean blocked(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN -> {
                    x0 = e.getX();
                    y0 = e.getY();
                    decided = false;
                    horizontal = false;
                    return false;
                }
                case MotionEvent.ACTION_MOVE -> {
                    if (decided) return horizontal;
                    float dx = e.getX() - x0;
                    float dy = e.getY() - y0;
                    if (dx * dx + dy * dy < slop * slop) return false;
                    decided = true;
                    horizontal = Math.abs(dx) > Math.abs(dy);
                    return horizontal;
                }
                default -> {
                    return decided && horizontal;
                }
            }
        }

        boolean cancelOnce(MotionEvent e, java.util.function.Predicate<MotionEvent> sup) {
            if (!blocked(e)) return sup.test(e);
            if (!cancelled) {
                cancelled = true;
                MotionEvent c = MotionEvent.obtain(e);
                c.setAction(MotionEvent.ACTION_CANCEL);
                sup.test(c);
                c.recycle();
            }
            return true;
        }

        private boolean cancelled;

        void reset(MotionEvent e) {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) cancelled = false;
        }
    }

    static final class VScroll extends ScrollView {
        private final AxisLock lock;

        VScroll(Context c) {
            super(c);
            lock = new AxisLock(c);
            setFillViewport(true);
            setVerticalScrollBarEnabled(true);
            setScrollbarFadingEnabled(true);
            setFocusableInTouchMode(true);
            setDefaultFocusHighlightEnabled(false);
            setClipToPadding(false);
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent e) {
            lock.reset(e);
            if (lock.blocked(e)) return false;
            return super.onInterceptTouchEvent(e);
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            return lock.cancelOnce(e, super::onTouchEvent);
        }
    }

    static final class VList extends ListView {
        private final AxisLock lock;

        VList(Context c) {
            super(c);
            lock = new AxisLock(c);
            setVerticalScrollBarEnabled(true);
            setScrollbarFadingEnabled(true);
            setFocusableInTouchMode(true);
            setDefaultFocusHighlightEnabled(false);
            setClipToPadding(false);
            setDivider(null);
            setDividerHeight(0);
            setSelector(new android.graphics.drawable.ColorDrawable(0));
            setCacheColorHint(0);
            setItemsCanFocus(false);
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent e) {
            lock.reset(e);
            if (lock.blocked(e)) return false;
            return super.onInterceptTouchEvent(e);
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            return lock.cancelOnce(e, super::onTouchEvent);
        }
    }
}
