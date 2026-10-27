package app.reedux;

import org.json.JSONObject;

final class Feed {
    final long id;
    final String title;
    final long categoryId;
    final boolean hidden;
    final long iconId;

    Feed(JSONObject o) {
        id = o.optLong("id");
        title = o.optString("title");
        JSONObject cat = o.optJSONObject("category");
        categoryId = cat == null ? 0 : cat.optLong("id");
        hidden = o.optBoolean("hide_globally") || cat != null && cat.optBoolean("hide_globally");
        JSONObject icon = o.optJSONObject("icon");
        iconId = icon == null ? 0 : icon.optLong("icon_id");
    }
}
