package vn.shimakaze.azurpromiliavi;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.text.method.ScrollingMovementMethod;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import android.provider.Settings;

import androidx.core.content.FileProvider;
import androidx.core.content.pm.PackageInfoCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import rikka.shizuku.Shizuku;

public class MainActivity extends Activity {

    private static final String REPO_SLUG = "shimakazevn/Azur-Promilia-Vietnamese-Translation-Script";
    private static final String RELEASE_LATEST_JSON_URL = "https://github.com/" + REPO_SLUG + "/releases/latest/download/latest-vi.json";
    private static final String LATEST_JSON_URL = "https://raw.githubusercontent.com/" + REPO_SLUG + "/main/latest-vi.json";
    private static final String RELEASES_API_URL = "https://api.github.com/repos/" + REPO_SLUG + "/releases/latest";
    private static final String RELEASES_PAGE_URL = "https://github.com/" + REPO_SLUG + "/releases/latest";
    private static final String SHIZUKU_RELEASES_URL = "https://github.com/RikkaApps/Shizuku/releases/latest";
    private static final String SHIZUKU_PLAY_URL = "https://play.google.com/store/apps/details?id=moe.shizuku.privileged.api";
    private static final String SHIZUKU_PKG = "moe.shizuku.privileged.api";
    private static final String GAME_PKG = "com.Yostar.AzurpromiliaJP";

    private static final int REQ_SHIZUKU_PERM = 1001;
    private static final int REQ_PICK_ZIP = 1002;

    private static final String PREFS_NAME = "azur_vi_mobile_prefs";
    private static final String KEY_INSTALLED_VER = "installed_patch_version";
    private static final String KEY_INSTALLED_ZIP_SHA = "installed_patch_zip_sha256";
    private static final String KEY_INSTALLED_PAYLOAD_HASH = "installed_patch_payload_hash";
    private static final String KEY_LEGACY_INSTALLED = "legacy_installed";
    private static final String KEY_CACHED_PLAN = "cached_deployment_json";
    private static final String KEY_CACHED_PLAN_APK_VER = "cached_plan_apk_ver";
    private static final String KEY_PERF_PRESET = "perf_preset_idx";
    private static final String KEY_PERF_FPS = "perf_fps_idx";
    private static final String KEY_PERF_CUSTOM_PCT = "perf_custom_pct";
    private static final String KEY_PERF_THERMAL = "perf_thermal_unlock";
    private static final String KEY_PERF_WM = "perf_wm_downscale";

    private static final String[] PERF_PRESET_LABELS = {
            "🔋 Máy yếu / Chống lag (Render 0.60× + Dọn RAM)",
            "⚡ Cân bằng / Mượt & Rõ (Render 0.75× + Dọn RAM)",
            "⚖️ Nguyên bản / Mặc định hệ thống (1.00×)",
            "🔥 Gaming Max / Flagship (1.00× + Mở khóa nhiệt & Hz)",
            "✏️ Tùy chỉnh (Custom GPU Scale 0.45×–1.50×)"
    };
    private static final String[] PERF_FPS_LABELS = {
            "Mặc định game (Không ép FPS)",
            "Giới hạn 30 FPS",
            "Giới hạn 45 FPS",
            "Giới hạn 60 FPS",
            "Giới hạn 90 FPS",
            "Giới hạn 120 FPS"
    };
    private static final int[] PERF_FPS_VALUES = {0, 30, 45, 60, 90, 120};

    private final ExecutorService workerExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService netExecutor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private static final long USER_SERVICE_TIMEOUT_MS = 3000L;

    private TextView tvUpdateBanner;
    private TextView tvShizukuStatus;
    private TextView tvGameStatus;
    private TextView tvRemoteStatus;
    private TextView tvProgressLabel;
    private ProgressBar progressBar;
    private TextView tvGameModeStatus;
    private TextView tvCustomScaleLabel;
    private TextView tvInGamePerfStatus;
    private TextView tvUncensoredStatus;
    private TextView tvLog;

    private Spinner spPerfPreset;
    private Spinner spPerfFps;
    private LinearLayout layoutCustomScale;
    private SeekBar sbCustomScale;
    private CheckBox cbThermalUnlock;
    private CheckBox cbWmDownscale;

    private Button btnOpenShizuku;
    private Button btnGrantShizuku;
    private Button btnInstallOnline;
    private Button btnInstallOffline;
    private Button btnRestore;
    private Button btnOpenGame;
    private Button btnCheckUpdate;
    private Button btnApplyGameMode;
    private Button btnResetGameMode;
    private Button btnToggleInGamePerf;
    private Button btnToggleUncensored;

    private volatile JSONObject lastGameMode = null;
    private volatile JSONObject lastPerfCaps = null;   // detectPerfCapabilities() result
    private volatile JSONObject lastPerfState = null;  // probeUniversalPerfState() result (background thread)

    private volatile IViPatchService patchService = null;
    private volatile boolean serviceBound = false;
    private volatile boolean shellBackendReady = false;
    private volatile String shellUid = "";
    private volatile boolean serviceBindingInFlight = false;
    private volatile boolean preferDirectShell = false;
    private volatile String lastConnectError = "";
    private volatile int probeSeq = 0;
    private boolean busy = false;
    private boolean autoUpdateDialogShown = false;

    private JSONObject remoteInfo = null;
    private String currentPlanJson = "";
    private JSONObject lastProbe = null;
    private volatile JSONObject lastUncensoredProbe = null;
    private volatile JSONObject lastDynamicProbe = null;
    private File pendingInstallApk = null;

    // Demo/version-safety flags (chỉ truyền qua adb intent extra, không đổi dữ liệu game).
    private volatile boolean legacyInstallApproved = false;
    private String demoCrcSkipRel = "";
    private String demoSupportedVer = "";

    private final Runnable bindTimeoutRunnable = this::onUserServiceBindTimeout;

    private final Shizuku.UserServiceArgs userServiceArgs =
            new Shizuku.UserServiceArgs(new ComponentName(BuildConfig.APPLICATION_ID, ViPatchService.class.getName()))
                    .daemon(false)
                    .processNameSuffix("vipatch")
                    .debuggable(BuildConfig.DEBUG)
                    .version(BuildConfig.VERSION_CODE);

    private final ServiceConnection serviceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            mainHandler.removeCallbacks(bindTimeoutRunnable);
            patchService = IViPatchService.Stub.asInterface(binder);
            serviceBound = true;
            serviceBindingInFlight = false;
            lastConnectError = "";
            if (!shellBackendReady) {
                log("Đã kết nối Shizuku UserService (UID 2000).");
            }
            runOnUiThread(() -> updateShizukuUi());
            probeGameAsync();
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            patchService = null;
            serviceBound = false;
            serviceBindingInFlight = false;
            runOnUiThread(() -> updateShizukuUi());
        }
    };

    private final Shizuku.OnBinderReceivedListener binderReceivedListener = () -> runOnUiThread(() -> {
        updateShizukuUi();
        ensureServiceBound(false);
    });

    private final Shizuku.OnBinderDeadListener binderDeadListener = () -> {
        mainHandler.removeCallbacks(bindTimeoutRunnable);
        patchService = null;
        serviceBound = false;
        shellBackendReady = false;
        shellUid = "";
        serviceBindingInFlight = false;
        lastConnectError = "";
        lastPerfCaps = null;
        lastPerfState = null;
        lastGameMode = null;
        runOnUiThread(this::updateShizukuUi);
    };

    private final Shizuku.OnRequestPermissionResultListener permListener = (requestCode, grantResult) -> {
        if (requestCode == REQ_SHIZUKU_PERM) {
            boolean granted = grantResult == PackageManager.PERMISSION_GRANTED;
            log(granted ? "Đã cấp quyền Shizuku!" : "Bạn đã từ chối quyền Shizuku.");
            lastConnectError = "";
            runOnUiThread(this::updateShizukuUi);
            if (granted) ensureServiceBound(true);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            getWindow().setStatusBarColor(Color.parseColor("#0B101B"));
            getWindow().setNavigationBarColor(Color.parseColor("#0B101B"));
        }

        currentPlanJson = loadInitialPlanJson();
        if (getIntent() != null) {
            preferDirectShell = getIntent().getBooleanExtra("force_shell", false);
            String demoRel = getIntent().getStringExtra("demo_crc_skip_rel");
            if (demoRel != null) demoCrcSkipRel = demoRel.replace('\\', '/').trim();
            String demoSup = getIntent().getStringExtra("demo_supported_ver");
            if (demoSup != null) demoSupportedVer = demoSup.trim();
        }
        buildUi();

        Shizuku.addBinderReceivedListenerSticky(binderReceivedListener);
        Shizuku.addBinderDeadListener(binderDeadListener);
        Shizuku.addRequestPermissionResultListener(permListener);

        updateShizukuUi();
        probeGameAsync();
        ensureServiceBound(false);
        checkUpdatesAsync(true);
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateShizukuUi();
        ensureServiceBound(false);
        if (pendingInstallApk != null && pendingInstallApk.isFile()
                && (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || getPackageManager().canRequestPackageInstalls())) {
            File toInstall = pendingInstallApk;
            pendingInstallApk = null;
            launchApkInstaller(toInstall);
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        mainHandler.removeCallbacks(bindTimeoutRunnable);
        Shizuku.removeBinderReceivedListener(binderReceivedListener);
        Shizuku.removeBinderDeadListener(binderDeadListener);
        Shizuku.removeRequestPermissionResultListener(permListener);
        if (serviceBound) {
            try {
                Shizuku.unbindUserService(userServiceArgs, serviceConnection, true);
            } catch (Throwable ignored) {
            }
        }
        workerExecutor.shutdownNow();
        netExecutor.shutdownNow();
    }

    private String loadInitialPlanJson() {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        String cached = prefs.getString(KEY_CACHED_PLAN, "");
        String bundled = "";
        try (InputStream is = getAssets().open("android-deployment-vi.json")) {
            bundled = new String(readAllBytes(is), StandardCharsets.UTF_8);
        } catch (Throwable ignored) {
        }
        if (cached.isEmpty()) {
            return bundled;
        }
        if (!bundled.isEmpty()) {
            try {
                long cachedApkVer = prefs.getLong(KEY_CACHED_PLAN_APK_VER, 0);
                JSONObject cObj = new JSONObject(cached);
                JSONObject bObj = new JSONObject(bundled);
                String cVer = cObj.optString("resource_version", "");
                String bVer = bObj.optString("resource_version", "");
                long cNum = 0, bNum = 0;
                try { cNum = Long.parseLong(cVer.trim()); } catch (Throwable ignored) {}
                try { bNum = Long.parseLong(bVer.trim()); } catch (Throwable ignored) {}
                boolean missingPerfHash = bundled.contains("perf_target_sha256") && !cached.contains("perf_target_sha256");
                if (cachedApkVer < BuildConfig.VERSION_CODE
                        || (bNum > cNum && bNum > 0)
                        || (bVer.equals(cVer) && missingPerfHash)) {
                    prefs.edit()
                            .putString(KEY_CACHED_PLAN, bundled)
                            .putLong(KEY_CACHED_PLAN_APK_VER, BuildConfig.VERSION_CODE)
                            .apply();
                    return bundled;
                }
            } catch (Throwable ignored) {
            }
        }
        return cached;
    }

    // -------------------------------------------------------------------------
    // UI Construction (Dark Luxury Modern Theme)
    // -------------------------------------------------------------------------
    private void buildUi() {
        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setBackgroundColor(Color.parseColor("#0B101B"));
        ViewCompat.setOnApplyWindowInsetsListener(outer, (v, windowInsets) -> {
            Insets insets = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(insets.left, insets.top, insets.right, insets.bottom);
            return WindowInsetsCompat.CONSUMED;
        });

        // Top Header
        LinearLayout headerBox = new LinearLayout(this);
        headerBox.setOrientation(LinearLayout.VERTICAL);
        headerBox.setPadding(dp(16), dp(12), dp(16), dp(8));
        headerBox.setBackgroundColor(Color.parseColor("#0F172A"));

        TextView title = new TextView(this);
        title.setText("Azur Promilia — Việt Hóa Mobile");
        title.setTextColor(Color.parseColor("#F8FAFC"));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        headerBox.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("App " + getAppVersionName() + " · Không cần Root · Giữ nguyên chữ ký APK");
        subtitle.setTextColor(Color.parseColor("#94A3B8"));
        subtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        subtitle.setPadding(0, dp(2), 0, 0);
        headerBox.addView(subtitle);

        tvUpdateBanner = new TextView(this);
        tvUpdateBanner.setVisibility(View.GONE);
        tvUpdateBanner.setTextColor(Color.parseColor("#ECFDF5"));
        tvUpdateBanner.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        tvUpdateBanner.setTypeface(Typeface.DEFAULT_BOLD);
        tvUpdateBanner.setPadding(dp(12), dp(10), dp(12), dp(10));
        tvUpdateBanner.setBackground(makeCardBg("#064E3B", "#10B981", 10));
        LinearLayout.LayoutParams bannerLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bannerLp.topMargin = dp(8);
        headerBox.addView(tvUpdateBanner, bannerLp);
        outer.addView(headerBox);

        // 4 Tab Containers inside FrameLayout
        android.widget.FrameLayout tabHost = new android.widget.FrameLayout(this);
        outer.addView(tabHost, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        final LinearLayout[] tabRoots = new LinearLayout[4];
        final ScrollView[] tabScrolls = new ScrollView[4];
        for (int t = 0; t < 4; t++) {
            ScrollView sv = new ScrollView(this);
            sv.setBackgroundColor(Color.parseColor("#0B101B"));
            sv.setFillViewport(true);
            sv.setVisibility(t == 0 ? View.VISIBLE : View.GONE);
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            int pad = dp(16);
            col.setPadding(pad, dp(14), pad, dp(18));
            sv.addView(col);
            tabHost.addView(sv, new android.widget.FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            tabScrolls[t] = sv;
            tabRoots[t] = col;
        }

        // TAB 0: SETUP (Shizuku + Game Status)
        LinearLayout cShizuku = makeCard(tabRoots[0], "1. Quyền hệ thống (Shizuku)");
        tvShizukuStatus = makeBodyText(cShizuku, "Đang kiểm tra Shizuku...");
        LinearLayout rowShizuku = makeRow(cShizuku);
        btnOpenShizuku = makeButton(rowShizuku, "Mở / Tải Shizuku", "#1E293B", "#E2E8F0", 1);
        btnGrantShizuku = makeButton(rowShizuku, "Cấp quyền", "#0284C7", "#FFFFFF", 1);
        btnOpenShizuku.setOnClickListener(v -> openOrInstallShizuku());
        btnGrantShizuku.setOnClickListener(v -> requestShizukuPermission());

        LinearLayout cGameInfo = makeCard(tabRoots[0], "2. Trạng thái Game & GitHub");
        tvGameStatus = makeBodyText(cGameInfo, "Đang quét thư mục dữ liệu game...");
        tvRemoteStatus = makeBodyText(cGameInfo, "GitHub: đang kiểm tra bản mới nhất...");
        tvRemoteStatus.setTextColor(Color.parseColor("#7DD3FC"));

        LinearLayout cSetupGuide = makeCard(tabRoots[0], "3. Hướng dẫn cài đặt (Mọi loại máy)");
        makeBodyText(cSetupGuide,
                "• Máy không Root (Android 11+ — Pixel, Samsung, Xiaomi, OPPO, Vivo, Realme...):\n"
                + "  1) Bật Tùy chọn nhà phát triển (chạm 7 lần vào Số bản dựng).\n"
                + "  2) Bật Gỡ lỗi không dây (Wireless Debugging).\n"
                + "  3) Mở Shizuku → Ghép đôi → nhập mã 6 số → Khởi động.\n"
                + "  4) Quay lại app này bấm 'Cấp quyền' ở mục (1).\n\n"
                + "• Lưu ý riêng Xiaomi / HyperOS / ColorOS / FuntouchOS:\n"
                + "  Bật thêm 'Gỡ lỗi USB (Cài đặt bảo mật)' / 'Tắt giám sát quyền' trong Tùy chọn nhà phát triển nếu Shizuku báo lỗi quyền.\n\n"
                + "• Máy đã Root (Magisk / KernelSU / APatch):\n"
                + "  Mở Shizuku → chọn 'Khởi động qua Root' là dùng được ngay.\n\n"
                + "• Khi game vừa cập nhật bản mới:\n"
                + "  App giữ nguyên chữ ký APK gốc. Nếu bản tĩnh chưa kịp ra, chọn [Việt hóa Động] để dịch trực tiếp theo nội dung.");

        // TAB 1: PATCH (Install / Restore / Launch / In-Game Perf / Uncensored / GameMode)
        LinearLayout cPatch = makeCard(tabRoots[1], "Cài đặt Việt Hóa");
        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setProgress(0);
        progressBar.setVisibility(View.GONE);
        LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(8));
        pbLp.topMargin = dp(8);
        cPatch.addView(progressBar, pbLp);

        tvProgressLabel = new TextView(this);
        tvProgressLabel.setVisibility(View.GONE);
        tvProgressLabel.setTextColor(Color.parseColor("#CBD5E1"));
        tvProgressLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tvProgressLabel.setPadding(0, dp(4), 0, 0);
        cPatch.addView(tvProgressLabel);

        btnInstallOnline = makeButton(cPatch, "Tải & Cài Đặt Việt Hóa (GitHub)", "#10B981", "#042F2E", 0);
        btnInstallOnline.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams mainBtnLp = (LinearLayout.LayoutParams) btnInstallOnline.getLayoutParams();
        mainBtnLp.topMargin = dp(10);
        btnInstallOnline.setOnClickListener(v -> startOnlineInstall());

        LinearLayout rowSec = makeRow(cPatch);
        btnInstallOffline = makeButton(rowSec, "Chọn file .ZIP offline", "#1E293B", "#E2E8F0", 1);
        btnCheckUpdate = makeButton(rowSec, "Check cập nhật", "#1E293B", "#7DD3FC", 1);
        btnInstallOffline.setOnClickListener(v -> pickOfflineZip());
        btnCheckUpdate.setOnClickListener(v -> {
            autoUpdateDialogShown = false;
            checkUpdatesAsync(true);
            probeGameAsync();
        });

        LinearLayout rowActions = makeRow(cPatch);
        btnRestore = makeButton(rowActions, "Khôi phục gốc", "#7F1D1D", "#FECACA", 1);
        btnOpenGame = makeButton(rowActions, "Mở Azur Promilia", "#2563EB", "#FFFFFF", 1);
        btnRestore.setOnClickListener(v -> confirmRestore());
        btnOpenGame.setOnClickListener(v -> launchGame());

        // Card 3: Performance & Graphics Mod (Multi-Device: Low-End + Gaming)
        LinearLayout cPerf = makeCard(tabRoots[1], "Mod Đồ Họa & Hiệu Năng");
        tvGameModeStatus = makeBodyText(cPerf, "⏳ Bật Shizuku để nhận diện phần cứng & tối ưu FPS (hỗ trợ cả máy yếu lẫn máy Gaming).");
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        int savedPreset = Math.max(0, Math.min(4, prefs.getInt(KEY_PERF_PRESET, 2)));
        int savedFpsIdx = Math.max(0, Math.min(PERF_FPS_VALUES.length - 1, prefs.getInt(KEY_PERF_FPS, 0)));
        int savedCustomPct = Math.max(45, Math.min(150, prefs.getInt(KEY_PERF_CUSTOM_PCT, 85)));
        boolean savedThermal = prefs.getBoolean(KEY_PERF_THERMAL, savedPreset == 3);
        boolean savedWm = prefs.getBoolean(KEY_PERF_WM, true);

        makeSmallLabel(cPerf, "Preset hiệu năng (tự động chọn phương thức phù hợp với máy):");
        spPerfPreset = makeDarkSpinner(cPerf, PERF_PRESET_LABELS, savedPreset);

        layoutCustomScale = new LinearLayout(this);
        layoutCustomScale.setOrientation(LinearLayout.VERTICAL);
        layoutCustomScale.setVisibility(savedPreset == 4 ? View.VISIBLE : View.GONE);
        layoutCustomScale.setPadding(0, dp(4), 0, dp(4));
        tvCustomScaleLabel = makeBodyText(layoutCustomScale,
                String.format(Locale.ROOT, "Tỷ lệ Render GPU tùy chỉnh: %.2f×", savedCustomPct / 100.0));
        sbCustomScale = new SeekBar(this);
        sbCustomScale.setMax(21); // 45%..150% step 5% -> (150-45)/5 = 21 steps
        sbCustomScale.setProgress((savedCustomPct - 45) / 5);
        layoutCustomScale.addView(sbCustomScale);
        cPerf.addView(layoutCustomScale);

        cbThermalUnlock = makeCheckBox(cPerf,
                "🌡️ Mở khóa nhiệt độ (Thermal Unlock — chống bóp FPS máy Gaming / nóng máy)",
                savedThermal);
        cbWmDownscale = makeCheckBox(cPerf,
                "📐 Hạ phân giải màn hình WM khi máy yếu không hỗ trợ GameMode (nhắc trước khi đổi)",
                savedWm);

        cbThermalUnlock.setOnCheckedChangeListener((buttonView, isChecked) ->
                getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit().putBoolean(KEY_PERF_THERMAL, isChecked).apply());
        cbWmDownscale.setOnCheckedChangeListener((buttonView, isChecked) ->
                getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit().putBoolean(KEY_PERF_WM, isChecked).apply());

        final int[] prevPreset = new int[]{savedPreset};
        spPerfPreset.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                layoutCustomScale.setVisibility(pos == 4 ? View.VISIBLE : View.GONE);
                if (pos != prevPreset[0]) {
                    prevPreset[0] = pos;
                    boolean autoThermal = (pos == 3);
                    cbThermalUnlock.setChecked(autoThermal);
                    getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit()
                            .putInt(KEY_PERF_PRESET, pos)
                            .putBoolean(KEY_PERF_THERMAL, autoThermal)
                            .apply();
                }
            }
            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });
        sbCustomScale.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int pct = 45 + progress * 5; // 45%–150%
                String note = pct == 100 ? " (Native gốc)" : (pct > 100 ? " (Siêu nét — tùy ROM/In-Game)" : " (Giảm tải GPU máy yếu)");
                tvCustomScaleLabel.setText(String.format(Locale.ROOT, "Tỷ lệ Render GPU tùy chỉnh: %.2f×%s", pct / 100.0, note));
                if (fromUser) {
                    getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit().putInt(KEY_PERF_CUSTOM_PCT, pct).apply();
                }
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        makeSmallLabel(cPerf, "Giới hạn / Mở khóa FPS hệ thống (Android 15+ mở khóa 60Hz, tới 120 FPS):");
        spPerfFps = makeDarkSpinner(cPerf, PERF_FPS_LABELS, savedFpsIdx);
        spPerfFps.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit().putInt(KEY_PERF_FPS, pos).apply();
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });

        LinearLayout rowGameMode = makeRow(cPerf);
        btnApplyGameMode = makeButton(rowGameMode, "Áp dụng Preset GPU/FPS", "#0284C7", "#FFFFFF", 1);
        btnResetGameMode = makeButton(rowGameMode, "Về mặc định", "#334155", "#E2E8F0", 1);
        btnApplyGameMode.setOnClickListener(v -> applySelectedGameMode());
        btnResetGameMode.setOnClickListener(v -> resetSelectedGameMode());

        View div = new View(this);
        div.setBackgroundColor(Color.parseColor("#23304A"));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        dlp.topMargin = dp(10);
        dlp.bottomMargin = dp(8);
        cPerf.addView(div, dlp);

        tvInGamePerfStatus = makeBodyText(cPerf,
                "🎨 Mở Khóa Đồ Họa In-Game (Mọi máy): Tải riêng 1 file (~24 MB) mở khóa Tỷ lệ kết xuất 50%-170%, SSAA OFF, GI/AO/Phản chiếu, DoF, LightShaft.");
        btnToggleInGamePerf = makeButton(cPerf, "Bật Mở Khóa Đồ Họa In-Game", "#0F766E", "#FFFFFF", 0);
        btnToggleInGamePerf.setOnClickListener(v -> toggleInGamePerfMod());

        View divUnc = new View(this);
        divUnc.setBackgroundColor(Color.parseColor("#23304A"));
        LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        ulp.topMargin = dp(10);
        ulp.bottomMargin = dp(8);
        cPerf.addView(divUnc, ulp);

        tvUncensoredStatus = makeBodyText(cPerf,
                "🔞 Uncensored (gỡ mờ — Mặc định TẮT): Tải riêng gói Uncensored (~25 MB) tắt làm mờ nhân vật khi zoom sát.");
        btnToggleUncensored = makeButton(cPerf, "Bật Uncensored (gỡ mờ)", "#0F766E", "#FFFFFF", 0);
        btnToggleUncensored.setOnClickListener(v -> toggleUncensoredMod());

        // TAB 2: LOG (clean monospace terminal card)
        LinearLayout cLog = makeCard(tabRoots[2], "Nhật ký xử lý");
        LinearLayout rowLogBtns = makeRow(cLog);
        ((LinearLayout.LayoutParams) rowLogBtns.getLayoutParams()).topMargin = 0;
        ((LinearLayout.LayoutParams) rowLogBtns.getLayoutParams()).bottomMargin = dp(8);
        Button btnCopyLog = makeButton(rowLogBtns, "Copy Log", "#1E293B", "#7DD3FC", 1);
        Button btnClearLog = makeButton(rowLogBtns, "Xóa Log", "#334155", "#E2E8F0", 1);
        btnCopyLog.setOnClickListener(v -> {
            android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(android.content.ClipData.newPlainText("AzurVI_Log", tvLog.getText()));
                toast("Đã copy nhật ký!");
            }
        });
        btnClearLog.setOnClickListener(v -> tvLog.setText(""));

        tvLog = new TextView(this);
        tvLog.setTextColor(Color.parseColor("#CBD5E1"));
        tvLog.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        tvLog.setTypeface(Typeface.MONOSPACE);
        tvLog.setMovementMethod(new ScrollingMovementMethod());
        tvLog.setBackground(makeCardBg("#090E17", "#1E293B", 10));
        tvLog.setPadding(dp(10), dp(10), dp(10), dp(10));
        tvLog.setMinLines(18);
        tvLog.setMaxLines(40);
        cLog.addView(tvLog);

        // TAB 3: SETTING + ABOUT SEIKOWO TEAM
        LinearLayout cSetting = makeCard(tabRoots[3], "Bộ nhớ & Cập nhật");
        makeBodyText(cSetting, "Dọn dẹp file ZIP / từ điển tải tạm để giải phóng bộ nhớ (vẫn giữ nguyên bản sao lưu gốc của game).");
        Button btnClearCache = makeButton(cSetting, "Xóa Cache ứng dụng", "#475569", "#F8FAFC", 0);
        btnClearCache.setOnClickListener(v -> clearAppCache());

        Button btnCheckGit = makeButton(cSetting, "Kiểm tra cập nhật GitHub", "#1E293B", "#7DD3FC", 0);
        btnCheckGit.setOnClickListener(v -> {
            autoUpdateDialogShown = false;
            checkUpdatesAsync(true);
            probeGameAsync();
        });

        LinearLayout cAbout = makeCard(tabRoots[3], "About — Seikowo Team");
        makeBodyText(cAbout, "Dự án Việt hóa Azur Promilia (PC & Android) bởi Seikowo Team.\nCảm ơn bạn đã đồng hành và ủng hộ nhóm!");

        LinearLayout rowWeb = makeRow(cAbout);
        Button btnHome = makeButton(rowWeb, "🌐 Trang chủ", "#1E293B", "#F8FAFC", 1);
        Button btnDonate = makeButton(rowWeb, "💖 Ủng hộ", "#831843", "#FCE7F3", 1);
        btnHome.setOnClickListener(v -> openUrl("https://seikowoteam.blogspot.com/"));
        btnDonate.setOnClickListener(v -> openUrl("https://seikowoteam.blogspot.com/p/ung-ho-chung-toi.html"));

        LinearLayout rowSocial = makeRow(cAbout);
        Button btnFb = makeButton(rowSocial, "📘 Fanpage", "#1D4ED8", "#FFFFFF", 1);
        Button btnDiscord = makeButton(rowSocial, "💬 Discord", "#4338CA", "#FFFFFF", 1);
        btnFb.setOnClickListener(v -> openUrl("https://www.facebook.com/Seikowo.team"));
        btnDiscord.setOnClickListener(v -> openUrl("https://discord.gg/uDK97hAbYE"));

        // Bottom Navigation Bar: Setup | Patch | Log | Setting
        LinearLayout bottomBar = new LinearLayout(this);
        bottomBar.setOrientation(LinearLayout.HORIZONTAL);
        bottomBar.setBackgroundColor(Color.parseColor("#0F172A"));
        bottomBar.setPadding(dp(6), dp(6), dp(6), dp(6));

        final String[] tabLabels = {"⚙️ Setup", "🧩 Patch", "📋 Log", "🛠️ Setting"};
        final Button[] tabBtns = new Button[4];
        for (int t = 0; t < 4; t++) {
            final int idx = t;
            Button b = new Button(this);
            b.setAllCaps(false);
            b.setText(tabLabels[t]);
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            b.setPadding(dp(4), dp(8), dp(4), dp(8));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (t > 0) blp.leftMargin = dp(4);
            bottomBar.addView(b, blp);
            tabBtns[t] = b;
            b.setOnClickListener(v -> {
                for (int k = 0; k < 4; k++) {
                    tabScrolls[k].setVisibility(k == idx ? View.VISIBLE : View.GONE);
                    tabBtns[k].setBackground(makeCardBg(k == idx ? "#1E293B" : "#0F172A", k == idx ? "#38BDF8" : "#1E293B", 10));
                    tabBtns[k].setTextColor(Color.parseColor(k == idx ? "#38BDF8" : "#94A3B8"));
                }
            });
        }
        int initialTab = isBackendReady() ? 1 : 0;
        for (int k = 0; k < 4; k++) {
            tabScrolls[k].setVisibility(k == initialTab ? View.VISIBLE : View.GONE);
            tabBtns[k].setBackground(makeCardBg(k == initialTab ? "#1E293B" : "#0F172A", k == initialTab ? "#38BDF8" : "#1E293B", 10));
            tabBtns[k].setTextColor(Color.parseColor(k == initialTab ? "#38BDF8" : "#94A3B8"));
        }
        outer.addView(bottomBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        setContentView(outer);
        log("Khởi động tool (" + getAppVersionName() + "). Đang kiểm tra GitHub...");
    }

    private LinearLayout makeCard(LinearLayout parent, String heading) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        int p = dp(14);
        card.setPadding(p, p, p, p);
        card.setBackground(makeCardBg("#141C2B", "#23304A", 14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(12);
        parent.addView(card, lp);

        TextView h = new TextView(this);
        h.setText(heading);
        h.setTextColor(Color.parseColor("#F1F5F9"));
        h.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        h.setPadding(0, 0, 0, dp(6));
        card.addView(h);
        return card;
    }

    private TextView makeBodyText(LinearLayout parent, String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(Color.parseColor("#CBD5E1"));
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tv.setPadding(0, dp(2), 0, dp(4));
        parent.addView(tv);
        return tv;
    }

    private LinearLayout makeRow(LinearLayout parent) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        parent.addView(row, lp);
        return row;
    }

    private Button makeButton(LinearLayout parent, String label, String bgHex, String fgHex, int weight) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(Color.parseColor(fgHex));
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        b.setBackground(makeCardBg(bgHex, "#334155", 10));
        b.setPadding(dp(8), dp(8), dp(8), dp(8));
        b.setMinimumHeight(dp(40));
        LinearLayout.LayoutParams lp;
        if (weight > 0) {
            lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight);
            lp.setMargins(dp(3), 0, dp(3), 0);
        } else {
            lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        parent.addView(b, lp);
        return b;
    }

    private TextView makeSmallLabel(LinearLayout parent, String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(Color.parseColor("#94A3B8"));
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(6);
        lp.bottomMargin = dp(3);
        parent.addView(tv, lp);
        return tv;
    }

    private CheckBox makeCheckBox(LinearLayout parent, String text, boolean checked) {
        CheckBox cb = new CheckBox(this);
        cb.setText(text);
        cb.setChecked(checked);
        cb.setTextColor(Color.parseColor("#CBD5E1"));
        cb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(4);
        parent.addView(cb, lp);
        return cb;
    }

    private Spinner makeDarkSpinner(LinearLayout parent, String[] items, int selectedIdx) {
        Spinner sp = new Spinner(this);
        sp.setBackground(makeCardBg("#1E293B", "#334155", 10));
        int p = dp(6);
        sp.setPadding(p, dp(2), p, dp(2));
        ArrayAdapter<String> ad = new ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, items) {
            @Override
            public View getView(int position, View convertView, ViewGroup parentView) {
                TextView tv = (TextView) super.getView(position, convertView, parentView);
                tv.setTextColor(Color.parseColor("#F8FAFC"));
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                tv.setPadding(dp(8), dp(8), dp(8), dp(8));
                return tv;
            }

            @Override
            public View getDropDownView(int position, View convertView, ViewGroup parentView) {
                TextView tv = (TextView) super.getDropDownView(position, convertView, parentView);
                tv.setBackgroundColor(Color.parseColor("#1E293B"));
                tv.setTextColor(Color.parseColor("#F8FAFC"));
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                tv.setPadding(dp(12), dp(12), dp(12), dp(12));
                return tv;
            }
        };
        sp.setAdapter(ad);
        if (selectedIdx >= 0 && selectedIdx < items.length) {
            sp.setSelection(selectedIdx, false);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(4);
        parent.addView(sp, lp);
        return sp;
    }

    private GradientDrawable makeCardBg(String fillHex, String strokeHex, int radiusDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.parseColor(fillHex));
        gd.setCornerRadius(dp(radiusDp));
        gd.setStroke(dp(1), Color.parseColor(strokeHex));
        return gd;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    // -------------------------------------------------------------------------
    // Shizuku State & Binding
    // -------------------------------------------------------------------------
    private boolean isPackageInstalled(String pkg) {
        try {
            getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    private void setBtnEnabled(Button b, boolean enabled) {
        b.setEnabled(enabled);
        b.setAlpha(enabled ? 1.0f : 0.42f);
    }

    private boolean isBackendReady() {
        return (serviceBound && patchService != null) || shellBackendReady;
    }

    private void updateShizukuUi() {
        boolean shizukuInstalled = isPackageInstalled(SHIZUKU_PKG);
        boolean binderAlive = false;
        boolean permGranted = false;
        try {
            binderAlive = Shizuku.pingBinder();
            if (binderAlive) {
                permGranted = Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
            }
        } catch (Throwable ignored) {
        }

        boolean backendReady = isBackendReady();

        if (!shizukuInstalled) {
            tvShizukuStatus.setText("🔴 Chưa cài ứng dụng Shizuku.\nNhấn 'Tải Shizuku' hoặc xem 'Hướng dẫn'.");
            btnOpenShizuku.setText("Tải Shizuku");
            btnGrantShizuku.setText("Cấp quyền");
            setBtnEnabled(btnGrantShizuku, false);
        } else if (!binderAlive) {
            tvShizukuStatus.setText("🟡 Đã cài Shizuku nhưng CHƯA BẬT.\nHãy mở Shizuku → Ghép đôi / Bắt đầu bằng Gỡ lỗi không dây.");
            btnOpenShizuku.setText("Mở Shizuku");
            btnGrantShizuku.setText("Cấp quyền");
            setBtnEnabled(btnGrantShizuku, false);
        } else if (!permGranted) {
            tvShizukuStatus.setText("🟡 Shizuku đang chạy! Cần bấm 'Cấp quyền' cho tool.");
            btnOpenShizuku.setText("Mở Shizuku");
            btnGrantShizuku.setText("Cấp quyền");
            setBtnEnabled(btnGrantShizuku, true);
        } else if (backendReady) {
            if (serviceBound && patchService != null) {
                tvShizukuStatus.setText("🟢 Shizuku sẵn sàng (UID 2000 — đọc/ghi được Android/data)");
            } else {
                tvShizukuStatus.setText("🟢 Shizuku sẵn sàng (Shell UID " + shellUid + " — chế độ tương thích Android 16 / XOS / HyperOS)");
            }
            btnOpenShizuku.setText("Mở Shizuku");
            btnGrantShizuku.setText("Đã sẵn sàng");
            setBtnEnabled(btnGrantShizuku, false);
        } else if (!lastConnectError.isEmpty()) {
            tvShizukuStatus.setText("🔴 Không kết nối được dịch vụ Shizuku (" + lastConnectError + ").\n"
                    + "Infinix XOS / Oppo / Realme: bật 'Tắt theo dõi quyền' (Disable permission monitoring) · Xiaomi: bật 'Gỡ lỗi USB (Cài đặt bảo mật)' & Pin 'Không hạn chế' cho Shizuku rồi bấm 'Thử lại'.");
            btnOpenShizuku.setText("Mở Shizuku");
            btnGrantShizuku.setText("Thử lại");
            setBtnEnabled(btnGrantShizuku, true);
        } else {
            tvShizukuStatus.setText("🟡 Đã cấp quyền Shizuku, đang kết nối (tự chuyển Shell sau 3s nếu ROM chặn)...");
            btnOpenShizuku.setText("Mở Shizuku");
            btnGrantShizuku.setText("Đang kết nối...");
            setBtnEnabled(btnGrantShizuku, false);
        }

        boolean ready = binderAlive && permGranted && backendReady && !busy;
        setBtnEnabled(btnInstallOnline, ready);
        setBtnEnabled(btnInstallOffline, ready);
        setBtnEnabled(btnRestore, ready);
        setBtnEnabled(btnOpenGame, isPackageInstalled(GAME_PKG));
        boolean sysReady = binderAlive && permGranted && backendReady && isPackageInstalled(GAME_PKG) && !busy;
        setBtnEnabled(btnApplyGameMode, sysReady);
        setBtnEnabled(btnResetGameMode, sysReady);
        updateInGamePerfUi();
        updateUncensoredUi();
        if (!binderAlive || !permGranted || !backendReady) {
            lastGameMode = null;
            lastPerfCaps = null;
            lastPerfState = null;
            updateGameModeUi();
        }
    }

    private void ensureServiceBound(boolean forceRetry) {
        try {
            if (!Shizuku.pingBinder()) return;
            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) return;
            if (isBackendReady() || serviceBindingInFlight) return;
            if (!forceRetry && !lastConnectError.isEmpty()) return;

            serviceBindingInFlight = true;
            lastConnectError = "";
            runOnUiThread(this::updateShizukuUi);
            if (preferDirectShell) {
                log("Đang kết nối trực tiếp Shizuku Shell (chế độ tương thích)...");
                tryActivateShellFallbackAsync("prefer_direct_shell");
                return;
            }
            log("Đang kết nối dịch vụ Shizuku (UserService)...");

            mainHandler.removeCallbacks(bindTimeoutRunnable);
            mainHandler.postDelayed(bindTimeoutRunnable, USER_SERVICE_TIMEOUT_MS);

            Shizuku.bindUserService(userServiceArgs, serviceConnection);
        } catch (Throwable t) {
            mainHandler.removeCallbacks(bindTimeoutRunnable);
            tryActivateShellFallbackAsync("bindUserService lỗi: " + t.getMessage());
        }
    }

    private void onUserServiceBindTimeout() {
        try {
            if (!Shizuku.pingBinder() || Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                serviceBindingInFlight = false;
                runOnUiThread(this::updateShizukuUi);
                return;
            }
            if ((serviceBound && patchService != null) || shellBackendReady) {
                serviceBindingInFlight = false;
                return;
            }
            log("⚠️ UserService không phản hồi sau 3s (thường gặp trên XOS / HyperOS / Android 16) → tự động chuyển sang Shizuku Shell trực tiếp...");
            try {
                Shizuku.unbindUserService(userServiceArgs, serviceConnection, true);
            } catch (Throwable ignored) {
            }
            tryActivateShellFallbackAsync("UserService timeout 3s");
        } catch (Throwable t) {
            tryActivateShellFallbackAsync("Timeout handler lỗi: " + t.getMessage());
        }
    }

    private void tryActivateShellFallbackAsync(String reason) {
        workerExecutor.execute(() -> {
            try {
                if ((serviceBound && patchService != null) || shellBackendReady) {
                    serviceBindingInFlight = false;
                    return;
                }
                String uid = ShizukuShellBackend.probeShellUid();
                shellUid = uid;
                shellBackendReady = true;
                serviceBindingInFlight = false;
                lastConnectError = "";
                log("🟢 Đã kết nối Shizuku Shell trực tiếp (UID " + uid + ")!");
                runOnUiThread(this::updateShizukuUi);
                probeGameAsync();
            } catch (Throwable t) {
                serviceBindingInFlight = false;
                shellBackendReady = false;
                String msg = t.getMessage() != null ? t.getMessage().trim() : "";
                lastConnectError = msg.isEmpty() ? reason : msg;
                log("❌ Không kết nối được UserService & Shell: " + lastConnectError);
                log("💡 Khắc phục trên Infinix XOS / Oppo / Xiaomi: vào Tùy chọn nhà phát triển bật 'Tắt theo dõi quyền' (Disable permission monitoring) hoặc 'Gỡ lỗi USB (Cài đặt bảo mật)'; đặt Pin 'Không hạn chế' cho Shizuku + dùng Shizuku bản GitHub mới nhất.");
                runOnUiThread(this::updateShizukuUi);
            }
        });
    }

    private void requestShizukuPermission() {
        try {
            if (!Shizuku.pingBinder()) {
                toast("Shizuku chưa chạy! Hãy mở Shizuku trước.");
                return;
            }
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                lastConnectError = "";
                serviceBindingInFlight = false;
                if (!serviceBound && patchService == null && shellBackendReady) {
                    probeGameAsync();
                } else {
                    ensureServiceBound(true);
                }
                return;
            }
            Shizuku.requestPermission(REQ_SHIZUKU_PERM);
        } catch (Throwable t) {
            toast("Lỗi xin quyền Shizuku: " + t.getMessage());
        }
    }

    private void openOrInstallShizuku() {
        Intent launch = getPackageManager().getLaunchIntentForPackage(SHIZUKU_PKG);
        if (launch != null) {
            startActivity(launch);
        } else {
            new AlertDialog.Builder(this)
                    .setTitle("Tải ứng dụng Shizuku")
                    .setMessage("Chọn nguồn tải Shizuku chính chủ:")
                    .setPositiveButton("Google Play", (d, w) -> openUrl(SHIZUKU_PLAY_URL))
                    .setNeutralButton("GitHub APK", (d, w) -> openUrl(SHIZUKU_RELEASES_URL))
                    .setNegativeButton("Đóng", null)
                    .show();
        }
    }

    private void clearAppCache() {
        if (busy) {
            toast("Đang xử lý tác vụ khác, vui lòng đợi xong rồi xóa cache.");
            return;
        }
        workerExecutor.execute(() -> {
            long freed = 0;
            File[] roots = new File[]{getExternalFilesDir(null), getCacheDir(), getExternalCacheDir()};
            for (File root : roots) {
                if (root == null || !root.exists()) continue;
                freed += dirSizeBytes(root);
                File[] children = root.listFiles();
                if (children != null) {
                    for (File child : children) {
                        deleteRecursive(child);
                    }
                }
            }
            final double mb = freed / (1024.0 * 1024.0);
            runOnUiThread(() -> {
                log(String.format(Locale.US, "🧹 Đã xóa cache & file tải tạm (giải phóng %.1f MB). Bản sao lưu game vẫn được giữ nguyên.", mb));
                toast(String.format(Locale.US, "Đã xóa cache (%.1f MB)!", mb));
                probeGameAsync();
            });
        });
    }

    private static long dirSizeBytes(File f) {
        if (f == null || !f.exists()) return 0;
        if (f.isFile()) return f.length();
        long sum = 0;
        File[] list = f.listFiles();
        if (list != null) {
            for (File c : list) sum += dirSizeBytes(c);
        }
        return sum;
    }

    private void showGuideDialog() {
        String msg =
                "📱 HƯỚNG DẪN CÀI VIỆT HÓA ANDROID (KHÔNG CẦN ROOT / KHÔNG CẦN PC)\n\n" +
                "1️⃣ Cài game Azur Promilia JP bản gốc từ CH Play/APKPure/TapTap, đăng nhập và tải XONG toàn bộ dữ liệu trong game, sau đó ĐÓNG HẲN GAME.\n\n" +
                "2️⃣ Tải & cài đặt ứng dụng 'Shizuku' (nút Tải Shizuku).\n\n" +
                "3️⃣ Bật Shizuku ngay trên điện thoại bằng Wi-Fi:\n" +
                "   • Cài đặt → Giới thiệu điện thoại → Chạm 7 lần vào 'Số bản dựng' (Build number) để bật Tùy chọn nhà phát triển.\n" +
                "   • Vào Hệ thống → Tùy chọn nhà phát triển → Bật 'Gỡ lỗi không dây' (Wireless debugging).\n" +
                "   • Mở Shizuku → mục 'Bắt đầu qua Gỡ lỗi không dây' → bấm 'Ghép đôi' (Pairing), nhập mã 6 số hiện trên thông báo → quay lại Shizuku bấm 'Bắt đầu' (Start).\n\n" +
                "4️⃣ Quay lại app này:\n" +
                "   • Bấm 'Cấp quyền' Shizuku (chọn Cho phép).\n" +
                "   • Bấm 'Tải & Cài Đặt Việt Hóa (GitHub)' → đợi 15-30s là xong!\n\n" +
                "5️⃣ Mục (3) Mod Đồ Họa & Hiệu Năng (Tùy chọn):\n" +
                "   • Máy yếu: Dùng 'Mod Mở Khóa Đồ Họa In-Game' để hạ Tỷ lệ kết xuất xuống 50% + tắt SSAA/GI/AO; hoặc dùng Preset 'Máy yếu (0.60×)' (nếu máy dùng WM hạ phân giải màn hình, nhớ bấm 'Về mặc định' sau khi chơi xong).\n" +
                "   • Máy Gaming / Android 15+: Preset 'Gaming Max' mở khóa giới hạn nhiệt (Thermal Unlock) & giới hạn 60Hz mặc định, hỗ trợ lên tới 120 FPS.\n\n" +
                "ℹ️ Lưu ý (Infinix XOS 16 / Xiaomi HyperOS / Realme / Oppo / Android 16):\n" +
                "   • Nếu bị kẹt kết nối Shizuku: vào Tùy chọn nhà phát triển bật 'Tắt theo dõi quyền' (Disable permission monitoring) hoặc 'Gỡ lỗi USB (Cài đặt bảo mật)', đặt Pin cho Shizuku thành 'Không hạn chế' và cho phép chạy nền.\n" +
                "   • App sẽ tự động chuyển sang chế độ Shizuku Shell trực tiếp sau 3 giây nếu ROM chặn UserService.\n" +
                "   • Không sửa/ký lại APK nên an toàn chữ ký gốc.\n" +
                "   • Khi có bản mới trên GitHub, mở app lên sẽ báo tự động ngay để cập nhật 1 chạm!";
        new AlertDialog.Builder(this)
                .setTitle("Hướng dẫn sử dụng")
                .setMessage(msg)
                .setPositiveButton("Đã hiểu", null)
                .show();
    }

    // -------------------------------------------------------------------------
    // Game Probe
    // -------------------------------------------------------------------------
    private String getGameFilesDir() {
        return Environment.getExternalStorageDirectory().getAbsolutePath() + "/Android/data/" + GAME_PKG + "/files";
    }

    /**
     * Gắn version được hỗ trợ từ latest-vi.json vào manifest trước khi đưa xuống backend.
     * Demo có thể override bằng --es demo_supported_ver để không phụ thuộc mạng.
     * Ở lần install, cờ legacy được consume đúng 1 lần.
     */
    private String augmentManifestForBackend(String manifestJson, boolean forInstall) {
        try {
            JSONObject o = new JSONObject((manifestJson == null || manifestJson.trim().isEmpty())
                    ? "{}" : manifestJson);
            String sup = demoSupportedVer;
            if (sup.isEmpty() && remoteInfo != null) {
                JSONObject an = remoteInfo.optJSONObject("android");
                if (an != null) sup = an.optString("resource_version", "");
            }
            if (!sup.trim().isEmpty()) o.put("supported_resource_version", sup.trim());
            if (forInstall) {
                boolean legacy = legacyInstallApproved;
                legacyInstallApproved = false;
                o.put("_allow_legacy", legacy);
                if (!demoCrcSkipRel.isEmpty()) o.put("_demo_crc_skip_rel", demoCrcSkipRel);
            }
            return o.toString();
        } catch (Throwable t) {
            return manifestJson;
        }
    }

    private String backendProbeGameState(String gameFilesDir, String manifestJson) throws Exception {
        String json = augmentManifestForBackend(manifestJson, false);
        final IViPatchService svc = patchService;
        if (svc != null) {
            try {
                return svc.probeGameState(gameFilesDir, json);
            } catch (Throwable t) {
                if (!shellBackendReady) throw new RuntimeException(t);
            }
        }
        return ShizukuShellBackend.probeGameState(gameFilesDir, json);
    }

    private String backendForceStopGame(String pkg) {
        final IViPatchService svc = patchService;
        if (svc != null) {
            try {
                return svc.forceStopGame(pkg);
            } catch (Throwable ignored) {
            }
        }
        return ShizukuShellBackend.forceStopGame(pkg);
    }

    private String backendInstallFromStaging(String stagingDir, String gameFilesDir, String manifestJson) throws Exception {
        String json = augmentManifestForBackend(manifestJson, true);
        final IViPatchService svc = patchService;
        if (svc != null) {
            try {
                return svc.installFromStaging(stagingDir, gameFilesDir, json);
            } catch (Throwable t) {
                if (!shellBackendReady) throw new RuntimeException(t);
            }
        }
        return ShizukuShellBackend.installFromStaging(stagingDir, gameFilesDir, json);
    }

    private String backendRestoreFromBackup(String gameFilesDir, String manifestJson) throws Exception {
        String json = augmentManifestForBackend(manifestJson, false);
        final IViPatchService svc = patchService;
        if (svc != null) {
            try {
                return svc.restoreFromBackup(gameFilesDir, json);
            } catch (Throwable t) {
                if (!shellBackendReady) throw new RuntimeException(t);
            }
        }
        return ShizukuShellBackend.restoreFromBackup(gameFilesDir, json);
    }

    /** Gate version trước mọi thao tác ghi file game. Popup chạy trên UI thread. */
    private void withVersionGate(final Runnable onProceed) {
        withVersionGate(onProceed, false);
    }

    private void withVersionGate(final Runnable onProceed, final boolean offerDynamic) {
        if (busy) return;
        if (!isBackendReady()) {
            toast("Shizuku chưa sẵn sàng!");
            return;
        }
        legacyInstallApproved = false;
        final String plan = currentPlanJson;
        workerExecutor.execute(() -> {
            try {
                String res = backendProbeGameState(getGameFilesDir(), plan);
                JSONObject st = new JSONObject(res);
                if (st.has("error")) throw new RuntimeException(st.optString("error"));
                final String state = st.optString("version_state", "unreadable");
                final String det = st.optString("detected_version", "");
                final String sup = st.optString("supported_version", "");
                runOnUiThread(() -> {
                    if ("match".equals(state)) {
                        onProceed.run();
                        return;
                    }
                    if ("newer".equals(state)) {
                        if (offerDynamic) {
                            new AlertDialog.Builder(this)
                                    .setTitle("Game mới hơn bản tĩnh (#" + det + ")")
                                    .setMessage("Resource game trên máy: #" + det + "\nGói Việt Hóa tĩnh: #" + sup
                                            + "\n\nBạn có thể dùng chế độ [Việt hóa Động] để tự tìm bảng chữ theo nội dung & patch trực tiếp bản mới này (bảo toàn CRC32 & hỗ trợ khôi phục gốc).")
                                    .setPositiveButton("Cài Việt hóa Động (#" + det + ")", (d, w) -> startDynamicInstall(det))
                                    .setNeutralButton("Cài kiểu cũ", (d, w) -> {
                                        legacyInstallApproved = true;
                                        onProceed.run();
                                    })
                                    .setNegativeButton("Đóng", null)
                                    .show();
                            return;
                        }
                        new AlertDialog.Builder(this)
                                .setTitle("Game mới hơn bản Việt Hóa")
                                .setMessage("Resource game trên máy: " + det + "\nGói Việt Hóa hỗ trợ: " + sup
                                        + "\n\nNếu chọn 'Vẫn cài bản cũ': chuỗi mới trong game vẫn là tiếng Nhật, "
                                        + "và file nào có CRC không khớp manifest sẽ bị BỎ QUA (giữ nguyên bản gốc) — "
                                        + "không ép cài bundle lệch.")
                                .setPositiveButton("Đợi bản mới", null)
                                .setNegativeButton("Vẫn cài bản cũ", (d, w) -> {
                                    legacyInstallApproved = true;
                                    onProceed.run();
                                })
                                .show();
                        return;
                    }
                    String title;
                    String msg;
                    if ("older".equals(state)) {
                        title = "Cần cập nhật game trước";
                        msg = "Game đang ở resource " + det + ", gói Việt Hóa hỗ trợ " + sup
                                + ".\n\nHãy cập nhật game trong CH Play/APKPure và tải xong dữ liệu rồi quay lại.";
                    } else if ("updating".equals(state)) {
                        title = "Game đang cập nhật dở";
                        msg = "Thấy nhiều manifest resource hoặc file tạm trong thư mục game (resource: "
                                + (det.isEmpty() ? "?" : det) + "). Hãy vào game tải xong dữ liệu rồi thử lại.";
                    } else {
                        title = "Không đọc được manifest game";
                        msg = "Không xác định được resource version đáng tin từ ManifestFiles/.hash. "
                                + "Hãy mở game, Verify/Repair tài nguyên rồi thử lại.";
                    }
                    new AlertDialog.Builder(this)
                            .setTitle(title)
                            .setMessage(msg)
                            .setPositiveButton("Đã hiểu", null)
                            .show();
                });
            } catch (Throwable t) {
                log("⚠️ Không kiểm tra được version game: " + t.getMessage());
                runOnUiThread(() -> new AlertDialog.Builder(this)
                        .setTitle("Chưa kiểm tra được version game")
                        .setMessage("Lỗi: " + t.getMessage() + "\n\nKhông tiến hành ghi file để tránh lệch dữ liệu.")
                        .setPositiveButton("Đã hiểu", null)
                        .show());
            }
        });
    }

    private void probeGameAsync() {
        if (!isBackendReady()) {
            runOnUiThread(() -> {
                if (!isPackageInstalled(GAME_PKG)) {
                    tvGameStatus.setText("❌ Chưa cài game Azur Promilia JP (" + GAME_PKG + ").");
                } else {
                    tvGameStatus.setText("⏳ Đã cài Azur Promilia JP. Bật & cấp quyền Shizuku ở mục (1) để kiểm tra & cài Việt hóa.");
                }
            });
            return;
        }
        final int seq = ++probeSeq;
        workerExecutor.execute(() -> {
            try {
                JSONObject caps = ShizukuShellBackend.detectPerfCapabilities(GAME_PKG);
                lastPerfCaps = caps;
                JSONObject gm = caps.optBoolean("has_game_mode", false)
                        ? ShizukuShellBackend.probeGameMode(GAME_PKG)
                        : new JSONObject("{\"supported\":false,\"reason\":\"ROM không bật GameManagerService\"}");
                lastGameMode = gm;
                lastPerfState = ShizukuShellBackend.probeUniversalPerfState(GAME_PKG, caps);
                String res = backendProbeGameState(getGameFilesDir(), currentPlanJson);
                if (seq != probeSeq) return;
                android.util.Log.i("AzurVI", "Probe(" + (patchService != null && !shellBackendReady ? "UserService" : "Shell") + "): " + res);
                JSONObject obj = new JSONObject(res);
                lastProbe = obj;
                try {
                    lastDynamicProbe = ShizukuShellBackend.probeDynamicSummary(getGameFilesDir());
                } catch (Throwable ignored) {
                    lastDynamicProbe = null;
                }
                String uncPlanJson = getUncensoredPlanJson();
                if (!uncPlanJson.isEmpty()) {
                    try {
                        lastUncensoredProbe = new JSONObject(backendProbeGameState(getGameFilesDir(), uncPlanJson));
                    } catch (Throwable ignored) {
                        lastUncensoredProbe = null;
                    }
                } else {
                    lastUncensoredProbe = null;
                }
                runOnUiThread(() -> {
                    renderProbeState(obj);
                    updateGameModeUi();
                });
            } catch (Throwable t) {
                log("Lỗi kiểm tra thư mục game: " + t.getMessage());
            }
        });
    }

    private void renderProbeState(JSONObject obj) {
        updateInGamePerfUi();
        updateUncensoredUi();
        if (!isPackageInstalled(GAME_PKG)) {
            tvGameStatus.setText("❌ Chưa cài game Azur Promilia JP (" + GAME_PKG + ").");
            return;
        }
        if (obj.has("error")) {
            tvGameStatus.setText("⚠️ Lỗi đọc thư mục game: " + obj.optString("error"));
            return;
        }
        boolean resExists = obj.optBoolean("res_exists", false);
        if (!resExists) {
            tvGameStatus.setText("⚠️ Chưa thấy thư mục .res/. Hãy mở game tải xong dữ liệu lần đầu rồi quay lại!");
            return;
        }
        updateGameStatusText(obj);
        evaluateUpdateNotifications();
        maybeShowUpdatePopup();
    }

    private void updateGameStatusText(JSONObject obj) {
        if (obj == null || !isPackageInstalled(GAME_PKG) || obj.has("error") || !obj.optBoolean("res_exists", false)) {
            return;
        }
        String det = obj.optString("detected_version", "");
        int total = obj.optInt("total", 0);
        int vi = obj.optInt("vi_count", 0);
        int perf = obj.optInt("perf_count", 0);
        int orig = obj.optInt("orig_count", 0);
        int bak = obj.optInt("backup_count", 0);
        String verInstalled = getSharedPreferences(PREFS_NAME, MODE_PRIVATE).getString(KEY_INSTALLED_VER, "");

        StringBuilder sb = new StringBuilder();
        sb.append("• Game JP: Đã cài · Resource ver: ").append(det.isEmpty() ? "?" : det).append("\n");
        JSONObject dyn = lastDynamicProbe;
        boolean dynActive = dyn != null && dyn.optBoolean("active", false);
        String vState = obj.optString("version_state", "");
        if (!vState.isEmpty() && !"match".equals(vState) && !(dynActive && "newer".equals(vState))) {
            String vNote;
            if ("newer".equals(vState)) vNote = "Game mới hơn gói tĩnh (bấm Cài để dùng chế độ Động)";
            else if ("older".equals(vState)) vNote = "Game cũ hơn gói dịch — hãy cập nhật game";
            else if ("updating".equals(vState)) vNote = "Game đang cập nhật dở — tạm chặn patch";
            else vNote = "Không đọc được manifest/.hash — tạm chặn patch";
            sb.append("⚠️ ").append(vNote)
              .append(" · hỗ trợ: ").append(obj.optString("supported_version", "?")).append("\n");
        }
        if (dynActive) {
            sb.append("✅ Đã Việt hóa Động (#")
              .append(dyn.optString("resource_version", det.isEmpty() ? "?" : det))
              .append(" · ").append(dyn.optInt("translated_rows", 0))
              .append("/").append(dyn.optInt("total_rows", 0)).append(" chuỗi)");
            int stCnt = dyn.optInt("static_count", 0);
            if (stCnt > 0) sb.append(" · +").append(stCnt).append(" font tĩnh");
            sb.append(" · Backup gốc: ").append(dyn.optBoolean("backup_ok", false) ? "Đầy đủ" : "Thiếu");
        } else if (total > 0) {
            if (vi == total) {
                sb.append("✅ Đã Việt hóa ").append(vi).append("/").append(total).append(" file");
                if (!verInstalled.isEmpty()) sb.append(" (").append(verInstalled).append(")");
                if (perf > 0) sb.append(" · +Mod Đồ họa");
            } else if (orig == total) {
                sb.append("📦 Đang ở bản gốc JP (").append(orig).append("/").append(total).append(" file) — sẵn sàng cài!");
            } else {
                sb.append("ℹ️ Việt hóa: ").append(vi).append("/").append(total)
                  .append(" · Gốc: ").append(orig).append("/").append(total);
            }
            if (bak > 0) {
                sb.append(" · Backup gốc: ").append(bak).append("/").append(total);
            } else {
                sb.append(" · Chưa có backup gốc");
            }
        }
        tvGameStatus.setText(sb.toString());
        updateInGamePerfUi();
        updateUncensoredUi();
    }

    // -------------------------------------------------------------------------
    // Auto-Update Check (GitHub latest-vi.json + Releases API fallback)
    // -------------------------------------------------------------------------
    private long getAppVersionCode() {
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            return PackageInfoCompat.getLongVersionCode(pi);
        } catch (Throwable t) {
            return BuildConfig.VERSION_CODE;
        }
    }

    private String getAppVersionName() {
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            if (pi.versionName != null && !pi.versionName.trim().isEmpty()) {
                return pi.versionName.trim();
            }
        } catch (Throwable ignored) {
        }
        return BuildConfig.VERSION_NAME;
    }

    private boolean isRemoteApkNewer(JSONObject apk) {
        if (apk == null) return false;
        long remoteCode = apk.optLong("version_code", 0);
        long localCode = getAppVersionCode();
        String remoteVer = apk.optString("version", "");
        if (remoteCode > 0 && localCode > 0) {
            if (remoteCode != localCode) return remoteCode > localCode;
            return false;
        }
        return !remoteVer.isEmpty() && compareSemver(remoteVer, getAppVersionName()) > 0;
    }

    private boolean isRemotePatchNewer(JSONObject remote) {
        if (remote == null) return false;
        JSONObject an = remote.optJSONObject("android");
        if (an == null) return false;
        String remotePatchVer = remote.optString("version", "");
        String remotePayloadHash = an.optString("payload_hash", "");
        String remoteZipSha = an.optString("sha256", "");

        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        String localPatchVer = prefs.getString(KEY_INSTALLED_VER, "");
        String installedZipSha = prefs.getString(KEY_INSTALLED_ZIP_SHA, "");
        String installedPayloadHash = prefs.getString(KEY_INSTALLED_PAYLOAD_HASH, "");

        boolean gameAlreadyVi = lastProbe != null
                && lastProbe.optInt("total", 0) > 0
                && lastProbe.optInt("vi_count", 0) == lastProbe.optInt("total", 0);
        String probePayloadHash = lastProbe != null ? lastProbe.optString("payload_hash", "") : "";

        if (gameAlreadyVi) {
            if (!remotePayloadHash.isEmpty() && remotePayloadHash.equalsIgnoreCase(probePayloadHash)) {
                if (!remotePatchVer.equals(localPatchVer) || !remotePayloadHash.equalsIgnoreCase(installedPayloadHash)) {
                    prefs.edit()
                            .putString(KEY_INSTALLED_VER, remotePatchVer)
                            .putString(KEY_INSTALLED_PAYLOAD_HASH, remotePayloadHash)
                            .apply();
                }
                return false;
            }
            if (!remoteZipSha.isEmpty() && remoteZipSha.equalsIgnoreCase(installedZipSha)) {
                return false;
            }
            if (!localPatchVer.isEmpty()) {
                return compareSemver(remotePatchVer, localPatchVer) > 0;
            }
            return false;
        }
        if (lastProbe == null) {
            return false; // Wait until game files are probed before claiming a patch update
        }
        return !localPatchVer.isEmpty() && compareSemver(remotePatchVer, localPatchVer) > 0;
    }

    private void cleanupStaleApkUpdate() {
        try {
            File apkFile = new File(new File(getExternalFilesDir(null), "updates"), "AzurPromilia-VI-Mobile-update.apk");
            if (apkFile.isFile()) apkFile.delete();
        } catch (Throwable ignored) {
        }
    }

    private void checkUpdatesAsync(boolean showPopupIfNew) {
        netExecutor.execute(() -> {
            try {
                log("Đang kiểm tra bản mới trên GitHub...");
                JSONObject data = fetchRemoteInfo();
                if (data == null) {
                    runOnUiThread(() -> tvRemoteStatus.setText("⚠️ Không kiểm tra được GitHub (vẫn cài được từ file .ZIP offline)."));
                    return;
                }
                remoteInfo = data;
                JSONObject anObj = data.optJSONObject("android");
                JSONObject apkObj = anObj != null ? anObj.optJSONObject("apk") : null;
                if (!isRemoteApkNewer(apkObj)) {
                    cleanupStaleApkUpdate();
                }
                runOnUiThread(() -> {
                    probeGameAsync(); // tính lại version_state với supported_version từ latest-vi.json
                    evaluateUpdateNotifications();
                    if (showPopupIfNew) maybeShowUpdatePopup();
                });
            } catch (Throwable t) {
                log("Lỗi check GitHub: " + t.getMessage());
            }
        });
    }

    private JSONObject fetchRemoteInfo() {
        // 1. Try GitHub Release latest download (no 5-minute raw CDN cache lag)
        try {
            String relJson = httpGetString(RELEASE_LATEST_JSON_URL);
            if (relJson != null && relJson.trim().startsWith("{")) {
                JSONObject j = new JSONObject(relJson);
                if (j.has("android")) return j;
            }
        } catch (Throwable ignored) {
        }
        // 2. Fallback to raw latest-vi.json with cache buster
        try {
            String raw = httpGetString(LATEST_JSON_URL + "?t=" + System.currentTimeMillis());
            if (raw != null && raw.trim().startsWith("{")) {
                JSONObject j = new JSONObject(raw);
                if (j.has("android")) return j;
            }
        } catch (Throwable ignored) {
        }
        // 3. Fallback to GitHub Releases API
        try {
            String api = httpGetString(RELEASES_API_URL);
            if (api != null) {
                JSONObject rel = new JSONObject(api);
                String tag = rel.optString("tag_name", "");
                JSONArray assets = rel.optJSONArray("assets");
                String zipUrl = "", zipName = "", latestJsonUrl = "";
                long zipSize = 0;
                String dictUrl = "";
                long dictSize = 0;
                if (assets != null) {
                    for (int i = 0; i < assets.length(); i++) {
                        JSONObject a = assets.getJSONObject(i);
                        String n = a.optString("name", "");
                        if (n.equals("latest-vi.json")) {
                            latestJsonUrl = a.optString("browser_download_url", "");
                        } else if (n.startsWith("AzurPromilia-Localization-Android-vi-") && n.endsWith(".zip")) {
                            zipUrl = a.optString("browser_download_url", "");
                            zipName = n;
                            zipSize = a.optLong("size", 0);
                        } else if (n.equals("vi-dict-jp.bin.gz")) {
                            dictUrl = a.optString("browser_download_url", "");
                            dictSize = a.optLong("size", 0);
                        }
                    }
                }
                if (!latestJsonUrl.isEmpty()) {
                    try {
                        String assetJson = httpGetString(latestJsonUrl);
                        if (assetJson != null && assetJson.trim().startsWith("{")) {
                            JSONObject j = new JSONObject(assetJson);
                            if (j.has("android")) return j;
                        }
                    } catch (Throwable ignored) {
                    }
                }
                if (!zipUrl.isEmpty()) {
                    JSONObject out = new JSONObject();
                    out.put("version", tag);
                    out.put("notes", rel.optString("body", ""));
                    JSONObject an = new JSONObject();
                    an.put("resource_version", "3330234");
                    an.put("filename", zipName);
                    an.put("size", zipSize);
                    an.put("sha256", "");
                    an.put("url", zipUrl);
                    if (!dictUrl.isEmpty()) {
                        JSONObject dc = new JSONObject();
                        dc.put("filename", "vi-dict-jp.bin.gz");
                        dc.put("size", dictSize);
                        dc.put("sha256", "");
                        dc.put("url", dictUrl);
                        an.put("dict", dc);
                    }
                    out.put("android", an);
                    return out;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private void evaluateUpdateNotifications() {
        if (remoteInfo == null) return;
        String remotePatchVer = remoteInfo.optString("version", "");
        JSONObject an = remoteInfo.optJSONObject("android");
        String rVer = an != null ? an.optString("resource_version", "") : "";
        long sz = an != null ? an.optLong("size", 0) : 0;
        JSONObject apk = an != null ? an.optJSONObject("apk") : null;
        String remoteApkVer = apk != null ? apk.optString("version", "") : "";
        String localAppVer = getAppVersionName();

        boolean hasNewApk = isRemoteApkNewer(apk);
        boolean hasNewPatch = isRemotePatchNewer(remoteInfo);
        if (lastProbe != null) {
            updateGameStatusText(lastProbe);
        }
        updateInGamePerfUi();
        updateUncensoredUi();
        boolean gameAlreadyVi = lastProbe != null
                && lastProbe.optInt("total", 0) > 0
                && lastProbe.optInt("vi_count", 0) == lastProbe.optInt("total", 0);

        tvRemoteStatus.setText(String.format(Locale.ROOT,
                "🌐 GitHub: %s (Mobile res %s · %.1f MB%s%s)",
                remotePatchVer, rVer, sz / (1024.0 * 1024.0),
                remoteApkVer.isEmpty() ? "" : " · App " + remoteApkVer,
                (!hasNewApk && !hasNewPatch && gameAlreadyVi) ? " · Đã đồng bộ" : ""));

        String localPatchVer = getSharedPreferences(PREFS_NAME, MODE_PRIVATE).getString(KEY_INSTALLED_VER, "");

        if (hasNewApk) {
            tvUpdateBanner.setVisibility(View.VISIBLE);
            tvUpdateBanner.setBackground(makeCardBg("#1E3A8A", "#38BDF8", 12));
            tvUpdateBanner.setText("🔔 CÓ BẢN APP MỚI " + remoteApkVer + " (hiện tại " + localAppVer + ") — Chạm vào đây để cập nhật App!");
            tvUpdateBanner.setOnClickListener(v -> startSelfApkUpdate(apk));
        } else if (hasNewPatch) {
            tvUpdateBanner.setVisibility(View.VISIBLE);
            tvUpdateBanner.setBackground(makeCardBg("#064E3B", "#10B981", 12));
            tvUpdateBanner.setText("🆕 Đã có bản Việt Hóa mới " + remotePatchVer + " (đang cài " + localPatchVer + ") — Bấm nút 'Tải & Cài Đặt' hoặc chạm đây!");
            tvUpdateBanner.setOnClickListener(v -> startOnlineInstall());
        } else {
            tvUpdateBanner.setVisibility(View.GONE);
        }
    }

    private void maybeShowUpdatePopup() {
        if (autoUpdateDialogShown || remoteInfo == null) return;
        JSONObject an = remoteInfo.optJSONObject("android");
        if (an == null) return;
        JSONObject apk = an.optJSONObject("apk");
        String remoteApkVer = apk != null ? apk.optString("version", "") : "";
        String remotePatchVer = remoteInfo.optString("version", "");
        String localPatchVer = getSharedPreferences(PREFS_NAME, MODE_PRIVATE).getString(KEY_INSTALLED_VER, "");
        String notes = remoteInfo.optString("notes", "");

        if (isRemoteApkNewer(apk)) {
            autoUpdateDialogShown = true;
            new AlertDialog.Builder(this)
                    .setTitle("Có bản App Việt Hóa mới (" + remoteApkVer + ")")
                    .setMessage("Phiên bản app hiện tại: " + getAppVersionName() + "\nPhiên bản mới trên GitHub: " + remoteApkVer + "\n\n" + notes)
                    .setPositiveButton("Tải & Cài đặt App", (d, w) -> startSelfApkUpdate(apk))
                    .setNegativeButton("Để sau", null)
                    .show();
        } else if (lastProbe != null && isRemotePatchNewer(remoteInfo)) {
            autoUpdateDialogShown = true;
            new AlertDialog.Builder(this)
                    .setTitle("Có bản dịch Việt Hóa mới (" + remotePatchVer + ")")
                    .setMessage("Bản đang cài trên máy: " + localPatchVer + "\nBản mới trên GitHub: " + remotePatchVer + "\n\n" + notes)
                    .setPositiveButton("Cập nhật ngay", (d, w) -> startOnlineInstall())
                    .setNegativeButton("Để sau", null)
                    .show();
        }
    }

    private static int compareSemver(String a, String b) {
        int[] pa = parseSemver(a);
        int[] pb = parseSemver(b);
        for (int i = 0; i < 3; i++) {
            if (pa[i] != pb[i]) return Integer.compare(pa[i], pb[i]);
        }
        return 0;
    }

    private static int[] parseSemver(String v) {
        int[] res = new int[]{0, 0, 0};
        if (v == null) return res;
        String clean = v.trim();
        if (clean.startsWith("v") || clean.startsWith("V")) clean = clean.substring(1);
        int dash = clean.indexOf('-');
        if (dash >= 0) clean = clean.substring(0, dash);
        String[] parts = clean.split("\\.");
        for (int i = 0; i < Math.min(3, parts.length); i++) {
            try {
                res[i] = Integer.parseInt(parts[i].replaceAll("[^0-9]", ""));
            } catch (NumberFormatException ignored) {
            }
        }
        return res;
    }

    // -------------------------------------------------------------------------
    // Self-update APK
    // -------------------------------------------------------------------------
    private void startSelfApkUpdate(JSONObject apkObj) {
        if (busy || apkObj == null) return;
        String url = apkObj.optString("url", "");
        String expectedSha = apkObj.optString("sha256", "").toLowerCase(Locale.ROOT);
        if (url.isEmpty()) {
            openUrl(RELEASES_PAGE_URL);
            return;
        }
        setBusy(true);
        netExecutor.execute(() -> {
            try {
                File dir = new File(getExternalFilesDir(null), "updates");
                dir.mkdirs();
                File apkFile = new File(dir, "AzurPromilia-VI-Mobile-update.apk");
                if (!apkFile.isFile() || expectedSha.isEmpty() || !sha256File(apkFile).equals(expectedSha)) {
                    log("Đang tải APK mới: " + url);
                    downloadFile(url, apkFile, apkObj.optLong("size", 0), "Đang tải APK mới");
                    if (!expectedSha.isEmpty()) {
                        String got = sha256File(apkFile);
                        if (!got.equals(expectedSha)) {
                            apkFile.delete();
                            throw new RuntimeException("SHA-256 APK tải về không khớp!");
                        }
                    }
                } else {
                    log("Dùng lại APK mới đã tải (SHA-256 khớp).");
                }

                PackageInfo archiveInfo = getPackageManager().getPackageArchiveInfo(apkFile.getAbsolutePath(), 0);
                if (archiveInfo == null || !getPackageName().equals(archiveInfo.packageName)) {
                    apkFile.delete();
                    throw new RuntimeException("File APK tải về không hợp lệ hoặc sai package.");
                }
                long archiveCode = PackageInfoCompat.getLongVersionCode(archiveInfo);
                if (archiveCode <= getAppVersionCode()) {
                    apkFile.delete();
                    log("ℹ️ Bản đang cài (" + getAppVersionName() + ") đã là mới nhất so với APK tải về.");
                    runOnUiThread(() -> {
                        setBusy(false);
                        setProgressUi(false, 0, "");
                        evaluateUpdateNotifications();
                        toast("Bạn đang ở bản APK mới nhất rồi!");
                    });
                    return;
                }

                log("Tải APK hoàn tất (code " + archiveCode + "), mở trình cài đặt...");
                runOnUiThread(() -> {
                    setBusy(false);
                    setProgressUi(false, 0, "");
                    launchApkInstaller(apkFile);
                });
            } catch (Throwable t) {
                log("❌ Lỗi tải APK mới: " + t.getMessage());
                runOnUiThread(() -> {
                    setBusy(false);
                    setProgressUi(false, 0, "");
                    toast("Lỗi tải APK: " + t.getMessage());
                });
            }
        });
    }

    private void launchApkInstaller(File apkFile) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !getPackageManager().canRequestPackageInstalls()) {
                pendingInstallApk = apkFile;
                toast("Hãy bật 'Cho phép từ nguồn này' rồi quay lại để tự mở cài đặt!");
                Intent permIntent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + getPackageName()));
                startActivity(permIntent);
                return;
            }
            Uri contentUri = FileProvider.getUriForFile(this, BuildConfig.APPLICATION_ID + ".fileprovider", apkFile);
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(contentUri, "application/vnd.android.package-archive");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        } catch (Throwable t) {
            log("Không mở được bộ cài trực tiếp (" + t.getMessage() + "), mở trình duyệt...");
            openUrl(RELEASES_PAGE_URL);
        }
    }

    // -------------------------------------------------------------------------
    // Graphics / Performance Mod (Cross-Device Engine + In-Game Unlock)
    // -------------------------------------------------------------------------
    private void updateGameModeUi() {
        if (tvGameModeStatus == null) return;
        JSONObject caps = lastPerfCaps;
        if (caps == null) {
            tvGameModeStatus.setText("⏳ Bật Shizuku để nhận diện phần cứng & tối ưu FPS (hỗ trợ cả máy yếu lẫn máy Gaming).");
            return;
        }

        StringBuilder badge = new StringBuilder();
        boolean hasGM = caps.optBoolean("has_game_mode", false);
        boolean hasDC = caps.optBoolean("has_device_config", false);
        boolean hasWM = caps.optBoolean("has_wm", false);
        boolean hasTH = caps.optBoolean("has_thermal", false);
        boolean hasFU = caps.optBoolean("has_fps_unlock", false);

        if (hasGM) badge.append("GameMode");
        if (hasDC) { if (badge.length() > 0) badge.append(" + "); badge.append("DevCfg"); }
        if (hasWM) { if (badge.length() > 0) badge.append(" + "); badge.append("WM"); }
        if (hasTH) { if (badge.length() > 0) badge.append(" + "); badge.append("Thermal"); }
        if (hasFU) { if (badge.length() > 0) badge.append(" + "); badge.append("Unlock120Hz"); }
        if (badge.length() > 0) badge.append(" + ");
        badge.append("RAM");

        if (cbThermalUnlock != null) cbThermalUnlock.setEnabled(hasTH && !busy);
        if (cbWmDownscale != null) {
            boolean wmNeeded = !hasGM && !hasDC && hasWM;
            cbWmDownscale.setVisibility(wmNeeded ? View.VISIBLE : View.GONE);
            cbWmDownscale.setEnabled(wmNeeded && !busy);
        }

        JSONObject st = lastPerfState;
        String dcConfig = st != null ? st.optString("dc_config", "") : "";
        boolean wmOvr   = st != null && st.optBoolean("wm_override", false);
        String wmSize   = st != null ? st.optString("wm_size", "") : "";
        boolean thOvr   = st != null && st.optBoolean("thermal_override", false);
        boolean fpsUnl  = st != null && st.optBoolean("fps_unlocked", false);

        String gmMode = "";
        if (hasGM && lastGameMode != null && lastGameMode.optBoolean("supported", false)) {
            String mode = lastGameMode.optString("mode", "standard");
            String sc   = lastGameMode.optString("scaling", "-1");
            String fps  = lastGameMode.optString("fps", "-1");
            if (!"standard".equalsIgnoreCase(mode) || (!sc.startsWith("-") && !sc.isEmpty())) {
                gmMode = "GameMode(" + mode.toUpperCase(Locale.ROOT)
                        + (sc.startsWith("-") ? "" : " " + sc + "×")
                        + (fps.startsWith("-") || "0".equals(fps) ? "" : " " + fps + "FPS") + ")";
            }
        }

        StringBuilder active = new StringBuilder();
        if (!gmMode.isEmpty()) active.append(gmMode);
        if (!dcConfig.isEmpty()) { if (active.length() > 0) active.append(" · "); active.append("DevCfg=").append(dcConfig); }
        if (wmOvr && !wmSize.isEmpty()) { if (active.length() > 0) active.append(" · "); active.append("⚠️ WM=").append(wmSize); }
        if (thOvr) { if (active.length() > 0) active.append(" · "); active.append("🌡️ ThermalUnlock"); }
        if (fpsUnl) { if (active.length() > 0) active.append(" · "); active.append("⚡ >60Hz ON"); }

        String modeNote = hasGM
                ? "Hỗ trợ GameMode chuẩn theo app"
                : "ROM không bật GameMode → tự chuyển sang chế độ Máy yếu (WM) / Gaming (Thermal + Hz)";

        if (active.length() == 0) {
            tvGameModeStatus.setText("🛡️ [" + badge + "]\n• " + modeNote + "\n• Trạng thái: Nguyên bản.");
        } else {
            tvGameModeStatus.setText("🛡️ [" + badge + "]\n⚡ Đang bật: " + active);
        }
    }

    private void updateInGamePerfUi() {
        if (tvInGamePerfStatus == null || btnToggleInGamePerf == null) return;
        boolean gameInstalled = isPackageInstalled(GAME_PKG);
        boolean gameVi = lastProbe != null && lastProbe.optInt("total", 0) > 0
                && lastProbe.optInt("vi_count", 0) == lastProbe.optInt("total", 0);
        boolean perfOn = lastProbe != null && lastProbe.optInt("perf_count", 0) > 0;
        boolean ready = isBackendReady() && gameInstalled && !busy && gameVi;

        if (!gameInstalled || !isBackendReady()) {
            tvInGamePerfStatus.setText("🎨 Mở Khóa Đồ Họa In-Game (Mọi máy): Tải riêng 1 file (~24 MB) mở khóa Tỷ lệ kết xuất 50%-170%, SSAA OFF, GI/AO/Phản chiếu, DoF, LightShaft.");
        } else if (!gameVi) {
            tvInGamePerfStatus.setText("🔒 Cần cài Việt hóa 7/7 ở mục (2) trước khi bật/tắt Mod Mở Khóa Đồ Họa In-Game.");
        } else if (perfOn) {
            tvInGamePerfStatus.setText("✅ Mod Mở Khóa Đồ Họa In-Game: ĐANG BẬT (Đã mở Tỷ lệ kết xuất 50%-170%, SSAA OFF, GI/AO/Phản chiếu, DoF, LightShaft/LensFlare/UVDistort, ASM|CSM).");
        } else {
            tvInGamePerfStatus.setText("🎨 Mod Mở Khóa Đồ Họa In-Game: CHƯA BẬT (Bấm nút dưới để mở toàn bộ thanh chỉnh đồ họa PC bị ẩn trên Mobile).");
        }

        if (perfOn) {
            btnToggleInGamePerf.setText("Tắt Mod In-Game (Về Việt hóa chuẩn)");
            btnToggleInGamePerf.setBackground(makeCardBg("#7C2D12", "#334155", 10));
        } else {
            btnToggleInGamePerf.setText("Bật Mở Khóa Đồ Họa In-Game");
            btnToggleInGamePerf.setBackground(makeCardBg("#0F766E", "#334155", 10));
        }
        setBtnEnabled(btnToggleInGamePerf, ready);
    }

    private JSONObject getUncensoredRemoteObj() {
        JSONObject an = remoteInfo != null ? remoteInfo.optJSONObject("android") : null;
        return an != null ? an.optJSONObject("uncensored") : null;
    }

    private String getUncensoredPlanJson() {
        try {
            JSONObject u = getUncensoredRemoteObj();
            if (u != null && u.optJSONArray("files") != null && u.optJSONArray("files").length() > 0) {
                JSONObject p = new JSONObject();
                p.put("resource_version", u.optString("resource_version", "3330234"));
                p.put("files", u.getJSONArray("files"));
                return p.toString();
            }
        } catch (Throwable ignored) {
        }
        try (InputStream is = getAssets().open("android-deblur-deployment.json")) {
            return new String(readAllBytes(is), StandardCharsets.UTF_8);
        } catch (Throwable ignored) {
            return "";
        }
    }

    private void updateUncensoredUi() {
        if (tvUncensoredStatus == null || btnToggleUncensored == null) return;
        boolean gameInstalled = isPackageInstalled(GAME_PKG);
        JSONObject p = lastUncensoredProbe;
        int total = p != null ? p.optInt("total", 0) : 0;
        int on = p != null ? p.optInt("vi_count", 0) : 0;
        int off = p != null ? p.optInt("orig_count", 0) : 0;

        if (!gameInstalled || !isBackendReady()) {
            tvUncensoredStatus.setText("🔞 Uncensored (gỡ mờ — Mặc định TẮT): Tải riêng gói Uncensored (~25 MB) tắt làm mờ nhân vật khi zoom sát.");
            btnToggleUncensored.setText("Bật Uncensored (gỡ mờ)");
            btnToggleUncensored.setBackground(makeCardBg("#0F766E", "#334155", 10));
            setBtnEnabled(btnToggleUncensored, false);
            return;
        }
        if (p == null || total == 0) {
            tvUncensoredStatus.setText("ℹ️ Uncensored (gỡ mờ): Chưa hỗ trợ bản này.");
            btnToggleUncensored.setText("Chưa hỗ trợ");
            btnToggleUncensored.setBackground(makeCardBg("#334155", "#475569", 10));
            setBtnEnabled(btnToggleUncensored, false);
            return;
        }
        if (on == total) {
            tvUncensoredStatus.setText("✅ Uncensored (gỡ mờ): Đang BẬT (" + on + "/" + total + ")");
            btnToggleUncensored.setText("Tắt Uncensored (khôi phục gốc)");
            btnToggleUncensored.setBackground(makeCardBg("#7C2D12", "#334155", 10));
        } else if (off == total) {
            tvUncensoredStatus.setText("🛡️ Uncensored (gỡ mờ): Đang TẮT (0/" + total + " — mặc định Tắt)");
            btnToggleUncensored.setText("Bật Uncensored (gỡ mờ)");
            btnToggleUncensored.setBackground(makeCardBg("#0F766E", "#334155", 10));
        } else {
            tvUncensoredStatus.setText("⚠️ Uncensored (gỡ mờ): Bật dở dang (" + on + "/" + total + ")");
            btnToggleUncensored.setText("Bật tiếp Uncensored (" + on + "/" + total + ")");
            btnToggleUncensored.setBackground(makeCardBg("#0F766E", "#334155", 10));
        }
        setBtnEnabled(btnToggleUncensored, !busy);
    }

    private void toggleUncensoredMod() {
        withVersionGate(this::toggleUncensoredModInternal);
    }

    private void toggleUncensoredModInternal() {
        if (busy || !isBackendReady()) return;
        final String uncPlanJson = getUncensoredPlanJson();
        if (uncPlanJson.isEmpty()) {
            toast("Chưa có manifest Uncensored cho bản này.");
            return;
        }
        JSONObject p = lastUncensoredProbe;
        final boolean turnOn = !(p != null && p.optInt("total", 0) > 0
                && p.optInt("vi_count", 0) == p.optInt("total", 0));
        setBusy(true);
        workerExecutor.execute(() -> {
            File staging = new File(getExternalFilesDir(null), "staging_uncensored");
            try {
                JSONObject uncPlan = new JSONObject(uncPlanJson);
                JSONArray files = uncPlan.getJSONArray("files");
                if (!turnOn) {
                    log("Đang đóng game & tắt Uncensored (khôi phục file gốc)...");
                    backendForceStopGame(GAME_PKG);
                    setProgressUi(true, 60, "Đang khôi phục file gốc Uncensored...");
                    String res = backendRestoreFromBackup(getGameFilesDir(), uncPlan.toString());
                    if (res == null || !res.startsWith("OK:")) {
                        throw new RuntimeException(res == null ? "Shizuku null" : res.replaceFirst("^ERR:", ""));
                    }
                    log("🔄 Đã TẮT Uncensored (khôi phục " + res.substring(3) + " file gốc).");
                    runOnUiThread(() -> {
                        setBusy(false);
                        setProgressUi(false, 100, "");
                        probeGameAsync();
                        toast("Đã tắt Uncensored (khôi phục nguyên bản)!");
                    });
                    return;
                }

                JSONObject uncRem = getUncensoredRemoteObj();
                if (uncRem == null || uncRem.optString("url", "").isEmpty()) {
                    throw new RuntimeException("Chưa có thông tin gói Uncensored từ GitHub. Bấm 'Check cập nhật' rồi thử lại!");
                }
                String dlUrl = uncRem.getString("url");
                String zipSha = uncRem.optString("sha256", "").toLowerCase(Locale.ROOT);
                long dlSize = uncRem.optLong("zip_size", 0);
                File zipFile = new File(getExternalFilesDir(null), "uncensored_patch_download.zip");

                boolean cachedOk = zipFile.isFile() && !zipSha.isEmpty() && sha256File(zipFile).equals(zipSha);
                if (cachedOk) {
                    log("Dùng lại gói Uncensored đã lưu cục bộ (SHA-256 khớp).");
                } else {
                    log("Đang tải gói Uncensored (gỡ mờ)...");
                    downloadFile(dlUrl, zipFile, dlSize, "Tải Uncensored");
                    if (!zipSha.isEmpty()) {
                        String got = sha256File(zipFile);
                        if (!got.equals(zipSha)) {
                            zipFile.delete();
                            throw new RuntimeException("SHA-256 file ZIP Uncensored không khớp! (" + got + ")");
                        }
                    }
                }

                deleteRecursive(staging);
                staging.mkdirs();
                setProgressUi(true, 65, "Đang giải nén " + files.length() + " file Uncensored...");
                for (int i = 0; i < files.length(); i++) {
                    JSONObject it = files.getJSONObject(i);
                    String rel = it.getString("relative_path").replace('\\', '/');
                    long sz = it.getLong("size");
                    String tgtSha = it.getString("target_sha256").toLowerCase(Locale.ROOT);
                    File outF = new File(staging, rel);
                    if (!extractEntryMatchingSha(zipFile, rel, sz, tgtSha, outF)) {
                        throw new RuntimeException("Thiếu hoặc sai SHA-256 file " + rel + " trong gói ZIP.");
                    }
                }

                log("Đang đóng game & cài " + files.length() + " file Uncensored...");
                backendForceStopGame(GAME_PKG);
                setProgressUi(true, 90, "Đang ghi file & kiểm tra SHA-256...");
                String result = backendInstallFromStaging(staging.getAbsolutePath(), getGameFilesDir(), uncPlan.toString());
                deleteRecursive(staging);

                if (result == null || !result.startsWith("OK:")) {
                    throw new RuntimeException(result == null ? "Không nhận được phản hồi Shizuku" : result.replaceFirst("^ERR:", ""));
                }
                log("✅ ĐÃ BẬT Uncensored (gỡ mờ) (" + files.length() + " file)!");
                runOnUiThread(() -> {
                    setBusy(false);
                    setProgressUi(false, 100, "");
                    probeGameAsync();
                    toast("Đã bật Uncensored (gỡ mờ)!");
                });
            } catch (Throwable t) {
                deleteRecursive(staging);
                log("❌ Lỗi Uncensored: " + t.getMessage());
                runOnUiThread(() -> {
                    setBusy(false);
                    setProgressUi(false, 0, "");
                    toast("Lỗi: " + t.getMessage());
                });
            }
        });
    }

    private void applySelectedGameMode() {
        if (busy || !isPackageInstalled(GAME_PKG)) return;
        if (!Shizuku.pingBinder() || Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            toast("Shizuku chưa sẵn sàng!");
            return;
        }
        int pIdx = spPerfPreset.getSelectedItemPosition();
        int fpsIdx = spPerfFps.getSelectedItemPosition();
        int fps = PERF_FPS_VALUES[Math.max(0, Math.min(PERF_FPS_VALUES.length - 1, fpsIdx))];

        double customScale = 1.0;
        if (pIdx == 4) {
            int pct = 45 + sbCustomScale.getProgress() * 5; // 45%–150%
            customScale = pct / 100.0;
        }

        boolean thermal = cbThermalUnlock != null && cbThermalUnlock.isChecked();
        boolean allowWm = cbWmDownscale == null || cbWmDownscale.isChecked();

        final int finalPIdx = pIdx;
        final double finalScale = customScale;
        final int finalFps = fps;
        final boolean finalThermal = thermal;
        final boolean finalWm = allowWm;

        if (lastPerfCaps == null) {
            setBusy(true);
            workerExecutor.execute(() -> {
                JSONObject caps = ShizukuShellBackend.detectPerfCapabilities(GAME_PKG);
                lastPerfCaps = caps;
                lastPerfState = ShizukuShellBackend.probeUniversalPerfState(GAME_PKG, caps);
                runOnUiThread(() -> {
                    setBusy(false);
                    confirmOrApplyUniversalPreset(finalPIdx, finalScale, finalFps, finalWm, finalThermal);
                });
            });
        } else {
            confirmOrApplyUniversalPreset(finalPIdx, finalScale, finalFps, finalWm, finalThermal);
        }
    }

    private void confirmOrApplyUniversalPreset(int pIdx, double customScale, int fps,
                                               boolean allowWm, boolean thermal) {
        JSONObject caps = lastPerfCaps;
        if (caps == null) {
            toast("Không phát hiện được khả năng thiết bị.");
            return;
        }
        double scale = ShizukuShellBackend.presetScaleForIndex(pIdx, customScale);
        boolean willUseWm = !caps.optBoolean("has_game_mode", false)
                && !caps.optBoolean("has_device_config", false)
                && caps.optBoolean("has_wm", false)
                && scale < 0.99 && allowWm;
        boolean alreadyWm = lastPerfState != null && lastPerfState.optBoolean("wm_override", false);

        if (willUseWm && !alreadyWm) {
            int nw = caps.optInt("native_width", 0);
            int nh = caps.optInt("native_height", 0);
            int nd = caps.optInt("native_density", 0);
            int[] dim = ShizukuShellBackend.computeScaledWmDimensions(nw, nh, nd, scale);
            new AlertDialog.Builder(this)
                    .setTitle("Hạ độ phân giải màn hình cho máy yếu?")
                    .setMessage("Thiết bị không bật GameMode theo từng app.\n\n"
                            + "App sẽ tạm thời hạ độ phân giải màn hình từ " + nw + "×" + nh
                            + " xuống " + dim[0] + "×" + dim[1] + " (~" + Math.round(scale * 100) + "%) "
                            + "và dọn RAM nền để giảm tối đa tải GPU.\n\n"
                            + "⚠️ Toàn giao diện máy sẽ nhỏ/to hơn một chút trong lúc chơi. "
                            + "Sau khi chơi xong hãy bấm 'Về mặc định' để trả về độ phân giải gốc!")
                    .setPositiveButton("Hạ phân giải + Giảm lag",
                            (d, w) -> doApplyUniversalPreset(pIdx, customScale, fps, true, thermal, true))
                    .setNeutralButton("Chỉ dọn RAM / Không đổi màn",
                            (d, w) -> doApplyUniversalPreset(pIdx, customScale, fps, false, thermal, true))
                    .setNegativeButton("Hủy", null)
                    .show();
            return;
        }
        doApplyUniversalPreset(pIdx, customScale, fps, allowWm, thermal, true);
    }

    private void doApplyUniversalPreset(int pIdx, double customScale, int fps,
                                        boolean allowWm, boolean thermal, boolean clearRam) {
        JSONObject caps = lastPerfCaps;
        if (caps == null) {
            toast("Không phát hiện được khả năng thiết bị.");
            return;
        }
        setBusy(true);
        workerExecutor.execute(() -> {
            try {
                String res = ShizukuShellBackend.applyUniversalPreset(
                        GAME_PKG, caps, pIdx, customScale, fps, allowWm, thermal, clearRam);
                lastPerfCaps = ShizukuShellBackend.detectPerfCapabilities(GAME_PKG);
                if (lastPerfCaps.optBoolean("has_game_mode", false)) {
                    lastGameMode = ShizukuShellBackend.probeGameMode(GAME_PKG);
                }
                lastPerfState = ShizukuShellBackend.probeUniversalPerfState(GAME_PKG, lastPerfCaps);
                runOnUiThread(() -> {
                    setBusy(false);
                    updateGameModeUi();
                    if (res.startsWith("OK:")) {
                        String detail = res.substring(3).trim();
                        log("✅ Đã áp dụng [" + detail + "]. Hãy mở/khởi động lại game!");
                        toast("Áp dụng thành công! Nếu game đang chạy hãy đóng mở lại game.");
                    } else {
                        String msg = res.replaceFirst("^ERR:", "");
                        log("⚠️ " + msg);
                        toast(msg);
                    }
                });
            } catch (Throwable t) {
                log("❌ Lỗi áp preset: " + t.getMessage());
                runOnUiThread(() -> { setBusy(false); toast("Lỗi: " + t.getMessage()); });
            }
        });
    }

    private void resetSelectedGameMode() {
        if (busy || !isPackageInstalled(GAME_PKG)) return;
        if (!Shizuku.pingBinder() || Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            toast("Shizuku chưa sẵn sàng!");
            return;
        }
        setBusy(true);
        workerExecutor.execute(() -> {
            JSONObject caps = lastPerfCaps != null ? lastPerfCaps
                    : ShizukuShellBackend.detectPerfCapabilities(GAME_PKG);
            lastPerfCaps = caps;
            String res = ShizukuShellBackend.resetUniversalPreset(GAME_PKG, caps);
            if (caps.optBoolean("has_game_mode", false)) {
                lastGameMode = ShizukuShellBackend.probeGameMode(GAME_PKG);
            }
            lastPerfState = ShizukuShellBackend.probeUniversalPerfState(GAME_PKG, caps);
            runOnUiThread(() -> {
                spPerfPreset.setSelection(2, false);
                spPerfFps.setSelection(0, false);
                if (cbThermalUnlock != null) cbThermalUnlock.setChecked(false);
                getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit()
                        .putInt(KEY_PERF_PRESET, 2)
                        .putInt(KEY_PERF_FPS, 0)
                        .putBoolean(KEY_PERF_THERMAL, false)
                        .apply();
                setBusy(false);
                updateGameModeUi();
                if (res.startsWith("OK:")) {
                    log("🔄 Đã reset về mặc định hệ thống (" + res.substring(3).trim() + ").");
                    toast("Đã về mặc định — tắt ép GPU / WM / Thermal / FPS.");
                } else {
                    log("⚠️ " + res);
                    toast(res);
                }
            });
        });
    }

    private void toggleInGamePerfMod() {
        withVersionGate(this::toggleInGamePerfModInternal);
    }

    private void toggleInGamePerfModInternal() {
        if (busy || !isBackendReady()) return;
        if (currentPlanJson == null || currentPlanJson.isEmpty()) {
            toast("Chưa có manifest android-deployment-vi.json.");
            return;
        }
        final boolean turnOn = !(lastProbe != null && lastProbe.optInt("perf_count", 0) > 0);
        setBusy(true);
        workerExecutor.execute(() -> {
            File staging = new File(getExternalFilesDir(null), "staging_perf");
            try {
                JSONObject plan = new JSONObject(currentPlanJson);
                String resVer = plan.getString("resource_version");
                JSONArray files = plan.getJSONArray("files");
                JSONObject perfRem = (remoteInfo != null && remoteInfo.optJSONObject("android") != null)
                        ? remoteInfo.optJSONObject("android").optJSONObject("perf")
                        : null;
                JSONObject androidRem = remoteInfo != null ? remoteInfo.optJSONObject("android") : null;

                String targetRel = perfRem != null ? perfRem.optString("relative_path", "") : "";
                JSONObject baseItem = null;
                if (!targetRel.isEmpty()) {
                    for (int i = 0; i < files.length(); i++) {
                        JSONObject it = files.getJSONObject(i);
                        if (targetRel.equals(it.getString("relative_path").replace('\\', '/'))) {
                            baseItem = it;
                            break;
                        }
                    }
                }
                if (baseItem == null) {
                    for (int i = 0; i < files.length(); i++) {
                        JSONObject it = files.getJSONObject(i);
                        if (!it.optString("perf_target_sha256", "").isEmpty()) {
                            baseItem = it;
                            targetRel = it.getString("relative_path").replace('\\', '/');
                            break;
                        }
                    }
                }
                if (baseItem == null) {
                    throw new RuntimeException("Không tìm thấy entry bảng đồ họa (perf_target_sha256) trong manifest.");
                }

                String srcSha = baseItem.getString("source_sha256").toLowerCase(Locale.ROOT);
                String viSha = baseItem.getString("target_sha256").toLowerCase(Locale.ROOT);
                String remotePerfSha = perfRem != null ? perfRem.optString("perf_target_sha256", "").toLowerCase(Locale.ROOT) : "";
                String localPerfSha = baseItem.optString("perf_target_sha256", "").toLowerCase(Locale.ROOT);
                String perfSha = (turnOn && !remotePerfSha.isEmpty())
                        ? remotePerfSha
                        : (!localPerfSha.isEmpty() ? localPerfSha : remotePerfSha);
                if (perfSha.isEmpty()) {
                    throw new RuntimeException("Thiếu perf_target_sha256 — hãy bấm 'Check cập nhật' trước.");
                }
                long fileSize = baseItem.getLong("size");

                String dlUrl;
                String zipSha;
                long dlSize;
                File zipFile;
                String desiredSha;
                String altSha;

                if (turnOn) {
                    if (perfRem == null || perfRem.optString("url", "").isEmpty()) {
                        throw new RuntimeException("Chưa có thông tin gói Mod Đồ Họa từ GitHub. Bấm 'Check cập nhật' rồi thử lại!");
                    }
                    dlUrl = perfRem.getString("url");
                    zipSha = perfRem.optString("sha256", "").toLowerCase(Locale.ROOT);
                    dlSize = perfRem.optLong("zip_size", perfRem.optLong("size", 0));
                    zipFile = new File(getExternalFilesDir(null), "perf_patch_download.zip");
                    desiredSha = perfSha;
                    altSha = viSha;
                } else {
                    zipFile = new File(getExternalFilesDir(null), "android_patch_download.zip");
                    desiredSha = viSha;
                    altSha = perfSha;
                    if (zipFile.isFile() && extractEntryMatchingSha(zipFile, targetRel, fileSize, desiredSha, null)) {
                        dlUrl = "";
                        zipSha = "";
                        dlSize = 0;
                    } else if (androidRem != null && !androidRem.optString("url", "").isEmpty()) {
                        dlUrl = androidRem.getString("url");
                        zipSha = androidRem.optString("sha256", "").toLowerCase(Locale.ROOT);
                        dlSize = androidRem.optLong("size", 0);
                    } else {
                        throw new RuntimeException("Chưa có file gói Việt hóa chuẩn và không kết nối được GitHub. Bấm 'Check cập nhật'!");
                    }
                }

                if (!dlUrl.isEmpty()) {
                    boolean cachedOk = zipFile.isFile() && !zipSha.isEmpty() && sha256File(zipFile).equals(zipSha);
                    if (cachedOk) {
                        log("Dùng lại file ZIP đã lưu cục bộ (SHA-256 khớp).");
                    } else {
                        log(turnOn ? "Đang tải gói Mở Khóa Đồ Họa In-Game..." : "Đang tải lại bảng Đồ Họa chuẩn...");
                        downloadFile(dlUrl, zipFile, dlSize, turnOn ? "Tải Mod In-Game" : "Tải gói chuẩn");
                        if (!zipSha.isEmpty()) {
                            String got = sha256File(zipFile);
                            if (!got.equals(zipSha)) {
                                zipFile.delete();
                                throw new RuntimeException("SHA-256 file ZIP không khớp! (" + got + ")");
                            }
                        }
                    }
                }

                deleteRecursive(staging);
                staging.mkdirs();
                File outFile = new File(staging, targetRel);
                setProgressUi(true, 65, "Đang giải nén file cấu hình đồ họa...");
                if (!extractEntryMatchingSha(zipFile, targetRel, fileSize, desiredSha, outFile)) {
                    throw new RuntimeException("Không tìm thấy hoặc sai SHA-256 file " + targetRel + " trong gói ZIP.");
                }

                JSONObject singleItem = new JSONObject();
                singleItem.put("relative_path", targetRel);
                singleItem.put("size", fileSize);
                singleItem.put("source_sha256", srcSha);
                singleItem.put("target_sha256", desiredSha);
                singleItem.put("perf_target_sha256", altSha);
                JSONObject singlePlan = new JSONObject();
                singlePlan.put("resource_version", resVer);
                singlePlan.put("files", new JSONArray().put(singleItem));

                log("Đang đóng game & cập nhật bảng đồ họa In-Game...");
                backendForceStopGame(GAME_PKG);
                setProgressUi(true, 90, "Đang ghi file & kiểm tra SHA-256...");
                String result = backendInstallFromStaging(staging.getAbsolutePath(), getGameFilesDir(), singlePlan.toString());
                deleteRecursive(staging);

                if (result == null || !result.startsWith("OK:")) {
                    throw new RuntimeException(result == null ? "Không nhận được phản hồi Shizuku" : result.replaceFirst("^ERR:", ""));
                }
                log(turnOn
                        ? "✅ ĐÃ BẬT Mod Mở Khóa Đồ Họa In-Game! Vào game -> Cài đặt -> Đồ họa -> chọn lại Preset (hoặc Đặt lại mặc định) để game áp dụng bảng mới."
                        : "🔄 Đã tắt Mod In-Game, trả về bảng Đồ Họa Việt hóa chuẩn.");
                runOnUiThread(() -> {
                    setBusy(false);
                    setProgressUi(false, 100, "");
                    probeGameAsync();
                    toast(turnOn ? "Đã bật Mod Mở Khóa Đồ Họa In-Game!" : "Đã tắt Mod In-Game!");
                });
            } catch (Throwable t) {
                deleteRecursive(staging);
                log("❌ Lỗi Mod In-Game: " + t.getMessage());
                runOnUiThread(() -> {
                    setBusy(false);
                    setProgressUi(false, 0, "");
                    toast("Lỗi: " + t.getMessage());
                });
            }
        });
    }

    private static boolean extractEntryMatchingSha(File zipFile, String relPath, long expectedSize,
                                                   String expectedSha, File destOrNull) throws Exception {
        String normTarget = relPath.replace('\\', '/');
        byte[] buf = new byte[524288];
        try (ZipInputStream zis = new ZipInputStream(new BufferedInputStream(new FileInputStream(zipFile)))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (entry.isDirectory()) continue;
                String name = entry.getName().replace('\\', '/');
                if (!name.endsWith(normTarget)) continue;
                MessageDigest md = MessageDigest.getInstance("SHA-256");
                long totalRead = 0;
                FileOutputStream fos = null;
                if (destOrNull != null) {
                    destOrNull.getParentFile().mkdirs();
                    fos = new FileOutputStream(destOrNull);
                }
                try {
                    int n;
                    while ((n = zis.read(buf)) > 0) {
                        md.update(buf, 0, n);
                        if (fos != null) fos.write(buf, 0, n);
                        totalRead += n;
                    }
                } finally {
                    if (fos != null) fos.close();
                }
                byte[] d = md.digest();
                StringBuilder sb = new StringBuilder(64);
                for (byte b : d) sb.append(String.format(Locale.ROOT, "%02x", b & 0xFF));
                return totalRead == expectedSize && sb.toString().equals(expectedSha);
            }
        }
        return false;
    }

    // -------------------------------------------------------------------------
    // Install / Restore Flows
    // -------------------------------------------------------------------------
    private void startOnlineInstall() {
        withVersionGate(this::startOnlineInstallInternal, true);
    }

    private void startOnlineInstallInternal() {
        if (busy) return;
        if (!isBackendReady()) {
            toast("Shizuku chưa sẵn sàng!");
            return;
        }
        if (remoteInfo == null || remoteInfo.optJSONObject("android") == null) {
            toast("Chưa lấy được thông tin từ GitHub. Thử bấm 'Check cập nhật' hoặc chọn file .ZIP offline.");
            return;
        }
        JSONObject an = remoteInfo.optJSONObject("android");
        String url = an.optString("url", "");
        String expectedSha = an.optString("sha256", "").toLowerCase(Locale.ROOT);
        long expectedSize = an.optLong("size", 0);
        String ver = remoteInfo.optString("version", getAppVersionName());

        setBusy(true);
        workerExecutor.execute(() -> {
            File zipFile = new File(getExternalFilesDir(null), "android_patch_download.zip");
            try {
                boolean cachedOk = zipFile.isFile() && !expectedSha.isEmpty() && sha256File(zipFile).equals(expectedSha);
                if (cachedOk) {
                    log("Dùng lại file ZIP đã tải trước (SHA-256 khớp).");
                } else {
                    log("Đang tải gói Việt hóa Mobile (" + ver + ") từ GitHub...");
                    downloadFile(url, zipFile, expectedSize, "Đang tải gói Việt hóa");
                    if (!expectedSha.isEmpty()) {
                        setProgressUi(true, 100, "Đang kiểm tra SHA-256...");
                        String got = sha256File(zipFile);
                        if (!got.equals(expectedSha)) {
                            zipFile.delete();
                            throw new RuntimeException("SHA-256 file ZIP không khớp! (" + got + ")");
                        }
                    }
                }
                applyFromZipStream(new FileInputStream(zipFile), ver, expectedSha);
            } catch (Throwable t) {
                log("❌ Lỗi cài đặt Online: " + t.getMessage());
                runOnUiThread(() -> {
                    setBusy(false);
                    setProgressUi(false, 0, "");
                    toast("Lỗi: " + t.getMessage());
                });
            }
        });
    }

    private void startDynamicInstall(final String liveVer) {
        if (busy) return;
        if (!isBackendReady()) {
            toast("Shizuku chưa sẵn sàng!");
            return;
        }
        final String gf = getGameFilesDir();
        final String effectiveVer = (liveVer != null && !liveVer.trim().isEmpty()) ? liveVer.trim() : "dynamic";
        setBusy(true);
        workerExecutor.execute(() -> {
            File staging = new File(getExternalFilesDir(null), "staging_dynamic");
            try {
                deleteRecursive(staging);
                if (!staging.mkdirs() && !staging.isDirectory()) {
                    throw new RuntimeException("Không thể tạo thư mục tạm staging_dynamic.");
                }

                // 1. Đảm bảo có từ điển vi-dict-jp.bin.gz
                File dictFile = new File(getExternalFilesDir(null), "vi-dict-jp.bin.gz");
                JSONObject dictObj = null;
                if (remoteInfo != null) {
                    JSONObject anObj = remoteInfo.optJSONObject("android");
                    if (anObj != null) dictObj = anObj.optJSONObject("dict");
                    if (dictObj == null || dictObj.optString("url", "").isEmpty()) {
                        dictObj = remoteInfo.optJSONObject("dict_jp");
                    }
                }
                String dictUrl = dictObj != null ? dictObj.optString("url", "") : "";
                String dictSha = dictObj != null ? dictObj.optString("sha256", "").toLowerCase(Locale.ROOT) : "";
                long dictSize = dictObj != null ? dictObj.optLong("size", 0) : 0;

                boolean dictReady = false;
                if (dictFile.isFile() && dictFile.length() > 100_000) {
                    if (dictSha.isEmpty() || sha256File(dictFile).equals(dictSha)) {
                        dictReady = true;
                        log("Dùng lại từ điển vi-dict-jp.bin.gz đã lưu cục bộ.");
                    }
                }
                File cachedZip = new File(getExternalFilesDir(null), "android_patch_download.zip");
                if (!dictReady && cachedZip.isFile()) {
                    File zipDictTmp = new File(staging, "vi-dict-jp.bin.gz");
                    if (extractZipEntryBySuffix(cachedZip, "vi-dict-jp.bin.gz", zipDictTmp)) {
                        String gotSha = sha256File(zipDictTmp);
                        if (dictSha.isEmpty() || gotSha.equals(dictSha)) {
                            File dictTmp = new File(getExternalFilesDir(null), "vi-dict-jp.bin.gz.tmp");
                            copyFile(zipDictTmp, dictTmp);
                            if (dictFile.exists()) dictFile.delete();
                            if (!dictTmp.renameTo(dictFile)) {
                                copyFile(dictTmp, dictFile);
                                dictTmp.delete();
                            }
                            dictReady = true;
                            log("Đã trích xuất vi-dict-jp.bin.gz từ gói ZIP cục bộ.");
                        }
                    }
                }
                if (!dictReady && !dictUrl.isEmpty()) {
                    log("Đang tải từ điển Việt hóa Động (vi-dict-jp.bin.gz)...");
                    File dictTmp = new File(getExternalFilesDir(null), "vi-dict-jp.bin.gz.tmp");
                    if (dictTmp.exists()) dictTmp.delete();
                    downloadFile(dictUrl, dictTmp, dictSize, "Đang tải từ điển Việt hóa");
                    if (!dictSha.isEmpty()) {
                        setProgressUi(true, 100, "Đang kiểm tra SHA-256 từ điển...");
                        String got = sha256File(dictTmp);
                        if (!got.equals(dictSha)) {
                            dictTmp.delete();
                            throw new RuntimeException("SHA-256 vi-dict-jp.bin.gz không khớp! (" + got + ")");
                        }
                    }
                    if (dictFile.exists()) dictFile.delete();
                    if (!dictTmp.renameTo(dictFile)) {
                        copyFile(dictTmp, dictFile);
                        dictTmp.delete();
                    }
                    dictReady = true;
                }
                if (!dictReady || !dictFile.isFile() || dictFile.length() < 1024) {
                    throw new RuntimeException("Chưa có từ điển vi-dict-jp.bin.gz. Hãy bấm 'Check cập nhật' khi có mạng hoặc chọn gói .ZIP có chứa từ điển.");
                }

                // 2. Quét pack lớn theo manifest đang active (VStringPool & Language Table JP)
                setProgressUi(true, 15, "Đang đọc manifest & quét pack ngôn ngữ JP...");
                log("Đang quét nội dung dữ liệu game (" + effectiveVer + ")...");
                File baseMf = new File(staging, "manifest_base.bytes");
                File streamMf = new File(staging, "manifest_stream.bytes");
                List<String> activeBaseNames = new ArrayList<>();
                List<String> activeStreamNames = new ArrayList<>();
                if (ShizukuShellBackend.copyPackageManifestToLocal(gf, "raw_base_package", effectiveVer, baseMf)) {
                    activeBaseNames = DynamicRawPatcher.parseYooManifestActivePacks(baseMf, 10_000_000L, 12);
                }
                if (baseMf.exists()) baseMf.delete();
                if (ShizukuShellBackend.copyPackageManifestToLocal(gf, "raw_streaming_package", effectiveVer, streamMf)) {
                    activeStreamNames = DynamicRawPatcher.parseYooManifestActivePacks(streamMf, 5_000_000L, 0);
                }
                if (streamMf.exists()) streamMf.delete();
                log("Manifest active packs: base=" + activeBaseNames.size() + " | streaming=" + activeStreamNames.size());

                List<String> basePacks = ShizukuShellBackend.listActiveMMapPacks(gf, "raw_base_package", activeBaseNames, 10_000_000L);
                List<String> streamPacks = ShizukuShellBackend.listActiveMMapPacks(gf, "raw_streaming_package", activeStreamNames, 5_000_000L);

                File livePoolFile = new File(staging, "live_pool.r");
                File probePool = new File(staging, "probe_pool.r");
                String poolRelUnderRes = null;
                long poolLiveSize = 0;
                String poolLiveSha = "";
                for (int pass = 0; pass < 2 && poolRelUnderRes == null; pass++) {
                    List<String> candList = (pass == 0) ? basePacks
                            : (activeBaseNames.isEmpty() ? java.util.Collections.emptyList()
                            : ShizukuShellBackend.listActiveMMapPacks(gf, "raw_base_package", null, 10_000_000L));
                    for (String item : candList) {
                        String[] parts = item.split("\\|", -1);
                        String rawRel = parts[0].trim();
                        if (rawRel.isEmpty()) continue;
                        String relUnderRes = rawRel.startsWith(".res/") ? rawRel.substring(5) : rawRel;
                        if (probePool.exists()) probePool.delete();
                        ShizukuShellBackend.copyGameRelativeToLocal(gf, ".res/" + relUnderRes, probePool);
                        if (probePool.isFile() && probePool.length() > 0 && DynamicRawPatcher.isVStringPoolFile(probePool)) {
                            if (livePoolFile.exists()) livePoolFile.delete();
                            if (!probePool.renameTo(livePoolFile)) {
                                copyFile(probePool, livePoolFile);
                                probePool.delete();
                            }
                            poolRelUnderRes = relUnderRes;
                            poolLiveSize = parts.length > 1 ? parseLongSafe(parts[1]) : livePoolFile.length();
                            if (poolLiveSize <= 0) poolLiveSize = livePoolFile.length();
                            poolLiveSha = (parts.length > 2 ? parts[2].trim() : "").toLowerCase(Locale.ROOT);
                            if (poolLiveSha.isEmpty()) poolLiveSha = sha256File(livePoolFile);
                            break;
                        }
                        if (probePool.exists()) probePool.delete();
                    }
                }

                setProgressUi(true, 28, "Đang định vị bảng ngôn ngữ JP...");
                File liveTableFile = new File(staging, "live_table.r");
                File probeTable = new File(staging, "probe_table.r");
                String tableRelUnderRes = null;
                long tableLiveSize = 0;
                String tableLiveSha = "";
                for (int pass = 0; pass < 2 && tableRelUnderRes == null; pass++) {
                    List<String> candList = (pass == 0) ? streamPacks
                            : (activeStreamNames.isEmpty() ? java.util.Collections.emptyList()
                            : ShizukuShellBackend.listActiveMMapPacks(gf, "raw_streaming_package", null, 5_000_000L));
                    for (String item : candList) {
                        String[] parts = item.split("\\|", -1);
                        String rawRel = parts[0].trim();
                        if (rawRel.isEmpty()) continue;
                        String relUnderRes = rawRel.startsWith(".res/") ? rawRel.substring(5) : rawRel;
                        if (probeTable.exists()) probeTable.delete();
                        ShizukuShellBackend.copyGameRelativeToLocal(gf, ".res/" + relUnderRes, probeTable);
                        if (probeTable.isFile() && probeTable.length() > 0 && DynamicRawPatcher.isLangTableFile(probeTable, "jp")) {
                            if (liveTableFile.exists()) liveTableFile.delete();
                            if (!probeTable.renameTo(liveTableFile)) {
                                copyFile(probeTable, liveTableFile);
                                probeTable.delete();
                            }
                            tableRelUnderRes = relUnderRes;
                            tableLiveSize = parts.length > 1 ? parseLongSafe(parts[1]) : liveTableFile.length();
                            if (tableLiveSize <= 0) tableLiveSize = liveTableFile.length();
                            tableLiveSha = (parts.length > 2 ? parts[2].trim() : "").toLowerCase(Locale.ROOT);
                            if (tableLiveSha.isEmpty()) tableLiveSha = sha256File(liveTableFile);
                            break;
                        }
                        if (probeTable.exists()) probeTable.delete();
                    }
                }

                if (poolRelUnderRes == null || tableRelUnderRes == null) {
                    throw new RuntimeException("Không tìm thấy pack VStringPool / Bảng ngôn ngữ JP trong .res/raw_*_package.\nHãy mở game cho tải đủ tài nguyên rồi thử lại.");
                }
                log("Tìm thấy pool=" + poolRelUnderRes + " | table=" + tableRelUnderRes);

                // 3. Xác định bản gốc sạch độc lập cho từng file (hỗ trợ tự sửa nếu 1 file đã patch, file kia chưa patch)
                setProgressUi(true, 38, "Đang kiểm tra bản gốc sạch để sao lưu...");
                File cleanPool = new File(staging, "clean_pool.r");
                File cleanTable = new File(staging, "clean_table.r");
                String origPoolSha = "";
                String origTableSha = "";
                boolean cleanPoolReady = false;
                boolean cleanTableReady = false;

                JSONObject prevDyn = ShizukuShellBackend.readDynamicState(gf);
                if (prevDyn != null) {
                    String prevVer = prevDyn.optString("resource_version", "");
                    String prevPoolRel = prevDyn.optString("pool_rel", "");
                    String prevTableRel = prevDyn.optString("table_rel", "");
                    String prevPoolPatchSha = prevDyn.optString("pool_patched_sha256", "").toLowerCase(Locale.ROOT);
                    String prevTablePatchSha = prevDyn.optString("table_patched_sha256", "").toLowerCase(Locale.ROOT);
                    String prevPoolSrcSha = prevDyn.optString("pool_source_sha256", "").toLowerCase(Locale.ROOT);
                    String prevTableSrcSha = prevDyn.optString("table_source_sha256", "").toLowerCase(Locale.ROOT);
                    if (!prevVer.isEmpty()) {
                        if (poolRelUnderRes.equals(prevPoolRel) && poolLiveSha.equals(prevPoolPatchSha) && !prevPoolSrcSha.isEmpty()) {
                            try {
                                ShizukuShellBackend.copyGameRelativeToLocal(gf, ".vi-android-dynamic-backup-" + prevVer + "/" + prevPoolRel, cleanPool);
                                if (cleanPool.isFile() && sha256File(cleanPool).equals(prevPoolSrcSha)) {
                                    origPoolSha = prevPoolSrcSha;
                                    cleanPoolReady = true;
                                    log("Tái sử dụng pool gốc sạch từ sao lưu Việt hóa Động trước.");
                                }
                            } catch (Throwable ignored) {
                            }
                        }
                        if (tableRelUnderRes.equals(prevTableRel) && tableLiveSha.equals(prevTablePatchSha) && !prevTableSrcSha.isEmpty()) {
                            try {
                                ShizukuShellBackend.copyGameRelativeToLocal(gf, ".vi-android-dynamic-backup-" + prevVer + "/" + prevTableRel, cleanTable);
                                if (cleanTable.isFile() && sha256File(cleanTable).equals(prevTableSrcSha)) {
                                    origTableSha = prevTableSrcSha;
                                    cleanTableReady = true;
                                    log("Tái sử dụng bảng ngôn ngữ gốc sạch từ sao lưu Việt hóa Động trước.");
                                }
                            } catch (Throwable ignored) {
                            }
                        }
                    }
                }

                if (!cleanPoolReady || !cleanTableReady) {
                    double liveRatio = DynamicRawPatcher.measureViRatioFromPair(livePoolFile, liveTableFile, "jp");
                    if (liveRatio <= 0.08) {
                        if (!cleanPoolReady) {
                            copyFile(livePoolFile, cleanPool);
                            origPoolSha = poolLiveSha;
                            cleanPoolReady = true;
                        }
                        if (!cleanTableReady) {
                            copyFile(liveTableFile, cleanTable);
                            origTableSha = tableLiveSha;
                            cleanTableReady = true;
                        }
                        log(String.format(Locale.US, "Đã xác nhận dữ liệu gốc sạch cho phần chưa sao lưu (tỉ lệ VI %.1f%%).", liveRatio * 100.0));
                    } else {
                        List<String> bakDirs = ShizukuShellBackend.listSiblingBackupCandidateDirs(gf);
                        File candPool = new File(staging, "cand_pool.r");
                        File candTable = new File(staging, "cand_table.r");
                        for (String bakDir : bakDirs) {
                            if (bakDir == null || bakDir.trim().isEmpty()) continue;
                            String normBak = bakDir.trim();
                            if (normBak.endsWith("/")) normBak = normBak.substring(0, normBak.length() - 1);

                            boolean havePoolCand = cleanPoolReady;
                            if (!havePoolCand) {
                                String[] pStat = ShizukuShellBackend.probeGameFileStat(gf, normBak + "/" + poolRelUnderRes);
                                if (parseLongSafe(pStat[0]) == poolLiveSize) {
                                    if (candPool.exists()) candPool.delete();
                                    try {
                                        ShizukuShellBackend.copyGameRelativeToLocal(gf, normBak + "/" + poolRelUnderRes, candPool);
                                        if (candPool.isFile() && candPool.length() == poolLiveSize
                                                && DynamicRawPatcher.isVStringPoolFile(candPool)) {
                                            havePoolCand = true;
                                        }
                                    } catch (Throwable ignored) {
                                    }
                                }
                            }

                            boolean haveTableCand = cleanTableReady;
                            if (!haveTableCand) {
                                String[] tStat = ShizukuShellBackend.probeGameFileStat(gf, normBak + "/" + tableRelUnderRes);
                                if (parseLongSafe(tStat[0]) == tableLiveSize) {
                                    if (candTable.exists()) candTable.delete();
                                    try {
                                        ShizukuShellBackend.copyGameRelativeToLocal(gf, normBak + "/" + tableRelUnderRes, candTable);
                                        if (candTable.isFile() && candTable.length() == tableLiveSize
                                                && DynamicRawPatcher.isLangTableFile(candTable, "jp")) {
                                            haveTableCand = true;
                                        }
                                    } catch (Throwable ignored) {
                                    }
                                }
                            }

                            if (!havePoolCand || !haveTableCand) continue;
                            File evalPool = cleanPoolReady ? cleanPool : candPool;
                            File evalTable = cleanTableReady ? cleanTable : candTable;
                            double bakRatio = DynamicRawPatcher.measureViRatioFromPair(evalPool, evalTable, "jp");
                            if (bakRatio <= 0.05) {
                                if (!cleanPoolReady) {
                                    copyFile(candPool, cleanPool);
                                    origPoolSha = sha256File(cleanPool);
                                    cleanPoolReady = true;
                                }
                                if (!cleanTableReady) {
                                    copyFile(candTable, cleanTable);
                                    origTableSha = sha256File(cleanTable);
                                    cleanTableReady = true;
                                }
                                log("Khôi phục bản gốc sạch từ thư mục sao lưu " + normBak + ".");
                                break;
                            }
                        }
                        if (candPool.exists()) candPool.delete();
                        if (candTable.exists()) candTable.delete();
                        if (!cleanPoolReady || !cleanTableReady) {
                            throw new RuntimeException(String.format(Locale.US,
                                    "Dữ liệu game hiện tại đã được Việt hóa (tỉ lệ VI %.1f%%) nhưng không tìm thấy bản sao lưu gốc khớp phiên bản %s.\n\nVui lòng dùng chức năng Verify / Repair trong game để tải lại file gốc rồi cài Việt hóa Động.",
                                    liveRatio * 100.0, effectiveVer));
                        }
                    }
                }
                if (livePoolFile.exists()) livePoolFile.delete();
                if (liveTableFile.exists()) liveTableFile.delete();

                // 4. Nạp từ điển & patch in-place kèm cân bằng CRC32 GF(2)
                setProgressUi(true, 48, "Đang nạp từ điển vào bộ nhớ...");
                java.util.Map<String, String> dict = DynamicRawPatcher.loadVid1Dict(dictFile);
                log("Đã nạp từ điển Việt hóa: " + dict.size() + " mục.");

                setProgressUi(true, 62, "Đang dịch trực tiếp pack game (JP -> VI)...");
                File outPool = new File(staging, "patched_pool.r");
                File outTable = new File(staging, "patched_table.r");
                DynamicRawPatcher.PatchResult pr = DynamicRawPatcher.patchPoolAndTable(
                        cleanPool, cleanTable, outPool, outTable, dict, "jp");
                dict = null;
                if (pr == null || !outPool.isFile() || !outTable.isFile()) {
                    throw new RuntimeException("Quá trình patch động không tạo được file đầu ra.");
                }
                String patchedPoolSha = (pr.poolSha256 != null && !pr.poolSha256.isEmpty())
                        ? pr.poolSha256.toLowerCase(Locale.ROOT)
                        : sha256File(outPool);
                String patchedTableSha = (pr.tableSha256 != null && !pr.tableSha256.isEmpty())
                        ? pr.tableSha256.toLowerCase(Locale.ROOT)
                        : sha256File(outTable);
                log("Patch động hoàn tất: " + pr.translatedRows + "/" + pr.totalRows
                        + " dòng (GF2 swaps=" + pr.swapsApplied + ").");

                // 5. Tắt game, sao lưu sạch & ghi đè pack đã patch qua Shizuku
                setProgressUi(true, 82, "Đang ghi file Việt hóa vào dữ liệu game...");
                backendForceStopGame(GAME_PKG);

                ShizukuShellBackend.installDynamicFile(
                        gf, effectiveVer, poolRelUnderRes, cleanPool, outPool,
                        origPoolSha, outPool.length(), patchedPoolSha);
                String[] checkPool = ShizukuShellBackend.probeGameFileStat(gf, ".res/" + poolRelUnderRes);
                if (!patchedPoolSha.equalsIgnoreCase(checkPool[1])) {
                    throw new RuntimeException("Xác minh SHA-256 sau ghi cho pool thất bại: " + poolRelUnderRes);
                }

                ShizukuShellBackend.installDynamicFile(
                        gf, effectiveVer, tableRelUnderRes, cleanTable, outTable,
                        origTableSha, outTable.length(), patchedTableSha);
                String[] checkTable = ShizukuShellBackend.probeGameFileStat(gf, ".res/" + tableRelUnderRes);
                if (!patchedTableSha.equalsIgnoreCase(checkTable[1])) {
                    throw new RuntimeException("Xác minh SHA-256 sau ghi cho table thất bại: " + tableRelUnderRes);
                }

                // 6. Tùy chọn áp dụng thêm gói tĩnh (AST / font nếu khớp SHA nguồn) từ ZIP đã cache
                JSONArray staticArr = new JSONArray();
                try {
                    if (cachedZip.isFile() && currentPlanJson != null && !currentPlanJson.trim().isEmpty()) {
                        JSONObject planObj = new JSONObject(currentPlanJson);
                        JSONArray filesArr = planObj.optJSONArray("files");
                        if (filesArr != null && filesArr.length() > 0) {
                            try (java.util.zip.ZipFile zf = new java.util.zip.ZipFile(cachedZip)) {
                                for (int i = 0; i < filesArr.length(); i++) {
                                    JSONObject fo = filesArr.optJSONObject(i);
                                    if (fo == null) continue;
                                    String relRaw = fo.optString("relative_path", "").replace('\\', '/');
                                    while (relRaw.startsWith("./")) relRaw = relRaw.substring(2);
                                    while (relRaw.startsWith("/")) relRaw = relRaw.substring(1);
                                    String relUnderRes = relRaw.startsWith(".res/") ? relRaw.substring(5) : relRaw;
                                    if (!relUnderRes.startsWith("default_package/")) continue;
                                    String srcSha = fo.optString("source_sha256", "").toLowerCase(Locale.ROOT);
                                    String patSha = fo.optString("target_sha256", "").toLowerCase(Locale.ROOT);
                                    if (patSha.isEmpty()) {
                                        patSha = fo.optString("patched_sha256", "").toLowerCase(Locale.ROOT);
                                    }
                                    if (srcSha.isEmpty() || patSha.isEmpty()) continue;

                                    String[] liveStat = ShizukuShellBackend.probeGameFileStat(gf, ".res/" + relUnderRes);
                                    String curSha = liveStat[1] != null ? liveStat[1].toLowerCase(Locale.ROOT) : "";
                                    if (curSha.equals(srcSha)) {
                                        File stagedStatic = new File(staging, "static_" + i + ".r");
                                        if (extractZipEntryBySuffix(zf, relUnderRes, stagedStatic)
                                                && sha256File(stagedStatic).equalsIgnoreCase(patSha)) {
                                            File cleanStatic = new File(staging, "clean_static_" + i + ".r");
                                            ShizukuShellBackend.copyGameRelativeToLocal(gf, ".res/" + relUnderRes, cleanStatic);
                                            if (cleanStatic.isFile() && sha256File(cleanStatic).equalsIgnoreCase(srcSha)) {
                                                ShizukuShellBackend.installDynamicFile(
                                                        gf, effectiveVer, relUnderRes, cleanStatic, stagedStatic,
                                                        srcSha, stagedStatic.length(), patSha);
                                                String[] verifyStat = ShizukuShellBackend.probeGameFileStat(gf, ".res/" + relUnderRes);
                                                if (patSha.equalsIgnoreCase(verifyStat[1])) {
                                                    JSONObject sObj = new JSONObject();
                                                    sObj.put("relative_path", relUnderRes);
                                                    sObj.put("source_sha256", srcSha);
                                                    sObj.put("patched_sha256", patSha);
                                                    staticArr.put(sObj);
                                                }
                                            }
                                        }
                                    } else if (curSha.equals(patSha)) {
                                        String[] bakStat = ShizukuShellBackend.probeGameFileStat(
                                                gf, ".vi-android-dynamic-backup-" + effectiveVer + "/" + relUnderRes);
                                        if (srcSha.equalsIgnoreCase(bakStat[1])) {
                                            JSONObject sObj = new JSONObject();
                                            sObj.put("relative_path", relUnderRes);
                                            sObj.put("source_sha256", srcSha);
                                            sObj.put("patched_sha256", patSha);
                                            staticArr.put(sObj);
                                        }
                                    }
                                }
                            }
                        }
                    }
                } catch (Throwable stErr) {
                    log("Gói tĩnh bổ sung được bỏ qua an toàn: " + stErr.getMessage());
                }

                // 7. Ghi state JSON để hỗ trợ Probe & Khôi phục 1 chạm
                JSONObject state = new JSONObject();
                state.put("mode", "dynamic");
                state.put("resource_version", effectiveVer);
                state.put("pool_rel", poolRelUnderRes);
                state.put("pool_source_sha256", origPoolSha);
                state.put("pool_patched_sha256", patchedPoolSha);
                state.put("table_rel", tableRelUnderRes);
                state.put("table_source_sha256", origTableSha);
                state.put("table_patched_sha256", patchedTableSha);
                state.put("translated_rows", pr.translatedRows);
                state.put("total_rows", pr.totalRows);
                state.put("swaps_applied", pr.swapsApplied);
                state.put("static_files", staticArr);
                ShizukuShellBackend.writeDynamicState(gf, state);
                if (ShizukuShellBackend.readDynamicState(gf) == null) {
                    throw new RuntimeException("Không thể ghi tệp trạng thái .vi-android-dynamic-state.json.");
                }

                String installedVerLabel = remoteInfo != null
                        ? remoteInfo.optString("version", getAppVersionName())
                        : getAppVersionName();
                getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit()
                        .putString(KEY_INSTALLED_VER, installedVerLabel)
                        .remove(KEY_INSTALLED_ZIP_SHA)
                        .remove(KEY_INSTALLED_PAYLOAD_HASH)
                        .putBoolean(KEY_LEGACY_INSTALLED, false)
                        .apply();

                final int staticCount = staticArr.length();
                final int trRows = pr.translatedRows;
                final int totRows = pr.totalRows;
                log("✅ Cài Việt hóa Động hoàn tất (" + trRows + "/" + totRows + " chuỗi, " + staticCount + " gói tĩnh).");

                runOnUiThread(() -> {
                    setBusy(false);
                    setProgressUi(false, 0, "");
                    probeGameAsync();
                    new AlertDialog.Builder(this)
                            .setTitle("Việt hóa Động thành công!")
                            .setMessage("Đã dịch trực tiếp " + trRows + "/" + totRows
                                    + " chuỗi sang tiếng Việt trên phiên bản game " + effectiveVer
                                    + (staticCount > 0 ? (" (kèm " + staticCount + " gói tĩnh khớp SHA).") : ".")
                                    + "\n\nBạn có thể mở game ngay bây giờ.")
                            .setPositiveButton("Mở Game Ngay", (d, w) -> {
                                try {
                                    Intent li = getPackageManager().getLaunchIntentForPackage(GAME_PKG);
                                    if (li != null) startActivity(li);
                                    else toast("Không tìm thấy gói game " + GAME_PKG);
                                } catch (Throwable ex) {
                                    toast("Không thể mở game: " + ex.getMessage());
                                }
                            })
                            .setNegativeButton("Đóng", null)
                            .show();
                });
            } catch (Throwable t) {
                log("❌ Lỗi Việt hóa Động: " + t.getMessage());
                runOnUiThread(() -> {
                    setBusy(false);
                    setProgressUi(false, 0, "");
                    toast("Lỗi: " + t.getMessage());
                });
            } finally {
                deleteRecursive(staging);
            }
        });
    }

    private static long parseLongSafe(String s) {
        if (s == null) return 0L;
        try {
            return Long.parseLong(s.trim());
        } catch (Throwable ignored) {
            return 0L;
        }
    }

    private static boolean extractZipEntryBySuffix(File zipFile, String suffix, File dest) {
        try (java.util.zip.ZipFile zf = new java.util.zip.ZipFile(zipFile)) {
            return extractZipEntryBySuffix(zf, suffix, dest);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean extractZipEntryBySuffix(java.util.zip.ZipFile zf, String suffix, File dest) {
        try {
            String normSuffix = suffix.replace('\\', '/');
            while (normSuffix.startsWith("/")) normSuffix = normSuffix.substring(1);
            java.util.Enumeration<? extends ZipEntry> entries = zf.entries();
            while (entries.hasMoreElements()) {
                ZipEntry e = entries.nextElement();
                if (e.isDirectory()) continue;
                String name = e.getName().replace('\\', '/');
                while (name.startsWith("./")) name = name.substring(2);
                while (name.startsWith("/")) name = name.substring(1);
                if (name.equals(normSuffix) || name.endsWith("/" + normSuffix)) {
                    File parent = dest.getParentFile();
                    if (parent != null && !parent.exists()) parent.mkdirs();
                    try (InputStream in = zf.getInputStream(e);
                         FileOutputStream out = new FileOutputStream(dest)) {
                        byte[] buf = new byte[65536];
                        int n;
                        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    }
                    return true;
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static void copyFile(File src, File dst) throws java.io.IOException {
        File parent = dst.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        try (InputStream in = new FileInputStream(src);
             FileOutputStream out = new FileOutputStream(dst)) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
    }

    private void pickOfflineZip() {
        if (busy) return;
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/zip", "application/x-zip-compressed", "application/octet-stream"});
        startActivityForResult(intent, REQ_PICK_ZIP);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PICK_ZIP && resultCode == RESULT_OK && data != null && data.getData() != null) {
            final Uri uri = data.getData();
            withVersionGate(() -> installOfflineZip(uri));
        }
    }

    private void installOfflineZip(final Uri uri) {
        if (busy) return;
        if (!isBackendReady()) {
            toast("Shizuku chưa sẵn sàng!");
            return;
        }
        setBusy(true);
        workerExecutor.execute(() -> {
            try {
                log("Đang giải nén file ZIP đã chọn...");
                InputStream is = getContentResolver().openInputStream(uri);
                if (is == null) throw new RuntimeException("Không đọc được file đã chọn.");
                applyFromZipStream(is, "offline", "");
            } catch (Throwable t) {
                log("❌ Lỗi cài đặt Offline: " + t.getMessage());
                runOnUiThread(() -> {
                    setBusy(false);
                    setProgressUi(false, 0, "");
                    toast("Lỗi: " + t.getMessage());
                });
            }
        });
    }

    private void applyFromZipStream(InputStream rawIn, String labelVer, String expectedZipSha) throws Exception {
        File staging = new File(getExternalFilesDir(null), "staging");
        deleteRecursive(staging);
        staging.mkdirs();

        setProgressUi(true, 15, "Đang giải nén vào staging...");
        String extractedManifest = null;
        int fileCount = 0;

        try (ZipInputStream zis = new ZipInputStream(new BufferedInputStream(rawIn))) {
            ZipEntry entry;
            byte[] buf = new byte[524288];
            while ((entry = zis.getNextEntry()) != null) {
                if (entry.isDirectory()) continue;
                String name = entry.getName().replace('\\', '/');
                // Accept paths like android_game/..., tools/android-deployment-vi.json, or stripped prefix
                String cleanRel = null;
                if (name.endsWith("android-deployment-vi.json")) {
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    int n;
                    while ((n = zis.read(buf)) > 0) bos.write(buf, 0, n);
                    extractedManifest = new String(bos.toByteArray(), StandardCharsets.UTF_8);
                    continue;
                }
                int idx = name.indexOf("raw_base_package/");
                if (idx < 0) idx = name.indexOf("raw_streaming_package/");
                if (idx < 0) idx = name.indexOf("default_package/");
                if (idx >= 0) {
                    cleanRel = name.substring(idx);
                }
                if (cleanRel == null || cleanRel.contains("..")) continue;

                File out = new File(staging, cleanRel);
                out.getParentFile().mkdirs();
                try (FileOutputStream fos = new FileOutputStream(out)) {
                    int n;
                    while ((n = zis.read(buf)) > 0) fos.write(buf, 0, n);
                }
                fileCount++;
                setProgressUi(true, Math.min(70, 15 + fileCount * 8), "Đã giải nén " + fileCount + " file .r...");
            }
        }

        if (extractedManifest == null || extractedManifest.isEmpty()) {
            if (currentPlanJson.isEmpty()) throw new RuntimeException("Gói ZIP thiếu android-deployment-vi.json!");
            extractedManifest = currentPlanJson;
        } else {
            extractedManifest = mergePerfHashesIfMissing(extractedManifest, currentPlanJson);
            currentPlanJson = extractedManifest;
            getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit()
                    .putString(KEY_CACHED_PLAN, extractedManifest)
                    .putLong(KEY_CACHED_PLAN_APK_VER, BuildConfig.VERSION_CODE)
                    .apply();
        }

        log("Đang đóng game nếu còn chạy ngầm...");
        backendForceStopGame(GAME_PKG);

        setProgressUi(true, 85, "Đang sao lưu bản gốc & chép file Việt hóa (Shizuku)...");
        String result = backendInstallFromStaging(staging.getAbsolutePath(), getGameFilesDir(), extractedManifest);
        deleteRecursive(staging);

        if (result == null || !result.startsWith("OK:")) {
            throw new RuntimeException(result == null ? "Không nhận được phản hồi từ Shizuku" : result.replaceFirst("^ERR:", ""));
        }

        final String countText = result.substring(3);
        final boolean legacyDone = countText.contains(":");
        SharedPreferences.Editor ed = getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit();
        ed.putBoolean(KEY_LEGACY_INSTALLED, legacyDone);
        if (!"offline".equals(labelVer)) {
            ed.putString(KEY_INSTALLED_VER, labelVer);
        }
        if (expectedZipSha != null && !expectedZipSha.isEmpty()) {
            ed.putString(KEY_INSTALLED_ZIP_SHA, expectedZipSha.toLowerCase(Locale.ROOT));
        }
        String payloadHash = computeManifestPayloadHash(extractedManifest);
        if (!payloadHash.isEmpty()) {
            ed.putString(KEY_INSTALLED_PAYLOAD_HASH, payloadHash);
        }
        ed.apply();

        if (legacyDone) {
            log("🎉 HOÀN TẤT (chế độ bản cũ)! Đã ghi " + countText.replace(':', '/')
                    + " (ghi/bỏ qua) file — file lệch CRC/baseline đã được giữ nguyên bản gốc.");
        } else {
            log("🎉 HOÀN TẤT! Đã cài đặt thành công " + countText + " file Việt hóa + verify SHA-256.");
        }
        runOnUiThread(() -> {
            setBusy(false);
            setProgressUi(false, 100, "");
            probeGameAsync();
            String doneMsg = legacyDone
                    ? ("Đã ghi " + countText.replace(':', ' ') + " file (ghi/bỏ qua). "
                        + "Các file lệch CRC hoặc lệch baseline đã được BỎ QUA, giữ nguyên bản gốc; "
                        + "chuỗi mới của game vẫn là tiếng Nhật.\n\nBackup gốc vẫn đầy đủ, có thể khôi phục 1 chạm.")
                    : ("Đã backup bản gốc an toàn và chép xong toàn bộ file Việt Hóa (đã kiểm tra SHA-256).");
            new AlertDialog.Builder(this)
                    .setTitle("Cài đặt Việt Hóa thành công!")
                    .setMessage(doneMsg + "\n\nBạn có thể mở game ngay bây giờ!")
                    .setPositiveButton("Mở Game Ngay", (d, w) -> launchGame())
                    .setNegativeButton("Đóng", null)
                    .show();
        });
    }

    private void confirmRestore() {
        if (busy || !isBackendReady()) return;
        boolean dynActive = lastDynamicProbe != null && lastDynamicProbe.optBoolean("active", false);
        boolean dynBakOk = lastDynamicProbe != null && lastDynamicProbe.optBoolean("backup_ok", false);
        if (dynActive) {
            if (!dynBakOk) {
                new AlertDialog.Builder(this)
                        .setTitle("Thiếu bản sao lưu gốc Động")
                        .setMessage("Phát hiện đang cài Việt hóa Động nhưng bộ sao lưu gốc bị thiếu hoặc hỏng.\n\nVui lòng dùng tính năng Verify / Repair trong game để tải lại file gốc.")
                        .setPositiveButton("Đã hiểu", null)
                        .show();
                return;
            }
            new AlertDialog.Builder(this)
                    .setTitle("Khôi phục bản gốc JP?")
                    .setMessage("Thao tác này sẽ khôi phục các file gốc từ bản sao lưu Việt hóa Động để gỡ Việt Hóa hoàn toàn.")
                    .setPositiveButton("Khôi phục", (d, w) -> runRestore())
                    .setNegativeButton("Hủy", null)
                    .show();
            return;
        }
        int total = lastProbe != null ? lastProbe.optInt("total", 7) : 7;
        int bak = lastProbe != null ? lastProbe.optInt("backup_count", -1) : -1;
        boolean legacyInstalled = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                .getBoolean(KEY_LEGACY_INSTALLED, false);
        if (bak >= 0 && bak < total && !legacyInstalled) {
            new AlertDialog.Builder(this)
                    .setTitle("Chưa có bản sao lưu gốc (" + bak + "/" + total + ")")
                    .setMessage("Không tìm thấy đủ 7 file gốc trong bộ nhớ sao lưu của App.\n\nNguyên nhân thường gặp: bạn đã cài Việt hóa thủ công qua PC/ADB trước khi dùng App nên App chưa kịp sao lưu bản gốc.\n\nHãy mở game và dùng tính năng Verify / Repair tài nguyên để tải lại file gốc, hoặc chạy 'Apply-AndroidVI.ps1 -Action Restore' trên PC nếu có bản backup cũ.")
                    .setPositiveButton("Đã hiểu", null)
                    .show();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Khôi phục bản gốc JP?")
                .setMessage(legacyInstalled
                        ? ("Chế độ bản cũ: khôi phục các file có backup hợp lệ (" + bak + "/" + total
                            + "). File từng bị bỏ qua vốn đã là bản gốc nên giữ nguyên — vẫn khôi phục được 1 chạm.")
                        : "Thao tác này sẽ trả lại 7 file gốc ban đầu từ bản sao lưu để gỡ Việt Hóa.")
                .setPositiveButton("Khôi phục", (d, w) -> runRestore())
                .setNegativeButton("Hủy", null)
                .show();
    }

    private void runRestore() {
        boolean dynProbed = lastDynamicProbe != null && lastDynamicProbe.optBoolean("active", false);
        if (!dynProbed && currentPlanJson.isEmpty()) {
            toast("Chưa có manifest android-deployment-vi.json để khôi phục.");
            return;
        }
        setBusy(true);
        workerExecutor.execute(() -> {
            try {
                backendForceStopGame(GAME_PKG);
                setProgressUi(true, 50, "Đang khôi phục bản gốc...");
                String gf = getGameFilesDir();
                int totalRestored = 0;
                String lastErr = null;
                JSONObject dynState = ShizukuShellBackend.readDynamicState(gf);
                if (dynState != null) {
                    String dynRes = ShizukuShellBackend.restoreDynamicBackup(gf);
                    if (dynRes != null && dynRes.startsWith("OK:")) {
                        totalRestored += (int) parseLongSafe(dynRes.substring(3));
                    } else {
                        lastErr = dynRes == null ? "Shizuku null" : dynRes.replaceFirst("^ERR:", "");
                    }
                }
                if (currentPlanJson != null && !currentPlanJson.isEmpty()) {
                    String stRes = backendRestoreFromBackup(gf, currentPlanJson);
                    if (stRes != null && stRes.startsWith("OK:")) {
                        totalRestored += (int) parseLongSafe(stRes.substring(3));
                    } else if (totalRestored == 0) {
                        lastErr = stRes == null ? "Shizuku null" : stRes.replaceFirst("^ERR:", "");
                    }
                }
                if (totalRestored <= 0) {
                    throw new RuntimeException(lastErr != null ? lastErr : "Không có file sao lưu hợp lệ để khôi phục.");
                }
                String res = "OK:" + totalRestored;
                getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit()
                        .remove(KEY_INSTALLED_VER)
                        .remove(KEY_INSTALLED_ZIP_SHA)
                        .remove(KEY_INSTALLED_PAYLOAD_HASH)
                        .putBoolean(KEY_LEGACY_INSTALLED, false)
                        .apply();
                log("↩️ Đã khôi phục bản gốc JP (" + res.substring(3) + " file) và kiểm tra SHA-256 thành công.");
                runOnUiThread(() -> {
                    setBusy(false);
                    setProgressUi(false, 0, "");
                    probeGameAsync();
                    toast("Đã khôi phục về bản gốc JP!");
                });
            } catch (Throwable t) {
                log("❌ Lỗi khôi phục: " + t.getMessage());
                runOnUiThread(() -> {
                    setBusy(false);
                    setProgressUi(false, 0, "");
                    toast("Lỗi: " + t.getMessage());
                });
            }
        });
    }

    private void launchGame() {
        Intent launch = getPackageManager().getLaunchIntentForPackage(GAME_PKG);
        if (launch != null) {
            startActivity(launch);
        } else {
            toast("Không tìm thấy Azur Promilia JP trên máy.");
        }
    }

    private static String mergePerfHashesIfMissing(String manifestJson, String fallbackJson) {
        if (manifestJson == null || fallbackJson == null || fallbackJson.trim().isEmpty()) {
            return manifestJson;
        }
        if (manifestJson.contains("perf_target_sha256")) {
            return manifestJson;
        }
        try {
            JSONObject cur = new JSONObject(manifestJson);
            JSONObject fb = new JSONObject(fallbackJson);
            if (!cur.optString("resource_version", "").equals(fb.optString("resource_version", ""))) {
                return manifestJson;
            }
            JSONArray fbArr = fb.optJSONArray("files");
            JSONArray curArr = cur.optJSONArray("files");
            if (fbArr == null || curArr == null) return manifestJson;

            java.util.Map<String, String> perfMap = new java.util.HashMap<>();
            for (int i = 0; i < fbArr.length(); i++) {
                JSONObject it = fbArr.getJSONObject(i);
                String p = it.optString("perf_target_sha256", "");
                if (!p.isEmpty()) {
                    perfMap.put(it.getString("relative_path").replace('\\', '/'), p);
                }
            }
            if (perfMap.isEmpty()) return manifestJson;

            boolean changed = false;
            for (int i = 0; i < curArr.length(); i++) {
                JSONObject it = curArr.getJSONObject(i);
                String rel = it.getString("relative_path").replace('\\', '/');
                String p = perfMap.get(rel);
                if (p != null && it.optString("perf_target_sha256", "").isEmpty()) {
                    it.put("perf_target_sha256", p);
                    changed = true;
                }
            }
            return changed ? cur.toString() : manifestJson;
        } catch (Throwable ignored) {
            return manifestJson;
        }
    }

    private static String computeManifestPayloadHash(String manifestJson) {
        if (manifestJson == null || manifestJson.trim().isEmpty()) return "";
        try {
            JSONObject plan = new JSONObject(manifestJson);
            JSONArray arr = plan.getJSONArray("files");
            List<String> rows = new ArrayList<>(arr.length());
            for (int i = 0; i < arr.length(); i++) {
                JSONObject item = arr.getJSONObject(i);
                String rel = item.getString("relative_path").replace('\\', '/');
                String tgt = item.getString("target_sha256").toLowerCase(Locale.ROOT);
                rows.add(rel + ":" + tgt + "\n");
            }
            java.util.Collections.sort(rows);
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            for (String r : rows) md.update(r.getBytes(StandardCharsets.UTF_8));
            byte[] d = md.digest();
            StringBuilder sb = new StringBuilder(64);
            for (byte b : d) sb.append(String.format(Locale.ROOT, "%02x", b & 0xFF));
            return sb.toString();
        } catch (Throwable t) {
            return "";
        }
    }

    // -------------------------------------------------------------------------
    // HTTP & File Helpers
    // -------------------------------------------------------------------------
    private String httpGetString(String urlStr) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setUseCaches(false);
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(15000);
        conn.setRequestProperty("Cache-Control", "no-cache");
        conn.setRequestProperty("Pragma", "no-cache");
        conn.setRequestProperty("User-Agent", "AzurPromiliaVIMobile/" + getAppVersionName());
        try {
            int code = conn.getResponseCode();
            if (code >= 400) throw new RuntimeException("HTTP " + code);
            try (InputStream is = conn.getInputStream()) {
                return new String(readAllBytes(is), StandardCharsets.UTF_8);
            }
        } finally {
            conn.disconnect();
        }
    }

    private void downloadFile(String urlStr, File dest, long fallbackTotal, String label) throws Exception {
        File tmp = new File(dest.getParentFile(), dest.getName() + ".dl");
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setInstanceFollowRedirects(true);
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        conn.setRequestProperty("User-Agent", "AzurPromiliaVIMobile/" + BuildConfig.VERSION_NAME);
        try {
            int code = conn.getResponseCode();
            if (code >= 400) throw new RuntimeException("HTTP " + code);
            long total = conn.getContentLengthLong();
            if (total <= 0) total = fallbackTotal;
            byte[] buf = new byte[262144];
            long readSum = 0;
            long lastUi = 0;
            try (InputStream is = new BufferedInputStream(conn.getInputStream());
                 FileOutputStream fos = new FileOutputStream(tmp)) {
                int n;
                while ((n = is.read(buf)) > 0) {
                    fos.write(buf, 0, n);
                    readSum += n;
                    long now = System.currentTimeMillis();
                    if (now - lastUi > 180) {
                        lastUi = now;
                        int pct = total > 0 ? (int) Math.min(99, (readSum * 100L) / total) : 0;
                        String msg = String.format(Locale.ROOT, "%s: %.1f / %.1f MB (%d%%)",
                                label, readSum / (1024.0 * 1024.0),
                                total > 0 ? total / (1024.0 * 1024.0) : 0.0, pct);
                        setProgressUi(true, pct, msg);
                    }
                }
            }
            if (dest.exists()) dest.delete();
            if (!tmp.renameTo(dest)) throw new RuntimeException("Không lưu được file tải về");
        } finally {
            conn.disconnect();
        }
    }

    private static byte[] readAllBytes(InputStream is) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
        return bos.toByteArray();
    }

    private static String sha256File(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] buf = new byte[524288];
        try (InputStream is = new FileInputStream(f)) {
            int n;
            while ((n = is.read(buf)) > 0) md.update(buf, 0, n);
        }
        byte[] d = md.digest();
        StringBuilder sb = new StringBuilder(64);
        for (byte b : d) sb.append(String.format(Locale.ROOT, "%02x", b & 0xFF));
        return sb.toString();
    }

    private static void deleteRecursive(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) {
                for (File c : children) deleteRecursive(c);
            }
        }
        f.delete();
    }

    private void openUrl(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Throwable t) {
            toast("Không mở được liên kết: " + url);
        }
    }

    private void setBusy(boolean b) {
        busy = b;
        runOnUiThread(this::updateShizukuUi);
    }

    private void setProgressUi(boolean visible, int pct, String msg) {
        runOnUiThread(() -> {
            progressBar.setVisibility(visible ? View.VISIBLE : View.GONE);
            tvProgressLabel.setVisibility(visible ? View.VISIBLE : View.GONE);
            progressBar.setProgress(pct);
            tvProgressLabel.setText(msg);
        });
    }

    private void log(String s) {
        android.util.Log.i("AzurVI", s);
        String ts = new SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(new Date());
        runOnUiThread(() -> {
            tvLog.append("[" + ts + "] " + s + "\n");
        });
    }

    private void toast(String s) {
        runOnUiThread(() -> Toast.makeText(this, s, Toast.LENGTH_LONG).show());
    }
}
