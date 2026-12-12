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
    public static final String KEY_LEGACY_INSTALLED = "legacy_installed";
    public static final String KEY_CACHED_PLAN = "cached_deployment_json";
    public static final String KEY_CACHED_PLAN_APK_VER = "cached_plan_apk_ver";
    public static final String KEY_PERF_FPS = "perf_fps_idx";
    public static final String KEY_PERF_THERMAL = "perf_thermal_unlock";

    public static final String[] PERF_FPS_LABELS = {
            "M蘯ｷc ﾄ黛ｻ杵h game",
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
                log("ﾄ静｣ k蘯ｿt n盻訴 Shizuku UserService (UID 2000).");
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
            log(granted ? "ﾄ静｣ c蘯･p quy盻］ Shizuku." : "B蘯｡n ﾄ妥｣ t盻ｫ ch盻訴 quy盻］ Shizuku.");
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
            try { DynamicDeblurPatcher.loadEnv(envText); }
            catch (Throwable t2) { android.util.Log.w("AzurVI", "Cannot load DEBLUR_KEY: " + t2.getMessage()); }
        } catch (Throwable t) {
            android.util.Log.w("AzurVI", "Cannot load assets/.env: " + t.getMessage());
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

            log("Kh盻殃 ﾄ黛ｻ冢g 盻ｩng d盻･ng (" + getAppVersionName() + "). ﾄ紳ng ki盻ノ tra GitHub...");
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
            toast("Khﾃｴng m盻・ﾄ柁ｰ盻｣c liﾃｪn k蘯ｿt: " + url);
        }
    }

    public void openSupportWithLog() {
        try {
            String fullLog = getFullLogText();
            ClipboardManager cm = (ClipboardManager) appContext.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null && !fullLog.isEmpty()) {
                cm.setPrimaryClip(ClipData.newPlainText("AzurVI_Log", fullLog));
                toast("ﾄ静｣ chﾃｩp nh蘯ｭt kﾃｽ 窶・ﾄ疎ng m盻・Messenger (m.me/104012065482041)...");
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
                    "T蘯｣i 盻ｩng d盻･ng Shizuku",
                    "Ch盻肱 ngu盻渡 t蘯｣i Shizuku chﾃｭnh ch盻ｧ ﾄ黛ｻ・cﾃi ﾄ黛ｺｷt d盻議h v盻･:",
                    "Google Play",
                    "GitHub APK",
                    "ﾄ静ｳng",
                    () -> openUrl(SHIZUKU_PLAY_URL),
                    () -> openUrl(SHIZUKU_RELEASES_URL)
            ));
        }
    }

    public void requestShizukuPermission() {
        try {
            if (!Shizuku.pingBinder()) {
                toast("Shizuku chﾆｰa ch蘯｡y. Hﾃ｣y m盻・Shizuku vﾃ kh盻殃 ﾄ黛ｻ冢g trﾆｰ盻嫩.");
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
            toast("L盻擁 xin quy盻］ Shizuku: " + t.getMessage());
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
            toast("ﾄ紳ng x盻ｭ lﾃｽ tﾃ｡c v盻･ khﾃ｡c, vui lﾃｲng ﾄ黛ｻ｣i xong r盻妬 xﾃｳa cache.");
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
            log(String.format(Locale.US, "ﾄ静｣ xﾃｳa cache & file t蘯｣i t蘯｡m (gi蘯｣i phﾃｳng %.1f MB). B蘯｣n sao lﾆｰu game v蘯ｫn nguyﾃｪn v蘯ｹn.", mb));
            toast(String.format(Locale.US, "ﾄ静｣ d盻肱 cache (gi蘯｣i phﾃｳng %.1f MB)", mb));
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
            toast("Khﾃｴng tﾃｬm th蘯･y gﾃｳi Azur Promilia JP trﾃｪn thi蘯ｿt b盻・");
        }
    }

    public void onOfflineZipPicked(Uri uri) {
        if (uri == null) return;
        if (isAlreadyPatchedCurrent()) {
            toast("Game ﾄ妥｣ Vi盻㏄ hﾃｳa. Hﾃ｣y Khﾃｴi ph盻･c b蘯｣n g盻祖 trﾆｰ盻嫩 khi cﾃi gﾃｳi .ZIP khﾃ｡c.");
            return;
        }
        withVersionGate(() -> installOfflineZip(uri), false);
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
        boolean staticMatchesPlan = "match".equals(vState);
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
                    perfTags.add("WM (cﾅｩ): " + (wmSz.isEmpty() ? "Active" : wmSz));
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
                log("ﾄ紳ng k蘯ｿt n盻訴 tr盻ｱc ti蘯ｿp Shizuku Shell (ch蘯ｿ ﾄ黛ｻ・tﾆｰﾆ｡ng thﾃｭch)...");
                tryActivateShellFallbackAsync("prefer_direct_shell");
                return;
            }
            log("ﾄ紳ng k蘯ｿt n盻訴 d盻議h v盻･ Shizuku (UserService)...");
            mainHandler.removeCallbacks(bindTimeoutRunnable);
            mainHandler.postDelayed(bindTimeoutRunnable, USER_SERVICE_TIMEOUT_MS);
            Shizuku.bindUserService(userServiceArgs, serviceConnection);
        } catch (Throwable t) {
            mainHandler.removeCallbacks(bindTimeoutRunnable);
            tryActivateShellFallbackAsync("bindUserService l盻擁: " + t.getMessage());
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
            log("UserService khﾃｴng ph蘯｣n h盻妬 sau 3s 窶・t盻ｱ ﾄ黛ｻ冢g chuy盻ハ sang Shizuku Shell tr盻ｱc ti蘯ｿp...");
            try {
                Shizuku.unbindUserService(userServiceArgs, serviceConnection, true);
            } catch (Throwable ignored) {
            }
            tryActivateShellFallbackAsync("UserService timeout 3s");
        } catch (Throwable t) {
            tryActivateShellFallbackAsync("Timeout handler l盻擁: " + t.getMessage());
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
                log("ﾄ静｣ k蘯ｿt n盻訴 Shizuku Shell tr盻ｱc ti蘯ｿp (UID " + uid + ").");
                emitState();
                probeGameAsync();
            } catch (Throwable t) {
                serviceBindingInFlight = false;
                shellBackendReady = false;
                String msg = t.getMessage() != null ? t.getMessage().trim() : "";
                lastConnectError = msg.isEmpty() ? reason : msg;
                log("[L盻擁] Khﾃｴng k蘯ｿt n盻訴 ﾄ柁ｰ盻｣c UserService & Shell: " + lastConnectError);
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

    private void withVersionGate(final Runnable onProceed, final boolean offerDynamic) {
        if (busy) return;
        if (!isBackendReady()) {
            toast("Shizuku chﾆｰa s蘯ｵn sﾃng.");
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
                    if ("newer".equals(state)) {
                        if (offerDynamic) {
                            showDialog(new DialogModel(
                                    "dynamic_offer",
                                    "Game m盻嬖 hﾆ｡n b蘯｣n tﾄｩnh (#" + det + ")",
                                    "Resource game trﾃｪn mﾃ｡y: #" + det + "\nGﾃｳi Vi盻㏄ hﾃｳa tﾄｩnh: #" + sup
                                            + "\n\nB蘯｡n cﾃｳ th盻・dﾃｹng ch蘯ｿ ﾄ黛ｻ・Vi盻㏄ hﾃｳa ﾄ雪ｻ冢g ﾄ黛ｻ・t盻ｱ tﾃｬm b蘯｣ng ch盻ｯ theo n盻冓 dung & patch tr盻ｱc ti蘯ｿp b蘯｣n m盻嬖 nﾃy (b蘯｣o toﾃn CRC32 & h盻・tr盻｣ khﾃｴi ph盻･c g盻祖).",
                                    "Cﾃi Vi盻㏄ hﾃｳa ﾄ雪ｻ冢g (#" + det + ")",
                                    "Cﾃi ki盻ブ cﾅｩ",
                                    "ﾄ静ｳng",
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
                                "Game m盻嬖 hﾆ｡n b蘯｣n Vi盻㏄ hﾃｳa",
                                "Resource game trﾃｪn mﾃ｡y: " + det + "\nGﾃｳi Vi盻㏄ hﾃｳa h盻・tr盻｣: " + sup
                                        + "\n\nN蘯ｿu v蘯ｫn cﾃi b蘯｣n cﾅｩ: chu盻擁 m盻嬖 trong game v蘯ｫn lﾃ ti蘯ｿng Nh蘯ｭt, vﾃ file nﾃo cﾃｳ CRC khﾃｴng kh盻孅 manifest s蘯ｽ ﾄ柁ｰ盻｣c B盻・QUA (gi盻ｯ nguyﾃｪn b蘯｣n g盻祖).",
                                "ﾄ雪ｻ｣i b蘯｣n m盻嬖",
                                null,
                                "V蘯ｫn cﾃi b蘯｣n cﾅｩ",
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
                        title = "C蘯ｧn c蘯ｭp nh蘯ｭt game trﾆｰ盻嫩";
                        msg = "Game ﾄ疎ng 盻・resource " + det + ", gﾃｳi Vi盻㏄ hﾃｳa h盻・tr盻｣ " + sup
                                + ".\n\nHﾃ｣y c蘯ｭp nh蘯ｭt game trong CH Play/TapTap vﾃ t蘯｣i xong d盻ｯ li盻㎡ r盻妬 quay l蘯｡i.";
                    } else if ("updating".equals(state)) {
                        title = "Game dang cap nhat do";
                        msg = "Phﾃ｡t hi盻㌻ file t蘯｡m ﾄ疎ng t蘯｣i d盻・trong thﾆｰ m盻･c game (resource: "
                                + (det.isEmpty() ? "?" : det) + "). Hﾃ｣y vﾃo game t蘯｣i xong d盻ｯ li盻㎡ r盻妬 th盻ｭ l蘯｡i.";
                    } else {
                        title = "Khﾃｴng ﾄ黛ｻ皇 ﾄ柁ｰ盻｣c manifest game";
                        msg = "Khﾃｴng xﾃ｡c ﾄ黛ｻ杵h ﾄ柁ｰ盻｣c resource version ﾄ妥｡ng tin t盻ｫ ManifestFiles/.hash. "
                                + "Hﾃ｣y m盻・game, Verify/Repair tﾃi nguyﾃｪn r盻妬 th盻ｭ l蘯｡i.";
                    }
                    showDialog(new DialogModel("info", title, msg, "ﾄ静｣ hi盻ブ", "Nh蘯ｯn bﾃ｡o l盻擁", null, null, this::openSupportWithLog));
                });
            } catch (Throwable t) {
                log("[C蘯｣nh bﾃ｡o] Khﾃｴng ki盻ノ tra ﾄ柁ｰ盻｣c version game: " + t.getMessage());
                showDialog(new DialogModel(
                        "info",
                        "Chﾆｰa ki盻ノ tra ﾄ柁ｰ盻｣c version game",
                        "L盻擁: " + t.getMessage() + "\n\nKhﾃｴng ti蘯ｿn hﾃnh ghi file ﾄ黛ｻ・trﾃ｡nh l盻㌘h d盻ｯ li盻㎡.",
                        "ﾄ静｣ hi盻ブ", "Nh蘯ｯn bﾃ｡o l盻擁", null, null, this::openSupportWithLog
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
                        : new JSONObject("{\"supported\":false,\"reason\":\"ROM khﾃｴng b蘯ｭt GameManagerService\"}");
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
                log("[L盻擁] Ki盻ノ tra thﾆｰ m盻･c game: " + t.getMessage());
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
                log("ﾄ紳ng ki盻ノ tra b蘯｣n m盻嬖 trﾃｪn GitHub...");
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
                log("[L盻擁] Check GitHub: " + t.getMessage());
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
                        "Cﾃｳ b蘯｣n App Vi盻㏄ Hﾃｳa m盻嬖 (" + remoteApkVer + ")",
                        "Phiﾃｪn b蘯｣n app hi盻㌻ t蘯｡i: " + getAppVersionName() + "\nPhiﾃｪn b蘯｣n m盻嬖 trﾃｪn GitHub: " + remoteApkVer + "\n\n" + notes,
                        "T蘯｣i & Cﾃi ﾄ黛ｺｷt",
                        null,
                        "ﾄ雪ｻ・sau",
                        () -> startSelfApkUpdate(apk),
                        null
                ));
            } else if (lastProbe != null && isRemotePatchNewer(remoteInfo)) {
                autoUpdateDialogShown = true;
                showDialog(new DialogModel(
                        "patch_update",
                        "Cﾃｳ b蘯｣n d盻議h Vi盻㏄ Hﾃｳa m盻嬖 (" + remotePatchVer + ")",
                        "B蘯｣n ﾄ疎ng cﾃi trﾃｪn mﾃ｡y: " + localPatchVer + "\nB蘯｣n m盻嬖 trﾃｪn GitHub: " + remotePatchVer + "\n\n" + notes,
                        "C蘯ｭp nh蘯ｭt ngay",
                        null,
                        "ﾄ雪ｻ・sau",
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
                    log("ﾄ紳ng t蘯｣i APK m盻嬖: " + url);
                    downloadFile(url, apkFile, apkObj.optLong("size", 0), "ﾄ紳ng t蘯｣i APK m盻嬖");
                    if (!expectedSha.isEmpty()) {
                        String got = sha256File(apkFile);
                        if (!got.equals(expectedSha)) {
                            apkFile.delete();
                            throw new RuntimeException("SHA-256 APK t蘯｣i v盻・khﾃｴng kh盻孅.");
                        }
                    }
                } else {
                    log("Dﾃｹng l蘯｡i APK m盻嬖 ﾄ妥｣ t蘯｣i (SHA-256 kh盻孅).");
                }

                PackageInfo archiveInfo = appContext.getPackageManager().getPackageArchiveInfo(apkFile.getAbsolutePath(), 0);
                if (archiveInfo == null || !appContext.getPackageName().equals(archiveInfo.packageName)) {
                    apkFile.delete();
                    throw new RuntimeException("File APK t蘯｣i v盻・khﾃｴng h盻｣p l盻・ho蘯ｷc sai package.");
                }
                long archiveCode = PackageInfoCompat.getLongVersionCode(archiveInfo);
                if (archiveCode <= getAppVersionCode()) {
                    apkFile.delete();
                    log("B蘯｣n ﾄ疎ng cﾃi (" + getAppVersionName() + ") ﾄ妥｣ lﾃ m盻嬖 nh蘯･t.");
                    setBusy(false);
                    setProgressUi(false, 0, "");
                    toast("B蘯｡n ﾄ疎ng 盻・b蘯｣n APK m盻嬖 nh蘯･t.");
                    return;
                }

                log("T蘯｣i APK hoﾃn t蘯･t (code " + archiveCode + "), ﾄ疎ng m盻・trﾃｬnh cﾃi ﾄ黛ｺｷt...");
                setBusy(false);
                setProgressUi(false, 0, "");
                mainHandler.post(() -> launchApkInstaller(apkFile));
            } catch (Throwable t) {
                log("[L盻擁] T蘯｣i APK m盻嬖: " + t.getMessage());
                setBusy(false);
                setProgressUi(false, 0, "");
                toast("L盻擁 t蘯｣i APK: " + t.getMessage());
            }
        });
    }

    private void launchApkInstaller(File apkFile) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !appContext.getPackageManager().canRequestPackageInstalls()) {
                pendingInstallApk = apkFile;
                toast("Hﾃ｣y b蘯ｭt 'Cho phﾃｩp t盻ｫ ngu盻渡 nﾃy' r盻妬 quay l蘯｡i ﾄ黛ｻ・t盻ｱ m盻・cﾃi ﾄ黛ｺｷt.");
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
            log("Khﾃｴng m盻・ﾄ柁ｰ盻｣c b盻・cﾃi tr盻ｱc ti蘯ｿp (" + t.getMessage() + "), m盻・trﾃｬnh duy盻㏄...");
            openUrl(RELEASES_PAGE_URL);
        }
    }

    // -------------------------------------------------------------------------
    // FPS & Thermal Unlock + In-Game Graphics Unlock + Uncensored
    // -------------------------------------------------------------------------
    public void applySystemPerfSettings(int fpsIdx, boolean thermal) {
        if (busy || !isPackageInstalled(GAME_PKG)) return;
        if (!Shizuku.pingBinder() || Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            toast("Shizuku chﾆｰa s蘯ｵn sﾃng.");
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
                    log("[OK] ﾄ静｣ ﾃ｡p d盻･ng [" + detail + "]. M盻・l蘯｡i game ﾄ黛ｻ・cﾃｳ hi盻㎡ l盻ｱc.");
                    toast("ﾃ｝ d盻･ng thﾃnh cﾃｴng. Hﾃ｣y m盻・l蘯｡i game.");
                } else {
                    String msg = res.replaceFirst("^ERR:", "");
                    log("[C蘯｣nh bﾃ｡o] " + msg);
                    toast(msg);
                }
                emitState();
            } catch (Throwable t) {
                log("[L盻擁] ﾃ｝ d盻･ng FPS/Nhi盻㏄ ﾄ黛ｻ・ " + t.getMessage());
                setBusy(false);
                toast("L盻擁: " + t.getMessage());
            }
        });
    }

    public void resetSystemPerfSettings() {
        if (busy || !isPackageInstalled(GAME_PKG)) return;
        if (!Shizuku.pingBinder() || Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            toast("Shizuku chﾆｰa s蘯ｵn sﾃng.");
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
                log("ﾄ静｣ ﾄ柁ｰa FPS & Nhi盻㏄ ﾄ黛ｻ・v盻・m蘯ｷc ﾄ黛ｻ杵h h盻・th盻創g (" + res.substring(3).trim() + ").");
                toast("ﾄ静｣ khﾃｴi ph盻･c m蘯ｷc ﾄ黛ｻ杵h h盻・th盻創g.");
            } else {
                log("[C蘯｣nh bﾃ｡o] " + res);
                toast(res);
            }
            emitState();
        });
    }

    public void toggleInGamePerfMod() {
        withVersionGate(this::toggleInGamePerfModInternal, false);
    }

    private void toggleInGamePerfModInternal() {
        if (busy || !isBackendReady()) return;
        if (currentPlanJson == null || currentPlanJson.isEmpty()) {
            toast("Chﾆｰa cﾃｳ manifest android-deployment-vi.json.");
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
                    throw new RuntimeException("Khﾃｴng tﾃｬm th蘯･y entry b蘯｣ng ﾄ黛ｻ・h盻溝 (perf_target_sha256) trong manifest.");
                }

                String srcSha = baseItem.getString("source_sha256").toLowerCase(Locale.ROOT);
                String viSha = baseItem.getString("target_sha256").toLowerCase(Locale.ROOT);
                String remotePerfSha = perfRem != null ? perfRem.optString("perf_target_sha256", "").toLowerCase(Locale.ROOT) : "";
                String localPerfSha = baseItem.optString("perf_target_sha256", "").toLowerCase(Locale.ROOT);
                String perfSha = (turnOn && !remotePerfSha.isEmpty())
                        ? remotePerfSha
                        : (!localPerfSha.isEmpty() ? localPerfSha : remotePerfSha);
                if (perfSha.isEmpty()) {
                    throw new RuntimeException("Thi蘯ｿu perf_target_sha256 窶・hﾃ｣y ki盻ノ tra c蘯ｭp nh蘯ｭt trﾆｰ盻嫩.");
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
                        throw new RuntimeException("Chﾆｰa cﾃｳ thﾃｴng tin gﾃｳi Mod ﾄ雪ｻ・H盻溝 t盻ｫ GitHub. Hﾃ｣y ki盻ノ tra c蘯ｭp nh蘯ｭt trﾆｰ盻嫩.");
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
                        throw new RuntimeException("Chﾆｰa cﾃｳ file gﾃｳi Vi盻㏄ hﾃｳa chu蘯ｩn vﾃ khﾃｴng k蘯ｿt n盻訴 ﾄ柁ｰ盻｣c GitHub.");
                    }
                }

                if (!dlUrl.isEmpty()) {
                    boolean cachedOk = zipFile.isFile() && !zipSha.isEmpty() && sha256File(zipFile).equals(zipSha);
                    if (cachedOk) {
                        log("Dﾃｹng l蘯｡i file ZIP ﾄ妥｣ lﾆｰu c盻･c b盻・(SHA-256 kh盻孅).");
                    } else {
                        log(turnOn ? "ﾄ紳ng t蘯｣i gﾃｳi M盻・Khﾃｳa ﾄ雪ｻ・H盻溝 In-Game..." : "ﾄ紳ng t蘯｣i l蘯｡i b蘯｣ng ﾄ雪ｻ・H盻溝 chu蘯ｩn...");
                        downloadFile(dlUrl, zipFile, dlSize, turnOn ? "T蘯｣i Mod In-Game" : "T蘯｣i gﾃｳi chu蘯ｩn");
                        if (!zipSha.isEmpty()) {
                            String got = sha256File(zipFile);
                            if (!got.equals(zipSha)) {
                                zipFile.delete();
                                throw new RuntimeException("SHA-256 file ZIP khﾃｴng kh盻孅.");
                            }
                        }
                    }
                }

                deleteRecursive(staging);
                staging.mkdirs();
                File outFile = new File(staging, targetRel);
                setProgressUi(true, 65, "ﾄ紳ng gi蘯｣i nﾃｩn file c蘯･u hﾃｬnh ﾄ黛ｻ・h盻溝...");
                if (!extractEntryMatchingSha(zipFile, targetRel, fileSize, desiredSha, outFile)) {
                    throw new RuntimeException("Khﾃｴng tﾃｬm th蘯･y ho蘯ｷc sai SHA-256 file " + targetRel + " trong gﾃｳi ZIP.");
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

                log("ﾄ紳ng ﾄ妥ｳng game & c蘯ｭp nh蘯ｭt b蘯｣ng ﾄ黛ｻ・h盻溝 In-Game...");
                backendForceStopGame(GAME_PKG);
                setProgressUi(true, 90, "ﾄ紳ng ghi file & ki盻ノ tra SHA-256...");
                String result = backendInstallFromStaging(staging.getAbsolutePath(), getGameFilesDir(), singlePlan.toString());
                deleteRecursive(staging);

                if (result == null || !result.startsWith("OK:")) {
                    throw new RuntimeException(BaselineRecoveryHelper.formatBackendError(result));
                }
                if ("OK:0".equals(result.trim())) {
                    // Verify disk actually has desiredSha; otherwise fail loudly instead of silently faking success
                    JSONObject post = new JSONObject(backendProbeGameState(getGameFilesDir(), singlePlan.toString()));
                    if (post.optInt("vi_count", 0) == 0) {
                        throw new RuntimeException("Khﾃｴng ghi ﾄ柁ｰ盻｣c file Mod ﾄ雪ｻ・h盻溝 xu盻創g d盻ｯ li盻㎡ game (OK:0).");
                    }
                }
                log(turnOn
                        ? "[OK] ﾄ静｣ B蘯ｬT M盻・Khﾃｳa ﾄ雪ｻ・H盻溝 In-Game (" + result + "). Vﾃo game -> Cﾃi ﾄ黛ｺｷt -> ﾄ雪ｻ・h盻溝 -> t蘯ｯt SSAA/FSR n蘯ｿu khﾃｴng mu盻創 gi蘯｣m nﾃｩt."
                        : "[OK] ﾄ静｣ T蘯ｮT Mod In-Game (" + result + "), khﾃｴi ph盻･c b蘯｣ng ﾄ黛ｻ・h盻溝 Vi盻㏄ hﾃｳa chu蘯ｩn.");
                setBusy(false);
                setProgressUi(false, 100, "");
                probeGameAsync();
                refreshCacheSizeAsync();
                toast(turnOn ? "ﾄ静｣ b蘯ｭt M盻・Khﾃｳa ﾄ雪ｻ・H盻溝 In-Game" : "ﾄ静｣ t蘯ｯt M盻・Khﾃｳa ﾄ雪ｻ・H盻溝 In-Game");
            } catch (Throwable t) {
                deleteRecursive(staging);
                log("[L盻擁] Mod In-Game: " + t.getMessage());
                setBusy(false);
                setProgressUi(false, 0, "");
                toast("L盻擁: " + t.getMessage());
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

    public void toggleUncensoredMod() {
        if (busy || !isBackendReady()) return;
        JSONObject dd = lastDynamicDeblurProbe;
        boolean ddActive = dd != null && dd.optBoolean("active", false);
        if (ddActive) {
            runDynamicDeblurRestore();
            return;
        }
        boolean staticMatch = "match".equals(lastProbe != null ? lastProbe.optString("version_state", "") : "");
        String uncPlanJson = getUncensoredPlanJson();
        if (!staticMatch || uncPlanJson.isEmpty()) {
            String det = lastProbe != null ? lastProbe.optString("detected_version", "") : "";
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
                log("?ang ??ng game & t?t Uncensored ??ng (kh?i ph?c file g?c)...");
                backendForceStopGame(GAME_PKG);
                setProgressUi(true, 60, "?ang kh?i ph?c file g?c Uncensored (??ng)...");
                String res = ShizukuShellBackend.restoreDynamicDeblurBackup(getGameFilesDir());
                if (res == null || !res.startsWith("OK:")) {
                    throw new RuntimeException(res == null ? "Shizuku null" : res.replaceFirst("^ERR:", ""));
                }
                log("[OK] ?? T?T Uncensored ??ng (kh?i ph?c " + res.substring(3) + " file).");
                setBusy(false);
                setProgressUi(false, 100, "");
                probeGameAsync();
                toast("?? t?t Uncensored (kh?i ph?c nguy?n b?n)");
            } catch (Throwable t) {
                log("[L?i] T?t Uncensored ??ng: " + t.getMessage());
                setBusy(false);
                setProgressUi(false, 0, "");
                toast("L?i: " + t.getMessage());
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
                if (!staging.mkdirs() && !staging.isDirectory()) throw new RuntimeException("Kh?ng t?o ???c th? m?c t?m staging_deblur.");
                setProgressUi(true, 10, "?ang ??c manifest game ?? t?m pack Uncensored...");

                File mfLocal = new File(staging, "manifest.bytes");
                boolean gotMf = ShizukuShellBackend.copyPackageManifestToLocal(gf, "default_package", ver, mfLocal);
                if (!gotMf || !mfLocal.isFile()) {
                    throw new RuntimeException("Kh?ng ??c ???c manifest default_package t? game (h?y t?i ?? d? li?u trong game).");
                }
                List<String> rels = DynamicDeblurPatcher.findTargetAndroidPackRelativesFromManifest(mfLocal);
                if (rels.isEmpty()) throw new RuntimeException("Kh?ng t?m th?y pack Uncensored trong manifest.");

                List<String> existing = new ArrayList<String>();
                for (String rel : rels) {
                    String[] st = ShizukuShellBackend.probeGameFileStat(gf, rel);
                    if (parseLongSafe(st[0]) > 0) existing.add(rel);
                }
                if (existing.isEmpty()) throw new RuntimeException("Kh?ng t?m th?y file pack Uncensored tr?n m?y (h?y t?i ?? d? li?u game).");
                log("[Dynamic Uncensored] S? x? l? " + existing.size() + " pack (resource #" + ver + ")...");

                JSONObject state = new JSONObject();
                state.put("format", 1);
                state.put("mode", "dynamic_deblur");
                state.put("resource_version", ver);
                state.put("updated_utc", new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).format(new java.util.Date()));
                JSONArray stateFiles = new JSONArray();
                int patchedPacks = 0;
                int patchedSegments = 0;

                backendForceStopGame(GAME_PKG);

                for (int i = 0; i < existing.size(); i++) {
                    String rel = existing.get(i);
                    String relUnderRes = rel.startsWith(".res/") ? rel.substring(5) : rel;
                    setProgressUi(true, 20 + (int) ((i * 60L) / Math.max(1, existing.size())), "?ang patch " + (i + 1) + "/" + existing.size() + "...");
                    File localSrc = new File(staging, "src_" + i + ".r");
                    File localOut = new File(staging, "out_" + i + ".r");
                    ShizukuShellBackend.copyGameRelativeToLocal(gf, rel, localSrc);
                    String origSha = sha256File(localSrc);
                    byte[] srcBytes;
                    try (FileInputStream fis = new FileInputStream(localSrc)) { srcBytes = readAllBytes(fis); }
                    long origCrc = DynamicDeblurPatcher.computeCrc32(srcBytes, 0, srcBytes.length);

                    DynamicDeblurPatcher.PackPatchResult pr = DynamicDeblurPatcher.patchPackBytes(srcBytes, DynamicDeblurPatcher.ensureKeyLoadedForCaller());
                    if (pr.patchedSegments == 0) {
                        localSrc.delete();
                        continue;
                    }
                    if (pr.bytes.length != srcBytes.length || DynamicDeblurPatcher.computeCrc32(pr.bytes, 0, pr.bytes.length) != origCrc) {
                        throw new RuntimeException("Ki?m tra size/CRC32 sau patch th?t b?i: " + rel);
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
                    log("[Dynamic Uncensored] ?? patch " + relUnderRes + " (" + pr.patchedSegments + " segment).");
                    localSrc.delete();
                    localOut.delete();
                }

                if (patchedPacks == 0) throw new RuntimeException("Kh?ng c? pack n?o ???c patch (?? b?t ho?c kh?ng t?m th?y MonoBehaviour m?c ti?u).");

                state.put("files", stateFiles);
                state.put("patched_packs", patchedPacks);
                state.put("patched_segments", patchedSegments);
                ShizukuShellBackend.writeDynamicDeblurState(gf, state);
                if (ShizukuShellBackend.readDynamicDeblurState(gf) == null) {
                    throw new RuntimeException("Kh?ng ghi ???c tr?ng th?i dynamic deblur.");
                }

                log("[OK] B?t Uncensored ??ng ho?n t?t (" + patchedPacks + " pack, " + patchedSegments + " segment).");
                setBusy(false);
                setProgressUi(false, 100, "");
                probeGameAsync();
                refreshCacheSizeAsync();
                toast("?? b?t Uncensored (??ng)");
            } catch (Throwable t) {
                log("[L?i] Uncensored ??ng: " + t.getMessage());
                setBusy(false);
                setProgressUi(false, 0, "");
                toast("L?i: " + t.getMessage());
            } finally {
                deleteRecursive(staging);
            }
        });
    }

    private void toggleUncensoredModStaticInternal() {
        if (busy || !isBackendReady()) return;
        final String uncPlanJson = getUncensoredPlanJson();
        if (uncPlanJson.isEmpty()) {
            toast("Ch?a c? manifest Uncensored cho b?n n?y.");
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
                JSONArray files = uncPlan.getJSONArray("files");
                if (!turnOn) {
                    log("?ang ??ng game & t?t Uncensored (kh?i ph?c file g?c)...");
                    backendForceStopGame(GAME_PKG);
                    setProgressUi(true, 60, "?ang kh?i ph?c file g?c Uncensored...");
                    String res = backendRestoreFromBackup(getGameFilesDir(), uncPlan.toString());
                    if (res == null || !res.startsWith("OK:")) {
                        throw new RuntimeException(res == null ? "Shizuku null" : res.replaceFirst("^ERR:", ""));
                    }
                    log("[OK] ?? T?T Uncensored (kh?i ph?c " + res.substring(3) + " file g?c).");
                    setBusy(false);
                    setProgressUi(false, 100, "");
                    probeGameAsync();
                    toast("?? t?t Uncensored (kh?i ph?c nguy?n b?n)");
                    return;
                }

                JSONObject uncRem = getUncensoredRemoteObj();
                if (uncRem == null || uncRem.optString("url", "").isEmpty()) {
                    throw new RuntimeException("Chﾆｰa cﾃｳ thﾃｴng tin gﾃｳi Uncensored t盻ｫ GitHub. Hﾃ｣y ki盻ノ tra c蘯ｭp nh蘯ｭt trﾆｰ盻嫩.");
                }
                String dlUrl = uncRem.getString("url");
                String zipSha = uncRem.optString("sha256", "").toLowerCase(Locale.ROOT);
                long dlSize = uncRem.optLong("zip_size", 0);
                File zipFile = new File(appContext.getExternalFilesDir(null), "uncensored_patch_download.zip");

                boolean cachedOk = zipFile.isFile() && !zipSha.isEmpty() && sha256File(zipFile).equals(zipSha);
                if (cachedOk) {
                    log("Dﾃｹng l蘯｡i gﾃｳi Uncensored ﾄ妥｣ lﾆｰu c盻･c b盻・(SHA-256 kh盻孅).");
                } else {
                    log("ﾄ紳ng t蘯｣i gﾃｳi Uncensored (g盻｡ m盻・...");
                    downloadFile(dlUrl, zipFile, dlSize, "T蘯｣i Uncensored");
                    if (!zipSha.isEmpty()) {
                        String got = sha256File(zipFile);
                        if (!got.equals(zipSha)) {
                            zipFile.delete();
                            throw new RuntimeException("SHA-256 file ZIP Uncensored khﾃｴng kh盻孅.");
                        }
                    }
                }

                deleteRecursive(staging);
                staging.mkdirs();
                setProgressUi(true, 65, "ﾄ紳ng gi蘯｣i nﾃｩn " + files.length() + " file Uncensored...");
                for (int i = 0; i < files.length(); i++) {
                    JSONObject it = files.getJSONObject(i);
                    String rel = it.getString("relative_path").replace('\\', '/');
                    long sz = it.getLong("size");
                    String tgtSha = it.getString("target_sha256").toLowerCase(Locale.ROOT);
                    File outF = new File(staging, rel);
                    if (!extractEntryMatchingSha(zipFile, rel, sz, tgtSha, outF)) {
                        throw new RuntimeException("Thi蘯ｿu ho蘯ｷc sai SHA-256 file " + rel + " trong gﾃｳi ZIP.");
                    }
                }

                log("ﾄ紳ng ﾄ妥ｳng game & cﾃi " + files.length() + " file Uncensored...");
                backendForceStopGame(GAME_PKG);
                setProgressUi(true, 90, "ﾄ紳ng ghi file & ki盻ノ tra SHA-256...");
                String result = backendInstallFromStaging(staging.getAbsolutePath(), getGameFilesDir(), uncPlan.toString());
                deleteRecursive(staging);

                if (result == null || !result.startsWith("OK:")) {
                    throw new RuntimeException(BaselineRecoveryHelper.formatBackendError(result));
                }
                if ("OK:0".equals(result.trim())) {
                    JSONObject post = new JSONObject(backendProbeGameState(getGameFilesDir(), uncPlan.toString()));
                    if (post.optInt("vi_count", 0) == 0) {
                        throw new RuntimeException("Khﾃｴng ghi ﾄ柁ｰ盻｣c gﾃｳi Uncensored xu盻創g d盻ｯ li盻㎡ game (OK:0).");
                    }
                }
                log("[OK] ﾄ静｣ B蘯ｬT Uncensored (" + files.length() + " file).");
                setBusy(false);
                setProgressUi(false, 100, "");
                probeGameAsync();
                refreshCacheSizeAsync();
                toast("ﾄ静｣ b蘯ｭt Uncensored (g盻｡ m盻・");
            } catch (Throwable t) {
                deleteRecursive(staging);
                log("[L盻擁] Uncensored: " + t.getMessage());
                setBusy(false);
                setProgressUi(false, 0, "");
                toast("L盻擁: " + t.getMessage());
            }
        });
    }

    // -------------------------------------------------------------------------
    // Install / Restore Flows
    // -------------------------------------------------------------------------
    public void startOnlineInstall() {
        if (isAlreadyPatchedCurrent()) {
            toast("ﾄ静｣ cﾃi ﾄ黛ｺｷt Vi盻㏄ hﾃｳa b蘯｣n m盻嬖 nh蘯･t. B蘯･m Khﾃｴi ph盻･c g盻祖 n蘯ｿu mu盻創 g盻｡/cﾃi l蘯｡i.");
            return;
        }
        withVersionGate(this::startOnlineInstallInternal, true);
    }

    private void startOnlineInstallInternal() {
        if (busy) return;
        if (!isBackendReady()) {
            toast("Shizuku chﾆｰa s蘯ｵn sﾃng.");
            return;
        }
        if (remoteInfo == null || remoteInfo.optJSONObject("android") == null) {
            toast("Chﾆｰa l蘯･y ﾄ柁ｰ盻｣c thﾃｴng tin t盻ｫ GitHub. Th盻ｭ ki盻ノ tra c蘯ｭp nh蘯ｭt ho蘯ｷc ch盻肱 file .ZIP offline.");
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
                    log("Dﾃｹng l蘯｡i file ZIP ﾄ妥｣ t蘯｣i trﾆｰ盻嫩 (SHA-256 kh盻孅).");
                } else {
                    log("ﾄ紳ng t蘯｣i gﾃｳi Vi盻㏄ hﾃｳa Mobile (" + ver + ") t盻ｫ GitHub...");
                    downloadFile(url, zipFile, expectedSize, "ﾄ紳ng t蘯｣i gﾃｳi Vi盻㏄ hﾃｳa");
                    if (!expectedSha.isEmpty()) {
                        setProgressUi(true, 100, "ﾄ紳ng ki盻ノ tra SHA-256...");
                        String got = sha256File(zipFile);
                        if (!got.equals(expectedSha)) {
                            zipFile.delete();
                            throw new RuntimeException("SHA-256 file ZIP khﾃｴng kh盻孅.");
                        }
                    }
                }
                applyFromZipStream(new FileInputStream(zipFile), ver, expectedSha);
            } catch (Throwable t) {
                log("[L盻擁] Cﾃi ﾄ黛ｺｷt Online: " + t.getMessage());
                setBusy(false);
                setProgressUi(false, 0, "");
                toast("L盻擁: " + t.getMessage());
            }
        });
    }

    private void startDynamicInstall(final String liveVer) {
        if (busy) return;
        if (!isBackendReady()) {
            toast("Shizuku chﾆｰa s蘯ｵn sﾃng.");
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
                    throw new RuntimeException("Khﾃｴng th盻・t蘯｡o thﾆｰ m盻･c t蘯｡m staging_dynamic.");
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
                        log("Dﾃｹng l蘯｡i t盻ｫ ﾄ訴盻ハ vi-dict-jp.bin.gz ﾄ妥｣ lﾆｰu c盻･c b盻・");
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
                            log("ﾄ静｣ trﾃｭch xu蘯･t vi-dict-jp.bin.gz t盻ｫ gﾃｳi ZIP c盻･c b盻・");
                        }
                    }
                }
                if (!dictReady && !dictUrl.isEmpty()) {
                    log("ﾄ紳ng t蘯｣i t盻ｫ ﾄ訴盻ハ Vi盻㏄ hﾃｳa ﾄ雪ｻ冢g (vi-dict-jp.bin.gz)...");
                    File dictTmp = new File(appContext.getExternalFilesDir(null), "vi-dict-jp.bin.gz.tmp");
                    if (dictTmp.exists()) dictTmp.delete();
                    downloadFile(dictUrl, dictTmp, dictSize, "ﾄ紳ng t蘯｣i t盻ｫ ﾄ訴盻ハ Vi盻㏄ hﾃｳa");
                    if (!dictSha.isEmpty()) {
                        setProgressUi(true, 100, "ﾄ紳ng ki盻ノ tra SHA-256 t盻ｫ ﾄ訴盻ハ...");
                        String got = sha256File(dictTmp);
                        if (!got.equals(dictSha)) {
                            dictTmp.delete();
                            throw new RuntimeException("SHA-256 vi-dict-jp.bin.gz khﾃｴng kh盻孅.");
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
                    throw new RuntimeException("Chﾆｰa cﾃｳ t盻ｫ ﾄ訴盻ハ vi-dict-jp.bin.gz.");
                }

                setProgressUi(true, 15, "ﾄ紳ng ﾄ黛ｻ皇 manifest & quﾃｩt pack ngﾃｴn ng盻ｯ JP...");
                log("ﾄ紳ng quﾃｩt n盻冓 dung d盻ｯ li盻㎡ game (" + effectiveVer + ")...");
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

                setProgressUi(true, 28, "ﾄ紳ng ﾄ黛ｻ杵h v盻・b蘯｣ng ngﾃｴn ng盻ｯ JP...");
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
                    throw new RuntimeException("Khﾃｴng tﾃｬm th蘯･y pack VStringPool / B蘯｣ng ngﾃｴn ng盻ｯ JP.");
                }
                log("Tﾃｬm th蘯･y pool=" + poolRelUnderRes + " | table=" + tableRelUnderRes);

                setProgressUi(true, 38, "ﾄ紳ng ki盻ノ tra b蘯｣n g盻祖 s蘯｡ch ﾄ黛ｻ・sao lﾆｰu...");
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
                            throw new RuntimeException("Khﾃｴng tﾃｬm th蘯･y b蘯｣n sao lﾆｰu g盻祖 s蘯｡ch. Hﾃ｣y Verify/Repair trong game r盻妬 th盻ｭ l蘯｡i.");
                        }
                    }
                }
                if (livePoolFile.exists()) livePoolFile.delete();
                if (liveTableFile.exists()) liveTableFile.delete();

                setProgressUi(true, 48, "ﾄ紳ng n蘯｡p t盻ｫ ﾄ訴盻ハ vﾃo b盻・nh盻・..");
                java.util.Map<String, String> dict = DynamicRawPatcher.loadVid1Dict(dictFile);
                log("ﾄ静｣ n蘯｡p t盻ｫ ﾄ訴盻ハ Vi盻㏄ hﾃｳa: " + dict.size() + " m盻･c.");

                setProgressUi(true, 62, "ﾄ紳ng d盻議h tr盻ｱc ti蘯ｿp pack game (JP -> VI)...");
                File outPool = new File(staging, "patched_pool.r");
                File outTable = new File(staging, "patched_table.r");
                DynamicRawPatcher.PatchResult pr = DynamicRawPatcher.patchPoolAndTable(
                        cleanPool, cleanTable, outPool, outTable, dict, "jp");
                if (pr == null || !outPool.isFile() || !outTable.isFile()) {
                    throw new RuntimeException("Quﾃ｡ trﾃｬnh patch ﾄ黛ｻ冢g khﾃｴng t蘯｡o ﾄ柁ｰ盻｣c file ﾄ黛ｺｧu ra.");
                }
                String patchedPoolSha = (pr.poolSha256 != null && !pr.poolSha256.isEmpty())
                        ? pr.poolSha256.toLowerCase(Locale.ROOT)
                        : sha256File(outPool);
                String patchedTableSha = (pr.tableSha256 != null && !pr.tableSha256.isEmpty())
                        ? pr.tableSha256.toLowerCase(Locale.ROOT)
                        : sha256File(outTable);

                setProgressUi(true, 82, "ﾄ紳ng ghi file Vi盻㏄ hﾃｳa vﾃo d盻ｯ li盻㎡ game...");
                backendForceStopGame(GAME_PKG);

                ShizukuShellBackend.installDynamicFile(gf, effectiveVer, poolRelUnderRes, cleanPool, outPool, origPoolSha, outPool.length(), patchedPoolSha);
                String[] checkPool = ShizukuShellBackend.probeGameFileStat(gf, ".res/" + poolRelUnderRes);
                if (!patchedPoolSha.equalsIgnoreCase(checkPool[1])) {
                    throw new RuntimeException("Xﾃ｡c minh SHA-256 sau ghi th蘯･t b蘯｡i cho " + poolRelUnderRes);
                }

                ShizukuShellBackend.installDynamicFile(gf, effectiveVer, tableRelUnderRes, cleanTable, outTable, origTableSha, outTable.length(), patchedTableSha);
                String[] checkTable = ShizukuShellBackend.probeGameFileStat(gf, ".res/" + tableRelUnderRes);
                if (!patchedTableSha.equalsIgnoreCase(checkTable[1])) {
                    throw new RuntimeException("Xﾃ｡c minh SHA-256 sau ghi th蘯･t b蘯｡i cho " + tableRelUnderRes);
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
                    log("Gﾃｳi tﾄｩnh b盻・sung ﾄ柁ｰ盻｣c b盻・qua an toﾃn: " + stErr.getMessage());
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
                    throw new RuntimeException("Khﾃｴng th盻・ghi t盻㎝ tr蘯｡ng thﾃ｡i .vi-android-dynamic-state.json.");
                }

                String installedVerLabel = remoteInfo != null
                        ? remoteInfo.optString("version", getAppVersionName())
                        : getAppVersionName();
                appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                        .putString(KEY_INSTALLED_VER, installedVerLabel)
                        .remove(KEY_INSTALLED_ZIP_SHA)
                        .remove(KEY_INSTALLED_PAYLOAD_HASH)
                        .putBoolean(KEY_LEGACY_INSTALLED, false)
                        .apply();

                final int staticCount = staticArr.length();
                final int trRows = pr.translatedRows;
                final int totRows = pr.totalRows;
                log("[OK] Cﾃi Vi盻㏄ hﾃｳa ﾄ雪ｻ冢g hoﾃn t蘯･t (" + trRows + "/" + totRows + " chu盻擁, " + staticCount + " gﾃｳi tﾄｩnh).");

                setBusy(false);
                setProgressUi(false, 0, "");
                probeGameAsync();
                refreshCacheSizeAsync();
                showDialog(new DialogModel(
                        "success_launch",
                        "Vi盻㏄ hﾃｳa ﾄ雪ｻ冢g thﾃnh cﾃｴng",
                        "ﾄ静｣ d盻議h tr盻ｱc ti蘯ｿp " + trRows + "/" + totRows + " chu盻擁 trﾃｪn phiﾃｪn b蘯｣n " + effectiveVer
                                + (staticCount > 0 ? (" (kﾃｨm " + staticCount + " gﾃｳi tﾄｩnh kh盻孅 SHA).") : ".")
                                + "\n\nB蘯｡n cﾃｳ th盻・m盻・game ngay bﾃ｢y gi盻・",
                        "M盻・Game Ngay",
                        null,
                        "ﾄ静ｳng",
                        this::launchGame,
                        null
                ));
            } catch (Throwable t) {
                log("[L盻擁] Vi盻㏄ hﾃｳa ﾄ雪ｻ冢g: " + t.getMessage());
                setBusy(false);
                setProgressUi(false, 0, "");
                toast("L盻擁: " + t.getMessage());
            } finally {
                deleteRecursive(staging);
            }
        });
    }

    private void installOfflineZip(final Uri uri) {
        if (busy) return;
        if (!isBackendReady()) {
            toast("Shizuku chﾆｰa s蘯ｵn sﾃng.");
            return;
        }
        setBusy(true);
        workerExecutor.execute(() -> {
            try {
                log("ﾄ紳ng gi蘯｣i nﾃｩn file ZIP ﾄ妥｣ ch盻肱...");
                InputStream is = appContext.getContentResolver().openInputStream(uri);
                if (is == null) throw new RuntimeException("Khﾃｴng ﾄ黛ｻ皇 ﾄ柁ｰ盻｣c file ﾄ妥｣ ch盻肱.");
                applyFromZipStream(is, "offline", "");
            } catch (Throwable t) {
                log("[L盻擁] Cﾃi ﾄ黛ｺｷt Offline: " + t.getMessage());
                setBusy(false);
                setProgressUi(false, 0, "");
                toast("L盻擁: " + t.getMessage());
            }
        });
    }

    private void applyFromZipStream(InputStream rawIn, String labelVer, String expectedZipSha) throws Exception {
        File staging = new File(appContext.getExternalFilesDir(null), "staging");
        deleteRecursive(staging);
        staging.mkdirs();

        setProgressUi(true, 15, "ﾄ紳ng gi蘯｣i nﾃｩn vﾃo staging...");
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
                setProgressUi(true, Math.min(70, 15 + fileCount * 8), "ﾄ静｣ gi蘯｣i nﾃｩn " + fileCount + " file .r...");
            }
        }

        if (extractedManifest == null || extractedManifest.isEmpty()) {
            if (currentPlanJson.isEmpty()) throw new RuntimeException("Gﾃｳi ZIP thi蘯ｿu android-deployment-vi.json.");
            extractedManifest = currentPlanJson;
        } else {
            extractedManifest = mergePerfHashesIfMissing(extractedManifest, currentPlanJson);
            currentPlanJson = extractedManifest;
            appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                    .putString(KEY_CACHED_PLAN, extractedManifest)
                    .putLong(KEY_CACHED_PLAN_APK_VER, BuildConfig.VERSION_CODE)
                    .apply();
        }

        log("ﾄ紳ng ﾄ妥ｳng game n蘯ｿu cﾃｲn ch蘯｡y ng蘯ｧm...");
        backendForceStopGame(GAME_PKG);

        setProgressUi(true, 85, "ﾄ紳ng sao lﾆｰu b蘯｣n g盻祖 & chﾃｩp file Vi盻㏄ hﾃｳa...");
        String result = backendInstallFromStaging(staging.getAbsolutePath(), getGameFilesDir(), extractedManifest);

        if (result != null && result.startsWith("OK:")) {
            completeInstallFromStagingResult(staging, result, labelVer, expectedZipSha, extractedManifest);
            return;
        }

        String[] mm = BaselineRecoveryHelper.parseBaselineMismatchToken(result);
        if (mm != null) {
            log("[C蘯｣nh bﾃ｡o] " + BaselineRecoveryHelper.formatHumanBaselineMismatch(mm[0], mm[1], mm[2]));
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
                            "File game chﾆｰa kh盻孅 b蘯｣n g盻祖 (#" + planVer + ")",
                            "Phﾃ｡t hi盻㌻ " + missingFiles.size() + " file khﾃ｡c b蘯｣n g盻祖 JP vﾃ chﾆｰa cﾃｳ sao lﾆｰu s蘯｡ch trﾃｪn mﾃ｡y:\n"
                                    + names + "\n(mﾃ｡y=" + BaselineRecoveryHelper.shortSha(mm[1])
                                    + ", chu蘯ｩn=" + BaselineRecoveryHelper.shortSha(mm[2]) + ")\n\n"
                                    + "B蘯｡n cﾃｳ th盻・t蘯｣i l蘯｡i ﾄ妥ｺng " + missingFiles.size() + " file g盻祖 s蘯｡ch tr盻ｱc ti蘯ｿp t盻ｫ mﾃ｡y ch盻ｧ Yostar JP (~"
                                    + formatMb(totalBytes) + ", ki盻ノ tra SHA-256) r盻妬 t盻ｱ ﾄ黛ｻ冢g cﾃi ti蘯ｿp Vi盻㏄ hﾃｳa.",
                            "T蘯｣i g盻祖 & Cﾃi ti蘯ｿp",
                            null,
                            "ﾄ静ｳng",
                            () -> downloadCleanBaselineAndProceed(
                                    staging, finalManifest, missingFiles, labelVer, expectedZipSha, false),
                            null
                    ));
                    return;
                }
            } catch (Throwable probeErr) {
                log("[C蘯｣nh bﾃ｡o] Khﾃｴng ki盻ノ tra chi ti蘯ｿt file l盻㌘h g盻祖: " + probeErr.getMessage());
            }
            deleteRecursive(staging);
            throw new RuntimeException(BaselineRecoveryHelper.formatHumanBaselineMismatch(mm[0], mm[1], mm[2]));
        }

        deleteRecursive(staging);
        throw new RuntimeException(result == null ? "Khﾃｴng nh蘯ｭn ﾄ柁ｰ盻｣c ph蘯｣n h盻妬 t盻ｫ Shizuku" : result.replaceFirst("^ERR:", ""));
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
            log("[OK] Hoﾃn t蘯･t (ch蘯ｿ ﾄ黛ｻ・b蘯｣n cﾅｩ): ﾄ妥｣ ghi " + countText.replace(':', '/') + " file.");
        } else {
            log("[OK] Hoﾃn t蘯･t! ﾄ静｣ cﾃi ﾄ黛ｺｷt thﾃnh cﾃｴng " + countText + " file Vi盻㏄ hﾃｳa + xﾃ｡c minh SHA-256.");
        }

        setBusy(false);
        setProgressUi(false, 100, "");
        probeGameAsync();
        refreshCacheSizeAsync();
        String doneMsg = legacyDone
                ? ("ﾄ静｣ ghi " + countText.replace(':', '/') + " file. Cﾃ｡c file l盻㌘h CRC ﾄ妥｣ ﾄ柁ｰ盻｣c gi盻ｯ nguyﾃｪn b蘯｣n g盻祖; backup g盻祖 v蘯ｫn ﾄ黛ｺｧy ﾄ黛ｻｧ.")
                : "ﾄ静｣ sao lﾆｰu b蘯｣n g盻祖 an toﾃn vﾃ chﾃｩp xong toﾃn b盻・file Vi盻㏄ hﾃｳa (ﾄ妥｣ xﾃ｡c minh SHA-256).";
        showDialog(new DialogModel(
                "success_launch",
                "Cﾃi ﾄ黛ｺｷt Vi盻㏄ hﾃｳa thﾃnh cﾃｴng",
                doneMsg + "\n\nB蘯｡n cﾃｳ th盻・m盻・game ngay bﾃ｢y gi盻・",
                "M盻・Game Ngay",
                null,
                "ﾄ静ｳng",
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
            toast("Shizuku chﾆｰa s蘯ｵn sﾃng.");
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
                        log("ﾄ紳ng t蘯｣i file g盻祖 s蘯｡ch (" + (i + 1) + "/" + missingFiles.size() + "): "
                                + fileName + " (" + formatMb(expSize) + ")...");
                        downloadFile(url, cleanFile, expSize, "T蘯｣i g盻祖 s蘯｡ch " + fileName);
                        setProgressUi(true, 95, "ﾄ紳ng ki盻ノ tra SHA-256 file g盻祖 " + fileName + "...");
                        if (!BaselineRecoveryHelper.matchesSizeAndSha(cleanFile, expSize, srcSha)) {
                            cleanFile.delete();
                            throw new RuntimeException("File t蘯｣i t盻ｫ Yostar CDN khﾃｴng kh盻孅 SHA-256 chu蘯ｩn ("
                                    + fileName + "). Vui lﾃｲng Verify tﾃi nguyﾃｪn trong game.");
                        }
                    }
                }

                log("ﾄ紳ng ﾄ妥ｳng game n蘯ｿu cﾃｲn ch蘯｡y ng蘯ｧm...");
                backendForceStopGame(GAME_PKG);
                String gf = getGameFilesDir();

                if (restoreOnly) {
                    setProgressUi(true, 97, "ﾄ紳ng khﾃｴi ph盻･c file g盻祖 s蘯｡ch...");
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
                    log("[OK] ﾄ静｣ t蘯｣i & khﾃｴi ph盻･c b蘯｣n g盻祖 JP s蘯｡ch t盻ｫ Yostar CDN.");
                    setBusy(false);
                    setProgressUi(false, 0, "");
                    probeGameAsync();
                    refreshCacheSizeAsync();
                    toast("ﾄ静｣ khﾃｴi ph盻･c v盻・b蘯｣n g盻祖 JP");
                    return;
                }

                setProgressUi(true, 97, "ﾄ紳ng lﾆｰu backup s蘯｡ch & cﾃi ti蘯ｿp Vi盻㏄ hﾃｳa...");
                String res = backendInstallFromStaging(staging.getAbsolutePath(), gf, manifestJson);
                if (res == null || !res.startsWith("OK:")) {
                    throw new RuntimeException(BaselineRecoveryHelper.formatBackendError(res));
                }
                completeInstallFromStagingResult(staging, res, labelVer, expectedZipSha, manifestJson);
            } catch (Throwable t) {
                deleteRecursive(staging);
                log("[L盻擁] " + (restoreOnly ? "Khﾃｴi ph盻･c CDN: " : "S盻ｭa g盻祖 & Cﾃi ti蘯ｿp: ") + t.getMessage());
                setBusy(false);
                setProgressUi(false, 0, "");
                toast("L盻擁: " + t.getMessage());
                refreshCacheSizeAsync();
            }
        });
    }

    private void clearInstalledPrefs() {
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                .remove(KEY_INSTALLED_VER)
                .remove(KEY_INSTALLED_ZIP_SHA)
                .remove(KEY_INSTALLED_PAYLOAD_HASH)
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
            toast("Game ﾄ疎ng 盻・b蘯｣n g盻祖 JP, khﾃｴng cﾃｳ d盻ｯ li盻㎡ Vi盻㏄ hﾃｳa ﾄ黛ｻ・khﾃｴi ph盻･c.");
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
                        "Khﾃｴi ph盻･c b蘯｣n g盻祖 JP?",
                        "Thao tﾃ｡c nﾃy s蘯ｽ khﾃｴi ph盻･c cﾃ｡c file g盻祖 t盻ｫ b蘯｣n sao lﾆｰu Vi盻㏄ hﾃｳa ﾄ雪ｻ冢g ﾄ黛ｻ・g盻｡ Vi盻㏄ hﾃｳa hoﾃn toﾃn.",
                        "Khﾃｴi ph盻･c",
                        null,
                        "H盻ｧy",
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
                        "Thi蘯ｿu b蘯｣n sao lﾆｰu g盻祖 ﾄ雪ｻ冢g",
                        "B盻・sao lﾆｰu ﾄ雪ｻ冢g trﾃｪn mﾃ｡y b盻・thi蘯ｿu ho蘯ｷc h盻熟g.\n\nB蘯｡n cﾃｳ th盻・t蘯｣i l蘯｡i " + cdnItems.size()
                                + " file g盻祖 s蘯｡ch t盻ｫ mﾃ｡y ch盻ｧ Yostar JP (~" + formatMb(sumManifestSizes(cdnItems))
                                + ", ki盻ノ tra SHA-256) ﾄ黛ｻ・khﾃｴi ph盻･c v盻・nguyﾃｪn b蘯｣n JP.",
                        "T蘯｣i g盻祖 CDN & Khﾃｴi ph盻･c",
                        null,
                        "H盻ｧy",
                        () -> downloadCleanBaselineAndProceed(restoreStaging, currentPlanJson, cdnItems, "", "", true),
                        null
                ));
                return;
            }
            showDialog(new DialogModel(
                    "info",
                    "Thi蘯ｿu b蘯｣n sao lﾆｰu g盻祖 ﾄ雪ｻ冢g",
                    "Phﾃ｡t hi盻㌻ ﾄ疎ng cﾃi Vi盻㏄ hﾃｳa ﾄ雪ｻ冢g nhﾆｰng b盻・sao lﾆｰu g盻祖 b盻・thi蘯ｿu ho蘯ｷc h盻熟g.\n\nVui lﾃｲng dﾃｹng tﾃｭnh nﾄハg Verify / Repair trong game ﾄ黛ｻ・t蘯｣i l蘯｡i file g盻祖.",
                    "ﾄ静｣ hi盻ブ", "Nh蘯ｯn bﾃ｡o l盻擁", null, null, this::openSupportWithLog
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
                        "Thi蘯ｿu b蘯｣n sao lﾆｰu g盻祖 (" + cdnItems.size() + " file)",
                        "Cﾃｳ " + cdnItems.size() + " file ﾄ妥｣ ch盻穎h s盻ｭa nhﾆｰng chﾆｰa cﾃｳ b蘯｣n sao lﾆｰu g盻祖 trﾃｪn mﾃ｡y.\n\n"
                                + "B蘯｡n cﾃｳ th盻・t蘯｣i l蘯｡i ﾄ妥ｺng " + cdnItems.size() + " file g盻祖 s蘯｡ch t盻ｫ Yostar JP CDN (~"
                                + formatMb(sumManifestSizes(cdnItems)) + ", ki盻ノ tra SHA-256) ﾄ黛ｻ・khﾃｴi ph盻･c nguyﾃｪn b蘯｣n JP.",
                        "T蘯｣i g盻祖 CDN & Khﾃｴi ph盻･c",
                        bak > 0 ? ("Khﾃｴi ph盻･c ph蘯ｧn cﾃｳ backup (" + bak + ")") : null,
                        "ﾄ静ｳng",
                        () -> downloadCleanBaselineAndProceed(restoreStaging, currentPlanJson, cdnItems, "", "", true),
                        bak > 0 ? this::runRestore : null
                ));
                return;
            }
            showDialog(new DialogModel(
                    "info",
                    "Chﾆｰa cﾃｳ ﾄ黛ｻｧ b蘯｣n sao lﾆｰu g盻祖 (" + Math.max(0, bak) + "/" + total + ")",
                    "Khﾃｴng tﾃｬm th蘯･y ﾄ黛ｻｧ b蘯｣n sao lﾆｰu g盻祖 trﾃｪn mﾃ｡y.\n\nHﾃ｣y m盻・game vﾃ dﾃｹng tﾃｭnh nﾄハg Verify / Repair tﾃi nguyﾃｪn ﾄ黛ｻ・t蘯｣i l蘯｡i file g盻祖.",
                    "ﾄ静｣ hi盻ブ", "Nh蘯ｯn bﾃ｡o l盻擁", null, null, this::openSupportWithLog
            ));
            return;
        }

        String restoreDesc = legacyInstalled
                ? ("Ch蘯ｿ ﾄ黛ｻ・b蘯｣n cﾅｩ: khﾃｴi ph盻･c cﾃ｡c file cﾃｳ backup h盻｣p l盻・(" + Math.max(0, bak) + "/" + total + ").")
                : (mismatch > 0
                ? "Phﾃ｡t hi盻㌻ " + mismatch + " file l盻㌘h chu蘯ｩn nhﾆｰng ﾄ妥｣ cﾃｳ sao lﾆｰu g盻祖 s蘯｡ch. Thao tﾃ｡c nﾃy s蘯ｽ khﾃｴi ph盻･c l蘯｡i nguyﾃｪn b蘯｣n ti蘯ｿng Nh蘯ｭt."
                : "Thao tﾃ｡c nﾃy s蘯ｽ tr蘯｣ l蘯｡i cﾃ｡c file g盻祖 ban ﾄ黛ｺｧu t盻ｫ b蘯｣n sao lﾆｰu ﾄ黛ｻ・g盻｡ Vi盻㏄ hﾃｳa.");
        showDialog(new DialogModel(
                "restore_confirm",
                "Khﾃｴi ph盻･c b蘯｣n g盻祖 JP?",
                restoreDesc,
                "Khﾃｴi ph盻･c",
                null,
                "H盻ｧy",
                this::runRestore,
                null
        ));
    }

    private void runRestore() {
        boolean dynProbed = lastDynamicProbe != null && lastDynamicProbe.optBoolean("active", false);
        boolean dynDeblurProbed = lastDynamicDeblurProbe != null && (lastDynamicDeblurProbe.optBoolean("active", false) || lastDynamicDeblurProbe.optBoolean("partial", false));
        if (!dynProbed && !dynDeblurProbed && currentPlanJson.isEmpty()) {
            toast("Ch?a c? manifest android-deployment-vi.json ?? kh?i ph?c.");
            return;
        }
        setBusy(true);
        workerExecutor.execute(() -> {
            try {
                backendForceStopGame(GAME_PKG);
                setProgressUi(true, 50, "?ang kh?i ph?c b?n g?c...");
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
                    throw new RuntimeException(lastErr != null ? lastErr : "Kh?ng c? file sao l?u h?p l? ?? kh?i ph?c.");
                }
                clearInstalledPrefs();
                log("[OK] ﾄ静｣ khﾃｴi ph盻･c b蘯｣n g盻祖 JP (" + totalRestored + " file) vﾃ xﾃ｡c minh SHA-256 thﾃnh cﾃｴng.");
                setBusy(false);
                setProgressUi(false, 0, "");
                probeGameAsync();
                toast("ﾄ静｣ khﾃｴi ph盻･c v盻・b蘯｣n g盻祖 JP");
            } catch (Throwable t) {
                log("[L盻擁] Khﾃｴi ph盻･c: " + t.getMessage());
                setBusy(false);
                setProgressUi(false, 0, "");
                toast("L盻擁: " + t.getMessage());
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
        File parent = dest.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        File tmp = new File(parent, dest.getName() + ".dl");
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
                    if (now - lastUi > 160) {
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
            if (!tmp.renameTo(dest)) throw new RuntimeException("Khﾃｴng lﾆｰu ﾄ柁ｰ盻｣c file t蘯｣i v盻・");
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
