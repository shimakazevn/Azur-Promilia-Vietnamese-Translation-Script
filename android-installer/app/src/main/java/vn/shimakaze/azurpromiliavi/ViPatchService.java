package vn.shimakaze.azurpromiliavi;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.zip.CRC32;

public class ViPatchService extends IViPatchService.Stub {

    public ViPatchService() {
    }

    @Override
    public void destroy() {
        System.exit(0);
    }

    @Override
    public String detectResVersion(String gameFilesDir) {
        try {
            File mfDir = new File(gameFilesDir, ".res/raw_base_package/ManifestFiles");
            if (!mfDir.isDirectory()) return "";
            File[] files = mfDir.listFiles();
            if (files == null) return "";
            String best = "";
            long bestNum = Long.MIN_VALUE;
            for (File f : files) {
                String n = f.getName();
                if (n.startsWith("0release_raw_base_package_") && n.endsWith(".bytes")) {
                    String cand = n.substring("0release_raw_base_package_".length(), n.length() - ".bytes".length());
                    try {
                        long v = Long.parseLong(cand);
                        if (v > bestNum) {
                            bestNum = v;
                            best = cand;
                        }
                    } catch (NumberFormatException ignored) {
                        if (best.isEmpty() || cand.compareTo(best) > 0) {
                            best = cand;
                        }
                    }
                }
            }
            return best;
        } catch (Throwable t) {
            return "";
        }
    }

    /** So sánh resource version dạng số (ví dụ 3299060 với 3283938). */
    private static int compareResourceVersion(String a, String b) {
        if (a == null) a = "";
        if (b == null) b = "";
        try {
            long la = Long.parseLong(a.trim());
            long lb = Long.parseLong(b.trim());
            return Long.compare(la, lb);
        } catch (NumberFormatException ignored) {
            return a.trim().compareTo(b.trim());
        }
    }

    private static String md5(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("MD5");
        byte[] buf = new byte[65536];
        try (FileInputStream in = new FileInputStream(f)) {
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
        }
        byte[] d = md.digest();
        StringBuilder sb = new StringBuilder(32);
        for (byte b : d) sb.append(String.format(Locale.ROOT, "%02x", b & 0xFF));
        return sb.toString();
    }

    private static long crc32(File f) throws Exception {
        CRC32 crc = new CRC32();
        byte[] buf = new byte[65536];
        try (FileInputStream in = new FileInputStream(f)) {
            int n;
            while ((n = in.read(buf)) > 0) crc.update(buf, 0, n);
        }
        return crc.getValue() & 0xFFFFFFFFL;
    }

    /**
     * Đọc trạng thái version trực tiếp từ ManifestFiles. Chỉ dùng manifest mới nhất
     * (kiểm tra .hash của bản mới nhất) và chặn khi có file tạm đang tải dở.
     */
    private JSONObject probeVersionState(String gameFilesDir, String supportedVersion) {
        JSONObject out = new JSONObject();
        String detected = "";
        File latestFile = null;
        int manifestCount = 0;
        boolean hashOk = true;
        int tempCount = 0;
        try {
            File mfDir = new File(gameFilesDir, ".res/raw_base_package/ManifestFiles");
            if (mfDir.isDirectory()) {
                File[] files = mfDir.listFiles();
                if (files != null) {
                    for (File f : files) {
                        String n = f.getName();
                        if (n.endsWith(".vitmp") || n.endsWith(".dl") || n.endsWith(".tmp")
                                || n.endsWith(".partial") || n.endsWith(".download")) {
                            tempCount++;
                        }
                        if (!n.startsWith("0release_raw_base_package_") || !n.endsWith(".bytes")) continue;
                        manifestCount++;
                        String cand = n.substring("0release_raw_base_package_".length(), n.length() - ".bytes".length());
                        if (latestFile == null || compareResourceVersion(cand, detected) > 0) {
                            detected = cand;
                            latestFile = f;
                        }
                    }
                    if (latestFile != null) {
                        String ln = latestFile.getName();
                        File hf = new File(mfDir, ln.substring(0, ln.length() - ".bytes".length()) + ".hash");
                        if (!hf.isFile()) {
                            hashOk = false;
                        } else {
                            String want = new String(Files.readAllBytes(hf.toPath()), StandardCharsets.UTF_8).trim();
                            if (!want.equalsIgnoreCase(md5(latestFile))) hashOk = false;
                        }
                    }
                }
            }
            // Các thư mục manifest khác cũng không được có file tạm khi đang patch.
            for (String pkg : new String[]{"raw_streaming_package", "default_package"}) {
                File d = new File(gameFilesDir, ".res/" + pkg + "/ManifestFiles");
                File[] fs = d.listFiles();
                if (fs != null) {
                    for (File f : fs) {
                        String n = f.getName();
                        if (n.endsWith(".vitmp") || n.endsWith(".dl") || n.endsWith(".tmp")
                                || n.endsWith(".partial") || n.endsWith(".download")) tempCount++;
                    }
                }
            }
        } catch (Throwable t) {
            hashOk = false;
        }

        String state;
        if (manifestCount == 0 || detected.isEmpty() || supportedVersion == null
                || supportedVersion.trim().isEmpty() || !hashOk) {
            state = "unreadable";
        } else if (tempCount > 0) {
            state = "updating";
        } else {
            int c = compareResourceVersion(detected, supportedVersion);
            state = c > 0 ? "newer" : (c < 0 ? "older" : "match");
        }
        try {
            out.put("detected_version", detected);
            out.put("supported_version", supportedVersion == null ? "" : supportedVersion);
            out.put("manifest_count", manifestCount);
            out.put("manifest_hash_ok", hashOk);
            out.put("temp_file_count", tempCount);
            out.put("version_state", state);
        } catch (Throwable ignored) {
        }
        return out;
    }

    @Override
    public String forceStopGame(String packageName) {
        try {
            Process p = new ProcessBuilder("am", "force-stop", packageName).redirectErrorStream(true).start();
            int rc = p.waitFor();
            return rc == 0 ? "OK" : ("RC=" + rc);
        } catch (Throwable t) {
            return "ERR:" + t.getMessage();
        }
    }

    @Override
    public String probeGameState(String gameFilesDir, String manifestJson) {
        try {
            JSONObject out = new JSONObject();
            File gf = new File(gameFilesDir);
            File resDir = new File(gf, ".res");
            String detectedVer = detectResVersion(gameFilesDir);
            out.put("files_dir_exists", gf.isDirectory());
            out.put("res_exists", resDir.isDirectory());
            out.put("detected_version", detectedVer);

            if (manifestJson == null || manifestJson.trim().isEmpty()) {
                return out.toString();
            }

            JSONObject plan = new JSONObject(manifestJson);
            String targetVer = plan.optString("resource_version", "");
            out.put("target_version", targetVer);
            JSONObject vs = probeVersionState(gameFilesDir, plan.optString("supported_resource_version", targetVer));
            out.put("supported_version", vs.optString("supported_version", ""));
            out.put("version_state", vs.optString("version_state", "unreadable"));
            out.put("manifest_count", vs.optInt("manifest_count", 0));
            out.put("manifest_hash_ok", vs.optBoolean("manifest_hash_ok", false));
            out.put("temp_file_count", vs.optInt("temp_file_count", 0));
            File reqManifest = new File(resDir, "raw_base_package/ManifestFiles/0release_raw_base_package_" + targetVer + ".bytes");
            out.put("manifest_matched", reqManifest.isFile());

            JSONArray arr = plan.getJSONArray("files");
            File backupRoot = new File(gf, ".vi-android-backup-" + targetVer);

            int total = arr.length();
            int viCount = 0;
            int perfCount = 0;
            int origCount = 0;
            int missingCount = 0;
            int mismatchCount = 0;
            int mismatchNoBackupCount = 0;
            int backupCount = 0;
            JSONArray mismatches = new JSONArray();
            JSONArray missingBackups = new JSONArray();

            for (int i = 0; i < total; i++) {
                JSONObject item = arr.getJSONObject(i);
                String rel = item.getString("relative_path").replace('\\', '/');
                long size = item.getLong("size");
                String srcSha = item.getString("source_sha256").toLowerCase(Locale.ROOT);
                String tgtSha = item.getString("target_sha256").toLowerCase(Locale.ROOT);
                String perfSha = item.optString("perf_target_sha256", "").toLowerCase(Locale.ROOT);
                String perfAltSha = item.optString("perf_target_sha256_alt", "").toLowerCase(Locale.ROOT);

                boolean hasBak = BaselineRecoveryHelper.findValidBackupFile(gf, targetVer, rel, size, srcSha) != null;
                if (hasBak) {
                    backupCount++;
                }

                boolean isOrig = false;
                File dest = new File(resDir, rel);
                if (!dest.isFile()) {
                    missingCount++;
                } else if (dest.length() != size) {
                    mismatchCount++;
                    if (!hasBak) mismatchNoBackupCount++;
                    mismatches.put(BaselineRecoveryHelper.makeMismatchEntry(
                            rel, size, srcSha, dest.length(), "", hasBak));
                } else {
                    String h = sha256(dest).toLowerCase(Locale.ROOT);
                    if (h.equals(tgtSha)) {
                        viCount++;
                    } else if ((!perfSha.isEmpty() && h.equals(perfSha)) || (!perfAltSha.isEmpty() && h.equals(perfAltSha))) {
                        viCount++;
                        perfCount++;
                    } else if (h.equals(srcSha)) {
                        origCount++;
                        isOrig = true;
                    } else {
                        mismatchCount++;
                        if (!hasBak) mismatchNoBackupCount++;
                        mismatches.put(BaselineRecoveryHelper.makeMismatchEntry(
                                rel, size, srcSha, dest.length(), h, hasBak));
                    }
                }
                if (!isOrig && !hasBak) {
                    missingBackups.put(BaselineRecoveryHelper.makeMismatchEntry(
                            rel, size, srcSha, dest.isFile() ? dest.length() : 0L, "", false));
                }
            }

            out.put("total", total);
            out.put("vi_count", viCount);
            out.put("perf_count", perfCount);
            out.put("orig_count", origCount);
            out.put("missing_count", missingCount);
            out.put("mismatch_count", mismatchCount);
            out.put("mismatch_no_backup_count", mismatchNoBackupCount);
            out.put("mismatches", mismatches);
            out.put("missing_backups", missingBackups);
            out.put("backup_count", backupCount);
            out.put("payload_hash", computePayloadHash(arr));
            return out.toString();
        } catch (Throwable t) {
            return "{\"error\":\"" + t.getMessage() + "\"}";
        }
    }

    private static String computePayloadHash(JSONArray arr) throws Exception {
        java.util.List<String> rows = new java.util.ArrayList<>(arr.length());
        for (int i = 0; i < arr.length(); i++) {
            JSONObject item = arr.getJSONObject(i);
            String rel = item.getString("relative_path").replace('\\', '/');
            String tgt = item.getString("target_sha256").toLowerCase(Locale.ROOT);
            rows.add(rel + ":" + tgt + "\n");
        }
        java.util.Collections.sort(rows);
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        for (String r : rows) {
            md.update(r.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        byte[] digest = md.digest();
        StringBuilder sb = new StringBuilder(64);
        for (byte b : digest) {
            sb.append(String.format(Locale.ROOT, "%02x", b & 0xFF));
        }
        return sb.toString();
    }

    @Override
    public String installFromStaging(String stagingDir, String gameFilesDir, String manifestJson) {
        try {
            JSONObject plan = new JSONObject(manifestJson);
            String targetVer = plan.getString("resource_version");
            JSONArray arr = plan.getJSONArray("files");
            boolean allowLegacy = plan.optBoolean("_allow_legacy", false);
            boolean restoreOnly = plan.optBoolean("_restore_only", false);
            String demoCrcSkipRel = plan.optString("_demo_crc_skip_rel", "").replace('\\', '/');
            String supportedVer = plan.optString("supported_resource_version", targetVer);

            File gf = new File(gameFilesDir);
            File resDir = new File(gf, ".res");
            File stDir = new File(stagingDir);
            File backupRoot = new File(gf, ".vi-android-backup-" + targetVer);

            // Gate: đọc version từ ManifestFiles, so với version pack được hỗ trợ.
            JSONObject vs = probeVersionState(gameFilesDir, supportedVer);
            String state = vs.optString("version_state", "unreadable");
            if ("older".equals(state)) {
                return "ERR:VERSION_OLDER:Game đang cũ hơn gói dịch (máy " + vs.optString("detected_version")
                        + ", gói hỗ trợ " + supportedVer + "). Hãy cập nhật game trước.";
            }
            if (!"match".equals(state) && !"newer".equals(state)) {
                return "ERR:VERSION_UNSAFE:Không đọc được manifest hoặc game đang cập nhật dở ("
                        + state + "). Hãy vào game tải xong dữ liệu rồi thử lại.";
            }
            if ("newer".equals(state) && !allowLegacy && !restoreOnly) {
                return "ERR:VERSION_NEWER:Game mới hơn gói dịch (máy " + vs.optString("detected_version")
                        + ", gói hỗ trợ " + supportedVer + "). Chưa cài để tránh lệch nội dung.";
            }
            boolean legacy = "newer".equals(state) && allowLegacy && !restoreOnly;

            if (!legacy) {
                File reqManifest = new File(resDir, "raw_base_package/ManifestFiles/0release_raw_base_package_" + targetVer + ".bytes");
                if (!reqManifest.isFile()) {
                    String found = detectResVersion(gameFilesDir);
                    return "ERR:Phiên bản tài nguyên game không khớp (cần " + targetVer + ", trên máy là "
                            + (found.isEmpty() ? "chưa tải" : found) + ")";
                }
            }

            // Step 1: Verify mọi file staged trước khi đụng vào dữ liệu game.
            // CRC32 phải khớp field crc32 của manifest — tuyệt đối không ép cài bundle lệch CRC.
            List<File> stagedList = new ArrayList<>(arr.length());
            List<File> cleanStagedList = new ArrayList<>(arr.length());
            List<Boolean> crcBadList = new ArrayList<>(arr.length());
            for (int i = 0; i < arr.length(); i++) {
                JSONObject item = arr.getJSONObject(i);
                String rel = item.getString("relative_path").replace('\\', '/');
                long size = item.getLong("size");
                String srcSha = item.getString("source_sha256").toLowerCase(Locale.ROOT);
                String tgtSha = item.getString("target_sha256").toLowerCase(Locale.ROOT);

                File cleanStaged = new File(stDir, "__clean/" + rel);
                if (cleanStaged.isFile()) {
                    if (!BaselineRecoveryHelper.matchesSizeAndSha(cleanStaged, size, srcSha)) {
                        return "ERR:File gốc tải về từ CDN sai kích thước/SHA-256: " + rel;
                    }
                    cleanStagedList.add(cleanStaged);
                } else {
                    cleanStagedList.add(null);
                }

                if (restoreOnly) {
                    stagedList.add(null);
                    crcBadList.add(Boolean.FALSE);
                    continue;
                }

                File staged = new File(stDir, rel);
                if (!staged.isFile()) staged = new File(stDir, "android_game/" + rel);
                if (!staged.isFile()) staged = new File(stDir, "android_perf/" + rel);
                if (!staged.isFile()) staged = new File(stDir, "android_deblur/" + rel);
                if (!staged.isFile() || staged.length() != size || !sha256(staged).equals(tgtSha)) {
                    if (legacy) {
                        stagedList.add(null);
                        crcBadList.add(Boolean.TRUE);
                        continue;
                    }
                    return "ERR:Gói tải về bị lỗi hoặc thiếu file: " + rel;
                }
                long wantCrc = item.optLong("crc32", -1L);
                boolean crcBad = wantCrc >= 0 && crc32(staged) != wantCrc;
                if (!demoCrcSkipRel.isEmpty() && demoCrcSkipRel.equals(rel)) crcBad = true;
                if (crcBad && !legacy) {
                    return "ERR:CRC không khớp manifest, từ chối cài: " + rel;
                }
                stagedList.add(staged);
                crcBadList.add(crcBad);
            }

            // Step 2: Backup bản gốc (tìm trong mọi thư mục backup hoặc __clean) rồi ghi atomically.
            int written = 0;
            int skipped = 0;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject item = arr.getJSONObject(i);
                String rel = item.getString("relative_path").replace('\\', '/');
                long size = item.getLong("size");
                String srcSha = item.getString("source_sha256").toLowerCase(Locale.ROOT);
                String tgtSha = item.getString("target_sha256").toLowerCase(Locale.ROOT);
                String altSha = item.optString("perf_target_sha256", "").toLowerCase(Locale.ROOT);
                String altSha2 = item.optString("perf_target_sha256_alt", "").toLowerCase(Locale.ROOT);
                File staged = stagedList.get(i);
                File cleanStaged = cleanStagedList.get(i);
                boolean crcBad = Boolean.TRUE.equals(crcBadList.get(i));

                File dest = new File(resDir, rel);
                File bak = new File(backupRoot, rel);

                if (restoreOnly) {
                    File cleanSrc = cleanStaged != null
                            ? cleanStaged
                            : BaselineRecoveryHelper.findValidBackupFile(gf, targetVer, rel, size, srcSha);
                    if (cleanSrc == null) {
                        skipped++;
                        continue;
                    }
                    if (!BaselineRecoveryHelper.matchesSizeAndSha(bak, size, srcSha)) {
                        BaselineRecoveryHelper.copyFileVerified(cleanSrc, bak, size, srcSha);
                    }
                    if (BaselineRecoveryHelper.matchesSizeAndSha(dest, size, srcSha)) {
                        skipped++;
                        continue;
                    }
                    writeTargetAtomic(cleanSrc, dest, size, srcSha);
                    written++;
                    continue;
                }

                if (legacy) {
                    String why = null;
                    if (staged == null) why = "file trong gói bị lỗi/thiếu";
                    else if (crcBad) why = "CRC không khớp manifest";
                    if (why != null) {
                        android.util.Log.w("AzurVI", "SKIP(legacy) " + rel + " — " + why);
                        skipped++;
                        continue;
                    }
                }

                String curSha;
                if (!dest.isFile()) {
                    if (cleanStaged != null) {
                        if (!BaselineRecoveryHelper.matchesSizeAndSha(bak, size, srcSha)) {
                            BaselineRecoveryHelper.copyFileVerified(cleanStaged, bak, size, srcSha);
                        }
                        curSha = srcSha;
                    } else {
                        if (legacy) {
                            android.util.Log.w("AzurVI", "SKIP(legacy) " + rel + " — file game thiếu");
                            skipped++;
                            continue;
                        }
                        return "ERR:Game chưa tải đủ file này (hãy vào game tải full data trước): " + rel;
                    }
                } else {
                    curSha = sha256(dest).toLowerCase(Locale.ROOT);
                    if (curSha.equals(srcSha)) {
                        if (!BaselineRecoveryHelper.matchesSizeAndSha(bak, size, srcSha)) {
                            try {
                                BaselineRecoveryHelper.copyFileVerified(dest, bak, size, srcSha);
                            } catch (Throwable bakErr) {
                                if (legacy) {
                                    android.util.Log.w("AzurVI", "SKIP(legacy) " + rel + " — backup thất bại");
                                    skipped++;
                                    continue;
                                }
                                return "ERR:Lỗi tạo backup cho " + rel;
                            }
                        }
                    } else {
                        File existingBak = BaselineRecoveryHelper.findValidBackupFile(gf, targetVer, rel, size, srcSha);
                        File cleanSrc = existingBak != null ? existingBak : cleanStaged;
                        if (cleanSrc != null) {
                            if (!BaselineRecoveryHelper.matchesSizeAndSha(bak, size, srcSha)) {
                                try {
                                    BaselineRecoveryHelper.copyFileVerified(cleanSrc, bak, size, srcSha);
                                } catch (Throwable bakErr) {
                                    if (legacy) {
                                        android.util.Log.w("AzurVI", "SKIP(legacy) " + rel + " — backup thất bại");
                                        skipped++;
                                        continue;
                                    }
                                    return "ERR:Lỗi tạo backup cho " + rel;
                                }
                            }
                        } else if (!curSha.equals(tgtSha)
                                && (altSha.isEmpty() || !curSha.equals(altSha))
                                && (altSha2.isEmpty() || !curSha.equals(altSha2))) {
                            if (legacy) {
                                android.util.Log.w("AzurVI", "SKIP(legacy) " + rel + " — lệch baseline");
                                skipped++;
                                continue;
                            }
                            return BaselineRecoveryHelper.formatBaselineMismatchToken(rel, curSha, srcSha);
                        }
                    }
                }

                if (curSha.equals(tgtSha)) {
                    skipped++;
                    continue; // đã đúng SHA đích cần cài
                }

                try {
                    writeTargetAtomic(staged, dest, size, tgtSha);
                } catch (Throwable writeErr) {
                    if (legacy) {
                        android.util.Log.w("AzurVI", "SKIP(legacy) " + rel + " — " + writeErr.getMessage());
                        skipped++;
                        continue;
                    }
                    return "ERR:" + writeErr.getMessage();
                }
                written++;
            }
            return legacy ? ("OK:" + written + ":" + skipped) : ("OK:" + written);
        } catch (Throwable t) {
            return "ERR:" + t.getMessage();
        }
    }

    private static void writeTargetAtomic(File src, File dest, long size, String wantSha) throws Exception {
        File parent = dest.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        File tmp = new File(parent, dest.getName() + ".vitmp");
        copyFile(src, tmp);
        if (tmp.length() != size || !sha256(tmp).equals(wantSha)) {
            tmp.delete();
            throw new IllegalStateException("Kiểm tra SHA-256 sau khi ghi tạm thất bại: " + dest.getName());
        }
        if (dest.exists() && !dest.delete()) {
            copyFile(src, dest);
            tmp.delete();
        } else if (!tmp.renameTo(dest)) {
            copyFile(tmp, dest);
            tmp.delete();
        }
        if (!dest.isFile() || !sha256(dest).equals(wantSha)) {
            tmp.delete();
            throw new IllegalStateException("Kiểm tra SHA-256 cuối thất bại: " + dest.getName());
        }
    }

    @Override
    public String restoreFromBackup(String gameFilesDir, String manifestJson) {
        try {
            JSONObject plan = new JSONObject(manifestJson);
            String targetVer = plan.getString("resource_version");
            JSONArray arr = plan.getJSONArray("files");

            File gf = new File(gameFilesDir);
            File resDir = new File(gf, ".res");

            // Chỉ khôi phục những file có backup hợp lệ (tìm cả trong thư mục backup các bản cũ).
            List<JSONObject> restorable = new ArrayList<>();
            List<File> restorableBaks = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject item = arr.getJSONObject(i);
                String rel = item.getString("relative_path");
                long size = item.getLong("size");
                String srcSha = item.getString("source_sha256").toLowerCase(Locale.ROOT);
                File bak = BaselineRecoveryHelper.findValidBackupFile(gf, targetVer, rel, size, srcSha);
                if (bak == null) {
                    android.util.Log.w("AzurVI", "RESTORE skip (không có backup hợp lệ): " + rel);
                    continue;
                }
                restorable.add(item);
                restorableBaks.add(bak);
            }
            if (restorable.isEmpty()) {
                return "ERR:Không có file backup hợp lệ để khôi phục.";
            }

            for (int idx = 0; idx < restorable.size(); idx++) {
                JSONObject item = restorable.get(idx);
                String rel = item.getString("relative_path");
                String srcSha = item.getString("source_sha256").toLowerCase(Locale.ROOT);
                File bak = restorableBaks.get(idx);
                File dest = new File(resDir, rel);
                File tmp = new File(dest.getParentFile(), dest.getName() + ".vitmp");
                copyFile(bak, tmp);
                if (dest.exists() && !dest.delete()) {
                    copyFile(bak, dest);
                    tmp.delete();
                } else if (!tmp.renameTo(dest)) {
                    copyFile(tmp, dest);
                    tmp.delete();
                }
                if (!dest.isFile() || !sha256(dest).equals(srcSha)) {
                    return "ERR:Khôi phục thất bại cho " + rel;
                }
            }
            return "OK:" + restorable.size();
        } catch (Throwable t) {
            return "ERR:" + t.getMessage();
        }
    }

    private static void copyFile(File src, File dst) throws IOException {
        File parent = dst.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
        byte[] buf = new byte[1048576];
        try (FileInputStream in = new FileInputStream(src);
             FileOutputStream out = new FileOutputStream(dst, false)) {
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            out.getFD().sync();
        }
    }

    private static String sha256(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] buf = new byte[1048576];
        try (FileInputStream in = new FileInputStream(f)) {
            int n;
            while ((n = in.read(buf)) > 0) {
                md.update(buf, 0, n);
            }
        }
        byte[] digest = md.digest();
        StringBuilder sb = new StringBuilder(64);
        for (byte b : digest) {
            sb.append(String.format(Locale.ROOT, "%02x", b & 0xFF));
        }
        return sb.toString();
    }
}
