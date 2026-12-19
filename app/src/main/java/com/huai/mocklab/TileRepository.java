package com.huai.mocklab;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Small OpenStreetMap tile client with an in-memory LRU and an on-disk cache.
 * Only visible tiles are requested, one request per tile, with an identifying
 * User-Agent. If one community tile server is unreachable the repository
 * remembers the next working one and uses it for subsequent tiles.
 */
public final class TileRepository {
    private static final String USER_AGENT =
            "MockLocationLab/1.1.0 (Android mock-location testing tool; com.huai.mocklab)";
    private static final long FAILURE_COOLDOWN_MS = 15_000L;
    private static final int MAX_TILE_BYTES = 4 * 1024 * 1024;
    private static final Object SINGLETON_LOCK = new Object();
    private static volatile TileRepository instance;

    /** Public OpenStreetMap-community raster tile servers, tried in this order. */
    private static final String[][] SOURCES = {
            {"OSM Germany", "https://tile.openstreetmap.de/%d/%d/%d.png"},
            {"OSM France", "https://a.tile.openstreetmap.fr/osmfr/%d/%d/%d.png"},
            {"OpenStreetMap", "https://tile.openstreetmap.org/%d/%d/%d.png"}
    };

    public interface Callback {
        void onTileLoaded(int z, int x, int y, Bitmap bitmap);

        void onTileFailed(int z, int x, int y);
    }

    private final File cacheDirectory;
    private final LruCache<String, Bitmap> memoryCache;
    private final Set<String> inFlight = new HashSet<>();
    private final Map<String, Long> failedAt = new HashMap<>();
    private final ExecutorService executor;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private volatile int preferredSource = 0;

    private TileRepository(Context context) {
        Context appContext = context.getApplicationContext();
        cacheDirectory = new File(appContext.getCacheDir(), "osm_tiles_v1");
        int maxMemoryKb = (int) (Runtime.getRuntime().maxMemory() / 1024L);
        int cacheSizeKb = Math.max(4 * 1024, Math.min(32 * 1024, maxMemoryKb / 8));
        memoryCache = new LruCache<String, Bitmap>(cacheSizeKb) {
            @Override
            protected int sizeOf(String key, Bitmap value) {
                return Math.max(1, value.getByteCount() / 1024);
            }
        };
        AtomicInteger threadNumber = new AtomicInteger(1);
        executor = Executors.newFixedThreadPool(3, new ThreadFactory() {
            @Override
            public Thread newThread(Runnable runnable) {
                Thread thread = new Thread(runnable, "osm-tile-" + threadNumber.getAndIncrement());
                thread.setDaemon(true);
                return thread;
            }
        });
    }

    public static TileRepository getInstance(Context context) {
        TileRepository local = instance;
        if (local == null) {
            synchronized (SINGLETON_LOCK) {
                local = instance;
                if (local == null) {
                    local = new TileRepository(context);
                    instance = local;
                }
            }
        }
        return local;
    }

    /** URL on the preferred community mirror; mainly useful for diagnostics and tests. */
    public static String tileUrl(int z, int x, int y) {
        return formatUrl(SOURCES[0][1], z, x, y);
    }

    public static int sourceCount() {
        return SOURCES.length;
    }

    public static String sourceName(int index) {
        return SOURCES[index][0];
    }

    private static String formatUrl(String template, int z, int x, int y) {
        return String.format(Locale.US, template, z, x, y);
    }

    /**
     * Returns a cached tile immediately, or schedules a background load and
     * returns null. Callback methods always run on the main thread.
     */
    public Bitmap getOrRequest(int z, int x, int y, Callback callback) {
        final String key = key(z, x, y);
        Bitmap cached = memoryCache.get(key);
        if (cached != null && !cached.isRecycled()) {
            return cached;
        }
        if (inFlight.contains(key)) {
            return null;
        }
        Long failureTime = failedAt.get(key);
        if (failureTime != null && System.currentTimeMillis() - failureTime < FAILURE_COOLDOWN_MS) {
            return null;
        }
        inFlight.add(key);
        executor.execute(() -> {
            Bitmap bitmap = null;
            try {
                File file = ensureCachedFile(z, x, y);
                if (file != null) {
                    bitmap = BitmapFactory.decodeFile(file.getAbsolutePath());
                    if (bitmap == null) {
                        // A truncated or corrupt cache entry is removed so it can be retried.
                        //noinspection ResultOfMethodCallIgnored
                        file.delete();
                    }
                }
            } catch (IOException | RuntimeException ignored) {
                bitmap = null;
            }
            final Bitmap decoded = bitmap;
            mainHandler.post(() -> {
                inFlight.remove(key);
                if (decoded != null) {
                    failedAt.remove(key);
                    memoryCache.put(key, decoded);
                    callback.onTileLoaded(z, x, y, decoded);
                } else {
                    failedAt.put(key, System.currentTimeMillis());
                    callback.onTileFailed(z, x, y);
                }
            });
        });
        return null;
    }

    private File ensureCachedFile(int z, int x, int y) throws IOException {
        File file = new File(cacheDirectory, z + "/" + x + "/" + y + ".png");
        if (file.isFile() && file.length() > 0L) {
            return file;
        }
        File parent = file.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("Cannot create tile cache directory");
        }
        int start = preferredSource;
        for (int offset = 0; offset < SOURCES.length; offset++) {
            int index = (start + offset) % SOURCES.length;
            try {
                if (downloadFrom(index, z, x, y, parent, file)) {
                    preferredSource = index;
                    return file;
                }
            } catch (IOException | RuntimeException ignored) {
                // Try the next community mirror for this tile.
            }
        }
        return null;
    }

    private boolean downloadFrom(int sourceIndex, int z, int x, int y, File parent, File file) throws IOException {
        HttpURLConnection connection = null;
        File temp = new File(parent, y + ".png.tmp");
        try {
            URL url = new URL(formatUrl(SOURCES[sourceIndex][1], z, x, y));
            connection = (HttpURLConnection) url.openConnection();
            connection.setConnectTimeout(5_000);
            connection.setReadTimeout(12_000);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestMethod("GET");
            connection.setRequestProperty("User-Agent", USER_AGENT);
            connection.setRequestProperty("Accept", "image/png,image/jpeg;q=0.9,image/*;q=0.8");
            int code = connection.getResponseCode();
            String contentType = connection.getContentType();
            if (code != HttpURLConnection.HTTP_OK || contentType == null
                    || !contentType.toLowerCase(Locale.US).startsWith("image/")) {
                return false;
            }
            int total = 0;
            try (InputStream input = connection.getInputStream();
                 FileOutputStream output = new FileOutputStream(temp)) {
                byte[] buffer = new byte[8192];
                int read;
                while ((read = input.read(buffer)) != -1) {
                    total += read;
                    if (total > MAX_TILE_BYTES) {
                        throw new IOException("Tile exceeds size limit");
                    }
                    output.write(buffer, 0, read);
                }
            }
            if (total <= 0) {
                return false;
            }
            return temp.renameTo(file);
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
            // A no-op after a successful rename; removes partial downloads otherwise.
            //noinspection ResultOfMethodCallIgnored
            temp.delete();
        }
    }

    private static String key(int z, int x, int y) {
        return z + "/" + x + "/" + y;
    }
}
