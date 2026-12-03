package vn.shimakaze.azurpromiliavi;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Shared helpers for backup lookup, baseline mismatch reporting, and verified
 * Yostar JP CDN clean-file recovery across ViPatchService, ShizukuShellBackend,
 * and PatchEngine.
 */
final class BaselineRecoveryHelper {

    static final String YOSTAR_CDN_ANDROID_BASE =
            "https://pjs-static.azurpromilia.jp/project-3/jp/android/";
    static final String BASELINE_MISMATCH_PREFIX = "ERR:BASELINE_MISMATCH|";

    private BaselineRecoveryHelper() {}

    static String buildCdnFileUrl(String relativePath) {
        String norm = relativePath == null ? "" : relativePath.replace('\\', '/').trim();
        int slash = norm.lastIndexOf('/');
        String fileName = slash >= 0 ? norm.substring(slash + 1) : norm;
        return YOSTAR_CDN_ANDROID_BASE + fileName;
    }

    static String safeLower(String s) {
        return s == null ? "" : s.trim().toLowerCase(Locale.ROOT);
    }

    static String shortSha(String sha) {
        String s = safeLower(sha);
        if (s.isEmpty()) return "?";
        return s.length() > 10 ? s.substring(0, 10) : s;
    }

    static String formatBaselineMismatchToken(String rel, String curSha, String srcSha) {
        return BASELINE_MISMATCH_PREFIX + rel + "|" + safeLower(curSha) + "|" + safeLower(srcSha);
    }

    /**
     * Parses {@link #BASELINE_MISMATCH_PREFIX} tokens; returns [rel, curSha, srcSha]
     * or null when the error is not a baseline mismatch token.
     */
    static String[] parseBaselineMismatchToken(String err) {
        if (err == null || !err.startsWith(BASELINE_MISMATCH_PREFIX)) return null;
        String rest = err.substring(BASELINE_MISMATCH_PREFIX.length());
        String[] parts = rest.split("\\|", -1);
        if (parts.length < 3) return null;
        return new String[]{parts[0], parts[1], parts[2]};
    }

    static String formatHumanBaselineMismatch(String rel, String curSha, String srcSha) {
        String curShort = shortSha(curSha);
        String srcShort = shortSha(srcSha);
        if (!curShort.equals("?") && !srcShort.equals("?")) {
            return "File gốc trên máy không khớp baseline (" + rel
                    + ", máy=" + curShort + ", chuẩn=" + srcShort
                    + "), chưa có bản sao lưu sạch trên máy.";
        }
        return "File gốc trên máy không khớp baseline (" + rel + "), hãy Verify tài nguyên trong game trước.";
    }

    static String formatBackendError(String res) {
        if (res == null) return "Không nhận được phản hồi từ Shizuku";
        String[] mm = parseBaselineMismatchToken(res);
        if (mm != null) return formatHumanBaselineMismatch(mm[0], mm[1], mm[2]);
        return res.replaceFirst("^ERR:", "");
    }

    static JSONObject makeMismatchEntry(
            String rel, long expSize, String srcSha,
            long curSize, String curSha, boolean hasBak) throws Exception {
        JSONObject m = new JSONObject();
        m.put("relative_path", rel);
        m.put("size", expSize);
        m.put("source_sha256", safeLower(srcSha));
        m.put("cur_size", curSize);
        m.put("cur_sha256", safeLower(curSha));
        m.put("has_backup", hasBak);
        return m;
    }

    /**
     * Extracts unique manifest file entries that lack a valid local backup
     * for either mismatch repair ({@code includeRestorable = false}) or full
     * baseline restore ({@code includeRestorable = true}).
     */
    static List<JSONObject> collectMissingBaselineEntries(
            JSONObject probeJson, JSONObject manifestJson, String fallbackRel, boolean includeRestorable) {
        List<JSONObject> result = new ArrayList<>();
        Set<String> seen = new HashSet<>();

        JSONArray arr = manifestJson != null ? manifestJson.optJSONArray("files") : null;
        String arrayKey = includeRestorable ? "missing_backups" : "mismatches";
        JSONArray items = probeJson != null ? probeJson.optJSONArray(arrayKey) : null;
        if (items != null) {
            for (int i = 0; i < items.length(); i++) {
                JSONObject m = items.optJSONObject(i);
                if (m == null) continue;
                if (!includeRestorable && m.optBoolean("has_backup", false)) continue;
                String rel = m.optString("relative_path", "").replace('\\', '/');
                if (rel.isEmpty() || !seen.add(rel)) continue;
                JSONObject item = findManifestItem(arr, rel);
                if (item != null) result.add(item);
            }
        }
        if (fallbackRel != null && !fallbackRel.isEmpty()) {
            String norm = fallbackRel.replace('\\', '/');
            if (seen.add(norm)) {
                JSONObject item = findManifestItem(arr, norm);
                if (item != null) result.add(item);
            }
        }
        return result;
    }

    static List<JSONObject> collectMissingBaselineEntries(
            JSONObject probeJson, JSONObject manifestJson, String fallbackRel) {
        return collectMissingBaselineEntries(probeJson, manifestJson, fallbackRel, false);
    }

    private static JSONObject findManifestItem(JSONArray arr, String rel) {
        if (arr == null || rel == null) return null;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject item = arr.optJSONObject(i);
            if (item == null) continue;
            if (rel.equals(item.optString("relative_path", "").replace('\\', '/'))) {
                return item;
            }
        }
        return null;
    }

    static File findValidBackupFile(
            File gf, String targetVer, String rel, long size, String srcSha) throws Exception {
        String wantSha = safeLower(srcSha);
        File primary = new File(new File(gf, ".vi-android-backup-" + targetVer), rel);
        if (matchesSizeAndSha(primary, size, wantSha)) return primary;
        File dyn = new File(new File(gf, ".vi-android-dynamic-backup-" + targetVer), rel);
        if (matchesSizeAndSha(dyn, size, wantSha)) return dyn;
        File[] dirs = gf.listFiles(
                f -> f.isDirectory() && f.getName().startsWith(".vi-android-") && f.getName().contains("backup"));
        if (dirs != null) {
            Arrays.sort(dirs, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
            for (File d : dirs) {
                File cand = new File(d, rel);
                if (matchesSizeAndSha(cand, size, wantSha)) {
                    return cand;
                }
            }
        }
        return null;
    }

    static boolean matchesSizeAndSha(File f, long expSize, String wantShaLower) throws Exception {
        if (f == null || !f.isFile()) return false;
        if (expSize >= 0 && f.length() != expSize) return false;
        if (wantShaLower == null || wantShaLower.isEmpty()) return true;
        return sha256(f).equals(wantShaLower);
    }

    static String sha256(File f) throws Exception {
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

    static void copyFileVerified(File src, File dst, long expSize, String wantShaLower) throws Exception {
        File parent = dst.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        try (InputStream in = new FileInputStream(src);
             FileOutputStream out = new FileOutputStream(dst)) {
            byte[] buf = new byte[524288];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
        if (!matchesSizeAndSha(dst, expSize, wantShaLower)) {
            throw new IllegalStateException("Xác minh SHA-256 sau khi sao chép thất bại: " + dst.getName());
        }
    }
}
