package app.reedux;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class EntryList {
    static final int LIMIT = 50;

    interface Loaded {
        void done(List<Entry> added, Api.Error error);
    }

    final Api api;
    final Selection sel;
    final String mode;
    final String dir;
    final List<Entry> entries = new ArrayList<>();
    private final Set<Long> ids = new HashSet<>();
    private final List<Loaded> waiting = new ArrayList<>();
    boolean hasMore = true;
    boolean loading;
    Api.Error error;
    boolean autoSelect;
    private Long cursor;
    private int offset;
    private int removedAt = -1;

    EntryList(Api api, Selection sel, String mode, String dir) {
        this.api = api;
        this.sel = sel;
        this.mode = mode;
        this.dir = dir;
    }

    private String path() {
        if (sel.type == Selection.CATEGORY) return "/categories/" + sel.id + "/entries";
        if (sel.type == Selection.FEED) return "/feeds/" + sel.id + "/entries";
        return "/entries";
    }

    private String query() {
        StringBuilder q = new StringBuilder("read".equals(mode) ? "status=read" : "status=unread");
        if ("all".equals(mode)) q.append("&status=read");
        if (sel.type == Selection.ALL) q.append("&globally_visible=true");
        q.append("&order=published_at&direction=").append(dir).append("&limit=").append(LIMIT);
        if (cursor != null) q.append("desc".equals(dir) ? "&published_before=" : "&published_after=").append(cursor);
        if (offset > 0) q.append("&offset=").append(offset);
        return q.toString();
    }

    void loadMore(Loaded cb) {
        if (!hasMore) {
            cb.done(new ArrayList<>(), null);
            return;
        }
        waiting.add(cb);
        if (loading) return;
        loading = true;
        error = null;
        api.entries(path(), query(), (page, e) -> {
            loading = false;
            List<Entry> added = new ArrayList<>();
            if (e != null) {
                error = e;
            } else {
                for (Entry x : page.entries) if (ids.add(x.id)) added.add(x);
                int n = page.entries.size();
                if (n < LIMIT) {
                    hasMore = false;
                } else if (added.isEmpty()) {
                    offset += LIMIT;
                } else {
                    long t = Math.floorDiv(page.entries.get(n - 1).published, 1000L);
                    cursor = "desc".equals(dir) ? t + 1 : t - 1;
                    offset = 0;
                }
                entries.addAll(added);
            }
            List<Loaded> list = new ArrayList<>(waiting);
            waiting.clear();
            for (Loaded l : list) l.done(added, e);
        });
    }

    int index(Entry e) {
        if (e == null) return -1;
        for (int i = 0; i < entries.size(); i++) if (entries.get(i).id == e.id) return i;
        return -1;
    }

    Entry neighbor(Entry e, int d) {
        int i = index(e);
        if (i < 0) return null;
        int j = i + d;
        return j >= 0 && j < entries.size() ? entries.get(j) : null;
    }

    Entry successor(Entry e) {
        int i = index(e);
        int d = i >= 0 && removedAt > i ? -1 : 1;
        Entry n = neighbor(e, d);
        return n != null ? n : neighbor(e, -d);
    }

    void remove(Entry e) {
        int i = index(e);
        if (i < 0) return;
        entries.remove(i);
        removedAt = i;
    }

    boolean hasUnread() {
        for (Entry e : entries) if (e.unread()) return true;
        return false;
    }
}
