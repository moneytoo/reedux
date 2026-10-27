package app.reedux;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.OffsetDateTime;

final class Entry {
    final long id;
    final long feedId;
    final String title;
    final String url;
    final String content;
    final String feedTitle;
    final long iconId;
    final long published;
    final String publishedIso;
    final String enclosureImage;
    String status;
    String snippet;
    String image;
    boolean summarized;

    Entry(JSONObject o) {
        id = o.optLong("id");
        feedId = o.optLong("feed_id");
        status = o.optString("status", "unread");
        String t = o.optString("title");
        url = o.optString("url");
        title = t.isEmpty() ? url : t;
        content = o.optString("content");
        JSONObject feed = o.optJSONObject("feed");
        feedTitle = feed == null ? "" : feed.optString("title");
        JSONObject icon = feed == null ? null : feed.optJSONObject("icon");
        iconId = icon == null ? 0 : icon.optLong("icon_id");
        publishedIso = o.optString("published_at");
        long ms;
        try {
            ms = OffsetDateTime.parse(publishedIso).toInstant().toEpochMilli();
        } catch (Exception e) {
            ms = 0;
        }
        published = ms;
        String img = null;
        JSONArray enc = o.optJSONArray("enclosures");
        if (enc != null) {
            for (int i = 0; i < enc.length() && img == null; i++) {
                JSONObject e = enc.optJSONObject(i);
                if (e == null) continue;
                String u = e.optString("url");
                if (!u.isEmpty() && e.optString("mime_type").startsWith("image/")) img = u;
            }
        }
        enclosureImage = img;
    }

    boolean unread() {
        return "unread".equals(status);
    }
}
