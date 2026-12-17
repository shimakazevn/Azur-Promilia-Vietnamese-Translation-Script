package vn.shimakaze.azurpromiliavi;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * HTTP client supporting multi-mirror fallback, HTTP Range resume (.dl), and MB/s speed reporting.
 */
final class DownloadClient {

    interface ProgressListener {
        void onProgress(int pct, String message);
    }

    interface LogListener {
        void onLog(String message);
    }

    private DownloadClient() {
    }

    static List<String> collectUrls(String primaryUrl, JSONObject metaObj) {
        Set<String> seen = new LinkedHashSet<>();
        if (primaryUrl != null && !primaryUrl.trim().isEmpty()) {
            seen.add(primaryUrl.trim());
        }
        if (metaObj != null) {
            JSONArray arr = metaObj.optJSONArray("mirror_urls");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    String m = arr.optString(i, "").trim();
                    if (!m.isEmpty()) seen.add(m);
                }
            }
        }
        return new ArrayList<>(seen);
    }

    static String httpGetString(String urlStr, String userAgent) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setUseCaches(false);
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(15000);
        conn.setRequestProperty("Cache-Control", "no-cache");
        conn.setRequestProperty("Pragma", "no-cache");
        conn.setRequestProperty("User-Agent", userAgent);
        try {
            int code = conn.getResponseCode();
            if (code >= 400) throw new RuntimeException("HTTP " + code);
            try (InputStream is = conn.getInputStream()) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[16384];
                int n;
                while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
                return new String(bos.toByteArray(), StandardCharsets.UTF_8);
            }
        } finally {
            conn.disconnect();
        }
    }

    static void downloadFileWithMirrors(
            List<String> urls,
            File dest,
            long fallbackTotal,
            String label,
            String userAgent,
            ProgressListener progressListener,
            LogListener logListener) throws Exception {
        if (urls == null || urls.isEmpty()) {
            throw new IllegalArgumentException("Danh sách URL tải về trống.");
        }
        Throwable lastErr = null;
        for (int i = 0; i < urls.size(); i++) {
            String urlStr = urls.get(i);
            if (urlStr == null || urlStr.trim().isEmpty()) continue;
            if (i > 0 && logListener != null) {
                logListener.onLog("Đang chuyển sang mirror dự phòng #" + (i + 1) + ": " + urlStr);
            }
            try {
                downloadFile(urlStr.trim(), dest, fallbackTotal, label, userAgent, progressListener);
                return;
            } catch (Throwable t) {
                lastErr = t;
                if (logListener != null) {
                    logListener.onLog("[Tải] Lỗi từ nguồn #" + (i + 1) + ": " + t.getMessage());
                }
            }
        }
        if (lastErr instanceof Exception) throw (Exception) lastErr;
        throw new RuntimeException(lastErr != null ? lastErr.getMessage() : "Không tải được từ bất kỳ mirror nào.");
    }

    static void downloadFile(
            String urlStr,
            File dest,
            long fallbackTotal,
            String label,
            String userAgent,
            ProgressListener progressListener) throws Exception {
        File parent = dest.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        File tmp = new File(parent, dest.getName() + ".dl");
        for (int attempt = 0; attempt < 2; attempt++) {
            long existing = tmp.isFile() ? tmp.length() : 0L;
            HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setInstanceFollowRedirects(true);
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(30000);
            conn.setRequestProperty("User-Agent", userAgent);
            if (existing > 0) {
                conn.setRequestProperty("Range", "bytes=" + existing + "-");
            }
            try {
                int code = conn.getResponseCode();
                if (code == 416 && attempt == 0 && existing > 0) {
                    tmp.delete();
                    continue;
                }
                if (code >= 400) throw new RuntimeException("HTTP " + code);
                boolean append = (existing > 0 && code == 206);
                long cl = conn.getContentLengthLong();
                long total = (append && cl > 0) ? (existing + cl) : (cl > 0 ? cl : fallbackTotal);
                long startBytes = append ? existing : 0L;
                long readSum = startBytes;
                long tStart = System.currentTimeMillis();
                long lastUi = 0;
                byte[] buf = new byte[262144];
                try (InputStream is = new BufferedInputStream(conn.getInputStream());
                     FileOutputStream fos = new FileOutputStream(tmp, append)) {
                    int n;
                    while ((n = is.read(buf)) > 0) {
                        fos.write(buf, 0, n);
                        readSum += n;
                        long now = System.currentTimeMillis();
                        if (progressListener != null && now - lastUi > 160) {
                            lastUi = now;
                            int pct = total > 0 ? (int) Math.min(99, (readSum * 100L) / total) : 0;
                            double secs = Math.max(0.2, (now - tStart) / 1000.0);
                            double mbps = Math.max(0.0, (readSum - startBytes) / (1048576.0 * secs));
                            String msg = String.format(Locale.ROOT, "%s: %.1f / %.1f MB (%.1f MB/s · %d%%)",
                                    label, readSum / 1048576.0,
                                    total > 0 ? total / 1048576.0 : 0.0, mbps, pct);
                            progressListener.onProgress(pct, msg);
                        }
                    }
                }
                if (dest.exists()) dest.delete();
                if (!tmp.renameTo(dest)) throw new RuntimeException("Không lưu được file tải về.");
                return;
            } finally {
                conn.disconnect();
            }
        }
    }
}
