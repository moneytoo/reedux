package app.reedux;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class Api {
    static final class Error extends Exception {
        final int status;

        Error(int status, String message) {
            super(message == null || message.isEmpty() ? status != 0 ? "HTTP " + status : "Can't reach the server" : message);
            this.status = status;
        }
    }

    interface Callback<T> {
        void done(T value, Error error);
    }

    interface Parser<T> {
        T parse(String body) throws JSONException;
    }

    static final class Page {
        final List<Entry> entries = new ArrayList<>();
    }

    static final ExecutorService IO = Executors.newFixedThreadPool(4);
    static final Handler MAIN = new Handler(Looper.getMainLooper());

    static final int LOCAL_NETWORK = -2;
    static volatile boolean localNetwork = true;
    static Runnable onLocalNetworkBlocked;

    final String server;
    final String key;
    private final String base;

    Api(String server, String key) {
        this.server = normalizeServer(server);
        this.key = key;
        base = this.server + "/v1";
    }

    static String normalizeServer(String value) {
        String s = value == null ? "" : value.trim();
        if (s.isEmpty()) return "";
        if (!s.matches("(?i)^https?://.*")) s = "https://" + s;
        return s.replaceAll("/+$", "");
    }

    static String errorText(Error e) {
        if (e == null) return "Something went wrong";
        if (e.status == 401) return "Invalid API key";
        if (e.status == 0) return "Can't reach the server";
        if (e.status == LOCAL_NETWORK) return "Allow access to the local network to reach the server";
        return e.getMessage();
    }

    <T> void request(String method, String path, String body, Parser<T> parser, Callback<T> cb) {
        IO.execute(() -> {
            T value = null;
            Error error = null;
            try {
                String res = fetch(method, path, body);
                value = parser.parse(res);
            } catch (Error e) {
                error = e;
            } catch (JSONException e) {
                error = new Error(-1, "Unexpected response");
            }
            T v = value;
            Error err = error;
            MAIN.post(() -> {
                if (err != null && err.status == LOCAL_NETWORK && onLocalNetworkBlocked != null) onLocalNetworkBlocked.run();
                cb.done(v, err);
            });
        });
    }

    private String fetch(String method, String path, String body) throws Error {
        HttpURLConnection c = null;
        try {
            URL url = new URL(base + path);
            if (!localNetwork && isLocal(url.getHost())) throw new Error(LOCAL_NETWORK, null);
            c = (HttpURLConnection) url.openConnection();
            c.setRequestMethod(method);
            c.setConnectTimeout(15000);
            c.setReadTimeout(30000);
            c.setUseCaches(false);
            c.setRequestProperty("X-Auth-Token", key);
            c.setRequestProperty("Accept", "application/json");
            if (body != null) {
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json");
                try (OutputStream out = c.getOutputStream()) {
                    out.write(body.getBytes(StandardCharsets.UTF_8));
                }
            }
            int status = c.getResponseCode();
            if (status >= 200 && status < 300) {
                return status == 204 ? "" : read(c.getInputStream());
            }
            String message = null;
            try {
                InputStream es = c.getErrorStream();
                if (es != null) message = new JSONObject(read(es)).optString("error_message", null);
            } catch (Exception ignored) {
            }
            throw new Error(status, message);
        } catch (IOException e) {
            throw new Error(0, null);
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static boolean isLocal(String host) {
        try {
            for (InetAddress a : InetAddress.getAllByName(host)) {
                byte[] b = a.getAddress();
                if (a.isSiteLocalAddress() || a.isLinkLocalAddress() || b.length == 16 && (b[0] & 0xfe) == 0xfc) return true;
            }
        } catch (IOException ignored) {
        }
        return false;
    }

    static String read(InputStream in) throws IOException {
        try (in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toString(StandardCharsets.UTF_8);
        }
    }

    void me(Callback<JSONObject> cb) {
        request("GET", "/me", null, JSONObject::new, cb);
    }

    void categories(Callback<List<Category>> cb) {
        request("GET", "/categories?counts=true", null, body -> {
            JSONArray a = new JSONArray(body);
            List<Category> list = new ArrayList<>();
            for (int i = 0; i < a.length(); i++) list.add(new Category(a.getJSONObject(i)));
            return list;
        }, cb);
    }

    void feeds(Callback<List<Feed>> cb) {
        request("GET", "/feeds", null, body -> {
            JSONArray a = new JSONArray(body);
            List<Feed> list = new ArrayList<>();
            for (int i = 0; i < a.length(); i++) list.add(new Feed(a.getJSONObject(i)));
            return list;
        }, cb);
    }

    void counters(Callback<Map<Long, int[]>> cb) {
        request("GET", "/feeds/counters", null, body -> {
            JSONObject o = new JSONObject(body);
            Map<Long, int[]> map = new HashMap<>();
            String[] keys = {"unreads", "reads"};
            for (int i = 0; i < 2; i++) {
                JSONObject counts = o.optJSONObject(keys[i]);
                if (counts == null) continue;
                for (java.util.Iterator<String> it = counts.keys(); it.hasNext(); ) {
                    String k = it.next();
                    map.computeIfAbsent(Long.parseLong(k), id -> new int[2])[i] = counts.getInt(k);
                }
            }
            return map;
        }, cb);
    }

    void icon(long id, Callback<String> cb) {
        request("GET", "/icons/" + id, null, body -> new JSONObject(body).getString("data"), cb);
    }

    void entries(String path, String query, Callback<Page> cb) {
        request("GET", path + "?" + query, null, body -> {
            JSONObject o = new JSONObject(body);
            JSONArray a = o.optJSONArray("entries");
            Page page = new Page();
            if (a != null) {
                for (int i = 0; i < a.length(); i++) {
                    Entry e = new Entry(a.getJSONObject(i));
                    Content.summarize(e);
                    page.entries.add(e);
                }
            }
            return page;
        }, cb);
    }

    void setStatus(List<Long> ids, String status, Callback<String> cb) {
        JSONObject body = new JSONObject();
        try {
            body.put("entry_ids", new JSONArray(ids));
            body.put("status", status);
        } catch (JSONException ignored) {
        }
        request("PUT", "/entries", body.toString(), s -> s, cb);
    }
}
