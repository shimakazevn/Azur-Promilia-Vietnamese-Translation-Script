package vn.shimakaze.azurpromiliavi;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;

import androidx.core.content.FileProvider;
import androidx.core.content.pm.PackageInfoCompat;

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
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import rikka.shizuku.Shizuku;

/**
 * Core patch/Shizuku/GitHub/Perf/Uncensored backend engine decoupled from Android Views.
 * Emits immutable StateSnapshot updates for Jetpack Compose UI.
 */
public final class PatchEngine {

    public static final String REPO_SLUG = "shimakazevn/Azur-Promilia-Vietnamese-Translation-Script";
    public static final String RELEASE_LATEST_JSON_URL = "https://github.com/" + REPO_SLUG + "/releases/latest/download/latest-vi.json";
    public static final String LATEST_JSON_URL = "https://raw.githubusercontent.com/" + REPO_SLUG + "/main/latest-vi.json";
    public static final String JSDELIVR_LATEST_JSON_URL = "https://cdn.jsdelivr.net/gh/" + REPO_SLUG + "@main/latest-vi.json";
    public static final String RELEASES_API_URL = "https://api.github.com/repos/" + REPO_SLUG + "/releases/latest";
    public static final String RELEASES_PAGE_URL = "https://github.com/" + REPO_SLUG + "/releases/latest";
    public static final String SHIZUKU_RELEASES_URL = "https://github.com/RikkaApps/Shizuku/releases/latest";
    public static final String SHIZUKU_PLAY_URL = "https://play.google.com/store/apps/details?id=moe.shizuku.privileged.api";
    public static final String MESSENGER_SUPPORT_URL = "https://m.me/104012065482041";
    public static final String SHIZUKU_PKG = "moe.shizuku.privileged.api";
    public static final String GAME_PKG = "com.Yostar.AzurpromiliaJP";

    public static final int REQ_SHIZUKU_PERM = 1001;

    public static final String PREFS_NAME = "azur_vi_mobile_prefs";
    public static final String KEY_INSTALLED_VER = "installed_patch_version";
    public static final String KEY_INSTALLED_ZIP_SHA = "installed_patch_zip_sha256";
    public static final String KEY_INSTALLED_PAYLOAD_HASH = "installed_patch_payload_hash";
    public static final String KEY_INSTALLED_DICT_SHA = "installed_dict_sha256";
    public static final String KEY_LEGACY_INSTALLED = "legacy_installed";
    public static final String KEY_CACHED_PLAN = "cached_deployment_json";
    public static final String KEY_CACHED_PLAN_APK_VER = "cached_plan_apk_ver";
    public static final String KEY_PERF_FPS = "perf_fps_idx";
    public static final String KEY_PERF_THERMAL = "perf_thermal_unlock";

    public static final String[] PERF_FPS_LABELS = {
            "Mặc định game",
            "30 FPS",
            "45 FPS",
            "60 FPS",
            "90 FPS",
            "120 FPS"
    };
    public static final int[] PERF_FPS_VALUES = {0, 30, 45, 60, 90, 120};

    public enum ShizukuStatus {
        NOT_INSTALLED,
        NOT_RUNNING,
        NEED_PERMISSION,
        CONNECTING,
        READY_USER_SERVICE,
        READY_SHELL,
        ERROR
    }

    public static final class DialogModel {
        public final String kind;
        public final String title;
        public final String message;
        public final String positiveLabel;
        public final String neutralLabel;
        public final String negativeLabel;
        public Runnable onPositive;
        public Runnable onNeutral;

        public DialogModel(String kind, String title, String message,
                           String positiveLabel, String neutralLabel, String negativeLabel,
                           Runnable onPositive, Runnable onNeutral) {
            this.kind = kind;
            this.title = title;
            this.message = message;
            this.positiveLabel = positiveLabel;
            this.neutralLabel = neutralLabel;
            this.negativeLabel = negativeLabel;
            this.onPositive = onPositive;
            this.onNeutral = onNeutral;
        }
    }

    public static final class UiSnapshot {
        public final String appVersionName;
        public final long appVersionCode;
        public final ShizukuStatus shizukuStatus;
        public final String shizukuUid;
        public final String connectError;
        public final boolean backendReady;

        public final boolean gameInstalled;
        public final boolean gameResExists;
        public final String detectedResVersion;
        public final String supportedResVersion;
        public final String versionState;
        public final String probeError;

        public final boolean dynamicActive;
        public final int dynTranslatedRows;
        public final int dynTotalRows;
        public final int dynStaticCount;
        public final boolean dynBackupOk;
        public final String dynResourceVer;

        public final int totalFiles;
        public final int viCount;
        public final int origCount;
        public final int backupCount;
        public final int mismatchCount;
        public final int mismatchNoBackupCount;
        public final int perfCount;
        public final String installedPatchVer;

        public final boolean remoteLoaded;
        public final boolean remoteFailed;
        public final String remotePatchVer;
        public final String remoteResVer;
        public final long remoteZipSize;
        public final String remoteApkVer;
        public final boolean hasNewApk;
        public final boolean hasNewPatch;

        public final boolean busy;
        public final boolean progressVisible;
        public final int progressPct;
        public final String progressText;
        public final long cacheSizeBytes;

        // Graphics & In-Game Mod
        public final boolean perfSupported;
        public final boolean perfOn;
        public final boolean perfReady;
        public final boolean uncensoredSupported;
        public final boolean uncensoredOn;
        public final boolean uncensoredPartial;
        public final boolean uncensoredReady;
        public final int uncensoredOnCount;
        public final int uncensoredTotalCount;

        public final boolean capsLoaded;
        public final boolean capsHasGameMode;
        public final boolean capsHasDevCfg;
        public final boolean capsHasThermal;
        public final boolean capsHasFpsUnlock;
        public final List<String> activePerfTags;

        public final int perfFpsIdx;
        public final boolean perfThermalUnlock;

        public final List<String> logLines;
        public final String toastMessage;
        public final long toastSeq;
        public final DialogModel activeDialog;

        public UiSnapshot(
                String appVersionName, long appVersionCode,
                ShizukuStatus shizukuStatus, String shizukuUid, String connectError, boolean backendReady,
                boolean gameInstalled, boolean gameResExists, String detectedResVersion, String supportedResVersion,
                String versionState, String probeError,
                boolean dynamicActive, int dynTranslatedRows, int dynTotalRows, int dynStaticCount,
                boolean dynBackupOk, String dynResourceVer,
                int totalFiles, int viCount, int origCount, int backupCount,
                int mismatchCount, int mismatchNoBackupCount, int perfCount, String installedPatchVer,
                boolean remoteLoaded, boolean remoteFailed, String remotePatchVer, String remoteResVer,
                long remoteZipSize, String remoteApkVer, boolean hasNewApk, boolean hasNewPatch,
                boolean busy, boolean progressVisible, int progressPct, String progressText, long cacheSizeBytes,
                boolean perfSupported, boolean perfOn, boolean perfReady,
                boolean uncensoredSupported, boolean uncensoredOn, boolean uncensoredPartial,
                boolean uncensoredReady, int uncensoredOnCount, int uncensoredTotalCount,
                boolean capsLoaded, boolean capsHasGameMode, boolean capsHasDevCfg,
                boolean capsHasThermal, boolean capsHasFpsUnlock,
                List<String> activePerfTags,
                int perfFpsIdx, boolean perfThermalUnlock,
                List<String> logLines, String toastMessage, long toastSeq, DialogModel activeDialog
        ) {
            this.appVersionName = appVersionName;
            this.appVersionCode = appVersionCode;
            this.shizukuStatus = shizukuStatus;
            this.shizukuUid = shizukuUid;
            this.connectError = connectError;
            this.backendReady = backendReady;
            this.gameInstalled = gameInstalled;
            this.gameResExists = gameResExists;
            this.detectedResVersion = detectedResVersion;
            this.supportedResVersion = supportedResVersion;
            this.versionState = versionState;
            this.probeError = probeError;
            this.dynamicActive = dynamicActive;
            this.dynTranslatedRows = dynTranslatedRows;
            this.dynTotalRows = dynTotalRows;
            this.dynStaticCount = dynStaticCount;
            this.dynBackupOk = dynBackupOk;
            this.dynResourceVer = dynResourceVer;
            this.totalFiles = totalFiles;
            this.viCount = viCount;
            this.origCount = origCount;
            this.backupCount = backupCount;
            this.mismatchCount = mismatchCount;
            this.mismatchNoBackupCount = mismatchNoBackupCount;
            this.perfCount = perfCount;
            this.installedPatchVer = installedPatchVer;
            this.remoteLoaded = remoteLoaded;
            this.remoteFailed = remoteFailed;
            this.remotePatchVer = remotePatchVer;
            this.remoteResVer = remoteResVer;
            this.remoteZipSize = remoteZipSize;
            this.remoteApkVer = remoteApkVer;
            this.hasNewApk = hasNewApk;
            this.hasNewPatch = hasNewPatch;
            this.busy = busy;
            this.progressVisible = progressVisible;
            this.progressPct = progressPct;
            this.progressText = progressText;
            this.cacheSizeBytes = cacheSizeBytes;
            this.perfSupported = perfSupported;
            this.perfOn = perfOn;
            this.perfReady = perfReady;
            this.uncensoredSupported = uncensoredSupported;
            this.uncensoredOn = uncensoredOn;
            this.uncensoredPartial = uncensoredPartial;
            this.uncensoredReady = uncensoredReady;
            this.uncensoredOnCount = uncensoredOnCount;
            this.uncensoredTotalCount = uncensoredTotalCount;
            this.capsLoaded = capsLoaded;
            this.capsHasGameMode = capsHasGameMode;
            this.capsHasDevCfg = capsHasDevCfg;
            this.capsHasThermal = capsHasThermal;
            this.capsHasFpsUnlock = capsHasFpsUnlock;
            this.activePerfTags = activePerfTags;
            this.perfFpsIdx = perfFpsIdx;
            this.perfThermalUnlock = perfThermalUnlock;
            this.logLines = logLines;
            this.toastMessage = toastMessage;
            this.toastSeq = toastSeq;
            this.activeDialog = activeDialog;
        }
    }

    public interface Listener {
        void onStateChanged(UiSnapshot snapshot);
    }

    private static PatchEngine instance;

    private volatile Activity activity;
    private final Context appContext;
    private volatile Listener listener;
    private final ExecutorService workerExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService netExecutor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private static final long USER_SERVICE_TIMEOUT_MS = 3000L;
    private volatile boolean initialized = false;

    private volatile IViPatchService patchService = null;
    private volatile boolean serviceBound = false;
    private volatile boolean shellBackendReady = false;
    private volatile String shellUid = "";
    private volatile boolean serviceBindingInFlight = false;
    private volatile boolean preferDirectShell = false;
    private volatile String lastConnectError = "";
    private volatile int probeSeq = 0;

    private volatile JSONObject lastGameMode = null;
    private volatile JSONObject lastPerfCaps = null;
    private volatile JSONObject lastPerfState = null;
    private volatile JSONObject remoteInfo = null;
    private volatile boolean remoteFailed = false;
    private volatile String currentPlanJson = "";
    private volatile JSONObject lastProbe = null;
    private volatile JSONObject lastUncensoredProbe = null;
    private volatile JSONObject lastDynamicProbe = null;
    private volatile JSONObject lastDynamicDeblurProbe = null;

    private volatile boolean busy = false;
    private volatile boolean progressVisible = false;
    private volatile int progressPct = 0;
    private volatile String progressText = "";
    private volatile long cacheSizeBytes = 0L;
    private boolean autoUpdateDialogShown = false;
    private File pendingInstallApk = null;

    private volatile boolean legacyInstallApproved = false;
    private String demoCrcSkipRel = "";
    private String demoSupportedVer = "";

    private final List<String> logBuffer = Collections.synchronizedList(new ArrayList<>());
    private volatile String toastMessage = "";
    private volatile long toastSeq = 0L;
    private volatile DialogModel activeDialog = null;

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
            emitState();
            probeGameAsync();
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            patchService = null;
            serviceBound = false;
            serviceBindingInFlight = false;
            emitState();
        }
    };

    private final Shizuku.OnBinderReceivedListener binderReceivedListener = () -> {
        emitState();
        ensureServiceBound(false);
    };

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
        emitState();
    };

    private final Shizuku.OnRequestPermissionResultListener permListener = (requestCode, grantResult) -> {
        if (requestCode == REQ_SHIZUKU_PERM) {
            boolean granted = grantResult == PackageManager.PERMISSION_GRANTED;
            log(granted ? "Đã cấp quyền Shizuku." : "Bạn đã từ chối quyền Shizuku.");
            lastConnectError = "";
            emitState();
            if (granted) ensureServiceBound(true);
        }
    };

    private PatchEngine(Activity activity, Listener listener) {
        this.activity = activity;
        this.appContext = activity.getApplicationContext();
        this.listener = listener;
        this.currentPlanJson = loadInitialPlanJson();
        try (InputStream envIn = appContext.getAssets().open(".env")) {
            String envText = new String(readAllBytes(envIn), StandardCharsets.UTF_8);
            DynamicRawPatcher.loadEnv(envText);
            try {
                DynamicDeblurPatcher.loadEnv(envText);
            } catch (Throwable t2) {
                android.util.Log.w("AzurVI", "Cannot load DEBLUR_KEY: " + t2.getMessage());
            }
        } catch (Throwable t) {
            android.util.Log.w("AzurVI", "Không nạp được assets/.env: " + t.getMessage());
        }
    }

    public static synchronized PatchEngine obtain(Activity activity, Listener listener) {
        if (instance == null) {
            instance = new PatchEngine(activity, listener);
        }
        instance.attach(activity, listener);
        return instance;
    }

    public void attach(Activity activity, Listener listener) {
        this.activity = activity;
        this.listener = listener;
        Intent intent = activity.getIntent();
        if (intent != null) {
            preferDirectShell = intent.getBooleanExtra("force_shell", false);
            String demoRel = intent.getStringExtra("demo_crc_skip_rel");
            if (demoRel != null) demoCrcSkipRel = demoRel.replace('\\', '/').trim();
            String demoSup = intent.getStringExtra("demo_supported_ver");
            if (demoSup != null) demoSupportedVer = demoSup.trim();
        }
    }

    public void detach(Activity activity) {
        if (this.activity == activity) {
            this.listener = null;
        }
    }

    public void init() {
        if (!initialized) {
            initialized = true;
            Shizuku.addBinderReceivedListenerSticky(binderReceivedListener);
            Shizuku.addBinderDeadListener(binderDeadListener);
            Shizuku.addRequestPermissionResultListener(permListener);

            log("Khởi động ứng dụng (" + getAppVersionName() + "). Đang kiểm tra GitHub...");
            refreshCacheSizeAsync();
            emitState();
            probeGameAsync();
            ensureServiceBound(false);
            checkUpdatesAsync(true);
        } else {
            refreshCacheSizeAsync();
            emitState();
            ensureServiceBound(false);
            probeGameAsync();
        }
    }

    public void onResume() {
        emitState();
        ensureServiceBound(false);
        refreshCacheSizeAsync();
        if (pendingInstallApk != null && pendingInstallApk.isFile()
                && (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || appContext.getPackageManager().canRequestPackageInstalls())) {
            File toInstall = pendingInstallApk;
            pendingInstallApk = null;
            launchApkInstaller(toInstall);
        }
    }

    public void destroy() {
        // Keep Shizuku UserService alive across Activity recreations; executors remain active for process lifetime.
    }

    public void dismissDialog() {
        dismissDialog(true);
    }

    public void dismissDialog(boolean cancelled) {
        DialogModel prev = activeDialog;
        activeDialog = null;
        if (cancelled && prev != null && "repair_cdn_install".equals(prev.kind) && !busy) {
            workerExecutor.execute(() -> {
                deleteRecursive(new File(appContext.getExternalFilesDir(null), "staging"));
                refreshCacheSizeAsync();
            });
        }
        emitState();
    }

    public void dismissToast() {
        toastMessage = "";
        emitState();
    }

    public void clearLog() {
        logBuffer.clear();
        emitState();
    }

    public String getFullLogText() {
        synchronized (logBuffer) {
            StringBuilder sb = new StringBuilder();
            for (String line : logBuffer) {
                sb.append(line).append('\n');
            }
            return sb.toString();
        }
    }

    public void triggerManualUpdateCheck() {
        autoUpdateDialogShown = false;
        checkUpdatesAsync(true);
        probeGameAsync();
    }

    public void runSelfCheckAsync() {
        if (busy) {
            toast("Đang xử lý tác vụ khác...");
            return;
        }
        workerExecutor.execute(() -> {
            SelfCheckDiagnostics.Report rep = SelfCheckDiagnostics.run(
                    isBackendReady(),
                    buildSnapshot().shizukuStatus,
                    isPackageInstalled(GAME_PKG),
                    getGameFilesDir(),
                    lastProbe,
                    lastDynamicProbe,
                    lastDynamicDeblurProbe,
                    remoteInfo
            );
            for (String line : rep.lines) {
                log("[Self-Check] " + line);
            }
            log("[Self-Check] Khuyến nghị: " + rep.recommendation);
            showDialog(new DialogModel(
                    "self_check",
                    "Chẩn đoán nhanh (Self-Check)",
                    rep.buildText(),
                    "Đã hiểu",
                    "Nhắn báo lỗi",
                    null,
                    null,
                    this::openSupportWithLog
            ));
        });
    }

    public void startBannerAction() {
        JSONObject ri = remoteInfo;
        if (ri == null) return;
        JSONObject an = ri.optJSONObject("android");
        JSONObject apk = an != null ? an.optJSONObject("apk") : null;
        if (isRemoteApkNewer(apk)) {
            startSelfApkUpdate(apk);
        } else if (isRemotePatchNewer(ri)) {
            startOnlineInstall();
        }
    }

    public void openUrl(String url) {
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Throwable t) {
            toast("Không mở được liên kết: " + url);
        }
    }

    public void openSupportWithLog() {
        try {
            String fullLog = getFullLogText();
            ClipboardManager cm = (ClipboardManager) appContext.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null && !fullLog.isEmpty()) {
                cm.setPrimaryClip(ClipData.newPlainText("AzurVI_Log", fullLog));
                toast("Đã chép nhật ký — đang mở Messenger (m.me/104012065482041)...");
            }
        } catch (Throwable ignored) {
        }
        openUrl(MESSENGER_SUPPORT_URL);
    }

    public void openOrInstallShizuku() {
        Intent launch = appContext.getPackageManager().getLaunchIntentForPackage(SHIZUKU_PKG);
        if (launch != null) {
            activity.startActivity(launch);
        } else {
            showDialog(new DialogModel(
                    "shizuku_dl",
                    "Tải ứng dụng Shizuku",
                    "Chọn nguồn tải Shizuku chính chủ để cài đặt dịch vụ:",
                    "Google Play",
                    "GitHub APK",
                    "Đóng",
                    () -> openUrl(SHIZUKU_PLAY_URL),
                    () -> openUrl(SHIZUKU_RELEASES_URL)
            ));
        }
    }

    public void requestShizukuPermission() {
        try {
            if (!Shizuku.pingBinder()) {
                toast("Shizuku chưa chạy. Hãy mở Shizuku và khởi động trước.");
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

    public void refreshCacheSizeAsync() {
        workerExecutor.execute(() -> {
            long sz = 0L;
            File[] roots = new File[]{appContext.getExternalFilesDir(null), appContext.getCacheDir(), appContext.getExternalCacheDir()};
            for (File r : roots) sz += dirSizeBytes(r);
            cacheSizeBytes = sz;
            emitState();
        });
    }

    public void clearAppCache() {
        if (busy) {
            toast("Đang xử lý tác vụ khác, vui lòng đợi xong rồi xóa cache.");
            return;
        }
        workerExecutor.execute(() -> {
            long freed = 0;
            File[] roots = new File[]{appContext.getExternalFilesDir(null), appContext.getCacheDir(), appContext.getExternalCacheDir()};
            for (File root : roots) {
                if (root == null || !root.exists()) continue;
                freed += dirSizeBytes(root);
                File[] children = root.listFiles();
                if (children != null) {
                    for (File child : children) deleteRecursive(child);
                }
            }
            cacheSizeBytes = 0L;
            final double mb = freed / (1024.0 * 1024.0);
            log(String.format(Locale.US, "Đã xóa cache & file tải tạm (giải phóng %.1f MB). Bản sao lưu game vẫn nguyên vẹn.", mb));
            toast(String.format(Locale.US, "Đã dọn cache (giải phóng %.1f MB)", mb));
            emitState();
            probeGameAsync();
        });
    }

    public void setPerfFpsIdx(int pos) {
        int clamped = Math.max(0, Math.min(PERF_FPS_VALUES.length - 1, pos));
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                .putInt(KEY_PERF_FPS, clamped).apply();
        emitState();
    }

    public void setPerfThermalUnlock(boolean enabled) {
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                .putBoolean(KEY_PERF_THERMAL, enabled).apply();
        emitState();
    }

    public void launchGame() {
        Intent launch = appContext.getPackageManager().getLaunchIntentForPackage(GAME_PKG);
        if (launch != null) {
            activity.startActivity(launch);
        } else {
            toast("Không tìm thấy gói Azur Promilia JP trên thiết bị.");
        }
    }

    public void onOfflineZipPicked(Uri uri) {
        if (uri == null) return;
        if (isAlreadyPatchedCurrent()) {
            toast("Game đã Việt hóa. Hãy Khôi phục bản gốc trước khi cài gói .ZIP khác.");
            return;
        }
        withVersionGate(() -> installOfflineZip(uri), false, false);
    }

    private boolean hasAnyViInstalled() {
        boolean staticAny = lastProbe != null && lastProbe.optInt("vi_count", 0) > 0;
        boolean mismatchAny = lastProbe != null && lastProbe.optInt("mismatch_count", 0) > 0;
        boolean bakAny = lastProbe != null
                && lastProbe.optInt("total", 0) > 0
                && lastProbe.optInt("orig_count", 0) < lastProbe.optInt("total", 0)
                && lastProbe.optInt("backup_count", 0) > 0;
        boolean dynActive = lastDynamicProbe != null && lastDynamicProbe.optBoolean("active", false);
        return staticAny || mismatchAny || bakAny || dynActive;
    }

    private boolean isAlreadyPatchedCurrent() {
        boolean staticFull = lastProbe != null
                && lastProbe.optInt("total", 0) > 0
                && lastProbe.optInt("vi_count", 0) == lastProbe.optInt("total", 0);
        boolean dynActive = lastDynamicProbe != null && lastDynamicProbe.optBoolean("active", false);
        String vState = lastProbe != null ? lastProbe.optString("version_state", "") : "";
        boolean hasNew = isRemotePatchNewer(remoteInfo);
        if (staticFull) {
            return !hasNew;
        }
        if (dynActive) {
            return !hasNew && !"match".equals(vState);
        }
        return false;
    }

    // -------------------------------------------------------------------------
    // State Builder
    // -------------------------------------------------------------------------
    public UiSnapshot buildSnapshot() {
        boolean shizukuInstalled = isPackageInstalled(SHIZUKU_PKG);
        boolean binderAlive = false;
        boolean permGranted = false;
        try {
            binderAlive = Shizuku.pingBinder();
            if (binderAlive) permGranted = Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable ignored) {
        }
        boolean backendReady = isBackendReady();

        ShizukuStatus st;
        if (!shizukuInstalled) st = ShizukuStatus.NOT_INSTALLED;
        else if (!binderAlive) st = ShizukuStatus.NOT_RUNNING;
        else if (!permGranted) st = ShizukuStatus.NEED_PERMISSION;
        else if (serviceBound && patchService != null) st = ShizukuStatus.READY_USER_SERVICE;
        else if (shellBackendReady) st = ShizukuStatus.READY_SHELL;
        else if (!lastConnectError.isEmpty()) st = ShizukuStatus.ERROR;
        else st = ShizukuStatus.CONNECTING;

        boolean gameInstalled = isPackageInstalled(GAME_PKG);
        JSONObject p = lastProbe;
        boolean resExists = p != null && p.optBoolean("res_exists", false);
        String probeErr = (p != null && p.has("error")) ? p.optString("error", "") : "";
        String detVer = p != null ? p.optString("detected_version", "") : "";
        String supVer = p != null ? p.optString("supported_version", "") : "";
        String vState = p != null ? p.optString("version_state", "") : "";

        int total = p != null ? p.optInt("total", 0) : 0;
        int vi = p != null ? p.optInt("vi_count", 0) : 0;
        int orig = p != null ? p.optInt("orig_count", 0) : 0;
        int bak = p != null ? p.optInt("backup_count", 0) : 0;
        int mismatch = p != null ? p.optInt("mismatch_count", 0) : 0;
        int mismatchNoBak = p != null ? p.optInt("mismatch_no_backup_count", 0) : 0;
        int perf = p != null ? p.optInt("perf_count", 0) : 0;

        SharedPreferences prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        String installedVer = prefs.getString(KEY_INSTALLED_VER, "");

        JSONObject dyn = lastDynamicProbe;
        boolean dynActive = dyn != null && dyn.optBoolean("active", false);
        int dynTr = dyn != null ? dyn.optInt("translated_rows", 0) : 0;
        int dynTot = dyn != null ? dyn.optInt("total_rows", 0) : 0;
        int dynSt = dyn != null ? dyn.optInt("static_count", 0) : 0;
        boolean dynBak = dyn != null && dyn.optBoolean("backup_ok", false);
        String dynVer = dyn != null ? dyn.optString("resource_version", "") : "";

        JSONObject ri = remoteInfo;
        JSONObject an = ri != null ? ri.optJSONObject("android") : null;
        JSONObject apk = an != null ? an.optJSONObject("apk") : null;
        String rPatchVer = ri != null ? ri.optString("version", "") : "";
        String rResVer = an != null ? an.optString("resource_version", "") : "";
        long rSize = an != null ? an.optLong("size", 0L) : 0L;
        String rApkVer = apk != null ? apk.optString("version", "") : "";
        boolean hasNewApk = isRemoteApkNewer(apk);
        boolean hasNewPatch = isRemotePatchNewer(ri);

        boolean gameVi = total > 0 && vi == total;
        boolean perfOn = perf > 0;
        boolean perfSupported = currentPlanJson != null && currentPlanJson.contains("perf_target_sha256");
        boolean perfReady = backendReady && gameInstalled && !busy && gameVi;

        JSONObject u = lastUncensoredProbe;
        JSONObject dd = lastDynamicDeblurProbe;
        boolean ddActive = dd != null && dd.optBoolean("active", false);
        boolean ddPartial = dd != null && dd.optBoolean("partial", false);
        int ddOn = dd != null ? dd.optInt("on_count", 0) : 0;
        int ddTot = dd != null ? dd.optInt("total", 0) : 0;
        int uTot = u != null ? u.optInt("total", 0) : 0;
        int uOn = u != null ? u.optInt("vi_count", 0) : 0;
        int uOff = u != null ? u.optInt("orig_count", 0) : 0;
        boolean staticSupported = gameInstalled && backendReady && u != null && uTot > 0;
        boolean staticMatchesPlan = isStaticUncensoredEligible(u)
                || "match".equals(u != null ? u.optString("version_state", "") : "");
        boolean uSupported = staticSupported || (gameInstalled && backendReady && (ddActive || ddPartial || !staticMatchesPlan));
        boolean uOnAll;
        boolean uPartial;
        int uOnCount;
        int uTotCount;
        if (ddActive || ddPartial) {
            uOnAll = ddActive;
            uPartial = ddPartial;
            uOnCount = ddOn;
            uTotCount = ddTot;
        } else {
            uOnAll = staticSupported && uOn == uTot;
            uPartial = staticSupported && !uOnAll && uOff != uTot;
            uOnCount = uOn;
            uTotCount = uTot;
        }
        boolean uReady = uSupported && !busy;

        JSONObject caps = lastPerfCaps;
        boolean capsLoaded = caps != null;
        boolean hasGM = caps != null && caps.optBoolean("has_game_mode", false);
        boolean hasDC = caps != null && caps.optBoolean("has_device_config", false);
        boolean hasTH = caps != null && caps.optBoolean("has_thermal", false);
        boolean hasFU = caps != null && caps.optBoolean("has_fps_unlock", false);

        List<String> perfTags = new ArrayList<>();
        if (capsLoaded) {
            JSONObject stObj = lastPerfState;
            if (hasGM && lastGameMode != null && lastGameMode.optBoolean("supported", false)) {
                String mode = lastGameMode.optString("mode", "standard");
                String fps = lastGameMode.optString("fps", "-1");
                if (!"standard".equalsIgnoreCase(mode) || (!fps.startsWith("-") && !"0".equals(fps) && !fps.isEmpty())) {
                    perfTags.add("GameMode " + mode.toUpperCase(Locale.ROOT)
                            + (fps.startsWith("-") || "0".equals(fps) ? "" : " " + fps + "FPS"));
                }
            }
            if (stObj != null) {
                String dcCfg = stObj.optString("dc_config", "");
                if (!dcCfg.isEmpty()) perfTags.add("DevCfg: " + dcCfg);
                if (stObj.optBoolean("wm_override", false)) {
                    String wmSz = stObj.optString("wm_size", "");
                    perfTags.add("WM (cũ): " + (wmSz.isEmpty() ? "Active" : wmSz));
                }
                if (stObj.optBoolean("thermal_override", false)) perfTags.add("Thermal Unlock");
                if (stObj.optBoolean("fps_unlocked", false)) perfTags.add(">60Hz Unlocked");
            }
        }

        int savedFpsIdx = Math.max(0, Math.min(PERF_FPS_VALUES.length - 1, prefs.getInt(KEY_PERF_FPS, 0)));
        boolean savedThermal = prefs.getBoolean(KEY_PERF_THERMAL, false);

        List<String> logsCopy;
        synchronized (logBuffer) {
            logsCopy = new ArrayList<>(logBuffer);
        }

        return new UiSnapshot(
                getAppVersionName(), getAppVersionCode(),
                st, shellUid, lastConnectError, backendReady,
                gameInstalled, resExists, detVer, supVer, vState, probeErr,
                dynActive, dynTr, dynTot, dynSt, dynBak, dynVer,
                total, vi, orig, bak, mismatch, mismatchNoBak, perf, installedVer,
                ri != null, remoteFailed, rPatchVer, rResVer, rSize, rApkVer, hasNewApk, hasNewPatch,
                busy, progressVisible, progressPct, progressText, cacheSizeBytes,
                perfSupported, perfOn, perfReady,
                uSupported, uOnAll, uPartial, uReady, uOnCount, uTotCount,
                capsLoaded, hasGM, hasDC, hasTH, hasFU, perfTags,
                savedFpsIdx, savedThermal,
                logsCopy, toastMessage, toastSeq, activeDialog
        );
    }

    private void emitState() {
        final Listener l = this.listener;
        if (l == null) return;
        final UiSnapshot snap = buildSnapshot();
        mainHandler.post(() -> {
            Listener cur = this.listener;
            if (cur != null) cur.onStateChanged(snap);
        });
    }

    private void showDialog(DialogModel model) {
        activeDialog = model;
        emitState();
    }

    private String loadInitialPlanJson() {
        SharedPreferences prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        String cached = prefs.getString(KEY_CACHED_PLAN, "");
        String bundled = "";
        try (InputStream is = appContext.getAssets().open("android-deployment-vi.json")) {
            bundled = new String(readAllBytes(is), StandardCharsets.UTF_8);
        } catch (Throwable ignored) {
        }
        if (cached.isEmpty()) return bundled;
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
                String bPerf = firstPerfSha(bObj);
                String cPerf = firstPerfSha(cObj);
                boolean changedPerfHash = !bPerf.isEmpty() && !bPerf.equals(cPerf);
                if (cachedApkVer < BuildConfig.VERSION_CODE
                        || (bNum > cNum && bNum > 0)
                        || (bVer.equals(cVer) && (missingPerfHash || changedPerfHash))) {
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

    private static String firstPerfSha(JSONObject plan) {
        JSONArray files = plan != null ? plan.optJSONArray("files") : null;
        if (files == null) return "";
        for (int i = 0; i < files.length(); i++) {
            JSONObject it = files.optJSONObject(i);
            if (it == null) continue;
            String p = it.optString("perf_target_sha256", "").toLowerCase(Locale.ROOT);
            if (!p.isEmpty()) return p;
        }
        return "";
    }

    // -------------------------------------------------------------------------
    // Shizuku State & Binding
    // -------------------------------------------------------------------------
    private boolean isPackageInstalled(String pkg) {
        try {
            appContext.getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    private boolean isBackendReady() {
        return (serviceBound && patchService != null) || shellBackendReady;
    }

    private void ensureServiceBound(boolean forceRetry) {
        try {
            if (!Shizuku.pingBinder()) return;
            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) return;
            if (isBackendReady() || serviceBindingInFlight) return;
            if (!forceRetry && !lastConnectError.isEmpty()) return;

            serviceBindingInFlight = true;
            lastConnectError = "";
            emitState();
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
                emitState();
                return;
            }
            if ((serviceBound && patchService != null) || shellBackendReady) {
                serviceBindingInFlight = false;
                return;
            }
            log("UserService không phản hồi sau 3s — tự động chuyển sang Shizuku Shell trực tiếp...");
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
                log("Đã kết nối Shizuku Shell trực tiếp (UID " + uid + ").");
                emitState();
                probeGameAsync();
            } catch (Throwable t) {
                serviceBindingInFlight = false;
                shellBackendReady = false;
                String msg = t.getMessage() != null ? t.getMessage().trim() : "";
                lastConnectError = msg.isEmpty() ? reason : msg;
                log("[Lỗi] Không kết nối được UserService & Shell: " + lastConnectError);
                emitState();
            }
        });
    }

    // -------------------------------------------------------------------------
    // Game Probe & Backend Helpers
    // -------------------------------------------------------------------------
    private String getGameFilesDir() {
        return Environment.getExternalStorageDirectory().getAbsolutePath() + "/Android/data/" + GAME_PKG + "/files";
    }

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
            if (remoteInfo != null) {
                JSONObject an = remoteInfo.optJSONObject("android");
                JSONObject perfRem = an != null ? an.optJSONObject("perf") : null;
                String rPerfSha = perfRem != null ? perfRem.optString("perf_target_sha256", "").toLowerCase(Locale.ROOT) : "";
                String rPerfRel = perfRem != null ? perfRem.optString("relative_path", "").replace('\\', '/') : "";
                JSONArray arr = o.optJSONArray("files");
                if (!rPerfSha.isEmpty() && arr != null) {
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject it = arr.optJSONObject(i);
                        if (it == null) continue;
                        String rel = it.optString("relative_path", "").replace('\\', '/');
                        String tgt = it.optString("target_sha256", "").toLowerCase(Locale.ROOT);
                        if (tgt.equals(rPerfSha)) continue;
                        if (!rPerfRel.isEmpty() ? rPerfRel.equals(rel) : !it.optString("perf_target_sha256", "").isEmpty()) {
                            String existing = it.optString("perf_target_sha256", "").toLowerCase(Locale.ROOT);
                            if (existing.isEmpty()) {
                                it.put("perf_target_sha256", rPerfSha);
                            } else if (!existing.equals(rPerfSha) && it.optString("perf_target_sha256_alt", "").isEmpty()) {
                                it.put("perf_target_sha256_alt", rPerfSha);
                            }
                            break;
                        }
                    }
                }
            }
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

    /**
     * Gate static-install flows behind a game resource-version probe.
     *
     * For localization installs (autoDynamicOnMismatch = true), a version mismatch is
     * no longer a hard block. The probe only reports "older"/"newer" when the manifest
     * exists, its hash matches and there are no .vitmp/.dl/.partial temp files, so the
     * game data is complete in those cases and we switch straight to dynamic
     * localization. "updating"/"unreadable" keep the blocking dialog.
     */
    private void withVersionGate(final Runnable onProceed, final boolean offerDynamic,
                                 final boolean autoDynamicOnMismatch) {
        if (busy) return;
        if (!isBackendReady()) {
            toast("Shizuku chưa sẵn sàng.");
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
                mainHandler.post(() -> {
                    if ("match".equals(state)) {
                        onProceed.run();
                        return;
                    }
                    // A different resource version does NOT mean a broken game. The
                    // probe only reports older/newer when the manifest is complete and
                    // hash-verified, with no temp download files, so patch the live
                    // version dynamically instead of blocking the user.
                    if (autoDynamicOnMismatch && ("older".equals(state) || "newer".equals(state))) {
                        log("[VersionGate] Game #" + det + " (" + state + ") khác bản tĩnh #" + sup
                                + " — tự động chuyển sang Việt hóa Động.");
                        toast("Game #" + det + " khác bản tĩnh — đang dùng Việt hóa Động.");
                        startDynamicInstall(det);
                        return;
                    }
                    if ("newer".equals(state)) {
                        if (offerDynamic) {
                            showDialog(new DialogModel(
                                    "dynamic_offer",
                                    "Game mới hơn bản tĩnh (#" + det + ")",
                                    "Resource game trên máy: #" + det + "\nGói Việt hóa tĩnh: #" + sup
                                            + "\n\nBạn có thể dùng chế độ Việt hóa Động để tự tìm bảng chữ theo nội dung & patch trực tiếp bản mới này (bảo toàn CRC32 & hỗ trợ khôi phục gốc).",
                                    "Cài Việt hóa Động (#" + det + ")",
                                    "Cài kiểu cũ",
                                    "Đóng",
                                    () -> startDynamicInstall(det),
                                    () -> {
                                        legacyInstallApproved = true;
                                        onProceed.run();
                                    }
                            ));
                            return;
                        }
                        showDialog(new DialogModel(
                                "legacy_newer",
                                "Game mới hơn bản Việt hóa",
                                "Resource game trên máy: " + det + "\nGói Việt hóa hỗ trợ: " + sup
                                        + "\n\nNếu vẫn cài bản cũ: chuỗi mới trong game vẫn là tiếng Nhật, và file nào có CRC không khớp manifest sẽ được BỎ QUA (giữ nguyên bản gốc).",
                                "Đợi bản mới",
                                null,
                                "Vẫn cài bản cũ",
                                null,
                                () -> {
                                    legacyInstallApproved = true;
                                    onProceed.run();
                                }
                        ));
                        return;
                    }
                    String title;
                    String msg;
                    if ("older".equals(state)) {
                        title = "Cần cập nhật game trước";
                        msg = "Game đang ở resource " + det + ", gói Việt hóa hỗ trợ " + sup
                                + ".\n\nHãy cập nhật game trong CH Play/TapTap và tải xong dữ liệu rồi quay lại.";
                    } else if ("updating".equals(state)) {
                        title = "Game đang cập nhật dở";
                        msg = "Phát hiện file tạm đang tải dở trong thư mục game (resource: "
                                + (det.isEmpty() ? "?" : det) + "). Hãy vào game tải xong dữ liệu rồi thử lại.";
                    } else {
                        title = "Không đọc được manifest game";
                        msg = "Không xác định được resource version đáng tin từ ManifestFiles/.hash. "
                                + "Hãy mở game, Verify/Repair tài nguyên rồi thử lại.";
                    }
                    showDialog(new DialogModel("info", title, msg, "Đã hiểu", "Nhắn báo lỗi", null, null, this::openSupportWithLog));
                });
            } catch (Throwable t) {
                log("[Cảnh báo] Không kiểm tra được version game: " + t.getMessage());
                showDialog(new DialogModel(
                        "info",
                        "Chưa kiểm tra được version game",
                        "Lỗi: " + t.getMessage() + "\n\nKhông tiến hành ghi file để tránh lệch dữ liệu.",
                        "Đã hiểu", "Nhắn báo lỗi", null, null, this::openSupportWithLog
                ));
            }
        });
    }

    public void probeGameAsync() {
        if (!isBackendReady()) {
            emitState();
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
                try {
                    lastDynamicDeblurProbe = ShizukuShellBackend.probeDynamicDeblurSummary(getGameFilesDir());
                } catch (Throwable ignored) {
                    lastDynamicDeblurProbe = null;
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
                syncInstalledPatchHashIfNeeded();
                emitState();
                maybeShowUpdatePopup();
            } catch (Throwable t) {
                log("[Lỗi] Kiểm tra thư mục game: " + t.getMessage());
            }
        });
    }

    private void syncInstalledPatchHashIfNeeded() {
        isRemotePatchNewer(remoteInfo);
    }

    // -------------------------------------------------------------------------
    // Auto-Update Check
    // -------------------------------------------------------------------------
    private long getAppVersionCode() {
        try {
            PackageInfo pi = appContext.getPackageManager().getPackageInfo(appContext.getPackageName(), 0);
            return PackageInfoCompat.getLongVersionCode(pi);
        } catch (Throwable t) {
            return BuildConfig.VERSION_CODE;
        }
    }

    private String getAppVersionName() {
        try {
            PackageInfo pi = appContext.getPackageManager().getPackageInfo(appContext.getPackageName(), 0);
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

        SharedPreferences prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        String localPatchVer = prefs.getString(KEY_INSTALLED_VER, "");
        String installedZipSha = prefs.getString(KEY_INSTALLED_ZIP_SHA, "");
        String installedPayloadHash = prefs.getString(KEY_INSTALLED_PAYLOAD_HASH, "");
        String installedDictSha = prefs.getString(KEY_INSTALLED_DICT_SHA, "");

        boolean dynActive = lastDynamicProbe != null && lastDynamicProbe.optBoolean("active", false);
        JSONObject dictObj = an.optJSONObject("dict");
        if (dictObj == null || dictObj.optString("sha256", "").isEmpty()) {
            dictObj = remote.optJSONObject("dict_jp");
        }
        String remoteDictSha = dictObj != null ? dictObj.optString("sha256", "") : "";
        if (dynActive && !remoteDictSha.isEmpty()) {
            if (!installedDictSha.isEmpty() && !remoteDictSha.equalsIgnoreCase(installedDictSha)) {
                return true;
            }
            if (installedDictSha.isEmpty() && !localPatchVer.isEmpty() && !remotePatchVer.isEmpty()
                    && compareSemver(remotePatchVer, localPatchVer) > 0) {
                return true;
            }
            return false;
        }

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
        if (lastProbe == null) return false;
        return !localPatchVer.isEmpty() && compareSemver(remotePatchVer, localPatchVer) > 0;
    }

    private void cleanupStaleApkUpdate() {
        try {
            File apkFile = new File(new File(appContext.getExternalFilesDir(null), "updates"), "AzurPromilia-VI-Mobile-update.apk");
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
                    remoteFailed = true;
                    emitState();
                    return;
                }
                remoteFailed = false;
                remoteInfo = data;
                JSONObject anObj = data.optJSONObject("android");
                JSONObject apkObj = anObj != null ? anObj.optJSONObject("apk") : null;
                if (!isRemoteApkNewer(apkObj)) {
                    cleanupStaleApkUpdate();
                }
                probeGameAsync();
                emitState();
                if (showPopupIfNew) maybeShowUpdatePopup();
            } catch (Throwable t) {
                log("[Lỗi] Check GitHub: " + t.getMessage());
            }
        });
    }

    private JSONObject fetchRemoteInfo() {
        try {
            String relJson = httpGetString(RELEASE_LATEST_JSON_URL);
            if (relJson != null && relJson.trim().startsWith("{")) {
                JSONObject j = new JSONObject(relJson);
                if (j.has("android")) return j;
            }
        } catch (Throwable ignored) {
        }
        try {
            String raw = httpGetString(LATEST_JSON_URL + "?t=" + System.currentTimeMillis());
            if (raw != null && raw.trim().startsWith("{")) {
                JSONObject j = new JSONObject(raw);
                if (j.has("android")) return j;
            }
        } catch (Throwable ignored) {
        }
        try {
            String raw = httpGetString(JSDELIVR_LATEST_JSON_URL + "?t=" + (System.currentTimeMillis() / 60000L));
            if (raw != null && raw.trim().startsWith("{")) {
                JSONObject j = new JSONObject(raw);
                if (j.has("android")) return j;
            }
        } catch (Throwable ignored) {
        }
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

    private void maybeShowUpdatePopup() {
        mainHandler.post(() -> {
            if (autoUpdateDialogShown || remoteInfo == null) return;
            JSONObject an = remoteInfo.optJSONObject("android");
            if (an == null) return;
            JSONObject apk = an.optJSONObject("apk");
            String remoteApkVer = apk != null ? apk.optString("version", "") : "";
            String remotePatchVer = remoteInfo.optString("version", "");
            String localPatchVer = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_INSTALLED_VER, "");
            String notes = remoteInfo.optString("notes", "");

            if (isRemoteApkNewer(apk)) {
                autoUpdateDialogShown = true;
                showDialog(new DialogModel(
                        "apk_update",
                        "Có bản App Việt Hóa mới (" + remoteApkVer + ")",
                        "Phiên bản app hiện tại: " + getAppVersionName() + "\nPhiên bản mới trên GitHub: " + remoteApkVer + "\n\n" + notes,
                        "Tải & Cài đặt",
                        null,
                        "Để sau",
                        () -> startSelfApkUpdate(apk),
                        null
                ));
            } else if (lastProbe != null && isRemotePatchNewer(remoteInfo)) {
                autoUpdateDialogShown = true;
                showDialog(new DialogModel(
                        "patch_update",
                        "Có bản dịch Việt Hóa mới (" + remotePatchVer + ")",
                        "Bản đang cài trên máy: " + localPatchVer + "\nBản mới trên GitHub: " + remotePatchVer + "\n\n" + notes,
                        "Cập nhật ngay",
                        null,
                        "Để sau",
                        this::startOnlineInstall,
                        null
                ));
            }
        });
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
                File dir = new File(appContext.getExternalFilesDir(null), "updates");
                dir.mkdirs();
                File apkFile = new File(dir, "AzurPromilia-VI-Mobile-update.apk");
                if (!apkFile.isFile() || expectedSha.isEmpty() || !sha256File(apkFile).equals(expectedSha)) {
                    log("Đang tải APK mới: " + url);
                    DownloadClient.downloadFileWithMirrors(
                            DownloadClient.collectUrls(url, apkObj),
                            apkFile,
                            apkObj.optLong("size", 0),
                            "Đang tải APK mới",
                            "AzurPromiliaVIMobile/" + BuildConfig.VERSION_NAME,
                            (pct, msg) -> setProgressUi(true, pct, msg),
                            this::log);
                    if (!expectedSha.isEmpty()) {
                        String got = sha256File(apkFile);
                        if (!got.equals(expectedSha)) {
                            apkFile.delete();
                            throw new RuntimeException("SHA-256 APK tải về không khớp.");
                        }
                    }
                } else {
                    log("Dùng lại APK mới đã tải (SHA-256 khớp).");
                }

                PackageInfo archiveInfo = appContext.getPackageManager().getPackageArchiveInfo(apkFile.getAbsolutePath(), 0);
                if (archiveInfo == null || !appContext.getPackageName().equals(archiveInfo.packageName)) {
                    apkFile.delete();
                    throw new RuntimeException("File APK tải về không hợp lệ hoặc sai package.");
                }
                long archiveCode = PackageInfoCompat.getLongVersionCode(archiveInfo);
                if (archiveCode <= getAppVersionCode()) {
                    apkFile.delete();
                    log("Bản đang cài (" + getAppVersionName() + ") đã là mới nhất.");
                    setBusy(false);
                    setProgressUi(false, 0, "");
                    toast("Bạn đang ở bản APK mới nhất.");
                    return;
                }

                log("Tải APK hoàn tất (code " + archiveCode + "), đang mở trình cài đặt...");
                setBusy(false);
                setProgressUi(false, 0, "");
                mainHandler.post(() -> launchApkInstaller(apkFile));
            } catch (Throwable t) {
                log("[Lỗi] Tải APK mới: " + t.getMessage());
                setBusy(false);
                setProgressUi(false, 0, "");
                toast("Lỗi tải APK: " + t.getMessage());
            }
        });
    }

    private void launchApkInstaller(File apkFile) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !appContext.getPackageManager().canRequestPackageInstalls()) {
                pendingInstallApk = apkFile;
                toast("Hãy bật 'Cho phép từ nguồn này' rồi quay lại để tự mở cài đặt.");
                Intent permIntent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + appContext.getPackageName()));
                activity.startActivity(permIntent);
                return;
            }
            Uri contentUri = FileProvider.getUriForFile(appContext, BuildConfig.APPLICATION_ID + ".fileprovider", apkFile);
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(contentUri, "application/vnd.android.package-archive");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(intent);
        } catch (Throwable t) {
            log("Không mở được bộ cài trực tiếp (" + t.getMessage() + "), mở trình duyệt...");
            openUrl(RELEASES_PAGE_URL);
        }
    }

    // -------------------------------------------------------------------------
    // FPS & Thermal Unlock + In-Game Graphics Unlock + Uncensored
    // -------------------------------------------------------------------------
    public void applySystemPerfSettings(int fpsIdx, boolean thermal) {
        if (busy || !isPackageInstalled(GAME_PKG)) return;
        if (!Shizuku.pingBinder() || Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            toast("Shizuku chưa sẵn sàng.");
            return;
        }
        int fps = PERF_FPS_VALUES[Math.max(0, Math.min(PERF_FPS_VALUES.length - 1, fpsIdx))];
        setBusy(true);
        workerExecutor.execute(() -> {
            try {
                JSONObject caps = lastPerfCaps != null ? lastPerfCaps
                        : ShizukuShellBackend.detectPerfCapabilities(GAME_PKG);
                lastPerfCaps = caps;
                String res = ShizukuShellBackend.applySystemPerfSettings(GAME_PKG, caps, fps, thermal);
                lastPerfCaps = ShizukuShellBackend.detectPerfCapabilities(GAME_PKG);
                if (lastPerfCaps.optBoolean("has_game_mode", false)) {
                    lastGameMode = ShizukuShellBackend.probeGameMode(GAME_PKG);
                }
                lastPerfState = ShizukuShellBackend.probeUniversalPerfState(GAME_PKG, lastPerfCaps);
                setBusy(false);
                if (res.startsWith("OK:")) {
                    String detail = res.substring(3).trim();
                    log("[OK] Đã áp dụng [" + detail + "]. Mở lại game để có hiệu lực.");
                    toast("Áp dụng thành công. Hãy mở lại game.");
                } else {
                    String msg = res.replaceFirst("^ERR:", "");
                    log("[Cảnh báo] " + msg);
                    toast(msg);
                }
                emitState();
            } catch (Throwable t) {
                log("[Lỗi] Áp dụng FPS/Nhiệt độ: " + t.getMessage());
                setBusy(false);
                toast("Lỗi: " + t.getMessage());
            }
        });
    }

    public void resetSystemPerfSettings() {
        if (busy || !isPackageInstalled(GAME_PKG)) return;
        if (!Shizuku.pingBinder() || Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            toast("Shizuku chưa sẵn sàng.");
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
            appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                    .putInt(KEY_PERF_FPS, 0)
                    .putBoolean(KEY_PERF_THERMAL, false)
                    .apply();
            setBusy(false);
            if (res.startsWith("OK:")) {
                log("Đã đưa FPS & Nhiệt độ về mặc định hệ thống (" + res.substring(3).trim() + ").");
                toast("Đã khôi phục mặc định hệ thống.");
            } else {
                log("[Cảnh báo] " + res);
                toast(res);
            }
            emitState();
        });
    }

    public void toggleInGamePerfMod() {
        withVersionGate(this::toggleInGamePerfModInternal, false, false);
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
            File staging = new File(appContext.getExternalFilesDir(null), "staging_perf");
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
                    throw new RuntimeException("Thiếu perf_target_sha256 — hãy kiểm tra cập nhật trước.");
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
                        throw new RuntimeException("Chưa có thông tin gói Mod Đồ Họa từ GitHub. Hãy kiểm tra cập nhật trước.");
                    }
                    dlUrl = perfRem.getString("url");
                    zipSha = perfRem.optString("sha256", "").toLowerCase(Locale.ROOT);
                    dlSize = perfRem.optLong("zip_size", perfRem.optLong("size", 0));
                    zipFile = new File(appContext.getExternalFilesDir(null), "perf_patch_download.zip");
                    desiredSha = perfSha;
                    altSha = viSha;
                } else {
                    zipFile = new File(appContext.getExternalFilesDir(null), "android_patch_download.zip");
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
                        throw new RuntimeException("Chưa có file gói Việt hóa chuẩn và không kết nối được GitHub.");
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
                                throw new RuntimeException("SHA-256 file ZIP không khớp.");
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
                String altSha2 = "";
                if (!remotePerfSha.isEmpty() && !localPerfSha.isEmpty() && !remotePerfSha.equals(localPerfSha)) {
                    altSha2 = desiredSha.equals(remotePerfSha) ? localPerfSha : remotePerfSha;
                }
                if (!altSha2.isEmpty() && !altSha2.equals(desiredSha)) {
                    singleItem.put("perf_target_sha256_alt", altSha2);
                }
                JSONObject singlePlan = new JSONObject();
                singlePlan.put("resource_version", resVer);
                singlePlan.put("files", new JSONArray().put(singleItem));

                log("Đang đóng game & cập nhật bảng đồ họa In-Game...");
                backendForceStopGame(GAME_PKG);
                setProgressUi(true, 90, "Đang ghi file & kiểm tra SHA-256...");
                String result = backendInstallFromStaging(staging.getAbsolutePath(), getGameFilesDir(), singlePlan.toString());
                deleteRecursive(staging);

                if (result == null || !result.startsWith("OK:")) {
                    throw new RuntimeException(BaselineRecoveryHelper.formatBackendError(result));
                }
                if ("OK:0".equals(result.trim())) {
                    // Verify disk actually has desiredSha; otherwise fail loudly instead of silently faking success
                    JSONObject post = new JSONObject(backendProbeGameState(getGameFilesDir(), singlePlan.toString()));
                    if (post.optInt("vi_count", 0) == 0) {
                        throw new RuntimeException("Không ghi được file Mod Đồ họa xuống dữ liệu game (OK:0).");
                    }
                }
                log(turnOn
                        ? "[OK] Đã BẬT Mở Khóa Đồ Họa In-Game (" + result + "). Vào game -> Cài đặt -> Đồ họa -> tắt SSAA/FSR nếu không muốn giảm nét."
                        : "[OK] Đã TẮT Mod In-Game (" + result + "), khôi phục bảng đồ họa Việt hóa chuẩn.");
                setBusy(false);
                setProgressUi(false, 100, "");
                probeGameAsync();
                refreshCacheSizeAsync();
                toast(turnOn ? "Đã bật Mở Khóa Đồ Họa In-Game" : "Đã tắt Mở Khóa Đồ Họa In-Game");
            } catch (Throwable t) {
                deleteRecursive(staging);
                log("[Lỗi] Mod In-Game: " + t.getMessage());
                setBusy(false);
                setProgressUi(false, 0, "");
                toast("Lỗi: " + t.getMessage());
            }
        });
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
        try (InputStream is = appContext.getAssets().open("android-deblur-deployment.json")) {
            return new String(readAllBytes(is), StandardCharsets.UTF_8);
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static boolean isStaticUncensoredEligible(JSONObject u) {
        if (u == null) return false;
        int tot = u.optInt("total", 0);
        return tot > 0
                && u.optInt("missing_count", 0) == 0
                && u.optInt("mismatch_count", 0) == 0
                && (u.optInt("vi_count", 0) + u.optInt("orig_count", 0)) == tot;
    }

    public void toggleUncensoredMod() {
        if (busy || !isBackendReady()) return;
        JSONObject dd = lastDynamicDeblurProbe;
        boolean ddActive = dd != null && dd.optBoolean("active", false);
        if (ddActive) {
            runDynamicDeblurRestore();
            return;
        }
        boolean ddPartial = dd != null && dd.optBoolean("partial", false);
        JSONObject u = lastUncensoredProbe;
        boolean uncFilesEligible = isStaticUncensoredEligible(u);
        boolean uncVersionMatch = "match".equals(u != null ? u.optString("version_state", "") : "");
        String uncPlanJson = getUncensoredPlanJson();
        if (ddPartial || uncPlanJson.isEmpty() || (!uncFilesEligible && !uncVersionMatch)) {
            String det = lastProbe != null ? lastProbe.optString("detected_version", "") : "";
            if (ddPartial) {
                log("[Uncensored] Trạng thái động bật dở (" + dd.optInt("on_count", 0) + "/" + dd.optInt("total", 0)
                        + ") — dùng luồng động để hoàn tất/khôi phục.");
            }
            runDynamicDeblurApply(det);
            return;
        }
        toggleUncensoredModStaticInternal();
    }

    private void runDynamicDeblurRestore() {
        if (busy || !isBackendReady()) return;
        setBusy(true);
        workerExecutor.execute(() -> {
            try {
                log("Đang đóng game & tắt Uncensored động (khôi phục file gốc)...");
                backendForceStopGame(GAME_PKG);
                setProgressUi(true, 60, "Đang khôi phục file gốc Uncensored (động)...");
                String res = ShizukuShellBackend.restoreDynamicDeblurBackup(getGameFilesDir());
                if (res == null || !res.startsWith("OK:")) {
                    throw new RuntimeException(res == null ? "Shizuku null" : res.replaceFirst("^ERR:", ""));
                }
                log("[OK] Đã TẮT Uncensored động (khôi phục " + res.substring(3) + " file).");
                setBusy(false);
                setProgressUi(false, 100, "");
                probeGameAsync();
                toast("Đã tắt Uncensored (khôi phục nguyên bản)");
            } catch (Throwable t) {
                log("[Lỗi] Tắt Uncensored động: " + t.getMessage());
                setBusy(false);
                setProgressUi(false, 0, "");
                toast("Lỗi: " + t.getMessage());
            }
        });
    }

    private void runDynamicDeblurApply(final String detectedVerHint) {
        if (busy || !isBackendReady()) return;
        final String gf = getGameFilesDir();
        final String ver = (detectedVerHint != null && !detectedVerHint.trim().isEmpty()) ? detectedVerHint.trim() : "";
        setBusy(true);
        workerExecutor.execute(() -> {
            File staging = new File(appContext.getExternalFilesDir(null), "staging_deblur");
            try {
                deleteRecursive(staging);
                if (!staging.mkdirs() && !staging.isDirectory()) throw new RuntimeException("Không tạo được thư mục tạm staging_deblur.");
                setProgressUi(true, 10, "Đang đọc manifest game để tìm pack Uncensored...");

                // Clear any previous dynamic-deblur state first. A partial state (5/6)
                // would otherwise leave already-patched packs in place and the next
                // pass would skip them, so re-apply always starts from clean originals.
                try {
                    if (ShizukuShellBackend.readDynamicDeblurState(gf) != null) {
                        String cleared = ShizukuShellBackend.restoreDynamicDeblurBackup(gf);
                        if (cleared != null && cleared.startsWith("OK:")) {
                            log("[Uncensored động] Đã dọn trạng thái cũ (" + cleared.substring(3) + " file) trước khi bật lại.");
                        } else {
                            log("[Uncensored động] Không dọn được trạng thái cũ (" + cleared + ") — patch trên file hiện tại.");
                        }
                    }
                } catch (Throwable ignored) {
                }

                File mfLocal = new File(staging, "manifest.bytes");
                boolean gotMf = ShizukuShellBackend.copyPackageManifestToLocal(gf, "default_package", ver, mfLocal);
                if (!gotMf || !mfLocal.isFile()) {
                    throw new RuntimeException("Không đọc được manifest default_package từ game (hãy tải đủ dữ liệu trong game).");
                }
                List<String> rels = DynamicDeblurPatcher.findTargetAndroidPackRelativesFromManifest(mfLocal);
                if (rels.isEmpty()) throw new RuntimeException("Không tìm thấy pack Uncensored trong manifest.");

                List<String> existing = new ArrayList<>();
                for (String rel : rels) {
                    String[] st = ShizukuShellBackend.probeGameFileStat(gf, rel);
                    if (parseLongSafe(st[0]) > 0) existing.add(rel);
                }
                if (existing.isEmpty()) throw new RuntimeException("Không tìm thấy file pack Uncensored trên máy (hãy tải đủ dữ liệu game).");
                log("[Dynamic Uncensored] Sẽ xử lý " + existing.size() + " pack (resource #" + ver + ")...");

                JSONObject state = new JSONObject();
                state.put("format", 1);
                state.put("mode", "dynamic_deblur");
                state.put("resource_version", ver);
                state.put("updated_utc", new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).format(new java.util.Date()));
                JSONArray stateFiles = new JSONArray();
                int patchedPacks = 0;
                int patchedSegments = 0;
                int packErrors = 0;

                backendForceStopGame(GAME_PKG);

                for (int i = 0; i < existing.size(); i++) {
                    String rel = existing.get(i);
                    String relUnderRes = rel.startsWith(".res/") ? rel.substring(5) : rel;
                    File localSrc = new File(staging, "src_" + i + ".r");
                    File localOut = new File(staging, "out_" + i + ".r");
                    try {
                        setProgressUi(true, 20 + (int) ((i * 60L) / Math.max(1, existing.size())), "Đang patch " + (i + 1) + "/" + existing.size() + "...");
                        ShizukuShellBackend.copyGameRelativeToLocal(gf, rel, localSrc);
                        String origSha = sha256File(localSrc);
                        byte[] srcBytes;
                        try (FileInputStream fis = new FileInputStream(localSrc)) { srcBytes = readAllBytes(fis); }
                        long origCrc = DynamicDeblurPatcher.computeCrc32(srcBytes, 0, srcBytes.length);

                        DynamicDeblurPatcher.PackPatchResult pr = DynamicDeblurPatcher.patchPackBytes(srcBytes, DynamicDeblurPatcher.ensureKeyLoadedForCaller());
                        if (pr.patchedSegments == 0) {
                            log("[Dynamic Uncensored] Bỏ qua " + relUnderRes + " (không chứa segment mục tiêu).");
                            continue;
                        }
                        if (pr.bytes.length != srcBytes.length || DynamicDeblurPatcher.computeCrc32(pr.bytes, 0, pr.bytes.length) != origCrc) {
                            throw new RuntimeException("Kiểm tra size/CRC32 sau patch thất bại: " + rel);
                        }
                        try (FileOutputStream fos = new FileOutputStream(localOut)) { fos.write(pr.bytes); }
                        String tgtSha = sha256File(localOut);

                        ShizukuShellBackend.installDynamicDeblurFile(gf, ver, relUnderRes, localSrc, localOut, origSha, localOut.length(), tgtSha);

                        JSONObject rec = new JSONObject();
                        rec.put("relative_path", relUnderRes);
                        rec.put("size", localOut.length());
                        rec.put("crc32", origCrc & 0xFFFFFFFFL);
                        rec.put("source_sha256", origSha);
                        rec.put("target_sha256", tgtSha);
                        stateFiles.put(rec);
                        patchedPacks++;
                        patchedSegments += pr.patchedSegments;
                        log("[Dynamic Uncensored] Đã patch " + relUnderRes + " (" + pr.patchedSegments + " segment).");
                    } catch (Throwable packErr) {
                        packErrors++;
                        log("[Dynamic Uncensored] Bỏ qua pack lỗi " + relUnderRes + ": " + packErr.getMessage());
                    } finally {
                        localSrc.delete();
                        localOut.delete();
                    }
                }

                if (patchedPacks == 0) {
                    if (packErrors == 0) {
                        log("[Uncensored động] Không có thay đổi mới trên bản #" + ver + " (các pack đã sạch hoặc không có target).");
                    } else {
                        log("[Uncensored động] Không patch được pack nào trên bản #" + ver + " (" + packErrors + " lỗi) — giữ nguyên trạng thái hiện tại.");
                    }
                    setBusy(false);
                    setProgressUi(false, 100, "");
                    probeGameAsync();
                    toast("Uncensored không khả dụng hoặc đã bật sẵn trên #" + ver + ".");
                    return;
                }

                state.put("files", stateFiles);
                state.put("patched_packs", patchedPacks);
                state.put("patched_segments", patchedSegments);
                ShizukuShellBackend.writeDynamicDeblurState(gf, state);
                if (ShizukuShellBackend.readDynamicDeblurState(gf) == null) {
                    throw new RuntimeException("Không ghi được trạng thái dynamic deblur.");
                }

                log("[OK] Bật Uncensored động hoàn tất (" + patchedPacks + " pack, " + patchedSegments + " segment).");
                setBusy(false);
                setProgressUi(false, 100, "");
                probeGameAsync();
                refreshCacheSizeAsync();
                toast("Đã bật Uncensored (động)");
            } catch (Throwable t) {
                log("[Lỗi] Uncensored động: " + t.getMessage());
                setBusy(false);
                setProgressUi(false, 0, "");
                toast("Lỗi: " + t.getMessage());
            } finally {
                deleteRecursive(staging);
            }
        });
    }

    private void toggleUncensoredModStaticInternal() {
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
            File staging = new File(appContext.getExternalFilesDir(null), "staging_uncensored");
            try {
                JSONObject uncPlan = new JSONObject(uncPlanJson);
                String liveDet = lastProbe != null ? lastProbe.optString("detected_version", "").trim() : "";
                if (!liveDet.isEmpty() && isStaticUncensoredEligible(p)) {
                    uncPlan.put("resource_version", liveDet);
                }
                JSONArray files = uncPlan.getJSONArray("files");
                if (!turnOn) {
                    log("Đang đóng game & tắt Uncensored (khôi phục file gốc)...");
                    backendForceStopGame(GAME_PKG);
                    setProgressUi(true, 60, "Đang khôi phục file gốc Uncensored...");
                    String res = backendRestoreFromBackup(getGameFilesDir(), uncPlan.toString());
                    if (res == null || !res.startsWith("OK:")) {
                        throw new RuntimeException(res == null ? "Shizuku null" : res.replaceFirst("^ERR:", ""));
                    }
                    log("[OK] Đã TẮT Uncensored (khôi phục " + res.substring(3) + " file gốc).");
                    setBusy(false);
                    setProgressUi(false, 100, "");
                    probeGameAsync();
                    toast("Đã tắt Uncensored (khôi phục nguyên bản)");
                    return;
                }

                JSONObject uncRem = getUncensoredRemoteObj();
                if (uncRem == null || uncRem.optString("url", "").isEmpty()) {
                    throw new RuntimeException("Chưa có thông tin gói Uncensored từ GitHub. Hãy kiểm tra cập nhật trước.");
                }
                String dlUrl = uncRem.getString("url");
                String zipSha = uncRem.optString("sha256", "").toLowerCase(Locale.ROOT);
                long dlSize = uncRem.optLong("zip_size", 0);
                File zipFile = new File(appContext.getExternalFilesDir(null), "uncensored_patch_download.zip");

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
                            throw new RuntimeException("SHA-256 file ZIP Uncensored không khớp.");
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
                    throw new RuntimeException(BaselineRecoveryHelper.formatBackendError(result));
                }
                if ("OK:0".equals(result.trim())) {
                    JSONObject post = new JSONObject(backendProbeGameState(getGameFilesDir(), uncPlan.toString()));
                    if (post.optInt("vi_count", 0) == 0) {
                        throw new RuntimeException("Không ghi được gói Uncensored xuống dữ liệu game (OK:0).");
                    }
                }
                log("[OK] Đã BẬT Uncensored (" + files.length() + " file).");
                setBusy(false);
                setProgressUi(false, 100, "");
                probeGameAsync();
                refreshCacheSizeAsync();
                toast("Đã bật Uncensored (gỡ mờ)");
            } catch (Throwable t) {
                deleteRecursive(staging);
                log("[Lỗi] Uncensored: " + t.getMessage());
                setBusy(false);
                setProgressUi(false, 0, "");
                toast("Lỗi: " + t.getMessage());
            }
        });
    }

    // -------------------------------------------------------------------------
    // Install / Restore Flows
    // -------------------------------------------------------------------------
    public void startOnlineInstall() {
        if (isAlreadyPatchedCurrent()) {
            toast("Đã cài đặt Việt hóa bản mới nhất. Bấm Khôi phục gốc nếu muốn gỡ/cài lại.");
            return;
        }
        withVersionGate(this::startOnlineInstallInternal, true, true);
    }

    private void startOnlineInstallInternal() {
        if (busy) return;
        if (!isBackendReady()) {
            toast("Shizuku chưa sẵn sàng.");
            return;
        }
        if (remoteInfo == null || remoteInfo.optJSONObject("android") == null) {
            toast("Chưa lấy được thông tin từ GitHub. Thử kiểm tra cập nhật hoặc chọn file .ZIP offline.");
            return;
        }
        JSONObject an = remoteInfo.optJSONObject("android");
        String url = an.optString("url", "");
        String expectedSha = an.optString("sha256", "").toLowerCase(Locale.ROOT);
        long expectedSize = an.optLong("size", 0);
        String ver = remoteInfo.optString("version", getAppVersionName());

        setBusy(true);
        workerExecutor.execute(() -> {
            File zipFile = new File(appContext.getExternalFilesDir(null), "android_patch_download.zip");
            try {
                boolean cachedOk = zipFile.isFile() && !expectedSha.isEmpty() && sha256File(zipFile).equals(expectedSha);
                if (cachedOk) {
                    log("Dùng lại file ZIP đã tải trước (SHA-256 khớp).");
                } else {
                    log("Đang tải gói Việt hóa Mobile (" + ver + ") từ GitHub...");
                    DownloadClient.downloadFileWithMirrors(
                            DownloadClient.collectUrls(url, an),
                            zipFile,
                            expectedSize,
                            "Đang tải gói Việt hóa",
                            "AzurPromiliaVIMobile/" + BuildConfig.VERSION_NAME,
                            (pct, msg) -> setProgressUi(true, pct, msg),
                            this::log);
                    if (!expectedSha.isEmpty()) {
                        setProgressUi(true, 100, "Đang kiểm tra SHA-256...");
                        String got = sha256File(zipFile);
                        if (!got.equals(expectedSha)) {
                            zipFile.delete();
                            throw new RuntimeException("SHA-256 file ZIP không khớp.");
                        }
                    }
                }
                applyFromZipStream(new FileInputStream(zipFile), ver, expectedSha);
            } catch (Throwable t) {
                log("[Lỗi] Cài đặt Online: " + t.getMessage());
                setBusy(false);
                setProgressUi(false, 0, "");
                toast("Lỗi: " + t.getMessage());
            }
        });
    }

    private void startDynamicInstall(final String liveVer) {
        if (busy) return;
        if (!isBackendReady()) {
            toast("Shizuku chưa sẵn sàng.");
            return;
        }
        final String gf = getGameFilesDir();
        final String effectiveVer = (liveVer != null && !liveVer.trim().isEmpty()) ? liveVer.trim() : "dynamic";
        setBusy(true);
        workerExecutor.execute(() -> {
            File staging = new File(appContext.getExternalFilesDir(null), "staging_dynamic");
            try {
                deleteRecursive(staging);
                if (!staging.mkdirs() && !staging.isDirectory()) {
                    throw new RuntimeException("Không thể tạo thư mục tạm staging_dynamic.");
                }

                File dictFile = new File(appContext.getExternalFilesDir(null), "vi-dict-jp.bin.gz");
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
                File cachedZip = new File(appContext.getExternalFilesDir(null), "android_patch_download.zip");
                if (!dictReady && cachedZip.isFile()) {
                    File zipDictTmp = new File(staging, "vi-dict-jp.bin.gz");
                    if (extractZipEntryBySuffix(cachedZip, "vi-dict-jp.bin.gz", zipDictTmp)) {
                        String gotSha = sha256File(zipDictTmp);
                        if (dictSha.isEmpty() || gotSha.equals(dictSha)) {
                            File dictTmp = new File(appContext.getExternalFilesDir(null), "vi-dict-jp.bin.gz.tmp");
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
                    File dictTmp = new File(appContext.getExternalFilesDir(null), "vi-dict-jp.bin.gz.tmp");
                    if (dictTmp.exists()) dictTmp.delete();
                    DownloadClient.downloadFileWithMirrors(
                            DownloadClient.collectUrls(dictUrl, dictObj),
                            dictTmp,
                            dictSize,
                            "Đang tải từ điển Việt hóa",
                            "AzurPromiliaVIMobile/" + BuildConfig.VERSION_NAME,
                            (pct, msg) -> setProgressUi(true, pct, msg),
                            this::log);
                    if (!dictSha.isEmpty()) {
                        setProgressUi(true, 100, "Đang kiểm tra SHA-256 từ điển...");
                        String got = sha256File(dictTmp);
                        if (!got.equals(dictSha)) {
                            dictTmp.delete();
                            throw new RuntimeException("SHA-256 vi-dict-jp.bin.gz không khớp.");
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
                    throw new RuntimeException("Chưa có từ điển vi-dict-jp.bin.gz.");
                }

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
                            : (activeBaseNames.isEmpty() ? Collections.emptyList()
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
                            : (activeStreamNames.isEmpty() ? Collections.emptyList()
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
                    throw new RuntimeException("Không tìm thấy pack VStringPool / Bảng ngôn ngữ JP.");
                }
                log("Tìm thấy pool=" + poolRelUnderRes + " | table=" + tableRelUnderRes);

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
                                }
                            } catch (Throwable ignored) {}
                        }
                        if (tableRelUnderRes.equals(prevTableRel) && tableLiveSha.equals(prevTablePatchSha) && !prevTableSrcSha.isEmpty()) {
                            try {
                                ShizukuShellBackend.copyGameRelativeToLocal(gf, ".vi-android-dynamic-backup-" + prevVer + "/" + prevTableRel, cleanTable);
                                if (cleanTable.isFile() && sha256File(cleanTable).equals(prevTableSrcSha)) {
                                    origTableSha = prevTableSrcSha;
                                    cleanTableReady = true;
                                }
                            } catch (Throwable ignored) {}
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
                                        if (candPool.isFile() && candPool.length() == poolLiveSize && DynamicRawPatcher.isVStringPoolFile(candPool)) {
                                            havePoolCand = true;
                                        }
                                    } catch (Throwable ignored) {}
                                }
                            }

                            boolean haveTableCand = cleanTableReady;
                            if (!haveTableCand) {
                                String[] tStat = ShizukuShellBackend.probeGameFileStat(gf, normBak + "/" + tableRelUnderRes);
                                if (parseLongSafe(tStat[0]) == tableLiveSize) {
                                    if (candTable.exists()) candTable.delete();
                                    try {
                                        ShizukuShellBackend.copyGameRelativeToLocal(gf, normBak + "/" + tableRelUnderRes, candTable);
                                        if (candTable.isFile() && candTable.length() == tableLiveSize && DynamicRawPatcher.isLangTableFile(candTable, "jp")) {
                                            haveTableCand = true;
                                        }
                                    } catch (Throwable ignored) {}
                                }
                            }

                            if (!havePoolCand || !haveTableCand) continue;
                            File evalPool = cleanPoolReady ? cleanPool : candPool;
                            File evalTable = cleanTableReady ? cleanTable : candTable;
                            if (DynamicRawPatcher.measureViRatioFromPair(evalPool, evalTable, "jp") <= 0.05) {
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
                                break;
                            }
                        }
                        if (candPool.exists()) candPool.delete();
                        if (candTable.exists()) candTable.delete();
                        if (!cleanPoolReady || !cleanTableReady) {
                            throw new RuntimeException("Không tìm thấy bản sao lưu gốc sạch. Hãy Verify/Repair trong game rồi thử lại.");
                        }
                    }
                }
                if (livePoolFile.exists()) livePoolFile.delete();
                if (liveTableFile.exists()) liveTableFile.delete();

                setProgressUi(true, 48, "Đang nạp từ điển vào bộ nhớ...");
                java.util.Map<String, String> dict = DynamicRawPatcher.loadVid1Dict(dictFile);
                log("Đã nạp từ điển Việt hóa: " + dict.size() + " mục.");

                setProgressUi(true, 62, "Đang dịch trực tiếp pack game (JP -> VI)...");
                File outPool = new File(staging, "patched_pool.r");
                File outTable = new File(staging, "patched_table.r");
                DynamicRawPatcher.PatchResult pr = DynamicRawPatcher.patchPoolAndTable(
                        cleanPool, cleanTable, outPool, outTable, dict, "jp");
                if (pr == null || !outPool.isFile() || !outTable.isFile()) {
                    throw new RuntimeException("Quá trình patch động không tạo được file đầu ra.");
                }
                String patchedPoolSha = (pr.poolSha256 != null && !pr.poolSha256.isEmpty())
                        ? pr.poolSha256.toLowerCase(Locale.ROOT)
                        : sha256File(outPool);
                String patchedTableSha = (pr.tableSha256 != null && !pr.tableSha256.isEmpty())
                        ? pr.tableSha256.toLowerCase(Locale.ROOT)
                        : sha256File(outTable);

                setProgressUi(true, 82, "Đang ghi file Việt hóa vào dữ liệu game...");
                backendForceStopGame(GAME_PKG);

                ShizukuShellBackend.installDynamicFile(gf, effectiveVer, poolRelUnderRes, cleanPool, outPool, origPoolSha, outPool.length(), patchedPoolSha);
                String[] checkPool = ShizukuShellBackend.probeGameFileStat(gf, ".res/" + poolRelUnderRes);
                if (!patchedPoolSha.equalsIgnoreCase(checkPool[1])) {
                    throw new RuntimeException("Xác minh SHA-256 sau ghi thất bại cho " + poolRelUnderRes);
                }

                ShizukuShellBackend.installDynamicFile(gf, effectiveVer, tableRelUnderRes, cleanTable, outTable, origTableSha, outTable.length(), patchedTableSha);
                String[] checkTable = ShizukuShellBackend.probeGameFileStat(gf, ".res/" + tableRelUnderRes);
                if (!patchedTableSha.equalsIgnoreCase(checkTable[1])) {
                    throw new RuntimeException("Xác minh SHA-256 sau ghi thất bại cho " + tableRelUnderRes);
                }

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
                                    if (patSha.isEmpty()) patSha = fo.optString("patched_sha256", "").toLowerCase(Locale.ROOT);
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
                String finalDictSha = dictSha.isEmpty() ? sha256File(dictFile) : dictSha;
                appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                        .putString(KEY_INSTALLED_VER, installedVerLabel)
                        .putString(KEY_INSTALLED_DICT_SHA, finalDictSha)
                        .remove(KEY_INSTALLED_ZIP_SHA)
                        .remove(KEY_INSTALLED_PAYLOAD_HASH)
                        .putBoolean(KEY_LEGACY_INSTALLED, false)
                        .apply();

                final int staticCount = staticArr.length();
                final int trRows = pr.translatedRows;
                final int totRows = pr.totalRows;
                log("[OK] Cài Việt hóa Động hoàn tất (" + trRows + "/" + totRows + " chuỗi, " + staticCount + " gói tĩnh).");

                setBusy(false);
                setProgressUi(false, 0, "");
                probeGameAsync();
                refreshCacheSizeAsync();
                showDialog(new DialogModel(
                        "success_launch",
                        "Việt hóa Động thành công",
                        "Đã dịch trực tiếp " + trRows + "/" + totRows + " chuỗi trên phiên bản " + effectiveVer
                                + (staticCount > 0 ? (" (kèm " + staticCount + " gói tĩnh khớp SHA).") : ".")
                                + "\n\nBạn có thể mở game ngay bây giờ.",
                        "Mở Game Ngay",
                        null,
                        "Đóng",
                        this::launchGame,
                        null
                ));
            } catch (Throwable t) {
                log("[Lỗi] Việt hóa Động: " + t.getMessage());
                setBusy(false);
                setProgressUi(false, 0, "");
                toast("Lỗi: " + t.getMessage());
            } finally {
                deleteRecursive(staging);
            }
        });
    }

    private void installOfflineZip(final Uri uri) {
        if (busy) return;
        if (!isBackendReady()) {
            toast("Shizuku chưa sẵn sàng.");
            return;
        }
        setBusy(true);
        workerExecutor.execute(() -> {
            try {
                log("Đang giải nén file ZIP đã chọn...");
                InputStream is = appContext.getContentResolver().openInputStream(uri);
                if (is == null) throw new RuntimeException("Không đọc được file đã chọn.");
                applyFromZipStream(is, "offline", "");
            } catch (Throwable t) {
                log("[Lỗi] Cài đặt Offline: " + t.getMessage());
                setBusy(false);
                setProgressUi(false, 0, "");
                toast("Lỗi: " + t.getMessage());
            }
        });
    }

    private void applyFromZipStream(InputStream rawIn, String labelVer, String expectedZipSha) throws Exception {
        File staging = new File(appContext.getExternalFilesDir(null), "staging");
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
                if (idx >= 0) cleanRel = name.substring(idx);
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
            if (currentPlanJson.isEmpty()) throw new RuntimeException("Gói ZIP thiếu android-deployment-vi.json.");
            extractedManifest = currentPlanJson;
        } else {
            extractedManifest = mergePerfHashesIfMissing(extractedManifest, currentPlanJson);
            currentPlanJson = extractedManifest;
            appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                    .putString(KEY_CACHED_PLAN, extractedManifest)
                    .putLong(KEY_CACHED_PLAN_APK_VER, BuildConfig.VERSION_CODE)
                    .apply();
        }

        log("Đang đóng game nếu còn chạy ngầm...");
        backendForceStopGame(GAME_PKG);

        setProgressUi(true, 85, "Đang sao lưu bản gốc & chép file Việt hóa...");
        String result = backendInstallFromStaging(staging.getAbsolutePath(), getGameFilesDir(), extractedManifest);

        if (result != null && result.startsWith("OK:")) {
            completeInstallFromStagingResult(staging, result, labelVer, expectedZipSha, extractedManifest);
            return;
        }

        String[] mm = BaselineRecoveryHelper.parseBaselineMismatchToken(result);
        if (mm != null) {
            log("[Cảnh báo] " + BaselineRecoveryHelper.formatHumanBaselineMismatch(mm[0], mm[1], mm[2]));
            try {
                String probeStr = backendProbeGameState(getGameFilesDir(), extractedManifest);
                JSONObject freshProbe = new JSONObject(probeStr);
                lastProbe = freshProbe;
                JSONObject planObj = new JSONObject(extractedManifest);
                String planVer = planObj.optString("resource_version", "");
                String detVer = freshProbe.optString("detected_version", "");
                String vState = freshProbe.optString("version_state", "");
                List<JSONObject> missingFiles = BaselineRecoveryHelper.collectMissingBaselineEntries(
                        freshProbe, planObj, mm[0], false);
                if ("match".equals(vState) && !planVer.isEmpty()
                        && (detVer.isEmpty() || detVer.equals(planVer))
                        && !missingFiles.isEmpty()) {
                    long totalBytes = sumManifestSizes(missingFiles);
                    StringBuilder names = new StringBuilder();
                    for (int i = 0; i < Math.min(3, missingFiles.size()); i++) {
                        if (i > 0) names.append(", ");
                        String rel = missingFiles.get(i).optString("relative_path", "");
                        int slash = rel.lastIndexOf('/');
                        names.append(slash >= 0 ? rel.substring(slash + 1) : rel);
                    }
                    if (missingFiles.size() > 3) {
                        names.append(" (+").append(missingFiles.size() - 3).append(" file)");
                    }
                    setBusy(false);
                    setProgressUi(false, 0, "");
                    final String finalManifest = extractedManifest;
                    showDialog(new DialogModel(
                            "repair_cdn_install",
                            "File game chưa khớp bản gốc (#" + planVer + ")",
                            "Phát hiện " + missingFiles.size() + " file khác bản gốc JP và chưa có sao lưu sạch trên máy:\n"
                                    + names + "\n(máy=" + BaselineRecoveryHelper.shortSha(mm[1])
                                    + ", chuẩn=" + BaselineRecoveryHelper.shortSha(mm[2]) + ")\n\n"
                                    + "Bạn có thể tải lại đúng " + missingFiles.size() + " file gốc sạch trực tiếp từ máy chủ Yostar JP (~"
                                    + formatMb(totalBytes) + ", kiểm tra SHA-256) rồi tự động cài tiếp Việt hóa.",
                            "Tải gốc & Cài tiếp",
                            null,
                            "Đóng",
                            () -> downloadCleanBaselineAndProceed(
                                    staging, finalManifest, missingFiles, labelVer, expectedZipSha, false),
                            null
                    ));
                    return;
                }
            } catch (Throwable probeErr) {
                log("[Cảnh báo] Không kiểm tra chi tiết file lệch gốc: " + probeErr.getMessage());
            }
            deleteRecursive(staging);
            throw new RuntimeException(BaselineRecoveryHelper.formatHumanBaselineMismatch(mm[0], mm[1], mm[2]));
        }

        deleteRecursive(staging);
        throw new RuntimeException(result == null ? "Không nhận được phản hồi từ Shizuku" : result.replaceFirst("^ERR:", ""));
    }

    private void completeInstallFromStagingResult(
            File staging, String result, String labelVer, String expectedZipSha, String extractedManifest) {
        String gf = getGameFilesDir();
        if (ShizukuShellBackend.readDynamicState(gf) != null) {
            ShizukuShellBackend.clearDynamicState(gf);
        }
        deleteRecursive(staging);

        final String countText = result.substring(3);
        final boolean legacyDone = countText.contains(":");
        SharedPreferences.Editor ed = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit();
        ed.putBoolean(KEY_LEGACY_INSTALLED, legacyDone);
        if (!"offline".equals(labelVer)) ed.putString(KEY_INSTALLED_VER, labelVer);
        if (expectedZipSha != null && !expectedZipSha.isEmpty()) {
            ed.putString(KEY_INSTALLED_ZIP_SHA, expectedZipSha.toLowerCase(Locale.ROOT));
        }
        String payloadHash = computeManifestPayloadHash(extractedManifest);
        if (!payloadHash.isEmpty()) ed.putString(KEY_INSTALLED_PAYLOAD_HASH, payloadHash);
        ed.apply();

        if (legacyDone) {
            log("[OK] Hoàn tất (chế độ bản cũ): đã ghi " + countText.replace(':', '/') + " file.");
        } else {
            log("[OK] Hoàn tất! Đã cài đặt thành công " + countText + " file Việt hóa + xác minh SHA-256.");
        }

        setBusy(false);
        setProgressUi(false, 100, "");
        probeGameAsync();
        refreshCacheSizeAsync();
        String doneMsg = legacyDone
                ? ("Đã ghi " + countText.replace(':', '/') + " file. Các file lệch CRC đã được giữ nguyên bản gốc; backup gốc vẫn đầy đủ.")
                : "Đã sao lưu bản gốc an toàn và chép xong toàn bộ file Việt hóa (đã xác minh SHA-256).";
        showDialog(new DialogModel(
                "success_launch",
                "Cài đặt Việt hóa thành công",
                doneMsg + "\n\nBạn có thể mở game ngay bây giờ.",
                "Mở Game Ngay",
                null,
                "Đóng",
                this::launchGame,
                null
        ));
    }

    private void downloadCleanBaselineAndProceed(
            File staging,
            String manifestJson,
            List<JSONObject> missingFiles,
            String labelVer,
            String expectedZipSha,
            boolean restoreOnly
    ) {
        if (busy) return;
        if (!isBackendReady()) {
            toast("Shizuku chưa sẵn sàng.");
            return;
        }
        setBusy(true);
        workerExecutor.execute(() -> {
            try {
                staging.mkdirs();
                for (int i = 0; i < missingFiles.size(); i++) {
                    JSONObject item = missingFiles.get(i);
                    String rel = item.getString("relative_path").replace('\\', '/');
                    long expSize = item.getLong("size");
                    String srcSha = item.getString("source_sha256").toLowerCase(Locale.ROOT);
                    int slash = rel.lastIndexOf('/');
                    String fileName = slash >= 0 ? rel.substring(slash + 1) : rel;
                    File cleanFile = new File(staging, "__clean/" + rel);

                    if (!BaselineRecoveryHelper.matchesSizeAndSha(cleanFile, expSize, srcSha)) {
                        String url = BaselineRecoveryHelper.buildCdnFileUrl(rel);
                        log("Đang tải file gốc sạch (" + (i + 1) + "/" + missingFiles.size() + "): "
                                + fileName + " (" + formatMb(expSize) + ")...");
                        downloadFile(url, cleanFile, expSize, "Tải gốc sạch " + fileName);
                        setProgressUi(true, 95, "Đang kiểm tra SHA-256 file gốc " + fileName + "...");
                        if (!BaselineRecoveryHelper.matchesSizeAndSha(cleanFile, expSize, srcSha)) {
                            cleanFile.delete();
                            throw new RuntimeException("File tải từ Yostar CDN không khớp SHA-256 chuẩn ("
                                    + fileName + "). Vui lòng Verify tài nguyên trong game.");
                        }
                    }
                }

                log("Đang đóng game nếu còn chạy ngầm...");
                backendForceStopGame(GAME_PKG);
                String gf = getGameFilesDir();

                if (restoreOnly) {
                    setProgressUi(true, 97, "Đang khôi phục file gốc sạch...");
                    JSONObject rPlan = new JSONObject(manifestJson);
                    rPlan.put("_restore_only", true);
                    String res = backendInstallFromStaging(staging.getAbsolutePath(), gf, rPlan.toString());
                    if (res == null || !res.startsWith("OK:")) {
                        throw new RuntimeException(BaselineRecoveryHelper.formatBackendError(res));
                    }
                    if (ShizukuShellBackend.readDynamicState(gf) != null) {
                        ShizukuShellBackend.clearDynamicState(gf);
                    }
                    deleteRecursive(staging);
                    clearInstalledPrefs();
                    log("[OK] Đã tải & khôi phục bản gốc JP sạch từ Yostar CDN.");
                    setBusy(false);
                    setProgressUi(false, 0, "");
                    probeGameAsync();
                    refreshCacheSizeAsync();
                    toast("Đã khôi phục về bản gốc JP");
                    return;
                }

                setProgressUi(true, 97, "Đang lưu backup sạch & cài tiếp Việt hóa...");
                String res = backendInstallFromStaging(staging.getAbsolutePath(), gf, manifestJson);
                if (res == null || !res.startsWith("OK:")) {
                    throw new RuntimeException(BaselineRecoveryHelper.formatBackendError(res));
                }
                completeInstallFromStagingResult(staging, res, labelVer, expectedZipSha, manifestJson);
            } catch (Throwable t) {
                deleteRecursive(staging);
                log("[Lỗi] " + (restoreOnly ? "Khôi phục CDN: " : "Sửa gốc & Cài tiếp: ") + t.getMessage());
                setBusy(false);
                setProgressUi(false, 0, "");
                toast("Lỗi: " + t.getMessage());
                refreshCacheSizeAsync();
            }
        });
    }

    private void clearInstalledPrefs() {
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                .remove(KEY_INSTALLED_VER)
                .remove(KEY_INSTALLED_ZIP_SHA)
                .remove(KEY_INSTALLED_PAYLOAD_HASH)
                .remove(KEY_INSTALLED_DICT_SHA)
                .putBoolean(KEY_LEGACY_INSTALLED, false)
                .apply();
    }

    private static long sumManifestSizes(List<JSONObject> items) {
        long sum = 0L;
        if (items != null) {
            for (JSONObject o : items) sum += Math.max(0L, o.optLong("size", 0L));
        }
        return sum;
    }

    private static String formatMb(long bytes) {
        return String.format(Locale.ROOT, "%.1f MB", Math.max(0.1, bytes / (1024.0 * 1024.0)));
    }

    public void confirmRestore() {
        if (busy || !isBackendReady()) return;
        if (!hasAnyViInstalled()) {
            toast("Game đang ở bản gốc JP, không có dữ liệu Việt hóa để khôi phục.");
            return;
        }
        boolean dynActive = lastDynamicProbe != null && lastDynamicProbe.optBoolean("active", false);
        boolean dynBakOk = lastDynamicProbe != null && lastDynamicProbe.optBoolean("backup_ok", false);
        String vState = lastProbe != null ? lastProbe.optString("version_state", "") : "";
        String detVer = lastProbe != null ? lastProbe.optString("detected_version", "") : "";

        List<JSONObject> missingForRestore = Collections.emptyList();
        String planVer = "";
        try {
            if (currentPlanJson != null && !currentPlanJson.trim().isEmpty()) {
                JSONObject planObj = new JSONObject(currentPlanJson);
                planVer = planObj.optString("resource_version", "");
                missingForRestore = BaselineRecoveryHelper.collectMissingBaselineEntries(
                        lastProbe, planObj, null, true);
            }
        } catch (Throwable ignored) {
        }
        boolean canCdnRestore = "match".equals(vState) && !planVer.isEmpty()
                && (detVer.isEmpty() || detVer.equals(planVer))
                && !missingForRestore.isEmpty();

        if (dynActive) {
            if (dynBakOk) {
                showDialog(new DialogModel(
                        "restore_confirm",
                        "Khôi phục bản gốc JP?",
                        "Thao tác này sẽ khôi phục các file gốc từ bản sao lưu Việt hóa Động để gỡ Việt hóa hoàn toàn.",
                        "Khôi phục",
                        null,
                        "Hủy",
                        this::runRestore,
                        null
                ));
                return;
            }
            if (canCdnRestore) {
                final List<JSONObject> cdnItems = missingForRestore;
                final File restoreStaging = new File(appContext.getExternalFilesDir(null), "staging_cdn_restore");
                showDialog(new DialogModel(
                        "repair_cdn_restore",
                        "Thiếu bản sao lưu gốc Động",
                        "Bộ sao lưu Động trên máy bị thiếu hoặc hỏng.\n\nBạn có thể tải lại " + cdnItems.size()
                                + " file gốc sạch từ máy chủ Yostar JP (~" + formatMb(sumManifestSizes(cdnItems))
                                + ", kiểm tra SHA-256) để khôi phục về nguyên bản JP.",
                        "Tải gốc CDN & Khôi phục",
                        null,
                        "Hủy",
                        () -> downloadCleanBaselineAndProceed(restoreStaging, currentPlanJson, cdnItems, "", "", true),
                        null
                ));
                return;
            }
            showDialog(new DialogModel(
                    "info",
                    "Thiếu bản sao lưu gốc Động",
                    "Phát hiện đang cài Việt hóa Động nhưng bộ sao lưu gốc bị thiếu hoặc hỏng.\n\nVui lòng dùng tính năng Verify / Repair trong game để tải lại file gốc.",
                    "Đã hiểu", "Nhắn báo lỗi", null, null, this::openSupportWithLog
            ));
            return;
        }

        int total = lastProbe != null ? lastProbe.optInt("total", 7) : 7;
        int bak = lastProbe != null ? lastProbe.optInt("backup_count", -1) : -1;
        int mismatch = lastProbe != null ? lastProbe.optInt("mismatch_count", 0) : 0;
        boolean legacyInstalled = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_LEGACY_INSTALLED, false);

        if (!missingForRestore.isEmpty() && !legacyInstalled) {
            if (canCdnRestore) {
                final List<JSONObject> cdnItems = missingForRestore;
                final File restoreStaging = new File(appContext.getExternalFilesDir(null), "staging_cdn_restore");
                showDialog(new DialogModel(
                        "repair_cdn_restore",
                        "Thiếu bản sao lưu gốc (" + cdnItems.size() + " file)",
                        "Có " + cdnItems.size() + " file đã chỉnh sửa nhưng chưa có bản sao lưu gốc trên máy.\n\n"
                                + "Bạn có thể tải lại đúng " + cdnItems.size() + " file gốc sạch từ Yostar JP CDN (~"
                                + formatMb(sumManifestSizes(cdnItems)) + ", kiểm tra SHA-256) để khôi phục nguyên bản JP.",
                        "Tải gốc CDN & Khôi phục",
                        bak > 0 ? ("Khôi phục phần có backup (" + bak + ")") : null,
                        "Đóng",
                        () -> downloadCleanBaselineAndProceed(restoreStaging, currentPlanJson, cdnItems, "", "", true),
                        bak > 0 ? this::runRestore : null
                ));
                return;
            }
            showDialog(new DialogModel(
                    "info",
                    "Chưa có đủ bản sao lưu gốc (" + Math.max(0, bak) + "/" + total + ")",
                    "Không tìm thấy đủ bản sao lưu gốc trên máy.\n\nHãy mở game và dùng tính năng Verify / Repair tài nguyên để tải lại file gốc.",
                    "Đã hiểu", "Nhắn báo lỗi", null, null, this::openSupportWithLog
            ));
            return;
        }

        String restoreDesc = legacyInstalled
                ? ("Chế độ bản cũ: khôi phục các file có backup hợp lệ (" + Math.max(0, bak) + "/" + total + ").")
                : (mismatch > 0
                ? "Phát hiện " + mismatch + " file lệch chuẩn nhưng đã có sao lưu gốc sạch. Thao tác này sẽ khôi phục lại nguyên bản tiếng Nhật."
                : "Thao tác này sẽ trả lại các file gốc ban đầu từ bản sao lưu để gỡ Việt hóa.");
        showDialog(new DialogModel(
                "restore_confirm",
                "Khôi phục bản gốc JP?",
                restoreDesc,
                "Khôi phục",
                null,
                "Hủy",
                this::runRestore,
                null
        ));
    }

    private void runRestore() {
        boolean dynProbed = lastDynamicProbe != null && lastDynamicProbe.optBoolean("active", false);
        boolean dynDeblurProbed = lastDynamicDeblurProbe != null && (lastDynamicDeblurProbe.optBoolean("active", false) || lastDynamicDeblurProbe.optBoolean("partial", false));
        if (!dynProbed && !dynDeblurProbed && currentPlanJson.isEmpty()) {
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
                JSONObject dynDeblurState = ShizukuShellBackend.readDynamicDeblurState(gf);
                if (dynDeblurState != null) {
                    String ddRes = ShizukuShellBackend.restoreDynamicDeblurBackup(gf);
                    if (ddRes != null && ddRes.startsWith("OK:")) {
                        totalRestored += (int) parseLongSafe(ddRes.substring(3));
                    } else {
                        lastErr = ddRes == null ? "Shizuku null" : ddRes.replaceFirst("^ERR:", "");
                    }
                }
                JSONObject dynState = ShizukuShellBackend.readDynamicState(gf);
                if (dynState != null) {
                    String dynRes = ShizukuShellBackend.restoreDynamicBackup(gf);
                    if (dynRes != null && dynRes.startsWith("OK:")) {
                        totalRestored += (int) parseLongSafe(dynRes.substring(3));
                    } else if (lastErr == null) {
                        lastErr = dynRes == null ? "Shizuku null" : dynRes.replaceFirst("^ERR:", "");
                    }
                }
                if (currentPlanJson != null && !currentPlanJson.isEmpty()) {
                    String stRes = backendRestoreFromBackup(gf, currentPlanJson);
                    if (stRes != null && stRes.startsWith("OK:")) {
                        totalRestored += (int) parseLongSafe(stRes.substring(3));
                        if (dynState != null) ShizukuShellBackend.clearDynamicState(gf);
                        ShizukuShellBackend.clearDynamicDeblurState(gf);
                    } else if (totalRestored == 0) {
                        lastErr = stRes == null ? "Shizuku null" : stRes.replaceFirst("^ERR:", "");
                    }
                } else {
                    if (dynState != null && lastErr == null) ShizukuShellBackend.clearDynamicState(gf);
                    ShizukuShellBackend.clearDynamicDeblurState(gf);
                }
                if (totalRestored <= 0) {
                    throw new RuntimeException(lastErr != null ? lastErr : "Không có file sao lưu hợp lệ để khôi phục.");
                }
                clearInstalledPrefs();
                log("[OK] Đã khôi phục bản gốc JP (" + totalRestored + " file) và xác minh SHA-256 thành công.");
                setBusy(false);
                setProgressUi(false, 0, "");
                probeGameAsync();
                toast("Đã khôi phục về bản gốc JP");
            } catch (Throwable t) {
                log("[Lỗi] Khôi phục: " + t.getMessage());
                setBusy(false);
                setProgressUi(false, 0, "");
                toast("Lỗi: " + t.getMessage());
            }
        });
    }

    // -------------------------------------------------------------------------
    // Manifest & File Utilities
    // -------------------------------------------------------------------------
    private static String mergePerfHashesIfMissing(String manifestJson, String fallbackJson) {
        if (manifestJson == null || fallbackJson == null || fallbackJson.trim().isEmpty()) return manifestJson;
        if (manifestJson.contains("perf_target_sha256")) return manifestJson;
        try {
            JSONObject cur = new JSONObject(manifestJson);
            JSONObject fb = new JSONObject(fallbackJson);
            if (!cur.optString("resource_version", "").equals(fb.optString("resource_version", ""))) return manifestJson;
            JSONArray fbArr = fb.optJSONArray("files");
            JSONArray curArr = cur.optJSONArray("files");
            if (fbArr == null || curArr == null) return manifestJson;
            java.util.Map<String, String> perfMap = new java.util.HashMap<>();
            for (int i = 0; i < fbArr.length(); i++) {
                JSONObject it = fbArr.getJSONObject(i);
                String p = it.optString("perf_target_sha256", "");
                if (!p.isEmpty()) perfMap.put(it.getString("relative_path").replace('\\', '/'), p);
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
            Collections.sort(rows);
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

    private String httpGetString(String urlStr) throws Exception {
        return DownloadClient.httpGetString(urlStr, "AzurPromiliaVIMobile/" + getAppVersionName());
    }

    private void downloadFile(String urlStr, File dest, long fallbackTotal, String label) throws Exception {
        DownloadClient.downloadFile(urlStr, dest, fallbackTotal, label,
                "AzurPromiliaVIMobile/" + BuildConfig.VERSION_NAME, (pct, msg) -> setProgressUi(true, pct, msg));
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

    private void setBusy(boolean b) {
        busy = b;
        emitState();
    }

    private void setProgressUi(boolean visible, int pct, String msg) {
        progressVisible = visible;
        progressPct = pct;
        progressText = msg != null ? msg : "";
        emitState();
    }

    private void log(String s) {
        android.util.Log.i("AzurVI", s);
        String ts = new SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(new Date());
        synchronized (logBuffer) {
            logBuffer.add("[" + ts + "] " + s);
            if (logBuffer.size() > 500) {
                logBuffer.remove(0);
            }
        }
        emitState();
    }

    private void toast(String s) {
        toastMessage = s != null ? s : "";
        toastSeq++;
        emitState();
    }
}
