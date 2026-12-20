package com.huai.mocklab;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * User-triggered place search. Uses the public Photon geocoder (OpenStreetMap
 * data) with the official Nominatim endpoint as a fallback. Requests are
 * serialized, rate-limited and cached because both services are shared
 * community infrastructure.
 */
public final class PlaceSearchService {
    public interface Callback {
        void onResults(List<SearchResult> results, String errorMessage);
    }

    private static final String USER_AGENT =
            "MockLocationLab/1.1.0 (Android location testing tool; com.huai.mocklab)";
    private static final long MIN_REQUEST_SPACING_MS = 1_100L;
    private static final int MAX_RESPONSE_CHARS = 1_000_000;
    private static final int CACHE_SIZE = 24;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "place-search");
        thread.setDaemon(true);
        return thread;
    });
    private final Map<String, List<SearchResult>> cache =
            new LinkedHashMap<String, List<SearchResult>>(CACHE_SIZE + 1, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, List<SearchResult>> eldest) {
                    return size() > CACHE_SIZE;
                }
            };
    private long lastRequestStartedAt = 0L;

    public static String photonUrl(String query, double biasLat, double biasLon) {
        return "https://photon.komoot.io/api/?q=" + encode(query)
                + "&limit=6&lat=" + String.format(Locale.US, "%.5f", biasLat)
                + "&lon=" + String.format(Locale.US, "%.5f", biasLon);
    }

    public static String nominatimUrl(String query) {
        return "https://nominatim.openstreetmap.org/search?format=jsonv2&addressdetails=0&limit=6&q="
                + encode(query);
    }

    private static String encode(String value) {
        try {
            return URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20");
        } catch (IOException e) {
            return value;
        }
    }

    /** Runs a search on a background thread; the callback is delivered on the main thread. */
    public void search(String rawQuery, double biasLat, double biasLon, Callback callback) {
        final String query = rawQuery == null ? "" : rawQuery.trim();
        if (query.isEmpty()) {
            mainHandler.post(() -> callback.onResults(Collections.emptyList(), null));
            return;
        }
        final String cacheKey = query.toLowerCase(Locale.ROOT) + "|"
                + String.format(Locale.US, "%.2f,%.2f", biasLat, biasLon);
        executor.execute(() -> {
            List<SearchResult> results = null;
            String error = null;
            boolean fromCache = false;
            synchronized (cache) {
                List<SearchResult> cached = cache.get(cacheKey);
                if (cached != null) {
                    results = new ArrayList<>(cached);
                    fromCache = true;
                }
            }
            if (!fromCache) {
                long wait = MIN_REQUEST_SPACING_MS - (System.currentTimeMillis() - lastRequestStartedAt);
                if (wait > 0L && lastRequestStartedAt > 0L) {
                    try {
                        Thread.sleep(wait);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        mainHandler.post(() -> callback.onResults(Collections.emptyList(), "搜索已取消"));
                        return;
                    }
                }
                lastRequestStartedAt = System.currentTimeMillis();
                try {
                    results = parsePhoton(fetch(photonUrl(query, biasLat, biasLon)));
                } catch (IOException | JSONException | RuntimeException photonError) {
                    results = null;
                }
                if (results == null) {
                    try {
                        results = parseNominatim(fetch(nominatimUrl(query)));
                    } catch (IOException | JSONException | RuntimeException nominatimError) {
                        results = null;
                    }
                }
                if (results == null) {
                    error = "地点搜索服务暂时不可用，请检查网络后重试";
                    results = Collections.emptyList();
                } else {
                    final List<SearchResult> cacheValue = new ArrayList<>(results);
                    synchronized (cache) {
                        cache.put(cacheKey, cacheValue);
                    }
                }
            }
            final List<SearchResult> delivered = new ArrayList<>(results);
            final String deliveredError = error;
            mainHandler.post(() -> callback.onResults(delivered, deliveredError));
        });
    }

    public void shutdown() {
        executor.shutdownNow();
    }

    private static String fetch(String urlText) throws IOException {
        HttpURLConnection connection = null;
        try {
            URL url = new URL(urlText);
            connection = (HttpURLConnection) url.openConnection();
            connection.setConnectTimeout(6_000);
            connection.setReadTimeout(10_000);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestMethod("GET");
            connection.setRequestProperty("User-Agent", USER_AGENT);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.6");
            int code = connection.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                throw new IOException("HTTP " + code);
            }
            StringBuilder builder = new StringBuilder();
            try (InputStream input = connection.getInputStream();
                 BufferedReader reader = new BufferedReader(
                         new InputStreamReader(input, StandardCharsets.UTF_8))) {
                char[] buffer = new char[4096];
                int read;
                while ((read = reader.read(buffer)) != -1) {
                    builder.append(buffer, 0, read);
                    if (builder.length() > MAX_RESPONSE_CHARS) {
                        throw new IOException("Search response too large");
                    }
                }
            }
            return builder.toString();
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    /** Parses a GeoJSON FeatureCollection returned by Photon. */
    public static List<SearchResult> parsePhoton(String json) throws JSONException {
        JSONObject root = new JSONObject(json);
        JSONArray features = root.optJSONArray("features");
        List<SearchResult> results = new ArrayList<>();
        if (features == null) {
            return results;
        }
        for (int i = 0; i < features.length() && results.size() < 8; i++) {
            JSONObject feature = features.optJSONObject(i);
            if (feature == null) {
                continue;
            }
            JSONObject properties = feature.optJSONObject("properties");
            JSONObject geometry = feature.optJSONObject("geometry");
            if (properties == null || geometry == null) {
                continue;
            }
            JSONArray coordinates = geometry.optJSONArray("coordinates");
            if (coordinates == null || coordinates.length() < 2) {
                continue;
            }
            double longitude;
            double latitude;
            try {
                longitude = coordinates.getDouble(0);
                latitude = coordinates.getDouble(1);
            } catch (JSONException e) {
                continue;
            }
            if (!valid(latitude, longitude)) {
                continue;
            }
            String name = properties.optString("name", "").trim();
            if (name.isEmpty()) {
                String street = properties.optString("street", "").trim();
                String number = properties.optString("housenumber", "").trim();
                name = (street + (number.isEmpty() ? "" : " " + number)).trim();
            }
            if (name.isEmpty()) {
                name = properties.optString("city", "").trim();
            }
            if (name.isEmpty()) {
                name = properties.optString("state", "").trim();
            }
            if (name.isEmpty()) {
                continue;
            }
            String streetLine = properties.optString("street", "").trim();
            String houseNumber = properties.optString("housenumber", "").trim();
            if (!houseNumber.isEmpty() && !streetLine.contains(houseNumber)) {
                streetLine = (streetLine + " " + houseNumber).trim();
            }
            String address = joinAddress(name, streetLine,
                    properties.optString("district", ""), properties.optString("city", ""),
                    properties.optString("county", ""), properties.optString("state", ""),
                    properties.optString("postcode", ""), properties.optString("country", ""));
            results.add(new SearchResult(name, address.isEmpty() ? "OpenStreetMap 地点" : address,
                    latitude, longitude, "OpenStreetMap · Photon"));
        }
        return results;
    }

    /** Parses the JSON array returned by Nominatim's jsonv2 format. */
    public static List<SearchResult> parseNominatim(String json) throws JSONException {
        JSONArray array = new JSONArray(json);
        List<SearchResult> results = new ArrayList<>();
        for (int i = 0; i < array.length() && results.size() < 8; i++) {
            JSONObject item = array.optJSONObject(i);
            if (item == null) {
                continue;
            }
            double latitude;
            double longitude;
            try {
                latitude = Double.parseDouble(item.optString("lat", ""));
                longitude = Double.parseDouble(item.optString("lon", ""));
            } catch (NumberFormatException e) {
                continue;
            }
            if (!valid(latitude, longitude)) {
                continue;
            }
            String display = item.optString("display_name", "").trim();
            String name = item.optString("name", "").trim();
            if (name.isEmpty()) {
                int comma = display.indexOf(',');
                name = comma > 0 ? display.substring(0, comma).trim() : display;
            }
            if (name.isEmpty()) {
                continue;
            }
            results.add(new SearchResult(name, display, latitude, longitude, "OpenStreetMap · Nominatim"));
        }
        return results;
    }

    private static boolean valid(double latitude, double longitude) {
        return Double.isFinite(latitude) && Double.isFinite(longitude)
                && latitude >= -90.0 && latitude <= 90.0
                && longitude >= -180.0 && longitude <= 180.0;
    }

    private static String joinAddress(String placeName, String... values) {
        StringBuilder builder = new StringBuilder();
        List<String> seen = new ArrayList<>();
        for (String raw : values) {
            if (raw == null) {
                continue;
            }
            String value = raw.trim();
            if (value.isEmpty() || seen.contains(value)) {
                continue;
            }
            if (placeName.contains(value)) {
                continue;
            }
            boolean contained = false;
            for (String existing : seen) {
                if (existing.contains(value)) {
                    contained = true;
                    break;
                }
            }
            if (contained) {
                continue;
            }
            seen.add(value);
            if (builder.length() > 0) {
                builder.append(" · ");
            }
            builder.append(value);
        }
        return builder.toString();
    }
}
