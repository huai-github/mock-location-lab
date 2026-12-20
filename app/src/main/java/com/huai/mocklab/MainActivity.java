package com.huai.mocklab;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Single-screen control panel for authorized location-software testing.
 * All UI is built in code to keep the APK small and dependency-free.
 */
public final class MainActivity extends Activity {
    private static final String PREFS = "mocklab_draft_v1";
    private static final String KEY_ROUTE_MODE = "route_mode";
    private static final String KEY_LAT = "lat";
    private static final String KEY_LON = "lon";
    private static final String KEY_ALT = "alt";
    private static final String KEY_ACC = "acc";
    private static final String KEY_INTERVAL = "interval";
    private static final String KEY_SPEED = "speed";
    private static final String KEY_LOOP = "loop";
    private static final String KEY_ROUTE = "route";
    private static final int REQ_PERMISSIONS = 4101;
    private static final int MAX_WAYPOINTS = 24;
    private static final int DEFAULT_INTERVAL_MS = 100;
    private static final int MIN_INTERVAL_MS = 100;
    private static final int MAX_INTERVAL_MS = 10_000;

    private static final String[] PRESET_LABELS = {
            "济南 · 浪潮产业园M01楼", "北京 · 天安门", "上海 · 人民广场", "深圳 · 市民中心",
            "成都 · 天府广场", "杭州 · 西湖"
    };
    private static final double[][] PRESET_COORDS = {
            {DefaultLocations.WAVE_LAT, DefaultLocations.WAVE_LON},
            {39.908722, 116.397499},
            {31.230416, 121.473701},
            {22.543099, 114.057868},
            {30.657349, 104.065837},
            {30.248963, 120.143333}
    };
    private static final double[][] SAMPLE_SQUARE = {
            {39.90860, 116.39700}, {39.90920, 116.39700},
            {39.90920, 116.39800}, {39.90860, 116.39800}
    };
    private static final double[][] SAMPLE_BUND = {
            {31.24100, 121.49000}, {31.23850, 121.49100},
            {31.23600, 121.49200}, {31.23350, 121.49250}
    };

    private SharedPreferences prefs;
    private FavoriteStore favoriteStore;
    private final List<FavoritePlace> favorites = new ArrayList<>();
    private final Handler uiHandler = new Handler(Looper.getMainLooper());

    private boolean routeMode = false;
    private boolean loop = true;
    private boolean syncingFields = false;
    private double draftLat = 39.908722;
    private double draftLon = 116.397499;
    private double draftAltitude = 50.0;
    private double draftAccuracy = 5.0;
    private int draftIntervalMs = DEFAULT_INTERVAL_MS;
    private final List<GeoPoint> draftRoute = new ArrayList<>();

    private boolean renderedActive = false;
    private boolean idleRendered = false;
    private String lastControlKey = null;
    private String lastShownError = null;

    private TextView statusPill;
    private TextView telemetry;
    private TextView latValue;
    private TextView lonValue;
    private TrajectoryMapView mapView;
    private EditText mapSearchInput;
    private LinearLayout searchResultsBox;
    private PlaceSearchService placeSearchService;
    private final List<SearchResult> searchResults = new ArrayList<>();
    private int searchGeneration = 0;
    private ProgressBar routeProgress;
    private LinearLayout favoritesBox;
    private TextView favoriteCount;
    private TextView readinessTag;
    private CheckRow permissionRow;
    private CheckRow mockRow;
    private TextView modeStaticTab;
    private TextView modeRouteTab;
    private LinearLayout staticPanel;
    private LinearLayout routePanel;
    private LinearLayout waypointsBox;
    private TextView routeSummary;
    private TextView footnote;
    private TextView loopToggle;
    private EditText latInput;
    private EditText lonInput;
    private EditText speedInput;
    private EditText altitudeInput;
    private EditText accuracyInput;
    private EditText intervalInput;
    private TextView startButton;
    private LinearLayout activeControls;
    private TextView pauseButton;
    private TextView updateButton;
    private TextView stopButton;

    private static final class CheckRow {
        LinearLayout root;
        TextView badge;
        TextView title;
        TextView status;
        TextView action;
    }

    private static final class Config {
        double latitude;
        double longitude;
        double altitude;
        double accuracy;
        int intervalMs;
        boolean routeMode;
        boolean loop;
        double speedMps;
        List<GeoPoint> points;
    }

    private final TextWatcher draftWatcher = new TextWatcher() {
        @Override
        public void beforeTextChanged(CharSequence s, int start, int count, int after) {
        }

        @Override
        public void onTextChanged(CharSequence s, int start, int before, int count) {
        }

        @Override
        public void afterTextChanged(Editable s) {
            if (syncingFields) {
                return;
            }
            onDraftEdited();
        }
    };

    private final Runnable uiPoll = new Runnable() {
        @Override
        public void run() {
            pollRuntime();
            uiHandler.postDelayed(this, 200);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(Ui.BG);
        getWindow().setNavigationBarColor(Ui.BG);
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        favoriteStore = new FavoriteStore(this);
        favorites.addAll(favoriteStore.load());
        placeSearchService = new PlaceSearchService();
        buildUi();
        loadDraft();
        applyDraftToInputs();
        attachWatchers();
        renderWaypoints();
        styleModeTabs();
        styleLoopToggle();
        updateRouteSummary();
        updateReadinessUi();
        if (routeMode && draftRoute.size() > 1) {
            mapView.fitRoute(draftRoute);
        } else {
            mapView.focusOn(new GeoPoint(draftLat, draftLon), 15f);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateReadinessUi();
        uiHandler.removeCallbacks(uiPoll);
        uiHandler.post(uiPoll);
    }

    @Override
    protected void onPause() {
        uiHandler.removeCallbacks(uiPoll);
        persistDraft();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        uiHandler.removeCallbacks(uiPoll);
        if (placeSearchService != null) {
            placeSearchService.shutdown();
        }
        super.onDestroy();
    }

    // ------------------------------------------------------------------ UI construction

    private int dp(float value) {
        return Ui.dp(this, value);
    }

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Ui.BG);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout content = Ui.vertical(this);
        content.setPadding(dp(20), dp(20), dp(20), dp(126));
        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        content.addView(buildHeader(), Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout readiness = buildReadinessCard();
        content.addView(readiness, Ui.withMargins(Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT), 0, dp(18), 0, 0));
        LinearLayout mapCard = buildMapCard();
        content.addView(mapCard, Ui.withMargins(Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT), 0, dp(14), 0, 0));
        LinearLayout favoritesCard = buildFavoritesCard();
        content.addView(favoritesCard, Ui.withMargins(Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT), 0, dp(14), 0, 0));
        LinearLayout controlCard = buildControlCard();
        content.addView(controlCard, Ui.withMargins(Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT), 0, dp(14), 0, 0));

        LinearLayout dock = buildDock();
        FrameLayout.LayoutParams dockParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        root.addView(dock, dockParams);
        setContentView(root);
    }

    private View buildHeader() {
        LinearLayout header = Ui.vertical(this);
        TextView eyebrow = Ui.text(this, "MOCK LOCATION LAB  /  ANDROID", 10.5f, Ui.ACCENT, Ui.MONO_BOLD);
        eyebrow.setLetterSpacing(0.08f);
        TextView title = Ui.text(this, "虚拟定位测试台", 29f, Ui.TEXT, Ui.BOLD);
        TextView subtitle = Ui.text(this, "官方模拟位置接口 · 仅用于已授权的定位软件测试", 13f, Ui.MUTED, Ui.REGULAR);
        header.addView(eyebrow);
        header.addView(title, Ui.withMargins(Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT), 0, dp(9), 0, 0));
        header.addView(subtitle, Ui.withMargins(Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT), 0, dp(9), 0, 0));
        return header;
    }

    private LinearLayout surfaceCard() {
        LinearLayout card = Ui.vertical(this);
        card.setBackground(Ui.stroked(this, Ui.SURFACE, Ui.BORDER, 20, 1));
        card.setPadding(dp(18), dp(17), dp(18), dp(18));
        return card;
    }

    private LinearLayout buildReadinessCard() {
        LinearLayout card = surfaceCard();
        card.setPadding(dp(18), dp(16), dp(18), dp(17));
        LinearLayout top = Ui.horizontal(this);
        TextView title = Ui.text(this, "运行前检查", 15f, Ui.TEXT, Ui.MEDIUM);
        readinessTag = Ui.text(this, "待配置", 11.5f, Ui.AMBER, Ui.MEDIUM);
        top.addView(title, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(readinessTag);
        card.addView(top, Ui.fillWrap());

        permissionRow = makeCheckRow("定位权限");
        permissionRow.action.setOnClickListener(v -> requestRuntimePermissions());
        card.addView(permissionRow.root, Ui.withMargins(Ui.fillWrap(), 0, dp(15), 0, 0));

        mockRow = makeCheckRow("模拟位置应用");
        mockRow.action.setText("去设置");
        mockRow.action.setOnClickListener(v -> {
            toast("请在开发者选项 → 选择模拟位置信息应用 → 选择“虚拟定位测试台”", Toast.LENGTH_LONG);
            openDeveloperSettings();
        });
        card.addView(mockRow.root, Ui.withMargins(Ui.fillWrap(), 0, dp(13), 0, 0));
        return card;
    }

    private CheckRow makeCheckRow(String titleText) {
        CheckRow row = new CheckRow();
        row.root = Ui.horizontal(this);
        row.badge = Ui.text(this, "!", 13f, Ui.AMBER, Ui.BOLD);
        row.badge.setGravity(Gravity.CENTER);
        row.badge.setBackground(Ui.rounded(this, 0xFF3A2C12, 12));
        row.root.addView(row.badge, Ui.lp(dp(24), dp(24)));

        LinearLayout column = Ui.vertical(this);
        row.title = Ui.text(this, titleText, 14f, Ui.TEXT, Ui.MEDIUM);
        row.status = Ui.text(this, "", 12f, Ui.MUTED, Ui.REGULAR);
        column.addView(row.title);
        column.addView(row.status, Ui.withMargins(Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT), 0, dp(4), 0, 0));
        row.action = Ui.clickableText(this, "授权", 12.5f, Ui.ACCENT, Ui.MEDIUM, Gravity.CENTER);
        row.action.setPadding(dp(14), dp(8), dp(14), dp(8));
        row.action.setBackground(Ui.stroked(this, 0xFF0F3238, Ui.withAlpha(Ui.ACCENT, 120), 16, 1));
        row.root.addView(column, Ui.withMargins(Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f), dp(11), 0, dp(8), 0));
        row.root.addView(row.action, Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return row;
    }

    private LinearLayout buildMapCard() {
        LinearLayout card = surfaceCard();
        LinearLayout header = Ui.horizontal(this);
        TextView title = Ui.text(this, "地图选点", 16f, Ui.TEXT, Ui.MEDIUM);
        statusPill = Ui.text(this, "● 待机", 12f, Ui.MUTED, Ui.MEDIUM);
        statusPill.setGravity(Gravity.CENTER);
        statusPill.setPadding(dp(12), dp(6), dp(12), dp(6));
        statusPill.setBackground(Ui.rounded(this, Ui.SURFACE_ALT, 16));
        header.addView(title, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        header.addView(statusPill);
        card.addView(header, Ui.fillWrap());

        LinearLayout searchRow = Ui.horizontal(this);
        mapSearchInput = new EditText(this);
        mapSearchInput.setHint("搜索地点，例如：浪潮产业园、泉城广场");
        mapSearchInput.setTextSize(13.5f);
        mapSearchInput.setTextColor(Ui.TEXT);
        mapSearchInput.setHintTextColor(Ui.DIM);
        mapSearchInput.setTypeface(Ui.REGULAR);
        mapSearchInput.setSingleLine(true);
        mapSearchInput.setGravity(Gravity.CENTER_VERTICAL);
        mapSearchInput.setBackground(Ui.stroked(this, Ui.FIELD, Ui.BORDER, 12, 1));
        mapSearchInput.setPadding(dp(13), 0, dp(13), 0);
        mapSearchInput.setInputType(InputType.TYPE_CLASS_TEXT);
        mapSearchInput.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        mapSearchInput.setContentDescription("地图地点搜索框");
        mapSearchInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH
                    || (event != null && event.getKeyCode() == android.view.KeyEvent.KEYCODE_ENTER
                    && event.getAction() == android.view.KeyEvent.ACTION_DOWN)) {
                performMapSearch();
                return true;
            }
            return false;
        });
        searchRow.addView(mapSearchInput, Ui.withMargins(Ui.lp(0, dp(46), 1f), 0, 0, 0, 0));
        TextView searchButton = Ui.clickableText(this, "搜索", 13f, Ui.ACCENT_INK, Ui.BOLD, Gravity.CENTER);
        searchButton.setPadding(dp(14), 0, dp(14), 0);
        searchButton.setBackground(Ui.ripple(this,
                Ui.gradient(this, new int[]{0xFF2DD4BF, 0xFF5EEAD4}, 12), 12, 0x66FFFFFF));
        searchButton.setContentDescription("搜索地图地点");
        searchButton.setOnClickListener(v -> performMapSearch());
        searchRow.addView(searchButton, Ui.withMargins(Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, dp(46)),
                dp(8), 0, 0, 0));
        card.addView(searchRow, Ui.withMargins(Ui.fillWrap(), 0, dp(13), 0, 0));

        searchResultsBox = Ui.vertical(this);
        searchResultsBox.setBackground(Ui.stroked(this, 0xFF0D1B2D, 0xFF223A53, 14, 1));
        searchResultsBox.setPadding(dp(6), dp(6), dp(6), dp(6));
        searchResultsBox.setVisibility(View.GONE);
        card.addView(searchResultsBox, Ui.withMargins(Ui.fillWrap(), 0, dp(8), 0, 0));

        FrameLayout mapFrame = new FrameLayout(this);
        mapView = new TrajectoryMapView(this);
        mapView.setOnPointSelectedListener(this::onMapPointSelected);
        mapFrame.addView(mapView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout zoomBox = Ui.vertical(this);
        TextView zoomIn = makeMapControl("＋", 19f, Ui.TEXT, "放大地图");
        zoomIn.setOnClickListener(v -> mapView.zoomIn());
        TextView zoomOut = makeMapControl("－", 19f, Ui.TEXT, "缩小地图");
        zoomOut.setOnClickListener(v -> mapView.zoomOut());
        TextView recenter = makeMapControl("定位", 11.5f, Ui.ACCENT, "回到当前选点");
        recenter.setOnClickListener(v -> recenterMap());
        zoomBox.addView(zoomIn, Ui.lp(dp(42), dp(42)));
        zoomBox.addView(zoomOut, Ui.withMargins(Ui.lp(dp(42), dp(42)), 0, dp(5), 0, 0));
        zoomBox.addView(recenter, Ui.withMargins(Ui.lp(dp(42), dp(42)), 0, dp(5), 0, 0));
        FrameLayout.LayoutParams zoomParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.END);
        zoomParams.setMargins(0, dp(54), dp(10), 0);
        mapFrame.addView(zoomBox, zoomParams);

        TextView attribution = Ui.clickableText(this, "© OpenStreetMap 贡献者", 9.5f,
                0xFFE8F1FA, Ui.REGULAR, Gravity.CENTER);
        attribution.setPadding(dp(7), dp(4), dp(7), dp(4));
        attribution.setBackground(Ui.rounded(this, 0xCC081726, 8));
        attribution.setContentDescription("OpenStreetMap 版权说明");
        attribution.setOnClickListener(v -> openOsmCopyright());
        FrameLayout.LayoutParams attributionParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.END);
        attributionParams.setMargins(0, 0, dp(8), dp(8));
        mapFrame.addView(attribution, attributionParams);

        card.addView(mapFrame, Ui.withMargins(Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(306)),
                0, dp(14), 0, 0));

        LinearLayout coordinates = Ui.horizontal(this);
        coordinates.setGravity(Gravity.TOP);
        LinearLayout latColumn = Ui.vertical(this);
        TextView latLabel = Ui.text(this, "纬度 LATITUDE", 10.5f, Ui.MUTED, Ui.MEDIUM);
        latLabel.setLetterSpacing(0.06f);
        latValue = Ui.text(this, "—", 16.5f, Ui.TEXT, Ui.MONO_BOLD);
        latColumn.addView(latLabel);
        latColumn.addView(latValue, Ui.withMargins(Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT), 0, dp(7), 0, 0));
        coordinates.addView(latColumn, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.92f));

        LinearLayout lonColumn = Ui.vertical(this);
        TextView lonLabel = Ui.text(this, "经度 LONGITUDE", 10.5f, Ui.MUTED, Ui.MEDIUM);
        lonLabel.setLetterSpacing(0.06f);
        lonValue = Ui.text(this, "—", 16.5f, Ui.TEXT, Ui.MONO_BOLD);
        lonColumn.addView(lonLabel);
        lonColumn.addView(lonValue, Ui.withMargins(Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT), 0, dp(7), 0, 0));
        coordinates.addView(lonColumn, Ui.withMargins(Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.08f),
                dp(12), 0, 0, 0));
        card.addView(coordinates, Ui.withMargins(Ui.fillWrap(), 0, dp(16), 0, 0));

        telemetry = Ui.text(this, "", 11.5f, Ui.MUTED, Ui.MONO);
        card.addView(telemetry, Ui.withMargins(Ui.fillWrap(), 0, dp(13), 0, 0));

        routeProgress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        routeProgress.setMax(1000);
        routeProgress.setIndeterminate(false);
        routeProgress.setProgressTintList(ColorStateList.valueOf(Ui.ACCENT));
        routeProgress.setProgressBackgroundTintList(ColorStateList.valueOf(0xFF1A3149));
        routeProgress.setVisibility(View.GONE);
        card.addView(routeProgress, Ui.withMargins(Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(6)),
                0, dp(11), 0, 0));
        return card;
    }

    private TextView makeMapControl(String label, float sizeSp, int color, String description) {
        TextView button = Ui.clickableText(this, label, sizeSp, color, Ui.MEDIUM, Gravity.CENTER);
        button.setBackground(Ui.ripple(this,
                Ui.stroked(this, 0xE60B1D30, Ui.withAlpha(Ui.TEXT, 80), 11, 1), 11, Ui.withAlpha(Ui.ACCENT, 90)));
        button.setElevation(dp(2));
        button.setContentDescription(description);
        return button;
    }

    // ------------------------------------------------------------------ Map place search

    private void performMapSearch() {
        if (mapSearchInput == null || placeSearchService == null) {
            return;
        }
        final String query = mapSearchInput.getText().toString().trim();
        if (query.isEmpty()) {
            toast("请输入要搜索的地点名称或关键字", Toast.LENGTH_SHORT);
            mapSearchInput.requestFocus();
            return;
        }
        hideSearchKeyboard();
        final int generation = ++searchGeneration;
        final GeoPoint directCoordinate = parseCoordinateQuery(query);
        searchResults.clear();
        searchResults.addAll(findLocalSearchResults(query, directCoordinate));
        if (directCoordinate != null) {
            renderSearchResults("已识别为经纬度坐标 · 点击结果即可定位", Ui.DIM);
            return;
        }
        renderSearchResults(searchResults.isEmpty()
                ? "正在搜索在线地点…" : "已找到本地匹配，正在搜索更多在线结果…", Ui.ACCENT);
        GeoPoint bias = mapView.getViewCenter();
        placeSearchService.search(query, bias.latitude, bias.longitude, (online, error) -> {
            if (generation != searchGeneration || isFinishing() || isDestroyed()) {
                return;
            }
            if (error != null) {
                if (searchResults.isEmpty()) {
                    renderSearchResults("搜索失败：" + error + "。也可直接输入经纬度或选用常用地点。", Ui.AMBER);
                } else {
                    renderSearchResults("在线搜索暂不可用，已显示本地匹配结果", Ui.AMBER);
                }
                return;
            }
            for (SearchResult item : online) {
                if (searchResults.size() >= 8) {
                    break;
                }
                // Avoid showing the same physical place twice when a local
                // favorite/preset is also present in OpenStreetMap.
                if (!containsNearby(searchResults, item.latitude, item.longitude, 2e-4)) {
                    searchResults.add(item);
                }
            }
            if (searchResults.isEmpty()) {
                renderSearchResults("未找到相关地点，可尝试更具体的关键字，或直接输入经纬度", Ui.MUTED);
            } else if (online.isEmpty()) {
                renderSearchResults("已显示本地匹配结果 · 点击结果即可选点", Ui.DIM);
            } else {
                renderSearchResults(String.format(Locale.US, "共 %d 个结果 · 点击结果即可选点", searchResults.size()), Ui.DIM);
            }
        });
    }

    List<SearchResult> findLocalSearchResults(String query, GeoPoint directCoordinate) {
        List<SearchResult> found = new ArrayList<>();
        if (directCoordinate != null) {
            found.add(new SearchResult(
                    String.format(Locale.US, "坐标 %.6f, %.6f", directCoordinate.latitude, directCoordinate.longitude),
                    "", directCoordinate.latitude, directCoordinate.longitude, "直接输入坐标"));
            return found;
        }
        String needle = normalizeSearchText(query);
        if (needle.isEmpty()) {
            return found;
        }
        for (FavoritePlace place : favorites) {
            if (normalizeSearchText(place.name).contains(needle)
                    && !containsNearby(found, place.latitude, place.longitude, 5e-6)) {
                found.add(new SearchResult(place.name, "", place.latitude, place.longitude, "常用地点"));
                if (found.size() >= 8) {
                    return found;
                }
            }
        }
        for (int i = 0; i < PRESET_LABELS.length; i++) {
            if (normalizeSearchText(PRESET_LABELS[i]).contains(needle)
                    && !containsNearby(found, PRESET_COORDS[i][0], PRESET_COORDS[i][1], 5e-6)) {
                found.add(new SearchResult(PRESET_LABELS[i], "", PRESET_COORDS[i][0], PRESET_COORDS[i][1],
                        "快速选择坐标"));
                if (found.size() >= 8) {
                    break;
                }
            }
        }
        return found;
    }

    private static String normalizeSearchText(String text) {
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isWhitespace(c) || c == '·' || c == '•' || c == '-' || c == '_') {
                continue;
            }
            builder.append(Character.toLowerCase(c));
        }
        return builder.toString();
    }

    private static GeoPoint parseCoordinateQuery(String query) {
        if (query == null) {
            return null;
        }
        String normalized = query.trim().replace('，', ',').replace('；', ',').replace(';', ',');
        String[] parts = normalized.split("\\s*,\\s*|\\s+");
        if (parts.length != 2) {
            return null;
        }
        Double latitude = parseLooseDouble(parts[0]);
        Double longitude = parseLooseDouble(parts[1]);
        if (latitude == null || longitude == null
                || latitude < -90.0 || latitude > 90.0 || longitude < -180.0 || longitude > 180.0) {
            return null;
        }
        return new GeoPoint(latitude, longitude);
    }

    private static boolean containsNearby(List<SearchResult> results, double latitude, double longitude, double tolerance) {
        for (SearchResult item : results) {
            if (Math.abs(item.latitude - latitude) <= tolerance
                    && Math.abs(item.longitude - longitude) <= tolerance) {
                return true;
            }
        }
        return false;
    }

    private void renderSearchResults(String footer, int footerColor) {
        if (searchResultsBox == null) {
            return;
        }
        searchResultsBox.removeAllViews();
        if (searchResults.isEmpty() && footer == null) {
            searchResultsBox.setVisibility(View.GONE);
            return;
        }
        searchResultsBox.setVisibility(View.VISIBLE);
        for (int i = 0; i < searchResults.size(); i++) {
            final int index = i;
            SearchResult result = searchResults.get(i);
            LinearLayout row = Ui.vertical(this);
            row.setClickable(true);
            row.setFocusable(true);
            row.setContentDescription("搜索结果：" + result.name);
            row.setPadding(dp(10), dp(8), dp(10), dp(8));
            row.setBackground(Ui.ripple(this,
                    Ui.rounded(this, i == 0 ? 0x122DD4BF : 0x00000000, 11), 11, Ui.withAlpha(Ui.ACCENT, 60)));
            row.setOnClickListener(v -> onSearchResultSelected(index));

            LinearLayout titleRow = Ui.horizontal(this);
            TextView dot = Ui.text(this, "●", 7f, Ui.ACCENT, Ui.REGULAR);
            dot.setGravity(Gravity.CENTER);
            titleRow.addView(dot, Ui.lp(dp(14), dp(18)));
            TextView name = Ui.text(this, result.name, 13.5f, Ui.TEXT, Ui.MEDIUM);
            titleRow.addView(name, Ui.withMargins(Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                    dp(7), 0, 0, 0));
            row.addView(titleRow, Ui.fillWrap());
            if (!result.address.isEmpty()) {
                TextView address = Ui.text(this, result.address, 11f, Ui.MUTED, Ui.REGULAR);
                address.setMaxLines(2);
                row.addView(address, Ui.withMargins(Ui.fillWrap(), dp(21), dp(3), 0, 0));
            }
            String meta = String.format(Locale.US, "%.6f, %.6f", result.latitude, result.longitude);
            if (!result.source.isEmpty()) {
                meta += " · " + result.source;
            }
            TextView metaView = Ui.text(this, meta, 10f, Ui.DIM, Ui.MONO);
            row.addView(metaView, Ui.withMargins(Ui.fillWrap(), dp(21), dp(3), 0, 0));
            searchResultsBox.addView(row, Ui.withMargins(Ui.fillWrap(), 0, 0, 0, dp(1)));
        }
        if (footer != null) {
            TextView footerView = Ui.text(this, footer, 11f, footerColor, Ui.REGULAR);
            footerView.setPadding(dp(10), dp(8), dp(10), dp(6));
            searchResultsBox.addView(footerView, Ui.fillWrap());
        }
    }

    private void onSearchResultSelected(int index) {
        if (index < 0 || index >= searchResults.size()) {
            return;
        }
        SearchResult result = searchResults.get(index);
        searchGeneration++;
        searchResults.clear();
        if (searchResultsBox != null) {
            searchResultsBox.removeAllViews();
            searchResultsBox.setVisibility(View.GONE);
        }
        mapSearchInput.setText(result.name);
        mapSearchInput.clearFocus();
        hideSearchKeyboard();
        draftLat = result.latitude;
        draftLon = result.longitude;
        syncingFields = true;
        latInput.setText(String.format(Locale.US, "%.6f", draftLat));
        lonInput.setText(String.format(Locale.US, "%.6f", draftLon));
        syncingFields = false;
        latInput.setError(null);
        lonInput.setError(null);
        if (MockLocationService.getState().active) {
            toast("已选取搜索结果“" + result.name + "”，点击底部“更新”后生效", Toast.LENGTH_SHORT);
            return;
        }
        refreshPreview();
        mapView.focusOn(result.point(), Math.max(mapView.getZoom(), 16f));
        toast("已定位到：" + result.name, Toast.LENGTH_SHORT);
    }

    private void hideSearchKeyboard() {
        if (mapSearchInput == null) {
            return;
        }
        InputMethodManager manager = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (manager != null) {
            manager.hideSoftInputFromWindow(mapSearchInput.getWindowToken(), 0);
        }
    }

    private LinearLayout buildFavoritesCard() {
        LinearLayout card = surfaceCard();
        card.setPadding(dp(18), dp(16), dp(18), dp(16));
        LinearLayout header = Ui.horizontal(this);
        TextView title = Ui.text(this, "常用地点", 16f, Ui.TEXT, Ui.MEDIUM);
        favoriteCount = Ui.text(this, "0 / 50", 11f, Ui.MUTED, Ui.MONO);
        TextView saveButton = Ui.clickableText(this, "＋ 保存当前点", 12f, Ui.ACCENT, Ui.MEDIUM, Gravity.CENTER);
        saveButton.setPadding(dp(11), dp(8), dp(11), dp(8));
        saveButton.setBackground(Ui.stroked(this, 0xFF0F3238, Ui.withAlpha(Ui.ACCENT, 130), 14, 1));
        saveButton.setOnClickListener(v -> showSaveFavoriteDialog());
        header.addView(title);
        header.addView(favoriteCount, Ui.withMargins(Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                dp(8), 0, dp(4), 0));
        header.addView(saveButton);
        card.addView(header, Ui.fillWrap());
        favoritesBox = Ui.vertical(this);
        card.addView(favoritesBox, Ui.withMargins(Ui.fillWrap(), 0, dp(13), 0, 0));
        renderFavorites();
        return card;
    }

    private void renderFavorites() {
        if (favoritesBox == null) {
            return;
        }
        favoritesBox.removeAllViews();
        favoriteCount.setText(String.format(Locale.US, "%d / %d", favorites.size(), FavoriteStore.MAX_FAVORITES));
        if (favorites.isEmpty()) {
            TextView empty = Ui.text(this, "还没有保存的地点。\n在地图上点选或输入经纬度后，点击右上角“保存当前点”。",
                    12f, Ui.DIM, Ui.REGULAR);
            favoritesBox.addView(empty, Ui.fillWrap());
            return;
        }
        for (int i = 0; i < favorites.size(); i++) {
            final int index = i;
            FavoritePlace place = favorites.get(i);
            LinearLayout row = Ui.vertical(this);
            row.setBackground(Ui.stroked(this, Ui.SURFACE_ALT, 0xFF22384F, 12, 1));
            row.setPadding(dp(10), dp(8), dp(7), dp(9));
            LinearLayout top = Ui.horizontal(this);
            TextView star = Ui.text(this, "★", 13f, Ui.AMBER, Ui.REGULAR);
            star.setGravity(Gravity.CENTER);
            top.addView(star, Ui.lp(dp(24), dp(24)));
            TextView name = Ui.text(this, place.name, 13.5f, Ui.TEXT, Ui.MEDIUM);
            top.addView(name, Ui.withMargins(Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                    dp(6), 0, dp(4), 0));
            TextView use = Ui.clickableText(this, "选用", 11.5f, Ui.ACCENT, Ui.MEDIUM, Gravity.CENTER);
            use.setPadding(dp(9), dp(6), dp(9), dp(6));
            use.setBackground(Ui.rounded(this, 0xFF103332, 9));
            use.setOnClickListener(v -> useFavorite(index));
            TextView delete = Ui.clickableText(this, "删除", 11.5f, Ui.DANGER, Ui.MEDIUM, Gravity.CENTER);
            delete.setPadding(dp(8), dp(6), dp(8), dp(6));
            delete.setOnClickListener(v -> deleteFavorite(index));
            top.addView(use);
            top.addView(delete, Ui.withMargins(Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT), dp(3), 0, 0, 0));
            row.addView(top, Ui.fillWrap());
            TextView coordinates = Ui.text(this, String.format(Locale.US, "%.6f, %.6f",
                    place.latitude, place.longitude), 11f, Ui.MUTED, Ui.MONO);
            row.addView(coordinates, Ui.withMargins(Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT), dp(30), dp(3), 0, 0));
            favoritesBox.addView(row, Ui.withMargins(Ui.fillWrap(), 0, 0, 0, dp(7)));
        }
    }

    private void showSaveFavoriteDialog() {
        final GeoPoint point;
        SessionState state = MockLocationService.getState();
        if (state.active) {
            point = new GeoPoint(state.latitude, state.longitude);
        } else {
            point = readTypedGeoPoint();
            if (point == null) {
                return;
            }
        }
        final double saveLat = point.latitude;
        final double saveLon = point.longitude;

        EditText nameInput = new EditText(this);
        nameInput.setSingleLine(true);
        nameInput.setHint("例如：家、公司、测试点 A");
        nameInput.setFilters(new InputFilter[]{new InputFilter.LengthFilter(FavoritePlace.MAX_NAME_LENGTH)});
        nameInput.setTextColor(Ui.TEXT);
        nameInput.setHintTextColor(Ui.DIM);
        nameInput.setTextSize(15f);
        nameInput.setTypeface(Ui.MEDIUM);
        nameInput.setPadding(dp(14), dp(12), dp(14), dp(12));
        nameInput.setBackground(Ui.stroked(this, Ui.FIELD, Ui.withAlpha(Ui.ACCENT, 150), 12, 1));

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("保存常用地点")
                .setMessage(String.format(Locale.US, "坐标 %.6f, %.6f", saveLat, saveLon))
                .setView(nameInput)
                .setPositiveButton("保存", null)
                .setNegativeButton("取消", null)
                .create();
        dialog.setOnShowListener(unused -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String name = nameInput.getText().toString().trim();
                    if (name.isEmpty()) {
                        nameInput.setError("请输入地点名称");
                        return;
                    }
                    FavoritePlace replacement;
                    try {
                        replacement = new FavoritePlace(name, saveLat, saveLon);
                    } catch (IllegalArgumentException e) {
                        nameInput.setError(e.getMessage());
                        return;
                    }
                    int existing = -1;
                    for (int i = 0; i < favorites.size(); i++) {
                        if (favorites.get(i).name.equalsIgnoreCase(replacement.name)) {
                            existing = i;
                            break;
                        }
                    }
                    if (existing >= 0) {
                        favorites.set(existing, replacement);
                        favoriteStore.save(favorites);
                        renderFavorites();
                        dialog.dismiss();
                        toast("已更新地点“" + replacement.name + "”的坐标", Toast.LENGTH_SHORT);
                        return;
                    }
                    if (favorites.size() >= FavoriteStore.MAX_FAVORITES) {
                        dialog.dismiss();
                        toast("最多保存 " + FavoriteStore.MAX_FAVORITES + " 个常用地点，请先删除不再使用的地点",
                                Toast.LENGTH_LONG);
                        return;
                    }
                    favorites.add(replacement);
                    favoriteStore.save(favorites);
                    renderFavorites();
                    dialog.dismiss();
                    toast("已保存地点“" + replacement.name + "”", Toast.LENGTH_SHORT);
                }));
        dialog.show();
        nameInput.requestFocus();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        }
    }

    private void useFavorite(int index) {
        if (index < 0 || index >= favorites.size()) {
            return;
        }
        FavoritePlace place = favorites.get(index);
        draftLat = place.latitude;
        draftLon = place.longitude;
        syncingFields = true;
        latInput.setText(String.format(Locale.US, "%.6f", draftLat));
        lonInput.setText(String.format(Locale.US, "%.6f", draftLon));
        syncingFields = false;
        latInput.setError(null);
        lonInput.setError(null);
        if (MockLocationService.getState().active) {
            toast("已填入“" + place.name + "”，点击底部“更新”后生效", Toast.LENGTH_SHORT);
            return;
        }
        refreshPreview();
        mapView.focusOn(place.point(), Math.max(mapView.getZoom(), 15f));
        toast(routeMode ? "已填入“" + place.name + "”，可添加为途经点" : "已选用地点“" + place.name + "”",
                Toast.LENGTH_SHORT);
    }

    private void deleteFavorite(int index) {
        if (index < 0 || index >= favorites.size()) {
            return;
        }
        FavoritePlace removed = favorites.remove(index);
        favoriteStore.save(favorites);
        renderFavorites();
        toast("已删除地点“" + removed.name + "”", Toast.LENGTH_SHORT);
    }

    private void onMapPointSelected(GeoPoint point) {
        draftLat = point.latitude;
        draftLon = point.longitude;
        syncingFields = true;
        latInput.setText(String.format(Locale.US, "%.6f", draftLat));
        lonInput.setText(String.format(Locale.US, "%.6f", draftLon));
        syncingFields = false;
        latInput.setError(null);
        lonInput.setError(null);
        if (MockLocationService.getState().active) {
            toast("已记录地图选点，点击底部“更新”后生效", Toast.LENGTH_SHORT);
            return;
        }
        refreshPreview();
    }

    private void applyTypedCoordinates() {
        GeoPoint point = readTypedGeoPoint();
        if (point == null) {
            return;
        }
        draftLat = point.latitude;
        draftLon = point.longitude;
        if (MockLocationService.getState().active) {
            toast("模拟运行中，点击底部“更新”后应用新坐标", Toast.LENGTH_SHORT);
            return;
        }
        refreshPreview();
        mapView.focusOn(point, Math.max(mapView.getZoom(), 15f));
        toast(routeMode ? "已定位输入坐标，可添加为途经点" : "已定位到输入坐标", Toast.LENGTH_SHORT);
    }

    private GeoPoint readTypedGeoPoint() {
        clearCoordinateErrors();
        Double lat = parseLooseDouble(latInput.getText().toString());
        if (lat == null || lat < -90.0 || lat > 90.0) {
            latInput.setError("纬度需为 -90 到 90 之间的数值");
            latInput.requestFocus();
            toast("请检查纬度输入", Toast.LENGTH_SHORT);
            return null;
        }
        Double lon = parseLooseDouble(lonInput.getText().toString());
        if (lon == null || lon < -180.0 || lon > 180.0) {
            lonInput.setError("经度需为 -180 到 180 之间的数值");
            lonInput.requestFocus();
            toast("请检查经度输入", Toast.LENGTH_SHORT);
            return null;
        }
        return new GeoPoint(lat, lon);
    }

    private void clearCoordinateErrors() {
        if (latInput != null) {
            latInput.setError(null);
        }
        if (lonInput != null) {
            lonInput.setError(null);
        }
    }

    private void recenterMap() {
        if (mapView == null) {
            return;
        }
        SessionState state = MockLocationService.getState();
        GeoPoint target = state.active
                ? new GeoPoint(state.latitude, state.longitude)
                : new GeoPoint(draftLat, draftLon);
        mapView.focusOn(target, Math.max(mapView.getZoom(), 15f));
    }

    private void openOsmCopyright() {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.openstreetmap.org/copyright")));
        } catch (ActivityNotFoundException | SecurityException e) {
            toast("请访问 openstreetmap.org/copyright 查看地图版权说明", Toast.LENGTH_SHORT);
        }
    }

    private LinearLayout buildControlCard() {
        LinearLayout card = surfaceCard();
        LinearLayout header = Ui.horizontal(this);
        TextView title = Ui.text(this, "模拟设置", 16f, Ui.TEXT, Ui.MEDIUM);
        TextView tag = Ui.text(this, "LOCAL PLAYBACK", 9.5f, Ui.DIM, Ui.MONO_BOLD);
        tag.setLetterSpacing(0.06f);
        header.addView(title, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        header.addView(tag);
        card.addView(header, Ui.fillWrap());

        LinearLayout tabs = Ui.horizontal(this);
        tabs.setBackground(Ui.stroked(this, 0xFF0B1628, 0xFF1B3048, 14, 1));
        tabs.setPadding(dp(4), dp(4), dp(4), dp(4));
        modeStaticTab = makeTab("定点定位");
        modeRouteTab = makeTab("路线轨迹");
        tabs.addView(modeStaticTab, Ui.lp(0, dp(40), 1f));
        tabs.addView(modeRouteTab, Ui.withMargins(Ui.lp(0, dp(40), 1f), dp(4), 0, 0, 0));
        modeStaticTab.setOnClickListener(v -> setRouteMode(false));
        modeRouteTab.setOnClickListener(v -> setRouteMode(true));
        card.addView(tabs, Ui.withMargins(Ui.fillWrap(), 0, dp(14), 0, 0));

        latInput = Ui.numberField(this, "39.908722", true, true);
        lonInput = Ui.numberField(this, "116.397499", true, true);
        LinearLayout coordinateRow = Ui.horizontal(this);
        coordinateRow.setGravity(Gravity.TOP);
        LinearLayout latColumn = Ui.vertical(this);
        latColumn.addView(Ui.text(this, "纬度 LAT", 11f, Ui.MUTED, Ui.MEDIUM));
        latColumn.addView(latInput, Ui.withMargins(Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)),
                0, dp(6), 0, 0));
        coordinateRow.addView(latColumn, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout lonColumn = Ui.vertical(this);
        lonColumn.addView(Ui.text(this, "经度 LON", 11f, Ui.MUTED, Ui.MEDIUM));
        lonColumn.addView(lonInput, Ui.withMargins(Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)),
                0, dp(6), 0, 0));
        coordinateRow.addView(lonColumn, Ui.withMargins(Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                dp(12), 0, 0, 0));
        card.addView(coordinateRow, Ui.withMargins(Ui.fillWrap(), 0, dp(16), 0, 0));

        TextView applyCoordinates = Ui.clickableText(this, "定位到输入坐标", 12.5f, Ui.ACCENT,
                Ui.MEDIUM, Gravity.CENTER);
        applyCoordinates.setPadding(dp(10), dp(11), dp(10), dp(11));
        applyCoordinates.setBackground(Ui.stroked(this, 0xFF0F2C34, Ui.withAlpha(Ui.ACCENT, 110), 12, 1));
        applyCoordinates.setOnClickListener(v -> applyTypedCoordinates());
        card.addView(applyCoordinates, Ui.withMargins(Ui.fillWrap(), 0, dp(11), 0, 0));

        staticPanel = buildStaticPanel();
        routePanel = buildRoutePanel();
        card.addView(staticPanel);
        card.addView(routePanel);

        View divider = new View(this);
        divider.setBackgroundColor(0xFF1C2D42);
        card.addView(divider, Ui.withMargins(Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)), 0, dp(18), 0, 0));

        TextView paramsTitle = Ui.text(this, "推送参数", 13f, Ui.TEXT, Ui.MEDIUM);
        card.addView(paramsTitle, Ui.withMargins(Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT), 0, dp(16), 0, 0));

        altitudeInput = Ui.numberField(this, "50", true, true);
        accuracyInput = Ui.numberField(this, "5", true, false);
        intervalInput = Ui.numberField(this, String.valueOf(DEFAULT_INTERVAL_MS), false, false);
        intervalInput.setTypeface(Ui.MONO);
        LinearLayout paramsRow = Ui.horizontal(this);
        paramsRow.setGravity(Gravity.TOP);
        paramsRow.addView(parameterColumn("海拔 (m)", altitudeInput), Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        paramsRow.addView(parameterColumn("精度 (m)", accuracyInput),
                Ui.withMargins(Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f), dp(10), 0, 0, 0));
        paramsRow.addView(parameterColumn("间隔 (ms)", intervalInput),
                Ui.withMargins(Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f), dp(10), 0, 0, 0));
        card.addView(paramsRow, Ui.withMargins(Ui.fillWrap(), 0, dp(11), 0, 0));

        footnote = Ui.text(this, "", 11.5f, Ui.DIM, Ui.REGULAR);
        card.addView(footnote, Ui.withMargins(Ui.fillWrap(), 0, dp(14), 0, 0));
        return card;
    }

    private LinearLayout buildStaticPanel() {
        LinearLayout panel = Ui.vertical(this);
        panel.setLayoutParams(Ui.withMargins(Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT), 0, dp(15), 0, 0));
        panel.addView(Ui.text(this, "快速选择测试坐标", 11.5f, Ui.MUTED, Ui.MEDIUM));
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout chips = Ui.horizontal(this);
        for (int i = 0; i < PRESET_LABELS.length; i++) {
            final int index = i;
            TextView chip = makeChip(PRESET_LABELS[i], 0xFFCDEBFF, Ui.SURFACE_ALT, 0xFF2A425E);
            chip.setOnClickListener(v -> applyPreset(index));
            chips.addView(chip, Ui.withMargins(Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT), 0, 0, dp(8), 0));
        }
        scroll.addView(chips);
        panel.addView(scroll, Ui.withMargins(Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT), 0, dp(9), 0, 0));
        TextView hint = Ui.text(this, "可直接修改上方坐标，地图会离线预览当前目标。", 11.5f, Ui.DIM, Ui.REGULAR);
        panel.addView(hint, Ui.withMargins(Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT), 0, dp(10), 0, 0));
        return panel;
    }

    private LinearLayout buildRoutePanel() {
        LinearLayout panel = Ui.vertical(this);
        panel.setLayoutParams(Ui.withMargins(Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT), 0, dp(15), 0, 0));

        TextView addButton = Ui.clickableText(this, "＋ 添加途经点", 13.5f, Ui.ACCENT, Ui.MEDIUM, Gravity.CENTER);
        addButton.setPadding(dp(8), dp(11), dp(8), dp(11));
        addButton.setBackground(Ui.stroked(this, 0xFF0F3036, Ui.withAlpha(Ui.ACCENT, 120), 12, 1));
        addButton.setOnClickListener(v -> addCurrentPoint());
        panel.addView(addButton, Ui.fillWrap());

        routeSummary = Ui.text(this, "", 12f, 0xFFB6C9DE, Ui.REGULAR);
        panel.addView(routeSummary, Ui.withMargins(Ui.fillWrap(), 0, dp(12), 0, 0));

        waypointsBox = Ui.vertical(this);
        panel.addView(waypointsBox, Ui.withMargins(Ui.fillWrap(), 0, dp(9), 0, 0));

        HorizontalScrollView actionScroll = new HorizontalScrollView(this);
        actionScroll.setHorizontalScrollBarEnabled(false);
        actionScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout actionChips = Ui.horizontal(this);
        TextView square = makeChip("示例 · 广场环线", Ui.ACCENT, 0xFF102C35, Ui.withAlpha(Ui.ACCENT, 100));
        square.setOnClickListener(v -> loadSample(SAMPLE_SQUARE, true, "5.0"));
        TextView bund = makeChip("示例 · 外滩沿江", Ui.BLUE, 0xFF122840, Ui.withAlpha(Ui.BLUE, 100));
        bund.setOnClickListener(v -> loadSample(SAMPLE_BUND, false, "15"));
        TextView undo = makeChip("撤销上一点", Ui.MUTED, Ui.SURFACE_ALT, Ui.BORDER);
        undo.setOnClickListener(v -> undoWaypoint());
        TextView clear = makeChip("清空路线", Ui.DANGER, 0xFF2A1620, Ui.withAlpha(Ui.DANGER, 90));
        clear.setOnClickListener(v -> clearRoute());
        actionChips.addView(square, chipParams(0, dp(8)));
        actionChips.addView(bund, chipParams(0, dp(8)));
        actionChips.addView(undo, chipParams(0, dp(8)));
        actionChips.addView(clear, chipParams(0, dp(0)));
        actionScroll.addView(actionChips);
        panel.addView(actionScroll, Ui.withMargins(Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT), 0, dp(11), 0, 0));

        LinearLayout speedRow = Ui.horizontal(this);
        speedRow.setGravity(Gravity.BOTTOM);
        LinearLayout speedColumn = Ui.vertical(this);
        speedColumn.addView(Ui.text(this, "路线速度 (m/s)", 11f, Ui.MUTED, Ui.MEDIUM));
        speedInput = Ui.numberField(this, "5.0", true, false);
        speedColumn.addView(speedInput, Ui.withMargins(Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)),
                0, dp(6), 0, 0));
        speedRow.addView(speedColumn, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        loopToggle = Ui.clickableText(this, "", 12.5f, Ui.ACCENT, Ui.MEDIUM, Gravity.CENTER);
        loopToggle.setPadding(dp(14), 0, dp(14), 0);
        loopToggle.setOnClickListener(v -> toggleLoop());
        speedRow.addView(loopToggle, Ui.withMargins(Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)),
                dp(10), 0, 0, 0));
        panel.addView(speedRow, Ui.withMargins(Ui.fillWrap(), 0, dp(16), 0, 0));

        HorizontalScrollView speedScroll = new HorizontalScrollView(this);
        speedScroll.setHorizontalScrollBarEnabled(false);
        speedScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout speedChips = Ui.horizontal(this);
        String[] labels = {"步行 1.4", "骑行 5", "驾车 15", "高速 30"};
        String[] values = {"1.4", "5", "15", "30"};
        for (int i = 0; i < labels.length; i++) {
            final String value = values[i];
            TextView chip = makeChip(labels[i], Ui.MUTED, Ui.SURFACE_ALT, Ui.BORDER);
            chip.setOnClickListener(v -> {
                speedInput.setText(value);
                speedInput.setSelection(speedInput.getText().length());
            });
            speedChips.addView(chip, chipParams(0, i == labels.length - 1 ? 0 : dp(7)));
        }
        speedScroll.addView(speedChips);
        panel.addView(speedScroll, Ui.withMargins(Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT), 0, dp(10), 0, 0));
        return panel;
    }

    private LinearLayout parameterColumn(String label, EditText field) {
        LinearLayout column = Ui.vertical(this);
        column.addView(Ui.text(this, label, 11f, Ui.MUTED, Ui.MEDIUM));
        column.addView(field, Ui.withMargins(Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)),
                0, dp(6), 0, 0));
        return column;
    }

    private TextView makeTab(String text) {
        TextView tab = Ui.clickableText(this, text, 13.5f, Ui.MUTED, Ui.MEDIUM, Gravity.CENTER);
        tab.setBackground(null);
        return tab;
    }

    private TextView makeChip(String text, int textColor, int fill, int stroke) {
        TextView chip = Ui.clickableText(this, text, 12f, textColor, Ui.MEDIUM, Gravity.CENTER);
        chip.setPadding(dp(14), dp(8), dp(14), dp(8));
        chip.setBackground(Ui.stroked(this, fill, stroke, 18, 1));
        return chip;
    }

    private LinearLayout.LayoutParams chipParams(int left, int right) {
        return Ui.withMargins(Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT),
                left, 0, right, 0);
    }

    private LinearLayout buildDock() {
        LinearLayout dock = Ui.vertical(this);
        dock.setBackgroundColor(Ui.BG);
        dock.setElevation(dp(16));
        dock.setPadding(dp(20), 0, dp(20), dp(14));
        View topLine = new View(this);
        topLine.setBackgroundColor(0xFF172A40);
        dock.addView(topLine, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));

        FrameLayout slot = new FrameLayout(this);
        dock.addView(slot, Ui.withMargins(Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT), 0, dp(12), 0, 0));

        startButton = Ui.clickableText(this, "开始模拟定位", 16f, Ui.ACCENT_INK, Ui.BOLD, Gravity.CENTER);
        startButton.setBackground(Ui.ripple(this,
                Ui.gradient(this, new int[]{0xFF2DD4BF, 0xFF5EEAD4}, 18), 18, 0x66FFFFFF));
        startButton.setElevation(dp(2));
        startButton.setOnClickListener(v -> onStartClicked());
        slot.addView(startButton, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)));

        activeControls = Ui.horizontal(this);
        activeControls.setVisibility(View.GONE);
        pauseButton = makeDockButton("暂停", Ui.AMBER, 0xFF2D250E, Ui.withAlpha(Ui.AMBER, 160));
        updateButton = makeDockButton("更新", Ui.ACCENT, 0xFF0F3238, Ui.withAlpha(Ui.ACCENT, 170));
        stopButton = makeDockButton("停止", Ui.DANGER, 0xFF301822, Ui.withAlpha(Ui.DANGER, 150));
        pauseButton.setOnClickListener(v -> {
            SessionState state = MockLocationService.getState();
            if (!state.active) {
                return;
            }
            if (state.completed) {
                toast("路线已到达终点，可点击“停止”结束会话", Toast.LENGTH_SHORT);
                return;
            }
            sendControl(state.paused ? MockLocationService.ACTION_RESUME : MockLocationService.ACTION_PAUSE);
        });
        updateButton.setOnClickListener(v -> onStartClicked());
        stopButton.setOnClickListener(v -> sendControl(MockLocationService.ACTION_STOP));
        activeControls.addView(pauseButton, Ui.lp(0, dp(52), 1f));
        activeControls.addView(updateButton, Ui.withMargins(Ui.lp(0, dp(52), 1f), dp(8), 0, 0, 0));
        activeControls.addView(stopButton, Ui.withMargins(Ui.lp(0, dp(52), 1f), dp(8), 0, 0, 0));
        slot.addView(activeControls, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        return dock;
    }

    private TextView makeDockButton(String text, int textColor, int fill, int stroke) {
        TextView button = Ui.clickableText(this, text, 14f, textColor, Ui.MEDIUM, Gravity.CENTER);
        button.setBackground(Ui.ripple(this,
                Ui.stroked(this, fill, stroke, 16, 1.5f), 16, Ui.withAlpha(textColor, 110)));
        return button;
    }

    // ------------------------------------------------------------------ Draft state

    private void attachWatchers() {
        latInput.addTextChangedListener(draftWatcher);
        lonInput.addTextChangedListener(draftWatcher);
        altitudeInput.addTextChangedListener(draftWatcher);
        accuracyInput.addTextChangedListener(draftWatcher);
        intervalInput.addTextChangedListener(draftWatcher);
    }

    private void loadDraft() {
        routeMode = prefs.getBoolean(KEY_ROUTE_MODE, false);
        loop = prefs.getBoolean(KEY_LOOP, true);
        draftLat = parseDouble(prefs.getString(KEY_LAT, null), 39.908722, -90.0, 90.0);
        draftLon = parseDouble(prefs.getString(KEY_LON, null), 116.397499, -180.0, 180.0);
        draftAltitude = parseDouble(prefs.getString(KEY_ALT, null), 50.0, -500.0, 12_000.0);
        draftAccuracy = parseDouble(prefs.getString(KEY_ACC, null), 5.0, 0.000001, 10_000.0);
        int loadedInterval = parseInt(prefs.getString(KEY_INTERVAL, null), DEFAULT_INTERVAL_MS);
        draftIntervalMs = loadedInterval >= MIN_INTERVAL_MS && loadedInterval <= MAX_INTERVAL_MS
                ? loadedInterval : DEFAULT_INTERVAL_MS;
        draftRoute.clear();
        String encoded = prefs.getString(KEY_ROUTE, "");
        if (encoded != null && !encoded.isEmpty()) {
            String[] entries = encoded.split(";");
            for (String entry : entries) {
                if (draftRoute.size() >= MAX_WAYPOINTS) {
                    break;
                }
                String[] pair = entry.split(",");
                if (pair.length != 2) {
                    continue;
                }
                try {
                    double lat = Double.parseDouble(pair[0]);
                    double lon = Double.parseDouble(pair[1]);
                    if (Double.isFinite(lat) && Double.isFinite(lon)
                            && lat >= -90.0 && lat <= 90.0 && lon >= -180.0 && lon <= 180.0) {
                        draftRoute.add(new GeoPoint(lat, lon));
                    }
                } catch (NumberFormatException ignored) {
                    // Skip a corrupt saved waypoint.
                }
            }
        }
    }

    private void applyDraftToInputs() {
        syncingFields = true;
        latInput.setText(String.format(Locale.US, "%.6f", draftLat));
        lonInput.setText(String.format(Locale.US, "%.6f", draftLon));
        altitudeInput.setText(formatNumber(draftAltitude));
        accuracyInput.setText(formatNumber(draftAccuracy));
        intervalInput.setText(String.valueOf(draftIntervalMs));
        String savedSpeed = prefs.getString(KEY_SPEED, "5.0");
        Double parsedSpeed = parseLooseDouble(savedSpeed);
        speedInput.setText(parsedSpeed != null && parsedSpeed > 0.0 ? savedSpeed : "5.0");
        syncingFields = false;
    }

    private void persistDraft() {
        if (prefs == null || latInput == null) {
            return;
        }
        StringBuilder builder = new StringBuilder();
        for (GeoPoint point : draftRoute) {
            if (builder.length() > 0) {
                builder.append(';');
            }
            builder.append(Double.toString(point.latitude)).append(',').append(Double.toString(point.longitude));
        }
        prefs.edit()
                .putBoolean(KEY_ROUTE_MODE, routeMode)
                .putBoolean(KEY_LOOP, loop)
                .putString(KEY_LAT, Double.toString(draftLat))
                .putString(KEY_LON, Double.toString(draftLon))
                .putString(KEY_ALT, Double.toString(draftAltitude))
                .putString(KEY_ACC, Double.toString(draftAccuracy))
                .putString(KEY_INTERVAL, String.valueOf(draftIntervalMs))
                .putString(KEY_SPEED, speedInput.getText().toString().trim())
                .putString(KEY_ROUTE, builder.toString())
                .apply();
    }

    private void onDraftEdited() {
        Double lat = parseLooseDouble(latInput.getText().toString());
        if (lat != null && lat >= -90.0 && lat <= 90.0) {
            draftLat = lat;
        }
        Double lon = parseLooseDouble(lonInput.getText().toString());
        if (lon != null && lon >= -180.0 && lon <= 180.0) {
            draftLon = lon;
        }
        Double altitude = parseLooseDouble(altitudeInput.getText().toString());
        if (altitude != null && altitude >= -500.0 && altitude <= 12_000.0) {
            draftAltitude = altitude;
        }
        Double accuracy = parseLooseDouble(accuracyInput.getText().toString());
        if (accuracy != null && accuracy > 0.0 && accuracy <= 10_000.0) {
            draftAccuracy = accuracy;
        }
        try {
            int interval = Integer.parseInt(intervalInput.getText().toString().trim());
            if (interval >= MIN_INTERVAL_MS && interval <= MAX_INTERVAL_MS) {
                draftIntervalMs = interval;
            }
        } catch (NumberFormatException ignored) {
            // Keep the last valid interval for the live preview.
        }
        refreshPreview();
    }

    private void applyPreset(int index) {
        draftLat = PRESET_COORDS[index][0];
        draftLon = PRESET_COORDS[index][1];
        syncingFields = true;
        latInput.setText(String.format(Locale.US, "%.6f", draftLat));
        lonInput.setText(String.format(Locale.US, "%.6f", draftLon));
        syncingFields = false;
        latInput.setError(null);
        lonInput.setError(null);
        refreshPreview();
        if (MockLocationService.getState().active) {
            toast("已切换测试点，点击底部“更新”后生效", Toast.LENGTH_SHORT);
        } else {
            mapView.focusOn(new GeoPoint(draftLat, draftLon), Math.max(mapView.getZoom(), 15f));
        }
    }

    private void setRouteMode(boolean route) {
        routeMode = route;
        styleModeTabs();
        refreshPreview();
    }

    private void styleModeTabs() {
        styleTab(modeStaticTab, !routeMode);
        styleTab(modeRouteTab, routeMode);
        Ui.setVisible(staticPanel, !routeMode);
        Ui.setVisible(routePanel, routeMode);
        footnote.setText(routeMode
                ? "可轻触地图或输入坐标后添加途经点；路线按相邻点直线插值，循环时自动闭合。"
                : "可轻触地图、输入经纬度或选用常用地点；系统会将测试位置标记为模拟位置。");
    }

    private void styleTab(TextView tab, boolean selected) {
        if (selected) {
            tab.setBackground(Ui.gradient(this, new int[]{0xFF2DD4BF, 0xFF5EEAD4}, 11));
            tab.setTextColor(Ui.ACCENT_INK);
            tab.setTypeface(Ui.BOLD);
        } else {
            tab.setBackground(null);
            tab.setTextColor(Ui.MUTED);
            tab.setTypeface(Ui.MEDIUM);
        }
    }

    private void toggleLoop() {
        loop = !loop;
        styleLoopToggle();
        updateRouteSummary();
        refreshPreview();
    }

    private void styleLoopToggle() {
        if (loopToggle == null) {
            return;
        }
        loopToggle.setText(loop ? "循环播放 · 开" : "循环播放 · 关");
        loopToggle.setTextColor(loop ? Ui.ACCENT : Ui.MUTED);
        loopToggle.setBackground(loop
                ? Ui.stroked(this, 0xFF103332, Ui.withAlpha(Ui.ACCENT, 160), 14, 1)
                : Ui.stroked(this, Ui.SURFACE_ALT, Ui.BORDER, 14, 1));
    }

    private void addCurrentPoint() {
        Double lat = parseLooseDouble(latInput.getText().toString());
        Double lon = parseLooseDouble(lonInput.getText().toString());
        if (lat == null || lat < -90.0 || lat > 90.0) {
            latInput.setError("纬度需为 -90 到 90 之间的数值");
            latInput.requestFocus();
            toast("请检查纬度输入", Toast.LENGTH_SHORT);
            return;
        }
        if (lon == null || lon < -180.0 || lon > 180.0) {
            lonInput.setError("经度需为 -180 到 180 之间的数值");
            lonInput.requestFocus();
            toast("请检查经度输入", Toast.LENGTH_SHORT);
            return;
        }
        if (draftRoute.size() >= MAX_WAYPOINTS) {
            toast("最多支持 " + MAX_WAYPOINTS + " 个途经点", Toast.LENGTH_SHORT);
            return;
        }
        GeoPoint point = new GeoPoint(lat, lon);
        if (!draftRoute.isEmpty() && draftRoute.get(draftRoute.size() - 1).equals(point)) {
            toast("该点与上一途经点相同，请修改坐标后再添加", Toast.LENGTH_SHORT);
            return;
        }
        draftRoute.add(point);
        latInput.setError(null);
        lonInput.setError(null);
        renderWaypoints();
        updateRouteSummary();
        refreshPreview();
    }

    private void removeWaypoint(int index) {
        if (index < 0 || index >= draftRoute.size()) {
            return;
        }
        draftRoute.remove(index);
        renderWaypoints();
        updateRouteSummary();
        refreshPreview();
    }

    private void undoWaypoint() {
        if (draftRoute.isEmpty()) {
            toast("路线中还没有途经点", Toast.LENGTH_SHORT);
            return;
        }
        draftRoute.remove(draftRoute.size() - 1);
        renderWaypoints();
        updateRouteSummary();
        refreshPreview();
    }

    private void clearRoute() {
        if (draftRoute.isEmpty()) {
            toast("路线已经是空的", Toast.LENGTH_SHORT);
            return;
        }
        draftRoute.clear();
        renderWaypoints();
        updateRouteSummary();
        refreshPreview();
    }

    private void loadSample(double[][] points, boolean shouldLoop, String speedValue) {
        draftRoute.clear();
        for (double[] pair : points) {
            draftRoute.add(new GeoPoint(pair[0], pair[1]));
        }
        loop = shouldLoop;
        styleLoopToggle();
        speedInput.setText(speedValue);
        speedInput.setSelection(speedInput.getText().length());
        draftLat = points[0][0];
        draftLon = points[0][1];
        syncingFields = true;
        latInput.setText(String.format(Locale.US, "%.6f", draftLat));
        lonInput.setText(String.format(Locale.US, "%.6f", draftLon));
        syncingFields = false;
        latInput.setError(null);
        lonInput.setError(null);
        renderWaypoints();
        updateRouteSummary();
        refreshPreview();
        if (MockLocationService.getState().active) {
            toast("已载入示例路线，点击底部“更新”后开始播放", Toast.LENGTH_LONG);
        } else {
            mapView.fitRoute(draftRoute);
            toast("已载入示例路线，可按“开始模拟定位”测试", Toast.LENGTH_SHORT);
        }
    }

    private void renderWaypoints() {
        if (waypointsBox == null) {
            return;
        }
        waypointsBox.removeAllViews();
        for (int i = 0; i < draftRoute.size(); i++) {
            final int index = i;
            GeoPoint point = draftRoute.get(i);
            LinearLayout row = Ui.horizontal(this);
            row.setBackground(Ui.rounded(this, Ui.SURFACE_ALT, 11));
            row.setPadding(dp(9), dp(7), dp(8), dp(7));
            TextView number = Ui.text(this, String.valueOf(i + 1), 10.5f,
                    i == 0 ? Ui.ACCENT_INK : Ui.ACCENT, Ui.BOLD);
            number.setGravity(Gravity.CENTER);
            number.setBackground(Ui.rounded(this, i == 0 ? Ui.ACCENT : 0xFF123A3E, 11));
            row.addView(number, Ui.lp(dp(23), dp(23)));
            TextView coordinates = Ui.text(this, point.formatted(), 12f, Ui.TEXT, Ui.MONO);
            row.addView(coordinates, Ui.withMargins(Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                    dp(10), 0, dp(6), 0));
            TextView remove = Ui.clickableText(this, "移除", 11.5f, Ui.DANGER, Ui.MEDIUM, Gravity.CENTER);
            remove.setPadding(dp(7), dp(5), dp(7), dp(5));
            remove.setOnClickListener(v -> removeWaypoint(index));
            row.addView(remove);
            waypointsBox.addView(row, Ui.withMargins(Ui.fillWrap(), 0, 0, 0, dp(6)));
        }
    }

    private void updateRouteSummary() {
        if (routeSummary == null) {
            return;
        }
        int count = draftRoute.size();
        if (count == 0) {
            routeSummary.setText("尚未添加途经点 · 至少添加 2 个点即可播放路线");
            return;
        }
        if (count == 1) {
            routeSummary.setText("1 个途经点 · 再添加 1 个不同的点即可播放");
            return;
        }
        double total = 0.0;
        for (int i = 0; i < count - 1; i++) {
            GeoPoint a = draftRoute.get(i);
            GeoPoint b = draftRoute.get(i + 1);
            total += GeoUtils.haversineMeters(a.latitude, a.longitude, b.latitude, b.longitude);
        }
        if (loop) {
            GeoPoint last = draftRoute.get(count - 1);
            GeoPoint first = draftRoute.get(0);
            total += GeoUtils.haversineMeters(last.latitude, last.longitude, first.latitude, first.longitude);
        }
        String length = TrajectoryMapView.formatDistance(total);
        routeSummary.setText(String.format(Locale.US, "%d 个途经点 · 全程 %s · %s", count, length, loop ? "循环" : "单程"));
    }

    // ------------------------------------------------------------------ Runtime UI

    private void updateReadinessUi() {
        if (permissionRow == null) {
            return;
        }
        boolean locationGranted = MockLocationController.hasFineLocationPermission(this);
        boolean mockAllowed = MockLocationController.isMockLocationAllowed(this);
        styleBadge(permissionRow.badge, locationGranted);
        permissionRow.status.setText(locationGranted ? "精确位置权限已授予" : "需要允许“精确位置”权限");
        permissionRow.status.setTextColor(locationGranted ? Ui.ACCENT : Ui.MUTED);
        permissionRow.action.setText("授权");
        Ui.setVisible(permissionRow.action, !locationGranted);

        styleBadge(mockRow.badge, mockAllowed);
        mockRow.status.setText(mockAllowed ? "已设为模拟位置应用" : "需在开发者选项中选择本应用");
        mockRow.status.setTextColor(mockAllowed ? Ui.ACCENT : Ui.MUTED);
        Ui.setVisible(mockRow.action, !mockAllowed);

        boolean ready = locationGranted && mockAllowed;
        readinessTag.setText(ready ? "准备就绪" : "待配置");
        readinessTag.setTextColor(ready ? Ui.ACCENT : Ui.AMBER);
    }

    private void styleBadge(TextView badge, boolean ok) {
        badge.setText(ok ? "✓" : "!");
        badge.setTextColor(ok ? Ui.ACCENT : Ui.AMBER);
        badge.setBackground(Ui.rounded(this, ok ? 0xFF0E3836 : 0xFF3A2C12, 12));
    }

    private void pollRuntime() {
        SessionState state = MockLocationService.getState();
        if (state.error != null) {
            if (!state.error.equals(lastShownError)) {
                lastShownError = state.error;
                toast(state.error, Toast.LENGTH_LONG);
            }
        } else if (state.active) {
            lastShownError = null;
        }
        if (state.active) {
            renderActive(state);
        } else if (renderedActive || !idleRendered) {
            renderIdle();
        }
    }

    private String controlKey(SessionState state) {
        return (state.paused ? "paused" : state.completed ? "completed" : "running")
                + "|" + state.routeMode + "|" + state.loop;
    }

    private void renderActive(SessionState state) {
        boolean newlyActive = !renderedActive;
        String key = controlKey(state);
        if (!renderedActive || !key.equals(lastControlKey)) {
            renderedActive = true;
            lastControlKey = key;
            Ui.setVisible(startButton, false);
            Ui.setVisible(activeControls, true);
            if (state.paused) {
                paintPill("● 已暂停", Ui.AMBER, 0xFF3A2C0E);
                pauseButton.setText("继续");
                pauseButton.setAlpha(1f);
                pauseButton.setClickable(true);
            } else if (state.completed) {
                paintPill("● 已完成", Ui.BLUE, 0xFF132F4D);
                pauseButton.setText("已结束");
                pauseButton.setAlpha(0.45f);
                pauseButton.setClickable(false);
            } else {
                paintPill("● 模拟中", Ui.ACCENT, 0xFF0D3B3A);
                pauseButton.setText("暂停");
                pauseButton.setAlpha(1f);
                pauseButton.setClickable(true);
            }
        }
        latValue.setText(formatCoordinate(state.latitude));
        lonValue.setText(formatCoordinate(state.longitude));
        GeoPoint live = new GeoPoint(state.latitude, state.longitude);
        if (newlyActive) {
            if (state.routeMode && state.route.size() > 1) {
                mapView.fitRoute(state.route);
            } else {
                mapView.focusOn(live, Math.max(mapView.getZoom(), 15f));
            }
        }
        mapView.setData(state.routeMode ? state.route : Collections.emptyList(), live,
                state.accuracyMeters, state.bearingDegrees, state.speedMps,
                state.routeMode, state.loop, !state.paused && !state.completed);
        telemetry.setTextColor(0xFF9FDAD4);
        if (state.routeMode) {
            String prefix = state.paused ? "已暂停 · " : state.completed ? "已完成 · " : "";
            double remaining = Math.max(0.0, state.totalMeters - state.traveledMeters);
            String line1 = String.format(Locale.US, "%s速度 %.2f m/s · 航向 %03.0f° · 间隔 %d ms",
                    prefix, state.speedMps, state.bearingDegrees, state.intervalMs);
            String line2 = String.format(Locale.US, "已行进 %s / 全程 %s · 剩余 %s",
                    TrajectoryMapView.formatDistance(state.traveledMeters),
                    TrajectoryMapView.formatDistance(state.totalMeters),
                    TrajectoryMapView.formatDistance(remaining));
            telemetry.setText(line1 + "\n" + line2);
            routeProgress.setVisibility(View.VISIBLE);
            int progress = state.totalMeters > 0.0
                    ? (int) Math.round(1000.0 * state.traveledMeters / state.totalMeters) : 0;
            routeProgress.setProgress(Math.max(0, Math.min(1000, progress)));
        } else {
            String line1 = state.paused ? "定点保持 · 已暂停" : "定点保持 · 速度 0.00 m/s";
            String line2 = String.format(Locale.US, "精度 ±%.1f m · 海拔 %.1f m · 间隔 %d ms",
                    state.accuracyMeters, state.altitudeMeters, state.intervalMs);
            telemetry.setText(line1 + "\n" + line2);
            routeProgress.setVisibility(View.GONE);
        }
    }

    private void renderIdle() {
        renderedActive = false;
        idleRendered = true;
        lastControlKey = null;
        Ui.setVisible(startButton, true);
        Ui.setVisible(activeControls, false);
        pauseButton.setAlpha(1f);
        pauseButton.setClickable(true);
        pauseButton.setText("暂停");
        paintPill("● 待机", Ui.MUTED, Ui.SURFACE_ALT);
        routeProgress.setVisibility(View.GONE);
        telemetry.setTextColor(Ui.MUTED);
        refreshPreview();
    }

    private void paintPill(String text, int textColor, int fill) {
        statusPill.setText(text);
        statusPill.setTextColor(textColor);
        statusPill.setBackground(Ui.rounded(this, fill, 16));
    }

    /** Refreshes map overlays and readouts from the draft inputs while idle. */
    private void refreshPreview() {
        if (mapView == null) {
            return;
        }
        if (MockLocationService.getState().active) {
            return;
        }
        GeoPoint preview = new GeoPoint(draftLat, draftLon);
        mapView.setData(routeMode ? draftRoute : Collections.emptyList(), preview,
                draftAccuracy, 0.0, 0.0, routeMode, loop, false);
        latValue.setText(formatCoordinate(preview.latitude));
        lonValue.setText(formatCoordinate(preview.longitude));
        String line1 = String.format(Locale.US, "选点预览 · 精度 ±%.1f m · 海拔 %.1f m", draftAccuracy, draftAltitude);
        String line2 = String.format(Locale.US, "点击地图或输入坐标选点 · 间隔 %d ms", draftIntervalMs);
        telemetry.setText(line1 + "\n" + line2);
        routeProgress.setVisibility(View.GONE);
    }

    // ------------------------------------------------------------------ Actions

    private void requestRuntimePermissions() {
        List<String> permissions = new ArrayList<>();
        permissions.add(Manifest.permission.ACCESS_FINE_LOCATION);
        permissions.add(Manifest.permission.ACCESS_COARSE_LOCATION);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissions.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        requestPermissions(permissions.toArray(new String[0]), REQ_PERMISSIONS);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_PERMISSIONS) {
            updateReadinessUi();
            if (!MockLocationController.hasFineLocationPermission(this)) {
                toast("需要授予精确位置权限才能测试模拟定位", Toast.LENGTH_LONG);
            }
        }
    }

    private void openDeveloperSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS));
        } catch (ActivityNotFoundException | SecurityException e) {
            try {
                startActivity(new Intent(Settings.ACTION_SETTINGS));
            } catch (ActivityNotFoundException | SecurityException ignored) {
                toast("无法打开系统设置，请手动进入开发者选项", Toast.LENGTH_LONG);
            }
        }
    }

    private void onStartClicked() {
        if (!MockLocationController.hasFineLocationPermission(this)) {
            toast("请先授予精确位置权限", Toast.LENGTH_SHORT);
            requestRuntimePermissions();
            return;
        }
        if (!MockLocationController.isMockLocationAllowed(this)) {
            updateReadinessUi();
            toast("请先在开发者选项 → 选择模拟位置信息应用 → 选择本应用", Toast.LENGTH_LONG);
            openDeveloperSettings();
            return;
        }
        Config config = readConfig();
        if (config == null) {
            return;
        }
        persistDraft();
        lastShownError = null;
        if (config.routeMode) {
            mapView.fitRoute(config.points);
        } else {
            mapView.focusOn(new GeoPoint(config.latitude, config.longitude), Math.max(mapView.getZoom(), 15f));
        }
        Intent intent = new Intent(this, MockLocationService.class).setAction(MockLocationService.ACTION_START);
        intent.putExtra(MockLocationService.EXTRA_LAT, config.latitude);
        intent.putExtra(MockLocationService.EXTRA_LON, config.longitude);
        intent.putExtra(MockLocationService.EXTRA_ALTITUDE, config.altitude);
        intent.putExtra(MockLocationService.EXTRA_ACCURACY, config.accuracy);
        intent.putExtra(MockLocationService.EXTRA_INTERVAL_MS, config.intervalMs);
        intent.putExtra(MockLocationService.EXTRA_ROUTE_MODE, config.routeMode);
        intent.putExtra(MockLocationService.EXTRA_LOOP, config.loop);
        intent.putExtra(MockLocationService.EXTRA_SPEED_MPS, config.speedMps);
        if (config.routeMode) {
            double[] lats = new double[config.points.size()];
            double[] lons = new double[config.points.size()];
            for (int i = 0; i < config.points.size(); i++) {
                lats[i] = config.points.get(i).latitude;
                lons[i] = config.points.get(i).longitude;
            }
            intent.putExtra(MockLocationService.EXTRA_ROUTE_LATS, lats);
            intent.putExtra(MockLocationService.EXTRA_ROUTE_LONS, lons);
        }
        try {
            startForegroundService(intent);
        } catch (RuntimeException e) {
            toast("无法启动模拟服务：" + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()),
                    Toast.LENGTH_LONG);
        }
    }

    private Config readConfig() {
        clearErrors();
        Config config = new Config();
        config.routeMode = routeMode;
        config.loop = loop;

        if (!routeMode) {
            Double lat = parseLooseDouble(latInput.getText().toString());
            if (lat == null || lat < -90.0 || lat > 90.0) {
                return failField(latInput, "纬度需为 -90 到 90 之间的数值");
            }
            Double lon = parseLooseDouble(lonInput.getText().toString());
            if (lon == null || lon < -180.0 || lon > 180.0) {
                return failField(lonInput, "经度需为 -180 到 180 之间的数值");
            }
            config.latitude = lat;
            config.longitude = lon;
        } else {
            if (draftRoute.size() < 2) {
                toast("路线模式至少需要 2 个不同的途经点，请先添加途经点或载入示例路线", Toast.LENGTH_LONG);
                return null;
            }
            config.points = new ArrayList<>(draftRoute);
            config.latitude = draftRoute.get(0).latitude;
            config.longitude = draftRoute.get(0).longitude;
            Double speed = parseLooseDouble(speedInput.getText().toString());
            if (speed == null || !(speed > 0.0) || speed > 300.0) {
                return failField(speedInput, "路线速度需大于 0 且不超过 300 m/s");
            }
            try {
                RouteSimulator probe = new RouteSimulator(config.points, speed, loop);
                if (probe.totalMeters() <= 1e-6) {
                    toast("路线总长度为 0，请添加不同的途经点", Toast.LENGTH_LONG);
                    return null;
                }
            } catch (IllegalArgumentException e) {
                toast(e.getMessage() == null ? "路线参数无效" : e.getMessage(), Toast.LENGTH_LONG);
                return null;
            }
            config.speedMps = speed;
        }

        Double altitude = parseLooseDouble(altitudeInput.getText().toString());
        if (altitude == null || altitude < -500.0 || altitude > 12_000.0) {
            return failField(altitudeInput, "海拔需在 -500 到 12000 m 之间");
        }
        config.altitude = altitude;

        Double accuracy = parseLooseDouble(accuracyInput.getText().toString());
        if (accuracy == null || !(accuracy > 0.0) || accuracy > 10_000.0) {
            return failField(accuracyInput, "精度需大于 0 且不超过 10000 m");
        }
        config.accuracy = accuracy;

        try {
            int interval = Integer.parseInt(intervalInput.getText().toString().trim());
            if (interval < MIN_INTERVAL_MS || interval > MAX_INTERVAL_MS) {
                return failField(intervalInput, "刷新间隔需在 100 到 10000 ms 之间");
            }
            config.intervalMs = interval;
        } catch (NumberFormatException e) {
            return failField(intervalInput, "刷新间隔需为 100 到 10000 之间的整数");
        }
        return config;
    }

    private Config failField(EditText field, String message) {
        field.setError(message);
        field.requestFocus();
        toast("请检查标红的参数：" + message, Toast.LENGTH_LONG);
        return null;
    }

    private void clearErrors() {
        latInput.setError(null);
        lonInput.setError(null);
        altitudeInput.setError(null);
        accuracyInput.setError(null);
        intervalInput.setError(null);
        speedInput.setError(null);
    }

    private void sendControl(String action) {
        try {
            startService(new Intent(this, MockLocationService.class).setAction(action));
        } catch (RuntimeException e) {
            toast("操作失败：" + e.getClass().getSimpleName(), Toast.LENGTH_SHORT);
        }
    }

    // ------------------------------------------------------------------ Formatting helpers

    private static Double parseLooseDouble(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        try {
            double value = Double.parseDouble(trimmed);
            return Double.isFinite(value) ? value : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static double parseDouble(String raw, double fallback, double min, double max) {
        Double value = parseLooseDouble(raw);
        return value != null && value >= min && value <= max ? value : fallback;
    }

    private static int parseInt(String raw, int fallback) {
        if (raw == null) {
            return fallback;
        }
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static String formatCoordinate(double value) {
        return String.format(Locale.US, "%.6f°", value);
    }

    private static String formatNumber(double value) {
        if (value == Math.rint(value) && Math.abs(value) < 1e15) {
            return String.valueOf((long) value);
        }
        return Double.toString(value);
    }

    private void toast(String message, int duration) {
        Toast.makeText(this, message, duration).show();
    }
}
