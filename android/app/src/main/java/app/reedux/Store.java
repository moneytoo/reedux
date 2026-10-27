package app.reedux;

import android.content.Context;
import android.graphics.Bitmap;
import android.util.Base64;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.Collator;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class Store {
    private static final int BATCH = 500;

    final String server;
    List<Category> categories = new ArrayList<>();
    List<Feed> feeds = new ArrayList<>();
    final Map<Long, Feed> feedById = new HashMap<>();
    private Map<Long, int[]> counts = new HashMap<>();
    private final ArrayDeque<Push> pushes = new ArrayDeque<>();
    private boolean pushing;
    private final File iconDir;
    private final Map<Long, Bitmap> icons = new HashMap<>();
    private final Set<Long> iconPending = new HashSet<>();
    private final Set<Long> iconFailed = new HashSet<>();
    private final int iconSize;
    Runnable onIcon;

    Store(Context c, String server) {
        this.server = server;
        iconDir = new File(c.getFilesDir(), "icons/" + Integer.toHexString(server.hashCode()));
        iconSize = Ui.rem(1.25f) * 2;
    }

    void load(Api api, Api.Callback<Void> cb) {
        Object[] results = new Object[3];
        Api.Error[] error = new Api.Error[1];
        int[] left = {3};
        Runnable done = () -> {
            if (--left[0] > 0) return;
            if (error[0] != null) {
                cb.done(null, error[0]);
                return;
            }
            apply(cast(results[0]), cast(results[1]), cast(results[2]));
            cb.done(null, null);
        };
        api.categories((v, e) -> {
            results[0] = v;
            if (e != null) error[0] = e;
            done.run();
        });
        api.feeds((v, e) -> {
            results[1] = v;
            if (e != null) error[0] = e;
            done.run();
        });
        api.counters((v, e) -> {
            results[2] = v;
            if (e != null) error[0] = e;
            done.run();
        });
    }

    @SuppressWarnings("unchecked")
    private static <T> T cast(Object o) {
        return (T) o;
    }

    private void apply(List<Category> cats, List<Feed> fs, Map<Long, int[]> fetched) {
        Collator collator = Collator.getInstance();
        collator.setStrength(Collator.PRIMARY);
        cats.sort((a, b) -> collator.compare(a.title, b.title));
        fs.sort((a, b) -> collator.compare(a.title, b.title));
        categories = cats;
        feeds = fs;
        feedById.clear();
        for (Feed f : fs) {
            feedById.put(f.id, f);
            fetched.putIfAbsent(f.id, new int[2]);
        }
        counts = fetched;
    }

    private void adjust(long feedId, int d) {
        int[] n = counts.get(feedId);
        if (n == null) return;
        n[0] = Math.max(0, n[0] + d);
        n[1] = Math.max(0, n[1] - d);
    }

    int unreadOf(long feedId) {
        return count(feedId, "unread");
    }

    int count(long feedId, String mode) {
        int[] n = counts.get(feedId);
        if (n == null) return 0;
        return switch (mode) {
            case "unread" -> n[0];
            case "read" -> n[1];
            default -> n[0] + n[1];
        };
    }

    int total(String mode) {
        int n = 0;
        for (Feed f : feeds) if (!f.hidden) n += count(f.id, mode);
        return n;
    }

    void markRead(Api api, List<Entry> entries) {
        mark(api, entries, true);
    }

    void markUnread(Api api, List<Entry> entries) {
        mark(api, entries, false);
    }

    private void mark(Api api, List<Entry> entries, boolean read) {
        List<Long> ids = new ArrayList<>();
        for (Entry e : entries) {
            if (e.unread() != read) continue;
            e.status = read ? "read" : "unread";
            adjust(e.feedId, read ? -1 : 1);
            ids.add(e.id);
        }
        if (!ids.isEmpty()) push(api, ids, read);
    }

    private static final class Push {
        final List<Long> ids;
        final boolean read;

        Push(List<Long> ids, boolean read) {
            this.ids = ids;
            this.read = read;
        }
    }

    private void push(Api api, List<Long> ids, boolean read) {
        for (int i = 0; i < ids.size(); i += BATCH) {
            pushes.add(new Push(new ArrayList<>(ids.subList(i, Math.min(ids.size(), i + BATCH))), read));
        }
        if (!pushing) next(api);
    }

    private void next(Api api) {
        Push p = pushes.poll();
        pushing = p != null;
        if (p != null) api.setStatus(p.ids, p.read ? "read" : "unread", (v, e) -> next(api));
    }

    Bitmap icon(Api api, long id) {
        if (id == 0) return null;
        Bitmap b = icons.get(id);
        if (b != null || iconFailed.contains(id) || !iconPending.add(id)) return b;
        File file = new File(iconDir, String.valueOf(id));
        Api.IO.execute(() -> {
            String data = null;
            if (file.exists()) {
                try {
                    data = Api.read(new FileInputStream(file));
                } catch (Exception ignored) {
                }
            }
            if (data != null) {
                deliver(id, decode(data));
                return;
            }
            api.icon(id, (v, e) -> {
                if (v == null) {
                    iconPending.remove(id);
                    if (e != null && e.status != 0) iconFailed.add(id);
                    return;
                }
                Api.IO.execute(() -> {
                    try {
                        iconDir.mkdirs();
                        try (FileOutputStream out = new FileOutputStream(file)) {
                            out.write(v.getBytes(StandardCharsets.UTF_8));
                        }
                    } catch (Exception ignored) {
                    }
                    deliver(id, decode(v));
                });
            });
        });
        return null;
    }

    private Bitmap decode(String data) {
        int comma = data.indexOf(',');
        if (comma < 0) return null;
        try {
            String head = data.substring(0, comma);
            String body = data.substring(comma + 1);
            byte[] bytes = head.endsWith(";base64") ? Base64.decode(body, Base64.DEFAULT) : java.net.URLDecoder.decode(body, "UTF-8").getBytes(StandardCharsets.UTF_8);
            if (head.contains("svg")) return Svg.render(new String(bytes, StandardCharsets.UTF_8), iconSize);
            return Images.decode(bytes, iconSize, iconSize);
        } catch (Exception e) {
            return null;
        }
    }

    private void deliver(long id, Bitmap b) {
        Api.MAIN.post(() -> {
            iconPending.remove(id);
            if (b == null) {
                iconFailed.add(id);
                return;
            }
            icons.put(id, b);
            if (onIcon != null) onIcon.run();
        });
    }
}
