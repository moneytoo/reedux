package app.reedux;

import org.json.JSONObject;

final class Category {
    final long id;
    final String title;
    final boolean hideGlobally;

    Category(JSONObject o) {
        id = o.optLong("id");
        title = o.optString("title");
        hideGlobally = o.optBoolean("hide_globally");
    }
}
