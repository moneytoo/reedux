package app.reedux;

import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.util.Base64;
import android.util.LruCache;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

final class Images {
    private static final ExecutorService POOL = Executors.newFixedThreadPool(4);
    private static final LruCache<String, Bitmap> CACHE = new LruCache<>((int) Math.min(64L << 20, Runtime.getRuntime().maxMemory() / 6)) {
        @Override
        protected int sizeOf(String key, Bitmap b) {
            return b.getAllocationByteCount();
        }
    };
    private static final Map<String, List<Consumer<Bitmap>>> PENDING = new HashMap<>();
    private static final Set<String> FAILED = new HashSet<>();

    private Images() {
    }

    static Bitmap cached(String url) {
        return CACHE.get(url);
    }

    static boolean failed(String url) {
        return FAILED.contains(url);
    }

    static void load(String url, int w, int h, Consumer<Bitmap> cb) {
        Bitmap b = CACHE.get(url);
        if (b != null) {
            cb.accept(b);
            return;
        }
        if (FAILED.contains(url)) {
            cb.accept(null);
            return;
        }
        List<Consumer<Bitmap>> waiting = PENDING.get(url);
        if (waiting != null) {
            waiting.add(cb);
            return;
        }
        waiting = new ArrayList<>();
        waiting.add(cb);
        PENDING.put(url, waiting);
        POOL.execute(() -> {
            Bitmap result = null;
            try {
                result = decode(fetch(url), w, h);
            } catch (Exception ignored) {
            }
            Bitmap r = result;
            Api.MAIN.post(() -> {
                if (r != null) CACHE.put(url, r);
                else FAILED.add(url);
                List<Consumer<Bitmap>> list = PENDING.remove(url);
                if (list != null) for (Consumer<Bitmap> c : list) c.accept(r);
            });
        });
    }

    private static byte[] fetch(String url) throws Exception {
        if (url.startsWith("data:")) {
            int comma = url.indexOf(',');
            return Base64.decode(url.substring(comma + 1), Base64.DEFAULT);
        }
        HttpURLConnection c = null;
        try {
            URL u = new URL(url);
            for (int i = 0; i < 5; i++) {
                c = (HttpURLConnection) u.openConnection();
                c.setConnectTimeout(15000);
                c.setReadTimeout(30000);
                c.setInstanceFollowRedirects(false);
                c.setRequestProperty("Accept", "image/avif,image/webp,image/*;q=0.8");
                int status = c.getResponseCode();
                if (status >= 300 && status < 400) {
                    String loc = c.getHeaderField("Location");
                    c.disconnect();
                    if (loc == null) break;
                    u = new URL(u, loc);
                    continue;
                }
                if (status != 200) throw new Exception("HTTP " + status);
                try (InputStream in = c.getInputStream()) {
                    java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                    byte[] buf = new byte[32768];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    return out.toByteArray();
                }
            }
            throw new Exception("Too many redirects");
        } finally {
            if (c != null) c.disconnect();
        }
    }

    static Bitmap decode(byte[] bytes, int w, int h) throws Exception {
        try {
            return sampled(bytes, w, h);
        } catch (IOException e) {
            return sampled(bytes, Integer.MAX_VALUE, Integer.MAX_VALUE);
        }
    }

    private static Bitmap sampled(byte[] bytes, int w, int h) throws IOException {
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes)), (decoder, info, src) -> {
            int iw = info.getSize().getWidth();
            int ih = info.getSize().getHeight();
            int sample = 1;
            while (iw / (sample * 2) >= w && ih / (sample * 2) >= h) sample *= 2;
            decoder.setTargetSampleSize(sample);
            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
        });
    }
}
