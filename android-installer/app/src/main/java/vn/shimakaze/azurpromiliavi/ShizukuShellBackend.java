package vn.shimakaze.azurpromiliavi;

import android.os.Build;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.CRC32;

import moe.shizuku.server.IRemoteProcess;
import moe.shizuku.server.IShizukuService;
import rikka.shizuku.Shizuku;

/**
 * Fallback backend using IShizukuService#newProcess directly as UID 2000/0 shell.
 * Avoids UserService (app_process / LoadedApk.makeApplicationInner), which crashes
 * or hangs silently on some Xiaomi HyperOS / MIUI and custom OEM ROMs.
 */
final class ShizukuShellBackend {

    static final class ExecResult {
        final int exitCode;
        final String stdout;
        final String stderr;

        ExecResult(int exitCode, String stdout, String stderr) {
            this.exitCode = exitCode;
            this.stdout = stdout;
            this.stderr = stderr;
        }
    }

    private ShizukuShellBackend() {
    }

    static String probeShellUid() throws Exception {
        ExecResult res = exec("sh", "-c", "id -u");
        if (res.exitCode != 0) {
            String err = res.stderr.trim();
            throw new IllegalStateException(err.isEmpty() ? ("shell exit " + res.exitCode) : err);
        }
        String uid = res.stdout.trim();
        if (uid.isEmpty()) {
            throw new IllegalStateException("Empty id -u output");
        }
        for (int i = 0; i < uid.length(); i++) {
            if (!Character.isDigit(uid.charAt(i))) {
                throw new IllegalStateException("Unexpected uid output: " + uid);
            }
        }
        return uid;
    }

    static String detectResVersion(String gameFilesDir) {
        try {
            String script = "d=\"$1/.res/raw_base_package/ManifestFiles\"\n"
                    + "[ -d \"$d\" ] || exit 0\n"
                    + "for f in \"$d\"/0release_raw_base_package_*.bytes; do\n"
                    + "  [ -f \"$f\" ] || continue\n"
                    + "  n=\"${f##*/}\"\n"
                    + "  n=\"${n#0release_raw_base_package_}\"\n"
                    + "  n=\"${n%.bytes}\"\n"
                    + "  printf '%s\\n' \"$n\"\n"
                    + "done\n";
            ExecResult res = exec("sh", "-c", script, "sh", gameFilesDir);
            if (res.exitCode != 0) return "";
            String best = "";
            long bestNum = Long.MIN_VALUE;
            for (String raw : res.stdout.split("\n")) {
                String cand = raw.trim();
                if (cand.isEmpty()) continue;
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
            return best;
        } catch (Throwable t) {
            return "";
        }
    }

    /** So sánh resource version dạng số (ví dụ 3299060 với 3283938). */
    static JSONObject readEnvironmentDiagnostics(String gameFilesDir) {
        JSONObject out = new JSONObject();
        JSONObject cb = new JSONObject();
        long freeMb = -1L;
        boolean hasTempFiles = false;
        try {
            String script = "gf=\"$1\"; res=\"$gf/.res\"\n"
                    + "for pkg in raw_base_package raw_streaming_package default_package static_package; do\n"
                    + "  best=-1; bests=''\n"
                    + "  d=\"$res/$pkg/ManifestFiles\"\n"
                    + "  if [ -d \"$d\" ]; then\n"
                    + "    for f in \"$d\"/0release_${pkg}_*.bytes; do\n"
                    + "      [ -f \"$f\" ] || continue\n"
                    + "      n=\"${f##*/}\"; n=\"${n#0release_${pkg}_}\"; n=\"${n%.bytes}\"\n"
                    + "      case \"$n\" in ''|*[!0-9]*) continue ;; esac\n"
                    + "      if [ \"$n\" -gt \"$best\" ] 2>/dev/null; then best=\"$n\"; bests=\"$n\"; fi\n"
                    + "    done\n"
                    + "  fi\n"
                    + "  [ -n \"$bests\" ] && echo \"CB|$pkg|$bests\"\n"
                    + "done\n"
                    + "tmp_found=0\n"
                    + "if [ -d \"$res\" ]; then\n"
                    + "  for tf in \"$res\"/*/*/*.tmp \"$res\"/*/*/*.downloading \"$res\"/*/*/*.part; do\n"
                    + "    [ -f \"$tf\" ] && { tmp_found=1; break; }\n"
                    + "  done\n"
                    + "fi\n"
                    + "echo \"TMP=$tmp_found\"\n"
                    + "if [ -d \"$gf\" ]; then df -k \"$gf\" 2>/dev/null | awk 'NR==2 {print \"FREE_KB=\" $4}'; fi\n";
            ExecResult res = exec("sh", "-c", script, "sh", gameFilesDir);
            if (res.exitCode == 0 && res.stdout != null) {
                for (String raw : res.stdout.split("\n")) {
                    String line = raw.trim();
                    if (line.startsWith("CB|")) {
                        String[] p = line.split("\\|", 3);
                        if (p.length == 3) cb.put(p[1], p[2]);
                    } else if (line.startsWith("TMP=")) {
                        hasTempFiles = "1".equals(line.substring(4).trim());
                    } else if (line.startsWith("FREE_KB=")) {
                        long kb = parseLongSafe(line.substring(8).trim(), -1L);
                        if (kb >= 0) freeMb = kb / 1024L;
                    }
                }
            }
            out.put("content_build", cb);
            out.put("has_temp_files", hasTempFiles);
            out.put("free_mb", freeMb);
        } catch (Throwable t) {
            try {
                out.put("content_build", cb);
                out.put("has_temp_files", false);
                out.put("free_mb", -1L);
            } catch (Throwable ignored) {
            }
        }
        return out;
    }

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

    private static long crc32File(File f) throws Exception {
        CRC32 crc = new CRC32();
        byte[] buf = new byte[65536];
        try (FileInputStream in = new FileInputStream(f)) {
            int n;
            while ((n = in.read(buf)) > 0) crc.update(buf, 0, n);
        }
        return crc.getValue() & 0xFFFFFFFFL;
    }

    /**
     * Đọc trạng thái version trực tiếp từ ManifestFiles qua shell. Chỉ kiểm tra
     * .hash của manifest mới nhất và chặn khi có file tạm đang tải dở.
     */
    static JSONObject probeVersionState(String gameFilesDir, String supportedVersion) {
        JSONObject out = new JSONObject();
        String det = "";
        int manifestCount = 0;
        boolean hashOk = true;
        int tempCount = 0;
        try {
            String script = "gf=\"$1\"\n"
                    + "d=\"$gf/.res/raw_base_package/ManifestFiles\"\n"
                    + "det=\"\"; det_f=\"\"; cnt=0; hash=1; tmp=0\n"
                    + "for f in \"$d\"/0release_raw_base_package_*.bytes; do\n"
                    + "  [ -f \"$f\" ] || continue\n"
                    + "  cnt=$((cnt + 1))\n"
                    + "  n=\"${f##*/}\"; n=\"${n#0release_raw_base_package_}\"; n=\"${n%.bytes}\"\n"
                    + "  case \"$n\" in\n"
                    + "    ''|*[!0-9]*) ;;\n"
                    + "    *) if [ -z \"$det\" ] || [ \"$n\" -gt \"$det\" ]; then det=\"$n\"; det_f=\"$f\"; fi ;;\n"
                    + "  esac\n"
                    + "done\n"
                    + "if [ -n \"$det_f\" ]; then\n"
                    + "  h=\"${det_f%.bytes}.hash\"\n"
                    + "  if [ ! -f \"$h\" ]; then\n"
                    + "    hash=0\n"
                    + "  else\n"
                    + "    want=$(cat \"$h\" | tr -d '[:space:]')\n"
                    + "    got=$(md5sum \"$det_f\" | while read x _; do echo \"$x\"; break; done)\n"
                    + "    [ \"$want\" = \"$got\" ] || hash=0\n"
                    + "  fi\n"
                    + "fi\n"
                    + "for d in \"$gf/.res/raw_base_package/ManifestFiles\" \"$gf/.res/raw_streaming_package/ManifestFiles\" \"$gf/.res/default_package/ManifestFiles\"; do\n"
                    + "  for f in \"$d\"/*; do\n"
                    + "    [ -f \"$f\" ] || continue\n"
                    + "    case \"${f##*/}\" in\n"
                    + "      *.vitmp|*.dl|*.tmp|*.partial|*.download) tmp=$((tmp + 1)) ;;\n"
                    + "    esac\n"
                    + "  done\n"
                    + "done\n"
                    + "printf 'DET=%s\\nMCNT=%s\\nHASH=%s\\nTMP=%s\\n' \"$det\" \"$cnt\" \"$hash\" \"$tmp\"\n";
            ExecResult res = exec("sh", "-c", script, "sh", gameFilesDir);
            if (res.exitCode != 0) {
                hashOk = false;
            } else {
                for (String rawLine : res.stdout.split("\n")) {
                    String line = rawLine.trim();
                    if (line.startsWith("DET=")) det = line.substring(4).trim();
                    else if (line.startsWith("MCNT=")) manifestCount = (int) Math.max(0, parseLongSafe(line.substring(5).trim(), 0));
                    else if (line.startsWith("HASH=")) hashOk = "1".equals(line.substring(5).trim());
                    else if (line.startsWith("TMP=")) tempCount = (int) Math.max(0, parseLongSafe(line.substring(4).trim(), 0));
                }
            }
        } catch (Throwable t) {
            hashOk = false;
        }

        String state;
        if (manifestCount == 0 || det.isEmpty() || supportedVersion == null
                || supportedVersion.trim().isEmpty() || !hashOk) {
            state = "unreadable";
        } else if (tempCount > 0) {
            state = "updating";
        } else {
            int c = compareResourceVersion(det, supportedVersion);
            state = c > 0 ? "newer" : (c < 0 ? "older" : "match");
        }
        try {
            out.put("detected_version", det);
            out.put("supported_version", supportedVersion == null ? "" : supportedVersion);
            out.put("manifest_count", manifestCount);
            out.put("manifest_hash_ok", hashOk);
            out.put("temp_file_count", tempCount);
            out.put("version_state", state);
        } catch (Throwable ignored) {
        }
        return out;
    }

    static String forceStopGame(String packageName) {
        try {
            ExecResult res = exec("am", "force-stop", packageName);
            return res.exitCode == 0 ? "OK" : ("RC=" + res.exitCode);
        } catch (Throwable t) {
            return "ERR:" + t.getMessage();
        }
    }

    static String probeGameState(String gameFilesDir, String manifestJson) {
        try {
            boolean hasManifest = manifestJson != null && !manifestJson.trim().isEmpty();
            JSONObject plan = hasManifest ? new JSONObject(manifestJson) : null;
            String targetVer = plan != null ? plan.optString("resource_version", "") : "";
            String supportedVer = plan != null
                    ? plan.optString("supported_resource_version", targetVer) : targetVer;
            JSONArray arr = plan != null ? plan.getJSONArray("files") : new JSONArray();

            List<String> argv = new ArrayList<>(4 + arr.length());
            argv.add("sh");
            argv.add("-c");
            String script = "gf=\"$1\"; ver=\"$2\"; shift 2\n"
                    + "res=\"$gf/.res\"\n"
                    + "bakroot=\"$gf/.vi-android-backup-$ver\"\n"
                    + "[ -d \"$gf\" ] && echo \"DIR=1\" || echo \"DIR=0\"\n"
                    + "[ -d \"$res\" ] && echo \"RES=1\" || echo \"RES=0\"\n"
                    + "det=\"\"\n"
                    + "for f in \"$res/raw_base_package/ManifestFiles\"/0release_raw_base_package_*.bytes; do\n"
                    + "  [ -f \"$f\" ] || continue\n"
                    + "  det=\"${f##*/}\"; det=\"${det#0release_raw_base_package_}\"; det=\"${det%.bytes}\"; break\n"
                    + "done\n"
                    + "echo \"DET=$det\"\n"
                    + "if [ -n \"$ver\" ] && [ -f \"$res/raw_base_package/ManifestFiles/0release_raw_base_package_${ver}.bytes\" ]; then echo \"MF=1\"; else echo \"MF=0\"; fi\n"
                    + "fsize() { (stat -c %s \"$1\" 2>/dev/null || wc -c < \"$1\") | tr -d ' \\t\\r\\n'; }\n"
                    + "fsha() { sha256sum \"$1\" | while read h _; do echo \"$h\"; break; done | tr 'A-Z' 'a-z'; }\n"
                    + "i=0\n"
                    + "for rel in \"$@\"; do\n"
                    + "  p=\"$res/$rel\"\n"
                    + "  if [ -f \"$p\" ]; then\n"
                    + "    ds=$(fsize \"$p\")\n"
                    + "    dh=$(fsha \"$p\")\n"
                    + "    echo \"D|$i|1|$ds|$dh\"\n"
                    + "  else\n"
                    + "    echo \"D|$i|0|0|\"\n"
                    + "  fi\n"
                    + "  found_bak=0\n"
                    + "  for d in \"$bakroot\" \"$gf/.vi-android-dynamic-backup-$ver\" \"$gf\"/.vi-android-backup-* \"$gf\"/.vi-android-*-backup*; do\n"
                    + "    [ -d \"$d\" ] || continue\n"
                    + "    c=\"$d/$rel\"\n"
                    + "    if [ -f \"$c\" ]; then\n"
                    + "      bs=$(fsize \"$c\")\n"
                    + "      bh=$(fsha \"$c\")\n"
                    + "      echo \"B|$i|1|$bs|$bh\"\n"
                    + "      found_bak=1\n"
                    + "    fi\n"
                    + "  done\n"
                    + "  if [ \"$found_bak\" -eq 0 ]; then\n"
                    + "    echo \"B|$i|0|0|\"\n"
                    + "  fi\n"
                    + "  i=$((i + 1))\n"
                    + "done\n";
            argv.add(script);
            argv.add("sh");
            argv.add(gameFilesDir);
            argv.add(targetVer);
            for (int i = 0; i < arr.length(); i++) {
                argv.add(arr.getJSONObject(i).getString("relative_path").replace('\\', '/'));
            }

            ExecResult res = exec(argv.toArray(new String[0]));
            if (res.exitCode != 0) {
                String msg = res.stderr.trim().isEmpty() ? ("Shell exit " + res.exitCode) : res.stderr.trim();
                return new JSONObject().put("error", msg).toString();
            }

            boolean dirExists = false;
            boolean resExists = false;
            boolean mfMatched = false;
            String detVer = "";
            Map<Integer, String[]> destMap = new HashMap<>();
            Map<Integer, List<String[]>> bakMap = new HashMap<>();

            for (String rawLine : res.stdout.split("\n")) {
                String line = rawLine.trim();
                if (line.equals("DIR=1")) dirExists = true;
                else if (line.equals("RES=1")) resExists = true;
                else if (line.equals("MF=1")) mfMatched = true;
                else if (line.startsWith("DET=")) detVer = line.substring(4);
                else if (line.startsWith("D|") || line.startsWith("B|")) {
                    String[] parts = line.split("\\|", -1);
                    if (parts.length >= 5) {
                        int idx = Integer.parseInt(parts[1]);
                        if (parts[0].equals("D")) {
                            destMap.put(idx, parts);
                        } else {
                            List<String[]> list = bakMap.get(idx);
                            if (list == null) {
                                list = new ArrayList<>();
                                bakMap.put(idx, list);
                            }
                            list.add(parts);
                        }
                    }
                }
            }

            JSONObject out = new JSONObject();
            out.put("files_dir_exists", dirExists);
            out.put("res_exists", resExists);
            out.put("detected_version", detVer);
            JSONObject vs = probeVersionState(gameFilesDir, supportedVer);
            out.put("supported_version", vs.optString("supported_version", ""));
            out.put("version_state", vs.optString("version_state", "unreadable"));
            out.put("manifest_count", vs.optInt("manifest_count", 0));
            out.put("manifest_hash_ok", vs.optBoolean("manifest_hash_ok", false));
            out.put("temp_file_count", vs.optInt("temp_file_count", 0));
            if (!hasManifest) {
                return out.toString();
            }

            out.put("target_version", targetVer);
            out.put("manifest_matched", mfMatched);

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

                boolean hasBak = false;
                List<String[]> bList = bakMap.get(i);
                if (bList != null) {
                    for (String[] b : bList) {
                        if ("1".equals(b[2])) {
                            long bSize = parseLongSafe(b[3], -1);
                            String bHash = b[4].trim().toLowerCase(Locale.ROOT);
                            if (bSize == size && bHash.equals(srcSha)) {
                                hasBak = true;
                                break;
                            }
                        }
                    }
                }
                if (hasBak) {
                    backupCount++;
                }

                boolean isOrig = false;
                long dSize = 0L;
                String dHash = "";
                String[] d = destMap.get(i);
                if (d == null || !"1".equals(d[2])) {
                    missingCount++;
                } else {
                    dSize = parseLongSafe(d[3], -1);
                    dHash = d[4].trim().toLowerCase(Locale.ROOT);
                    if (dSize != size) {
                        mismatchCount++;
                        if (!hasBak) mismatchNoBackupCount++;
                        mismatches.put(BaselineRecoveryHelper.makeMismatchEntry(
                                rel, size, srcSha, dSize, dHash, hasBak));
                    } else if (dHash.equals(tgtSha)) {
                        viCount++;
                    } else if ((!perfSha.isEmpty() && dHash.equals(perfSha)) || (!perfAltSha.isEmpty() && dHash.equals(perfAltSha))) {
                        viCount++;
                        perfCount++;
                    } else if (dHash.equals(srcSha)) {
                        origCount++;
                        isOrig = true;
                    } else {
                        mismatchCount++;
                        if (!hasBak) mismatchNoBackupCount++;
                        mismatches.put(BaselineRecoveryHelper.makeMismatchEntry(
                                rel, size, srcSha, dSize, dHash, hasBak));
                    }
                }
                if (!isOrig && !hasBak) {
                    missingBackups.put(BaselineRecoveryHelper.makeMismatchEntry(
                            rel, size, srcSha, dSize, dHash, false));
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
            try {
                return new JSONObject().put("error", String.valueOf(t.getMessage())).toString();
            } catch (Throwable ignored) {
                return "{\"error\":\"probe error\"}";
            }
        }
    }

    static String installFromStaging(String stagingDir, String gameFilesDir, String manifestJson) {
        try {
            JSONObject plan = new JSONObject(manifestJson);
            String targetVer = plan.getString("resource_version");
            JSONArray arr = plan.getJSONArray("files");
            boolean allowLegacy = plan.optBoolean("_allow_legacy", false);
            boolean restoreOnly = plan.optBoolean("_restore_only", false);
            String demoCrcSkipRel = plan.optString("_demo_crc_skip_rel", "").replace('\\', '/');
            String supportedVer = plan.optString("supported_resource_version", targetVer);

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
                ExecResult mfChk = exec("sh", "-c",
                        "[ -f \"$1/.res/raw_base_package/ManifestFiles/0release_raw_base_package_${2}.bytes\" ] && echo OK || echo MISS",
                        "sh", gameFilesDir, targetVer);
                if (mfChk.exitCode != 0 || !mfChk.stdout.trim().equals("OK")) {
                    String found = detectResVersion(gameFilesDir);
                    return "ERR:Phiên bản tài nguyên game không khớp (cần " + targetVer
                            + ", trên máy là " + (found.isEmpty() ? "chưa tải" : found) + ")";
                }
            }

            // Step 1: Verify mọi file staged trước khi đụng vào dữ liệu game.
            // CRC32 phải khớp field crc32 của manifest — tuyệt đối không ép cài bundle lệch CRC.
            File stDir = new File(stagingDir);
            List<File> stagedFiles = new ArrayList<>(arr.length());
            List<File> cleanStagedFiles = new ArrayList<>(arr.length());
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
                    cleanStagedFiles.add(cleanStaged);
                } else {
                    cleanStagedFiles.add(null);
                }

                if (restoreOnly) {
                    stagedFiles.add(null);
                    crcBadList.add(Boolean.FALSE);
                    continue;
                }

                File staged = new File(stDir, rel);
                if (!staged.isFile()) staged = new File(stDir, "android_game/" + rel);
                if (!staged.isFile()) staged = new File(stDir, "android_perf/" + rel);
                if (!staged.isFile()) staged = new File(stDir, "android_deblur/" + rel);
                if (!staged.isFile() || staged.length() != size || !sha256File(staged).equals(tgtSha)) {
                    if (legacy) {
                        stagedFiles.add(null);
                        crcBadList.add(Boolean.TRUE);
                        continue;
                    }
                    return "ERR:Gói tải về bị lỗi hoặc thiếu file: " + rel;
                }
                long wantCrc = item.optLong("crc32", -1L);
                boolean crcBad = wantCrc >= 0 && crc32File(staged) != wantCrc;
                if (!demoCrcSkipRel.isEmpty() && demoCrcSkipRel.equals(rel)) crcBad = true;
                if (crcBad && !legacy) {
                    return "ERR:CRC không khớp manifest, từ chối cài: " + rel;
                }
                stagedFiles.add(staged);
                crcBadList.add(crcBad);
            }

            // Step 2: Backup originals (tìm trong mọi thư mục backup hoặc __clean) & write atomically as UID 2000
            String script = "set -e\n"
                    + "gf=\"$1\"; ver=\"$2\"; rel=\"$3\"; stg=\"$4\"; src_sha=\"$5\"; tgt_sha=\"$6\"; exp_sz=\"$7\"; alt_sha=\"$8\"; skip_mode=\"$9\"; alt_sha2=\"${10}\"; clean_stg=\"${11}\"; restore_only=\"${12}\"\n"
                    + "dest=\"$gf/.res/$rel\"\n"
                    + "bak=\"$gf/.vi-android-backup-$ver/$rel\"\n"
                    + "fsize() { (stat -c %s \"$1\" 2>/dev/null || wc -c < \"$1\") | tr -d ' \\t\\r\\n'; }\n"
                    + "fsha() { sha256sum \"$1\" | while read h _; do echo \"$h\"; break; done | tr 'A-Z' 'a-z'; }\n"
                    + "find_clean_bak() {\n"
                    + "  for d in \"$gf/.vi-android-backup-$ver\" \"$gf/.vi-android-dynamic-backup-$ver\" \"$gf\"/.vi-android-backup-* \"$gf\"/.vi-android-*-backup*; do\n"
                    + "    [ -d \"$d\" ] || continue\n"
                    + "    c=\"$d/$rel\"\n"
                    + "    if [ -f \"$c\" ] && [ \"$(fsize \"$c\")\" = \"$exp_sz\" ] && [ \"$(fsha \"$c\")\" = \"$src_sha\" ]; then\n"
                    + "      echo \"$c\"; return 0\n"
                    + "    fi\n"
                    + "  done\n"
                    + "  return 0\n"
                    + "}\n"
                    + "ensure_bak_from() {\n"
                    + "  src_c=\"$1\"\n"
                    + "  if [ -f \"$bak\" ] && [ \"$(fsize \"$bak\")\" = \"$exp_sz\" ] && [ \"$(fsha \"$bak\")\" = \"$src_sha\" ]; then\n"
                    + "    return 0\n"
                    + "  fi\n"
                    + "  mkdir -p \"${bak%/*}\"\n"
                    + "  cp -f \"$src_c\" \"$bak\" || return 1\n"
                    + "  [ \"$(fsize \"$bak\")\" = \"$exp_sz\" ] && [ \"$(fsha \"$bak\")\" = \"$src_sha\" ]\n"
                    + "}\n"
                    + "atomic_write() {\n"
                    + "  src_w=\"$1\"; want_sha=\"$2\"\n"
                    + "  mkdir -p \"${dest%/*}\"\n"
                    + "  tmp=\"${dest}.vitmp\"\n"
                    + "  cp -f \"$src_w\" \"$tmp\" || { rm -f \"$tmp\"; echo \"ERR:CPTMP\"; exit 1; }\n"
                    + "  [ \"$(fsize \"$tmp\")\" = \"$exp_sz\" ] && [ \"$(fsha \"$tmp\")\" = \"$want_sha\" ] || { rm -f \"$tmp\"; echo \"ERR:TMPSHA\"; exit 1; }\n"
                    + "  mv -f \"$tmp\" \"$dest\" || { rm -f \"$dest\" && mv -f \"$tmp\" \"$dest\"; } || { cp -f \"$src_w\" \"$dest\" && rm -f \"$tmp\"; }\n"
                    + "  [ \"$(fsize \"$dest\")\" = \"$exp_sz\" ] && [ \"$(fsha \"$dest\")\" = \"$want_sha\" ] || { echo \"ERR:FINALSHA\"; exit 1; }\n"
                    + "}\n"
                    + "if [ \"$restore_only\" = \"1\" ]; then\n"
                    + "  clean_src=\"\"\n"
                    + "  if [ -n \"$clean_stg\" ] && [ -f \"$clean_stg\" ] && [ \"$(fsize \"$clean_stg\")\" = \"$exp_sz\" ] && [ \"$(fsha \"$clean_stg\")\" = \"$src_sha\" ]; then\n"
                    + "    clean_src=\"$clean_stg\"\n"
                    + "  else\n"
                    + "    clean_src=$(find_clean_bak)\n"
                    + "  fi\n"
                    + "  [ -n \"$clean_src\" ] || { echo \"OK:SKIP\"; exit 0; }\n"
                    + "  ensure_bak_from \"$clean_src\" || { echo \"ERR:BAKFAIL\"; exit 1; }\n"
                    + "  if [ -f \"$dest\" ] && [ \"$(fsize \"$dest\")\" = \"$exp_sz\" ] && [ \"$(fsha \"$dest\")\" = \"$src_sha\" ]; then\n"
                    + "    echo \"OK:SKIP\"; exit 0\n"
                    + "  fi\n"
                    + "  atomic_write \"$clean_src\" \"$src_sha\"\n"
                    + "  echo \"OK:WRITTEN\"; exit 0\n"
                    + "fi\n"
                    + "if [ ! -f \"$dest\" ]; then\n"
                    + "  if [ -n \"$clean_stg\" ] && [ -f \"$clean_stg\" ] && [ \"$(fsize \"$clean_stg\")\" = \"$exp_sz\" ] && [ \"$(fsha \"$clean_stg\")\" = \"$src_sha\" ]; then\n"
                    + "    ensure_bak_from \"$clean_stg\" || { echo \"ERR:BAKFAIL\"; exit 1; }\n"
                    + "    cur=\"$src_sha\"\n"
                    + "  else\n"
                    + "    [ \"$skip_mode\" = \"1\" ] && { echo \"SKIP:MISSING\"; exit 0; }\n"
                    + "    echo \"ERR:MISSING\"; exit 1\n"
                    + "  fi\n"
                    + "else\n"
                    + "  cur=$(fsha \"$dest\")\n"
                    + "fi\n"
                    + "if [ \"$cur\" = \"$src_sha\" ]; then\n"
                    + "  ensure_bak_from \"$dest\" || { [ \"$skip_mode\" = \"1\" ] && { echo \"SKIP:BAKFAIL\"; exit 0; }; echo \"ERR:BAKFAIL\"; exit 1; }\n"
                    + "else\n"
                    + "  clean_src=$(find_clean_bak)\n"
                    + "  if [ -z \"$clean_src\" ] && [ -n \"$clean_stg\" ] && [ -f \"$clean_stg\" ] && [ \"$(fsize \"$clean_stg\")\" = \"$exp_sz\" ] && [ \"$(fsha \"$clean_stg\")\" = \"$src_sha\" ]; then\n"
                    + "    clean_src=\"$clean_stg\"\n"
                    + "  fi\n"
                    + "  if [ -n \"$clean_src\" ]; then\n"
                    + "    ensure_bak_from \"$clean_src\" || { [ \"$skip_mode\" = \"1\" ] && { echo \"SKIP:BAKFAIL\"; exit 0; }; echo \"ERR:BAKFAIL\"; exit 1; }\n"
                    + "  elif [ \"$cur\" != \"$tgt_sha\" ] && { [ -z \"$alt_sha\" ] || [ \"$cur\" != \"$alt_sha\" ]; } && { [ -z \"$alt_sha2\" ] || [ \"$cur\" != \"$alt_sha2\" ]; }; then\n"
                    + "    [ \"$skip_mode\" = \"1\" ] && { echo \"SKIP:MISMATCH\"; exit 0; }\n"
                    + "    echo \"ERR:MISMATCH:$cur\"; exit 1\n"
                    + "  fi\n"
                    + "fi\n"
                    + "if [ \"$cur\" = \"$tgt_sha\" ]; then echo \"OK:SKIP\"; exit 0; fi\n"
                    + "atomic_write \"$stg\" \"$tgt_sha\"\n"
                    + "echo \"OK:WRITTEN\"\n";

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
                File staged = stagedFiles.get(i);
                File cleanStaged = cleanStagedFiles.get(i);
                boolean crcBad = Boolean.TRUE.equals(crcBadList.get(i));

                if (!restoreOnly && legacy) {
                    String why = null;
                    if (staged == null) why = "file trong gói bị lỗi/thiếu";
                    else if (crcBad) why = "CRC không khớp manifest";
                    if (why != null) {
                        android.util.Log.w("AzurVI", "SKIP(legacy) " + rel + " — " + why);
                        skipped++;
                        continue;
                    }
                }

                ExecResult r = exec("sh", "-c", script, "sh",
                        gameFilesDir, targetVer, rel,
                        staged != null ? staged.getAbsolutePath() : "",
                        srcSha, tgtSha, Long.toString(size), altSha,
                        legacy ? "1" : "0", altSha2,
                        cleanStaged != null ? cleanStaged.getAbsolutePath() : "",
                        restoreOnly ? "1" : "0");
                String out = r.stdout.trim();
                if (out.startsWith("SKIP:")) {
                    android.util.Log.w("AzurVI", "SKIP(legacy) " + rel + " — " + out.substring(5));
                    skipped++;
                    continue;
                }
                if (out.equals("OK:SKIP")) {
                    skipped++;
                    continue;
                }
                if (r.exitCode != 0 || !out.startsWith("OK:")) {
                    if (out.contains("ERR:MISSING")) {
                        return "ERR:Game chưa tải đủ file này (hãy vào game tải full data trước): " + rel;
                    }
                    int mmIdx = out.indexOf("ERR:MISMATCH");
                    if (mmIdx >= 0) {
                        String curSha = "";
                        String tail = out.substring(mmIdx + "ERR:MISMATCH".length());
                        if (tail.startsWith(":")) {
                            curSha = tail.substring(1).split("\\s+")[0].trim();
                        }
                        return BaselineRecoveryHelper.formatBaselineMismatchToken(rel, curSha, srcSha);
                    }
                    if (out.contains("ERR:BAKFAIL") || out.contains("ERR:BAKSHA")) {
                        return "ERR:Lỗi tạo backup cho " + rel;
                    }
                    if (out.contains("ERR:TMPSHA")) {
                        return "ERR:Kiểm tra SHA-256 sau khi ghi tạm thất bại: " + rel;
                    }
                    if (out.contains("ERR:FINALSHA")) {
                        return "ERR:Kiểm tra SHA-256 cuối thất bại: " + rel;
                    }
                    String detail = !out.isEmpty() ? out : r.stderr.trim();
                    return "ERR:Lỗi chép file " + rel + (detail.isEmpty() ? "" : " (" + detail + ")");
                }
                written++;
            }
            return legacy ? ("OK:" + written + ":" + skipped) : ("OK:" + written);
        } catch (Throwable t) {
            return "ERR:" + t.getMessage();
        }
    }

    static String restoreFromBackup(String gameFilesDir, String manifestJson) {
        try {
            JSONObject plan = new JSONObject(manifestJson);
            String targetVer = plan.getString("resource_version");
            JSONArray arr = plan.getJSONArray("files");

            // Step 1: Verify every backup file first via probe across versioned backup folders
            String verifyScript = "gf=\"$1\"; ver=\"$2\"; rel=\"$3\"; src_sha=\"$4\"; exp_sz=\"$5\"\n"
                    + "found=0\n"
                    + "for d in \"$gf/.vi-android-backup-$ver\" \"$gf/.vi-android-dynamic-backup-$ver\" \"$gf\"/.vi-android-backup-* \"$gf\"/.vi-android-*-backup*; do\n"
                    + "  bak=\"$d/$rel\"\n"
                    + "  [ -f \"$bak\" ] || continue\n"
                    + "  bs=$(stat -c %s \"$bak\" 2>/dev/null || wc -c < \"$bak\")\n"
                    + "  [ \"$bs\" = \"$exp_sz\" ] || continue\n"
                    + "  bh=$(sha256sum \"$bak\" | while read h _; do echo \"$h\"; break; done)\n"
                    + "  if [ \"$bh\" = \"$src_sha\" ]; then found=1; break; fi\n"
                    + "done\n"
                    + "[ \"$found\" -eq 1 ] && echo \"OK\" || { echo \"MISS\"; exit 1; }\n";

            // Chỉ khôi phục file có backup hợp lệ. File bị skip ở legacy vốn đã là bản gốc.
            List<Integer> restorable = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject item = arr.getJSONObject(i);
                String rel = item.getString("relative_path").replace('\\', '/');
                long size = item.getLong("size");
                String srcSha = item.getString("source_sha256").toLowerCase(Locale.ROOT);
                ExecResult r = exec("sh", "-c", verifyScript, "sh",
                        gameFilesDir, targetVer, rel, srcSha, Long.toString(size));
                if (r.exitCode != 0 || !r.stdout.trim().equals("OK")) {
                    android.util.Log.w("AzurVI", "RESTORE skip (không có backup hợp lệ): " + rel);
                    continue;
                }
                restorable.add(i);
            }
            if (restorable.isEmpty()) {
                return "ERR:Không có file backup hợp lệ để khôi phục.";
            }

            // Step 2: Restore atomically from matching backup folder
            String restoreScript = "set -e\n"
                    + "gf=\"$1\"; ver=\"$2\"; rel=\"$3\"; src_sha=\"$4\"\n"
                    + "bak=\"\"\n"
                    + "for d in \"$gf/.vi-android-backup-$ver\" \"$gf/.vi-android-dynamic-backup-$ver\" \"$gf\"/.vi-android-backup-* \"$gf\"/.vi-android-*-backup*; do\n"
                    + "  cand=\"$d/$rel\"\n"
                    + "  [ -f \"$cand\" ] || continue\n"
                    + "  bh=$(sha256sum \"$cand\" | while read h _; do echo \"$h\"; break; done)\n"
                    + "  if [ \"$bh\" = \"$src_sha\" ]; then bak=\"$cand\"; break; fi\n"
                    + "done\n"
                    + "[ -n \"$bak\" ] || { echo \"ERR:MISS\"; exit 1; }\n"
                    + "dest=\"$gf/.res/$rel\"\n"
                    + "mkdir -p \"${dest%/*}\"\n"
                    + "tmp=\"${dest}.vitmp\"\n"
                    + "cp -f \"$bak\" \"$tmp\" || { rm -f \"$tmp\"; echo \"ERR:CP\"; exit 1; }\n"
                    + "mv -f \"$tmp\" \"$dest\" || { rm -f \"$dest\" && mv -f \"$tmp\" \"$dest\"; } || { cp -f \"$bak\" \"$dest\" && rm -f \"$tmp\"; }\n"
                    + "fh=$(sha256sum \"$dest\" | while read h _; do echo \"$h\"; break; done)\n"
                    + "[ \"$fh\" = \"$src_sha\" ] && echo \"OK\" || { echo \"ERR:SHA\"; exit 1; }\n";

            for (int i : restorable) {
                JSONObject item = arr.getJSONObject(i);
                String rel = item.getString("relative_path").replace('\\', '/');
                String srcSha = item.getString("source_sha256").toLowerCase(Locale.ROOT);
                ExecResult r = exec("sh", "-c", restoreScript, "sh",
                        gameFilesDir, targetVer, rel, srcSha);
                if (r.exitCode != 0 || !r.stdout.trim().equals("OK")) {
                    return "ERR:Khôi phục thất bại cho " + rel;
                }
            }
            return "OK:" + restorable.size();
        } catch (Throwable t) {
            return "ERR:" + t.getMessage();
        }
    }

    /** Liệt kê các pack .r lớn (>= minBytes) trong .res/<pkgName>/BundleFiles, sắp xếp từ lớn đến nhỏ. */
    static List<String> listLargePackFiles(String gameFilesDir, String pkgName, long minBytes) {
        List<String> out = new ArrayList<>();
        try {
            String script = "gf=\"$1\"; pkg=\"$2\"; min=\"$3\"\n"
                    + "dir=\"$gf/.res/$pkg/BundleFiles\"\n"
                    + "[ -d \"$dir\" ] || exit 0\n"
                    + "for f in $(ls -S \"$dir\"/*.r 2>/dev/null); do\n"
                    + "  [ -f \"$f\" ] || continue\n"
                    + "  sz=$(stat -c %s \"$f\" 2>/dev/null || wc -c < \"$f\")\n"
                    + "  if [ \"$sz\" -ge \"$min\" ] 2>/dev/null; then\n"
                    + "    sh=$(sha256sum \"$f\" | while read h _; do echo \"$h\"; break; done)\n"
                    + "    name=\"${f##*/}\"\n"
                    + "    printf '%s|%s|%s\\n' \"$pkg/BundleFiles/$name\" \"$sz\" \"$sh\"\n"
                    + "  fi\n"
                    + "done\n";
            ExecResult r = exec("sh", "-c", script, "sh", gameFilesDir, pkgName, Long.toString(minBytes));
            if (r.exitCode == 0) {
                for (String rawLine : r.stdout.split("\n")) {
                    String line = rawLine.trim();
                    if (!line.isEmpty() && line.contains("|")) out.add(line);
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    /**
     * Trích xuất file manifest 0release_<pkgName>_<version>.bytes (ưu tiên trong ManifestFiles/) ra file cục bộ.
     */
    static boolean copyPackageManifestToLocal(String gameFilesDir, String pkgName, String version, File localDest) {
        try {
            File parent = localDest.getParentFile();
            if (parent != null && !parent.isDirectory()) parent.mkdirs();
            if (localDest.exists()) localDest.delete();
            String script = "gf=\"$1\"; pkg=\"$2\"; ver=\"$3\"; dst=\"$4\"\n"
                    + "mfdir=\"$gf/.res/$pkg/ManifestFiles\"\n"
                    + "src=\"\"\n"
                    + "if [ -n \"$ver\" ] && [ -f \"$mfdir/0release_${pkg}_${ver}.bytes\" ]; then\n"
                    + "  src=\"$mfdir/0release_${pkg}_${ver}.bytes\"\n"
                    + "elif [ -n \"$ver\" ] && [ -f \"$gf/.res/$pkg/0release_${pkg}_${ver}.bytes\" ]; then\n"
                    + "  src=\"$gf/.res/$pkg/0release_${pkg}_${ver}.bytes\"\n"
                    + "else\n"
                    + "  for f in $(ls -t \"$mfdir\"/0release_\"$pkg\"_*.bytes \"$gf/.res/$pkg\"/0release_\"$pkg\"_*.bytes 2>/dev/null || true); do\n"
                    + "    [ -f \"$f\" ] && { src=\"$f\"; break; }\n"
                    + "  done\n"
                    + "fi\n"
                    + "[ -n \"$src\" ] || { echo 'ERR:MISSING'; exit 1; }\n"
                    + "cp -f \"$src\" \"$dst\" || { echo 'ERR:CP'; exit 1; }\n"
                    + "chmod 666 \"$dst\" 2>/dev/null || true\n"
                    + "echo 'OK'\n";
            ExecResult r = exec("sh", "-c", script, "sh", gameFilesDir, pkgName,
                    version == null ? "" : version.trim(), localDest.getAbsolutePath());
            return r.exitCode == 0 && r.stdout.trim().endsWith("OK") && localDest.isFile() && localDest.length() > 0;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void parseMMapPackStdout(String stdout, List<String> out) {
        if (stdout == null) return;
        for (String rawLine : stdout.split("\n")) {
            String line = rawLine.trim();
            if (!line.isEmpty() && line.contains("|")) out.add(line);
        }
    }

    private static void runMMapProbeBatch(String gameFilesDir, String pkgName, long minBytes,
                                          List<String> names, List<String> out) throws Exception {
        if (names == null || names.isEmpty()) return;
        List<String> argv = new ArrayList<>(6 + names.size());
        argv.add("sh");
        argv.add("-c");
        String script = "gf=\"$1\"; pkg=\"$2\"; min=\"$3\"; shift 3\n"
                + "dir=\"$gf/.res/$pkg/BundleFiles\"\n"
                + "[ -d \"$dir\" ] || exit 0\n"
                + "for name in \"$@\"; do\n"
                + "  f=\"$dir/$name\"\n"
                + "  [ -f \"$f\" ] || continue\n"
                + "  sz=$(stat -c %s \"$f\" 2>/dev/null || wc -c < \"$f\")\n"
                + "  if [ \"$sz\" -ge \"$min\" ] 2>/dev/null; then\n"
                + "    hd=$(od -An -tx1 -N8 \"$f\" 2>/dev/null | tr -d ' \\t\\r\\n')\n"
                + "    [ \"$hd\" = \"0100000010100000\" ] || continue\n"
                + "    sh=$(sha256sum \"$f\" | while read h _; do echo \"$h\"; break; done)\n"
                + "    printf '%s|%s|%s\\n' \"$pkg/BundleFiles/$name\" \"$sz\" \"$sh\"\n"
                + "  fi\n"
                + "done\n";
        argv.add(script);
        argv.add("sh");
        argv.add(gameFilesDir);
        argv.add(pkgName);
        argv.add(Long.toString(minBytes));
        argv.addAll(names);
        ExecResult r = exec(argv.toArray(new String[0]));
        if (r.exitCode == 0) {
            parseMMapPackStdout(r.stdout, out);
        }
    }

    /**
     * Liệt kê pack .r MMap (>= minBytes) theo thứ tự ưu tiên từ manifest đang active (chỉ hash sau khi khớp header MMap).
     * Fallback về ls -t (mới nhất trước) nếu không đọc được manifest hoặc không tìm thấy file nào khớp manifest.
     */
    static List<String> listActiveMMapPacks(String gameFilesDir, String pkgName,
                                            List<String> activeNamesOrdered, long minBytes) {
        List<String> out = new ArrayList<>();
        try {
            if (activeNamesOrdered != null && !activeNamesOrdered.isEmpty()) {
                int firstEnd = Math.min(32, activeNamesOrdered.size());
                runMMapProbeBatch(gameFilesDir, pkgName, minBytes, activeNamesOrdered.subList(0, firstEnd), out);
                if (!out.isEmpty()) return out;

                for (int start = firstEnd; start < activeNamesOrdered.size(); start += 200) {
                    int end = Math.min(start + 200, activeNamesOrdered.size());
                    runMMapProbeBatch(gameFilesDir, pkgName, minBytes, activeNamesOrdered.subList(start, end), out);
                    if (!out.isEmpty()) return out;
                }
            }

            String fallbackScript = "gf=\"$1\"; pkg=\"$2\"; min=\"$3\"\n"
                    + "dir=\"$gf/.res/$pkg/BundleFiles\"\n"
                    + "cd \"$dir\" 2>/dev/null || exit 0\n"
                    + "for name in $(ls -t 2>/dev/null || true); do\n"
                    + "  case \"$name\" in *.r) ;; *) continue;; esac\n"
                    + "  f=\"$dir/$name\"\n"
                    + "  [ -f \"$f\" ] || continue\n"
                    + "  sz=$(stat -c %s \"$f\" 2>/dev/null || wc -c < \"$f\")\n"
                    + "  if [ \"$sz\" -ge \"$min\" ] 2>/dev/null; then\n"
                    + "    hd=$(od -An -tx1 -N8 \"$f\" 2>/dev/null | tr -d ' \\t\\r\\n')\n"
                    + "    [ \"$hd\" = \"0100000010100000\" ] || continue\n"
                    + "    sh=$(sha256sum \"$f\" | while read h _; do echo \"$h\"; break; done)\n"
                    + "    printf '%s|%s|%s\\n' \"$pkg/BundleFiles/$name\" \"$sz\" \"$sh\"\n"
                    + "  fi\n"
                    + "done\n";
            ExecResult r = exec("sh", "-c", fallbackScript, "sh", gameFilesDir, pkgName, Long.toString(minBytes));
            if (r.exitCode == 0) {
                parseMMapPackStdout(r.stdout, out);
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    static String[] probeGameFileStat(String gameFilesDir, String relInsideFiles) {
        try {
            String script = "p=\"$1/$2\"\n"
                    + "[ -f \"$p\" ] || { echo '0|'; exit 0; }\n"
                    + "sz=$(stat -c %s \"$p\" 2>/dev/null || wc -c < \"$p\")\n"
                    + "sh=$(sha256sum \"$p\" | while read h _; do echo \"$h\"; break; done)\n"
                    + "printf '%s|%s\\n' \"$sz\" \"$sh\"\n";
            ExecResult r = exec("sh", "-c", script, "sh", gameFilesDir, relInsideFiles);
            if (r.exitCode == 0) {
                String[] parts = r.stdout.trim().split("\\|", -1);
                if (parts.length >= 2) return new String[]{parts[0].trim(), parts[1].trim().toLowerCase(Locale.ROOT)};
            }
        } catch (Throwable ignored) {
        }
        return new String[]{"0", ""};
    }

    static List<String> listSiblingBackupCandidateDirs(String gameFilesDir) {
        List<String> out = new ArrayList<>();
        try {
            String script = "gf=\"$1\"\n"
                    + "for d in $(ls -dt \"$gf\"/.vi-android-*-backup* \"$gf\"/.zhcn-*-backup* 2>/dev/null); do\n"
                    + "  [ -d \"$d\" ] && printf '%s\\n' \"${d#$gf/}\"\n"
                    + "done\n";
            ExecResult r = exec("sh", "-c", script, "sh", gameFilesDir);
            if (r.exitCode == 0) {
                for (String rawLine : r.stdout.split("\n")) {
                    String line = rawLine.trim();
                    if (!line.isEmpty()) out.add(line);
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    static void copyGameRelativeToLocal(String gameFilesDir, String relInsideFiles, File localDest) throws Exception {
        File parent = localDest.getParentFile();
        if (parent != null && !parent.isDirectory()) parent.mkdirs();
        if (localDest.exists()) localDest.delete();
        String script = "set -e\n"
                + "src=\"$1/$2\"; dst=\"$3\"\n"
                + "[ -f \"$src\" ] || { echo 'ERR:MISSING'; exit 1; }\n"
                + "cp -f \"$src\" \"$dst\" || { echo 'ERR:CP'; exit 1; }\n"
                + "chmod 666 \"$dst\" 2>/dev/null || true\n"
                + "echo 'OK'\n";
        ExecResult r = exec("sh", "-c", script, "sh", gameFilesDir, relInsideFiles, localDest.getAbsolutePath());
        if (r.exitCode != 0 || !r.stdout.trim().endsWith("OK") || !localDest.isFile()) {
            throw new IOException("Không thể đọc file game qua Shizuku: " + relInsideFiles
                    + " (" + (r.stdout + " " + r.stderr).trim() + ")");
        }
    }

    static void installDynamicDeblurFile(
            String gameFilesDir, String ver, String relUnderRes,
            File cleanBackupLocal, File stagedPatchedLocal,
            String origSha, long expSize, String patchedSha) throws Exception {
        String script = "set -e\n"
                + "gf=\"$1\"; ver=\"$2\"; rel=\"$3\"; cln=\"$4\"; stg=\"$5\"; src_sha=\"$6\"; tgt_sha=\"$7\"; exp_sz=\"$8\"\n"
                + "bak=\"$gf/.vi-android-dynamic-deblur-backup-$ver/$rel\"\n"
                + "dest=\"$gf/.res/$rel\"\n"
                + "need_bak=1\n"
                + "if [ -f \"$bak\" ]; then\n"
                + "  bh=$(sha256sum \"$bak\" | while read h _; do echo \"$h\"; break; done)\n"
                + "  [ \"$bh\" = \"$src_sha\" ] && need_bak=0\n"
                + "fi\n"
                + "if [ \"$need_bak\" -eq 1 ]; then\n"
                + "  mkdir -p \"${bak%/*}\"\n"
                + "  cp -f \"$cln\" \"$bak\" || { echo 'ERR:BAKCP'; exit 1; }\n"
                + "  bh=$(sha256sum \"$bak\" | while read h _; do echo \"$h\"; break; done)\n"
                + "  [ \"$bh\" = \"$src_sha\" ] || { rm -f \"$bak\"; echo 'ERR:BAKSHA'; exit 1; }\n"
                + "fi\n"
                + "mkdir -p \"${dest%/*}\"\n"
                + "tmp=\"${dest}.vitmp\"\n"
                + "cp -f \"$stg\" \"$tmp\" || { rm -f \"$tmp\"; echo 'ERR:CPTMP'; exit 1; }\n"
                + "ts=$(stat -c %s \"$tmp\" 2>/dev/null || wc -c < \"$tmp\")\n"
                + "th=$(sha256sum \"$tmp\" | while read h _; do echo \"$h\"; break; done)\n"
                + "[ \"$ts\" = \"$exp_sz\" ] && [ \"$th\" = \"$tgt_sha\" ] || { rm -f \"$tmp\"; echo 'ERR:TMPSHA'; exit 1; }\n"
                + "mv -f \"$tmp\" \"$dest\" || { rm -f \"$dest\" && mv -f \"$tmp\" \"$dest\"; } || { cp -f \"$stg\" \"$dest\" && rm -f \"$tmp\"; }\n"
                + "chmod 666 \"$dest\" 2>/dev/null || true\n"
                + "fs=$(stat -c %s \"$dest\" 2>/dev/null || wc -c < \"$dest\")\n"
                + "fh=$(sha256sum \"$dest\" | while read h _; do echo \"$h\"; break; done)\n"
                + "[ \"$fs\" = \"$exp_sz\" ] && [ \"$fh\" = \"$tgt_sha\" ] || { echo 'ERR:FINALSHA'; exit 1; }\n"
                + "echo 'OK'\n";
        ExecResult r = exec("sh", "-c", script, "sh",
                gameFilesDir, ver, relUnderRes,
                cleanBackupLocal.getAbsolutePath(), stagedPatchedLocal.getAbsolutePath(),
                origSha.toLowerCase(Locale.ROOT), patchedSha.toLowerCase(Locale.ROOT), Long.toString(expSize));
        String out = r.stdout.trim();
        if (r.exitCode != 0 || !out.endsWith("OK")) {
            throw new IOException("Ghi file Uncensored động thất bại (" + relUnderRes + "): " + (!out.isEmpty() ? out : r.stderr.trim()));
        }
    }

    static void installDynamicFile(
            String gameFilesDir, String liveVer, String relUnderRes,
            File cleanBackupLocal, File stagedPatchedLocal,
            String origSha, long expSize, String patchedSha) throws Exception {
        String script = "set -e\n"
                + "gf=\"$1\"; ver=\"$2\"; rel=\"$3\"; cln=\"$4\"; stg=\"$5\"; src_sha=\"$6\"; tgt_sha=\"$7\"; exp_sz=\"$8\"\n"
                + "bak=\"$gf/.vi-android-dynamic-backup-$ver/$rel\"\n"
                + "dest=\"$gf/.res/$rel\"\n"
                + "need_bak=1\n"
                + "if [ -f \"$bak\" ]; then\n"
                + "  bh=$(sha256sum \"$bak\" | while read h _; do echo \"$h\"; break; done)\n"
                + "  [ \"$bh\" = \"$src_sha\" ] && need_bak=0\n"
                + "fi\n"
                + "if [ \"$need_bak\" -eq 1 ]; then\n"
                + "  mkdir -p \"${bak%/*}\"\n"
                + "  cp -f \"$cln\" \"$bak\" || { echo 'ERR:BAKCP'; exit 1; }\n"
                + "  bh=$(sha256sum \"$bak\" | while read h _; do echo \"$h\"; break; done)\n"
                + "  [ \"$bh\" = \"$src_sha\" ] || { rm -f \"$bak\"; echo 'ERR:BAKSHA'; exit 1; }\n"
                + "fi\n"
                + "mkdir -p \"${dest%/*}\"\n"
                + "tmp=\"${dest}.vitmp\"\n"
                + "cp -f \"$stg\" \"$tmp\" || { rm -f \"$tmp\"; echo 'ERR:CPTMP'; exit 1; }\n"
                + "ts=$(stat -c %s \"$tmp\" 2>/dev/null || wc -c < \"$tmp\")\n"
                + "th=$(sha256sum \"$tmp\" | while read h _; do echo \"$h\"; break; done)\n"
                + "[ \"$ts\" = \"$exp_sz\" ] && [ \"$th\" = \"$tgt_sha\" ] || { rm -f \"$tmp\"; echo 'ERR:TMPSHA'; exit 1; }\n"
                + "mv -f \"$tmp\" \"$dest\" || { rm -f \"$dest\" && mv -f \"$tmp\" \"$dest\"; } || { cp -f \"$stg\" \"$dest\" && rm -f \"$tmp\"; }\n"
                + "chmod 666 \"$dest\" 2>/dev/null || true\n"
                + "fs=$(stat -c %s \"$dest\" 2>/dev/null || wc -c < \"$dest\")\n"
                + "fh=$(sha256sum \"$dest\" | while read h _; do echo \"$h\"; break; done)\n"
                + "[ \"$fs\" = \"$exp_sz\" ] && [ \"$fh\" = \"$tgt_sha\" ] || { echo 'ERR:FINALSHA'; exit 1; }\n"
                + "echo 'OK'\n";
        ExecResult r = exec("sh", "-c", script, "sh",
                gameFilesDir, liveVer, relUnderRes,
                cleanBackupLocal.getAbsolutePath(), stagedPatchedLocal.getAbsolutePath(),
                origSha.toLowerCase(Locale.ROOT), patchedSha.toLowerCase(Locale.ROOT), Long.toString(expSize));
        String out = r.stdout.trim();
        if (r.exitCode != 0 || !out.endsWith("OK")) {
            throw new IOException("Ghi file Động thất bại (" + relUnderRes + "): " + (!out.isEmpty() ? out : r.stderr.trim()));
        }
    }

    static void writeDynamicState(String gameFilesDir, JSONObject state) throws Exception {
        String b64 = Base64.encodeToString(state.toString(2).getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
        String script = "set -e\n"
                + "p=\"$1/.vi-android-dynamic-state.json\"\n"
                + "printf '%s' \"$2\" | base64 -d > \"${p}.tmp\"\n"
                + "mv -f \"${p}.tmp\" \"$p\"\n"
                + "echo 'OK'\n";
        ExecResult r = exec("sh", "-c", script, "sh", gameFilesDir, b64);
        if (r.exitCode != 0 || !r.stdout.trim().endsWith("OK")) {
            throw new IOException("Không lưu được dynamic state JSON: " + r.stderr);
        }
    }

    static JSONObject readDynamicState(String gameFilesDir) {
        try {
            ExecResult r = exec("sh", "-c",
                    "p=\"$1/.vi-android-dynamic-state.json\"; [ -f \"$p\" ] && cat \"$p\"",
                    "sh", gameFilesDir);
            if (r.exitCode == 0) {
                String txt = r.stdout.trim();
                if (txt.startsWith("{")) return new JSONObject(txt);
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    static void clearDynamicState(String gameFilesDir) {
        try {
            exec("sh", "-c", "rm -f \"$1/.vi-android-dynamic-state.json\"", "sh", gameFilesDir);
        } catch (Throwable ignored) {
        }
    }

    static JSONObject probeDynamicSummary(String gameFilesDir) {
        JSONObject res = new JSONObject();
        try {
            res.put("active", false);
            JSONObject st = readDynamicState(gameFilesDir);
            if (st == null) return res;
            String ver = st.optString("resource_version", "");
            String poolRel = st.optString("pool_rel", "");
            String tableRel = st.optString("table_rel", "");
            String pPatchSha = st.optString("pool_patched_sha256", "").toLowerCase(Locale.ROOT);
            String tPatchSha = st.optString("table_patched_sha256", "").toLowerCase(Locale.ROOT);
            String pSrcSha = st.optString("pool_source_sha256", "").toLowerCase(Locale.ROOT);
            String tSrcSha = st.optString("table_source_sha256", "").toLowerCase(Locale.ROOT);
            if (poolRel.isEmpty() || tableRel.isEmpty()) return res;

            String[] ps = probeGameFileStat(gameFilesDir, ".res/" + poolRel);
            String[] ts = probeGameFileStat(gameFilesDir, ".res/" + tableRel);
            boolean active = pPatchSha.equals(ps[1]) && tPatchSha.equals(ts[1]);

            String[] pbs = probeGameFileStat(gameFilesDir, ".vi-android-dynamic-backup-" + ver + "/" + poolRel);
            String[] tbs = probeGameFileStat(gameFilesDir, ".vi-android-dynamic-backup-" + ver + "/" + tableRel);
            boolean backupOk = pSrcSha.equals(pbs[1]) && tSrcSha.equals(tbs[1]);

            res.put("active", active);
            res.put("resource_version", ver);
            res.put("translated_rows", st.optInt("translated_rows", 0));
            res.put("total_rows", st.optInt("total_rows", 0));
            res.put("backup_ok", backupOk);
            res.put("static_count", st.optJSONArray("static_files") != null ? st.optJSONArray("static_files").length() : 0);
        } catch (Throwable ignored) {
        }
        return res;
    }

    static String restoreDynamicBackup(String gameFilesDir) {
        try {
            JSONObject st = readDynamicState(gameFilesDir);
            if (st == null) return "ERR:Không tìm thấy trạng thái Việt hóa động để khôi phục.";
            String ver = st.optString("resource_version", "");
            List<String[]> pairs = new ArrayList<>();
            pairs.add(new String[]{st.optString("pool_rel", ""), st.optString("pool_source_sha256", "")});
            pairs.add(new String[]{st.optString("table_rel", ""), st.optString("table_source_sha256", "")});
            JSONArray statics = st.optJSONArray("static_files");
            if (statics != null) {
                for (int i = 0; i < statics.length(); i++) {
                    JSONObject sf = statics.getJSONObject(i);
                    pairs.add(new String[]{sf.optString("relative_path", ""), sf.optString("source_sha256", "")});
                }
            }

            String verifyScript = "gf=\"$1\"; ver=\"$2\"; rel=\"$3\"; src_sha=\"$4\"\n"
                    + "bak=\"$gf/.vi-android-dynamic-backup-$ver/$rel\"\n"
                    + "[ -f \"$bak\" ] || { echo 'MISS'; exit 1; }\n"
                    + "bh=$(sha256sum \"$bak\" | while read h _; do echo \"$h\"; break; done)\n"
                    + "[ \"$bh\" = \"$src_sha\" ] && echo 'OK' || echo 'BAD'\n";
            for (String[] pair : pairs) {
                if (pair[0].isEmpty() || pair[1].isEmpty()) continue;
                ExecResult vr = exec("sh", "-c", verifyScript, "sh", gameFilesDir, ver, pair[0], pair[1].toLowerCase(Locale.ROOT));
                if (vr.exitCode != 0 || !vr.stdout.trim().equals("OK")) {
                    return "ERR:Thiếu hoặc hỏng file sao lưu động: " + pair[0];
                }
            }

            String restoreScript = "set -e\n"
                    + "gf=\"$1\"; ver=\"$2\"; rel=\"$3\"; src_sha=\"$4\"\n"
                    + "bak=\"$gf/.vi-android-dynamic-backup-$ver/$rel\"\n"
                    + "dest=\"$gf/.res/$rel\"\n"
                    + "mkdir -p \"${dest%/*}\"\n"
                    + "tmp=\"${dest}.vitmp\"\n"
                    + "cp -f \"$bak\" \"$tmp\" || { rm -f \"$tmp\"; echo 'ERR:CP'; exit 1; }\n"
                    + "mv -f \"$tmp\" \"$dest\" || { rm -f \"$dest\" && mv -f \"$tmp\" \"$dest\"; } || { cp -f \"$bak\" \"$dest\" && rm -f \"$tmp\"; }\n"
                    + "chmod 666 \"$dest\" 2>/dev/null || true\n"
                    + "fh=$(sha256sum \"$dest\" | while read h _; do echo \"$h\"; break; done)\n"
                    + "[ \"$fh\" = \"$src_sha\" ] && echo 'OK' || { echo 'ERR:SHA'; exit 1; }\n";
            int restored = 0;
            for (String[] pair : pairs) {
                if (pair[0].isEmpty() || pair[1].isEmpty()) continue;
                ExecResult rr = exec("sh", "-c", restoreScript, "sh", gameFilesDir, ver, pair[0], pair[1].toLowerCase(Locale.ROOT));
                if (rr.exitCode != 0 || !rr.stdout.trim().equals("OK")) {
                    return "ERR:Kh?i ph?c th?t b?i: " + pair[0];
                }
                restored++;
            }
            exec("sh", "-c", "rm -f \"$1/.vi-android-dynamic-state.json\"", "sh", gameFilesDir);
            return "OK:" + restored;
        } catch (Throwable t) {
            return "ERR:" + t.getMessage();
        }
    }

    // ---------------- Dynamic Deblur (Uncensored) state ----------------
    static void writeDynamicDeblurState(String gameFilesDir, JSONObject state) throws Exception {
        String b64 = Base64.encodeToString(state.toString(2).getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
        String script = "set -e\n"
                + "p=\"$1/.vi-android-dynamic-deblur-state.json\"\n"
                + "printf '%s' \"$2\" | base64 -d > \"${p}.tmp\"\n"
                + "mv -f \"${p}.tmp\" \"$p\"\n"
                + "echo 'OK'\n";
        ExecResult r = exec("sh", "-c", script, "sh", gameFilesDir, b64);
        if (r.exitCode != 0 || !r.stdout.trim().endsWith("OK")) {
            throw new IOException("Không lưu được dynamic deblur state JSON: " + r.stderr);
        }
    }

    static JSONObject readDynamicDeblurState(String gameFilesDir) {
        try {
            ExecResult r = exec("sh", "-c",
                    "p=\"$1/.vi-android-dynamic-deblur-state.json\"; [ -f \"$p\" ] && cat \"$p\"",
                    "sh", gameFilesDir);
            if (r.exitCode == 0) {
                String txt = r.stdout.trim();
                if (txt.startsWith("{")) return new JSONObject(txt);
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    static void clearDynamicDeblurState(String gameFilesDir) {
        try {
            exec("sh", "-c", "rm -f \"$1/.vi-android-dynamic-deblur-state.json\"", "sh", gameFilesDir);
        } catch (Throwable ignored) {
        }
    }

    static JSONObject probeDynamicDeblurSummary(String gameFilesDir) {
        JSONObject res = new JSONObject();
        try {
            res.put("active", false);
            JSONObject st = readDynamicDeblurState(gameFilesDir);
            if (st == null) return res;
            String ver = st.optString("resource_version", "");
            JSONArray files = st.optJSONArray("files");
            if (files == null || files.length() == 0) return res;
            int on = 0;
            boolean backupOk = true;
            for (int i = 0; i < files.length(); i++) {
                JSONObject d = files.optJSONObject(i);
                if (d == null) continue;
                String rel = d.optString("relative_path", "");
                String tgtSha = d.optString("target_sha256", "").toLowerCase(Locale.ROOT);
                String srcSha = d.optString("source_sha256", "").toLowerCase(Locale.ROOT);
                String[] ps = probeGameFileStat(gameFilesDir, ".res/" + rel);
                if (tgtSha.equals(ps[1])) on++;
                String[] bs = probeGameFileStat(gameFilesDir, ".vi-android-dynamic-deblur-backup-" + ver + "/" + rel);
                if (!srcSha.equals(bs[1])) backupOk = false;
            }
            res.put("active", on == files.length());
            res.put("partial", on > 0 && on < files.length());
            res.put("on_count", on);
            res.put("total", files.length());
            res.put("resource_version", ver);
            res.put("backup_ok", backupOk);
        } catch (Throwable ignored) {
        }
        return res;
    }

    static String restoreDynamicDeblurBackup(String gameFilesDir) {
        try {
            JSONObject st = readDynamicDeblurState(gameFilesDir);
            if (st == null) return "ERR:Không tìm thấy trạng thái Uncensored động để khôi phục.";
            String ver = st.optString("resource_version", "");
            JSONArray files = st.optJSONArray("files");
            if (files == null || files.length() == 0) {
                clearDynamicDeblurState(gameFilesDir);
                return "OK:0";
            }
            String verifyScript = "gf=\"$1\"; ver=\"$2\"; rel=\"$3\"; src_sha=\"$4\"\n"
                    + "bak=\"$gf/.vi-android-dynamic-deblur-backup-$ver/$rel\"\n"
                    + "[ -f \"$bak\" ] || { echo 'MISS'; exit 1; }\n"
                    + "bh=$(sha256sum \"$bak\" | while read h _; do echo \"$h\"; break; done)\n"
                    + "[ \"$bh\" = \"$src_sha\" ] && echo 'OK' || echo 'BAD'\n";
            for (int i = 0; i < files.length(); i++) {
                JSONObject d = files.getJSONObject(i);
                String rel = d.optString("relative_path", "");
                String srcSha = d.optString("source_sha256", "").toLowerCase(Locale.ROOT);
                if (rel.isEmpty() || srcSha.isEmpty()) continue;
                ExecResult vr = exec("sh", "-c", verifyScript, "sh", gameFilesDir, ver, rel, srcSha);
                if (vr.exitCode != 0 || !vr.stdout.trim().equals("OK")) {
                    return "ERR:Thiếu hoặc hỏng file sao lưu Uncensored động: " + rel;
                }
            }
            String restoreScript = "set -e\n"
                    + "gf=\"$1\"; ver=\"$2\"; rel=\"$3\"; src_sha=\"$4\"\n"
                    + "bak=\"$gf/.vi-android-dynamic-deblur-backup-$ver/$rel\"\n"
                    + "dest=\"$gf/.res/$rel\"\n"
                    + "mkdir -p \"${dest%/*}\"\n"
                    + "tmp=\"${dest}.vitmp\"\n"
                    + "cp -f \"$bak\" \"$tmp\" || { rm -f \"$tmp\"; echo 'ERR:CP'; exit 1; }\n"
                    + "mv -f \"$tmp\" \"$dest\" || { rm -f \"$dest\" && mv -f \"$tmp\" \"$dest\"; } || { cp -f \"$bak\" \"$dest\" && rm -f \"$tmp\"; }\n"
                    + "chmod 666 \"$dest\" 2>/dev/null || true\n"
                    + "fh=$(sha256sum \"$dest\" | while read h _; do echo \"$h\"; break; done)\n"
                    + "[ \"$fh\" = \"$src_sha\" ] && echo 'OK' || { echo 'ERR:SHA'; exit 1; }\n";
            int restored = 0;
            for (int i = 0; i < files.length(); i++) {
                JSONObject d = files.getJSONObject(i);
                String rel = d.optString("relative_path", "");
                String srcSha = d.optString("source_sha256", "").toLowerCase(Locale.ROOT);
                if (rel.isEmpty() || srcSha.isEmpty()) continue;
                ExecResult rr = exec("sh", "-c", restoreScript, "sh", gameFilesDir, ver, rel, srcSha);
                if (rr.exitCode != 0 || !rr.stdout.trim().equals("OK")) {
                    return "ERR:Khôi phục Uncensored động thất bại: " + rel;
                }
                restored++;
            }
            clearDynamicDeblurState(gameFilesDir);
            return "OK:" + restored;
        } catch (Throwable t) {
            return "ERR:" + t.getMessage();
        }
    }

    private static ExecResult exec(String... argv) throws Exception {
        IBinder binder = Shizuku.getBinder();
        if (binder == null || !binder.pingBinder()) {
            throw new IllegalStateException("Shizuku binder not alive");
        }
        IShizukuService service = IShizukuService.Stub.asInterface(binder);
        if (service == null) {
            throw new IllegalStateException("IShizukuService unavailable");
        }
        IRemoteProcess proc = service.newProcess(argv, null, null);
        if (proc == null) {
            throw new IllegalStateException("newProcess returned null");
        }
        try {
            try {
                ParcelFileDescriptor stdinPfd = proc.getOutputStream();
                if (stdinPfd != null) stdinPfd.close();
            } catch (Throwable ignored) {
            }

            final ByteArrayOutputStream errBuf = new ByteArrayOutputStream();
            final ParcelFileDescriptor errPfd = proc.getErrorStream();
            Thread errThread = new Thread(() -> {
                if (errPfd == null) return;
                try (InputStream es = new ParcelFileDescriptor.AutoCloseInputStream(errPfd)) {
                    byte[] b = new byte[8192];
                    int n;
                    while ((n = es.read(b)) > 0) {
                        if (errBuf.size() < 65536) {
                            errBuf.write(b, 0, Math.min(n, 65536 - errBuf.size()));
                        }
                    }
                } catch (Throwable ignored) {
                }
            }, "shiz-err");
            errThread.setDaemon(true);
            errThread.start();

            ByteArrayOutputStream outBuf = new ByteArrayOutputStream();
            ParcelFileDescriptor outPfd = proc.getInputStream();
            if (outPfd != null) {
                try (InputStream is = new ParcelFileDescriptor.AutoCloseInputStream(outPfd)) {
                    byte[] b = new byte[16384];
                    int n;
                    while ((n = is.read(b)) > 0) {
                        outBuf.write(b, 0, n);
                    }
                }
            }

            int rc = proc.waitFor();
            try {
                errThread.join(2000);
            } catch (InterruptedException ignored) {
            }
            return new ExecResult(
                    rc,
                    new String(outBuf.toByteArray(), StandardCharsets.UTF_8),
                    new String(errBuf.toByteArray(), StandardCharsets.UTF_8)
            );
        } finally {
            try {
                if (proc.alive()) proc.destroy();
            } catch (Throwable ignored) {
            }
        }
    }

    private static long parseLongSafe(String s, long fallback) {
        try {
            return Long.parseLong(s.trim());
        } catch (Throwable t) {
            return fallback;
        }
    }

    private static String computePayloadHash(JSONArray arr) throws Exception {
        List<String> rows = new ArrayList<>(arr.length());
        for (int i = 0; i < arr.length(); i++) {
            JSONObject item = arr.getJSONObject(i);
            String rel = item.getString("relative_path").replace('\\', '/');
            String tgt = item.getString("target_sha256").toLowerCase(Locale.ROOT);
            rows.add(rel + ":" + tgt + "\n");
        }
        Collections.sort(rows);
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        for (String r : rows) {
            md.update(r.getBytes(StandardCharsets.UTF_8));
        }
        byte[] digest = md.digest();
        StringBuilder sb = new StringBuilder(64);
        for (byte b : digest) {
            sb.append(String.format(Locale.ROOT, "%02x", b & 0xFF));
        }
        return sb.toString();
    }

    private static String sha256File(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] buf = new byte[524288];
        try (InputStream in = new FileInputStream(f)) {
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

    static JSONObject probeGameMode(String packageName) {
        JSONObject out = new JSONObject();
        try {
            ExecResult lm = exec("cmd", "game", "list-modes", packageName);
            String mOut = (lm.stdout + "\n" + lm.stderr).trim();
            String low = mOut.toLowerCase(Locale.ROOT);
            if (lm.exitCode != 0 || low.contains("unknown command") || low.contains("can't find service") || mOut.isEmpty()) {
                out.put("supported", false);
                out.put("reason", mOut.isEmpty() ? "Thiết bị chưa bật GameManagerService (Android < 13 hoặc ROM đã tắt)" : mOut);
                return out;
            }
            out.put("supported", true);
            String curMode = "standard";
            Matcher mm = Pattern.compile("current mode:\\s*([a-zA-Z0-9_-]+)", Pattern.CASE_INSENSITIVE).matcher(mOut);
            if (mm.find()) {
                curMode = mm.group(1).toLowerCase(Locale.ROOT);
            }
            out.put("mode", curMode);

            ExecResult lc = exec("cmd", "game", "list-configs", packageName);
            String cOut = (lc.stdout + "\n" + lc.stderr).trim();
            out.put("raw_configs", cOut);
            String scaling = "-1";
            String fps = "-1";
            Matcher mc = Pattern.compile("Game Mode:\\s*4\\b[^\\]]*", Pattern.CASE_INSENSITIVE).matcher(cOut);
            if (mc.find()) {
                String seg = mc.group(0);
                Matcher ms = Pattern.compile("Scaling:\\s*([0-9.\\-]+)").matcher(seg);
                if (ms.find()) scaling = ms.group(1);
                Matcher mf = Pattern.compile("Fps:\\s*([0-9\\-]+)").matcher(seg);
                if (mf.find()) fps = mf.group(1);
            }
            out.put("scaling", scaling);
            out.put("fps", fps);
            return out;
        } catch (Throwable t) {
            try {
                out.put("supported", false);
                out.put("reason", String.valueOf(t.getMessage()));
            } catch (Throwable ignored) {
            }
            return out;
        }
    }

    static String applyGameMode(String packageName, int fps) {
        try {
            if (fps <= 0) {
                return resetGameMode(packageName);
            }
            exec("cmd", "game", "reset", packageName);

            ExecResult setRes = runCmdGameSet(packageName, fps);
            String out = (setRes.stdout + " " + setRes.stderr).trim();
            if (setRes.exitCode != 0 || out.toLowerCase(Locale.ROOT).contains("error")) {
                return "ERR:Thiết bị không chấp nhận cấu hình FPS (" + (out.isEmpty() ? "exit " + setRes.exitCode : out) + ")";
            }

            ExecResult modeRes = exec("cmd", "game", "mode", "custom", packageName);
            String mOut = (modeRes.stdout + " " + modeRes.stderr).trim();
            if (modeRes.exitCode != 0) {
                return "ERR:Không chuyển được GameMode custom (" + mOut + ")";
            }
            return "OK:" + out;
        } catch (Throwable t) {
            return "ERR:" + t.getMessage();
        }
    }

    private static ExecResult runCmdGameSet(String packageName, int fps) throws Exception {
        List<String> argv = new ArrayList<>();
        argv.add("cmd");
        argv.add("game");
        argv.add("set");
        argv.add("--downscale");
        argv.add("disable");
        if (fps > 0) {
            argv.add("--fps");
            argv.add(Integer.toString(fps));
        }
        argv.add(packageName);
        return exec(argv.toArray(new String[0]));
    }

    static String resetGameMode(String packageName) {
        try {
            exec("cmd", "game", "reset", packageName);
            ExecResult res = exec("cmd", "game", "mode", "standard", packageName);
            String out = (res.stdout + " " + res.stderr).trim();
            if (res.exitCode != 0) {
                return "ERR:" + (out.isEmpty() ? "exit " + res.exitCode : out);
            }
            return "OK:STANDARD";
        } catch (Throwable t) {
            return "ERR:" + t.getMessage();
        }
    }

    // =========================================================================
    // System FPS & Thermal Unlock Engine (zero external resolution scaling)
    // =========================================================================

    /**
     * Phát hiện khả năng thực tế của thiết bị (không đánh dấu ảo):
     *   sdk, has_game_service, has_game_mode, has_device_config,
     *   has_wm, native_width, native_height, native_density,
     *   has_thermal, has_fps_unlock
     */
    static JSONObject detectPerfCapabilities(String packageName) {
        JSONObject out = new JSONObject();
        try {
            out.put("sdk", Build.VERSION.SDK_INT);

            boolean hasGameService = false;
            try {
                ExecResult svc = exec("service", "check", "game");
                String s = (svc.stdout + "\n" + svc.stderr).toLowerCase(Locale.ROOT);
                hasGameService = s.contains("found") && !s.contains("not found");
            } catch (Throwable ignored) {
            }

            boolean hasGameMode = false;
            try {
                ExecResult r = exec("cmd", "game", "list-modes", packageName);
                String s = (r.stdout + "\n" + r.stderr).trim().toLowerCase(Locale.ROOT);
                hasGameMode = r.exitCode == 0 && !s.contains("unknown command")
                        && !s.contains("can't find service") && !s.isEmpty();
                if (hasGameMode) hasGameService = true;
            } catch (Throwable ignored) {
            }
            out.put("has_game_service", hasGameService);
            out.put("has_game_mode", hasGameMode);

            // device_config game_overlay ONLY works if GameManagerService exists and OS isn't blocking writes
            // On Android 14+, allowlist restrictions commonly throw SecurityException on device_config put;
            // we treat it strictly as secondary fallback for Android 12/13 (API 31-33) when cmd game failed.
            boolean hasDc = !hasGameMode && hasGameService && Build.VERSION.SDK_INT >= 31 && Build.VERSION.SDK_INT <= 33;
            out.put("has_device_config", hasDc);

            int nw = 0, nh = 0, nd = 0;
            try {
                ExecResult rSize = exec("wm", "size");
                Matcher mPhys = Pattern.compile("Physical size:\\s*(\\d+)x(\\d+)", Pattern.CASE_INSENSITIVE)
                        .matcher(rSize.stdout);
                if (mPhys.find()) {
                    nw = Integer.parseInt(mPhys.group(1));
                    nh = Integer.parseInt(mPhys.group(2));
                }
                ExecResult rDens = exec("wm", "density");
                Matcher mDens = Pattern.compile("Physical density:\\s*(\\d+)", Pattern.CASE_INSENSITIVE)
                        .matcher(rDens.stdout);
                if (mDens.find()) {
                    nd = Integer.parseInt(mDens.group(1));
                }
                out.put("has_wm", nw > 0 && nh > 0);
            } catch (Throwable t) {
                out.put("has_wm", false);
            }
            out.put("native_width", nw);
            out.put("native_height", nh);
            out.put("native_density", nd);

            boolean hasThermal = false;
            try {
                ExecResult svc = exec("service", "check", "thermalservice");
                String s = (svc.stdout + "\n" + svc.stderr).toLowerCase(Locale.ROOT);
                hasThermal = s.contains("found") && !s.contains("not found");
                if (!hasThermal) {
                    ExecResult h = exec("cmd", "thermalservice", "help");
                    String hs = (h.stdout + "\n" + h.stderr).toLowerCase(Locale.ROOT);
                    hasThermal = h.exitCode == 0 && !hs.contains("can't find service") && !hs.contains("unknown command");
                }
            } catch (Throwable ignored) {
            }
            out.put("has_thermal", hasThermal);

            // Android 15+ (SDK >= 35) SurfaceFlinger 60Hz game cap unlock via Shizuku setprop
            boolean hasFpsUnlock = false;
            if (Build.VERSION.SDK_INT >= 35) {
                try {
                    ExecResult g1 = exec("getprop", "debug.graphics.game_default_frame_rate.disabled");
                    ExecResult g2 = exec("getprop", "ro.surface_flinger.game_default_frame_rate_override");
                    String v1 = g1.stdout.trim();
                    String v2 = g2.stdout.trim();
                    hasFpsUnlock = !v1.isEmpty() || !v2.isEmpty();
                } catch (Throwable ignored) {
                }
            }
            out.put("has_fps_unlock", hasFpsUnlock);
        } catch (Throwable t) {
            try { out.put("error", t.getMessage()); } catch (Throwable ignored) {}
        }
        return out;
    }

    /**
     * Áp dụng Mở khóa FPS & Nhiệt độ (không can thiệp độ phân giải GPU ngoài game).
     */
    static String applySystemPerfSettings(String packageName, JSONObject caps,
                                          int fpsTarget, boolean thermalOverride) {
        try {
            boolean hasGameMode  = caps.optBoolean("has_game_mode", false);
            boolean hasDc        = caps.optBoolean("has_device_config", false);
            boolean hasThermal   = caps.optBoolean("has_thermal", false);
            boolean hasFpsUnlock = caps.optBoolean("has_fps_unlock", false);

            JSONObject st = probeUniversalPerfState(packageName, caps);
            if (fpsTarget <= 0 && !thermalOverride) {
                return resetUniversalPreset(packageName, caps);
            }

            StringBuilder applied = new StringBuilder();
            boolean gameModeOk = false;
            boolean dcOk = false;

            // Dọn các thiết lập ép độ phân giải cũ (WM / downscaleFactor) nếu còn sót từ bản trước
            if (st.optBoolean("wm_override", false) || st.optBoolean("wm_density_override", false)) {
                try {
                    exec("wm", "size", "reset");
                    exec("wm", "density", "reset");
                } catch (Throwable ignored) {
                }
            }
            if (hasDc && !st.optString("dc_config", "").isEmpty() && st.optString("dc_config", "").contains("downscaleFactor")) {
                try {
                    exec("device_config", "delete", "game_overlay", packageName);
                } catch (Throwable ignored) {
                }
            }

            // === Layer 1: Per-app GameMode FPS only (--downscale disable) ===
            if (hasGameMode) {
                try {
                    if (fpsTarget > 0) {
                        String gmRes = applyGameMode(packageName, fpsTarget);
                        if (gmRes.startsWith("OK:")) {
                            gameModeOk = true;
                            applied.append("GameMode(").append(fpsTarget).append("fps)");
                        }
                    } else {
                        resetGameMode(packageName);
                    }
                } catch (Throwable ignored) {
                }
            }

            // === Layer 2: device_config game_overlay FPS only (Android 12/13 fallback) ===
            if (!gameModeOk && hasDc) {
                try {
                    if (fpsTarget <= 0) {
                        exec("device_config", "delete", "game_overlay", packageName);
                        dcOk = true;
                    } else {
                        String cfg = "mode=2,fps=" + fpsTarget;
                        ExecResult r = exec("device_config", "put", "game_overlay", packageName, cfg);
                        String s = (r.stdout + " " + r.stderr).toLowerCase(Locale.ROOT);
                        if (r.exitCode == 0 && !s.contains("exception") && !s.contains("permission denial") && !s.contains("error")) {
                            dcOk = true;
                            applied.append("DeviceConfig(").append(fpsTarget).append("fps)");
                        }
                    }
                } catch (Throwable ignored) {
                }
            }

            // === Layer 3: Thermal Unlock (cmd thermalservice) ===
            if (hasThermal) {
                if (thermalOverride) {
                    try {
                        ExecResult r = exec("cmd", "thermalservice", "override-status", "0");
                        if (r.exitCode == 0) {
                            if (applied.length() > 0) applied.append(" + ");
                            applied.append("ThermalUnlock");
                        }
                    } catch (Throwable ignored) {
                    }
                } else if (st.optBoolean("thermal_override", false)) {
                    try {
                        exec("cmd", "thermalservice", "reset");
                    } catch (Throwable ignored) {
                    }
                }
            }

            // === Layer 4: Android 15+ 60Hz Game Cap Unlock (all OEMs) ===
            if (hasFpsUnlock) {
                boolean wantUnlock = fpsTarget > 60;
                try {
                    ExecResult r = exec("setprop", "debug.graphics.game_default_frame_rate.disabled",
                            wantUnlock ? "true" : "false");
                    if (r.exitCode == 0 && wantUnlock) {
                        if (applied.length() > 0) applied.append(" + ");
                        applied.append("Unlock120Hz");
                    }
                } catch (Throwable ignored) {
                }
            }

            if (applied.length() == 0) {
                return "ERR:Thiết bị chưa hỗ trợ mở khóa FPS/nhiệt độ qua Shizuku. Hãy dùng Mở khóa Đồ họa In-Game.";
            }
            return "OK:" + applied + (fpsTarget > 0 ? " (" + fpsTarget + " FPS)" : "");
        } catch (Throwable t) {
            return "ERR:" + t.getMessage();
        }
    }

    /**
     * Reset toàn bộ các layer đang bật về mặc định hệ thống an toàn.
     */
    static String resetUniversalPreset(String packageName, JSONObject caps) {
        StringBuilder done = new StringBuilder();
        JSONObject st = probeUniversalPerfState(packageName, caps);

        if (caps != null && caps.optBoolean("has_game_mode", false)) {
            try {
                resetGameMode(packageName);
                done.append("GameMode ");
            } catch (Throwable ignored) {
            }
        }
        if (caps != null && caps.optBoolean("has_device_config", false) && !st.optString("dc_config", "").isEmpty()) {
            try {
                exec("device_config", "delete", "game_overlay", packageName);
                done.append("DeviceConfig ");
            } catch (Throwable ignored) {
            }
        }
        if (st.optBoolean("wm_override", false) || st.optBoolean("wm_density_override", false)) {
            try {
                exec("wm", "size", "reset");
                exec("wm", "density", "reset");
                done.append("WM ");
            } catch (Throwable ignored) {
            }
        }
        if (caps != null && caps.optBoolean("has_thermal", false)) {
            try {
                exec("cmd", "thermalservice", "reset");
                done.append("Thermal ");
            } catch (Throwable ignored) {
            }
        }
        if (caps != null && caps.optBoolean("has_fps_unlock", false)) {
            try {
                exec("setprop", "debug.graphics.game_default_frame_rate.disabled", "false");
                done.append("FPSLock60Hz ");
            } catch (Throwable ignored) {
            }
        }
        return "OK:" + (done.length() > 0 ? done.toString().trim() : "Nguyên bản");
    }

    /**
     * Probe trạng thái hiệu năng hiện tại (ONLY call from worker thread!).
     */
    static JSONObject probeUniversalPerfState(String packageName, JSONObject caps) {
        JSONObject out = new JSONObject();
        try {
            if (caps != null && caps.optBoolean("has_device_config", false)) {
                try {
                    ExecResult r = exec("device_config", "get", "game_overlay", packageName);
                    String v = r.stdout.trim();
                    out.put("dc_config", (r.exitCode == 0 && !v.equalsIgnoreCase("null")) ? v : "");
                } catch (Throwable t) {
                    out.put("dc_config", "");
                }
            } else {
                out.put("dc_config", "");
            }

            try {
                ExecResult r = exec("wm", "size");
                String s = r.stdout.trim();
                Matcher m = Pattern.compile("Override size:\\s*(\\d+x\\d+)", Pattern.CASE_INSENSITIVE).matcher(s);
                boolean hasOvr = m.find();
                out.put("wm_override", hasOvr);
                out.put("wm_size", hasOvr ? m.group(1) : "");

                ExecResult rd = exec("wm", "density");
                out.put("wm_density_override", rd.stdout.toLowerCase(Locale.ROOT).contains("override density"));
            } catch (Throwable t) {
                out.put("wm_override", false);
                out.put("wm_size", "");
                out.put("wm_density_override", false);
            }

            if (caps != null && caps.optBoolean("has_thermal", false)) {
                try {
                    ExecResult r = exec("dumpsys", "thermalservice");
                    String low = r.stdout.toLowerCase(Locale.ROOT);
                    out.put("thermal_override", low.contains("isstatusoverride: true"));
                } catch (Throwable t) {
                    out.put("thermal_override", false);
                }
            } else {
                out.put("thermal_override", false);
            }

            if (caps != null && caps.optBoolean("has_fps_unlock", false)) {
                try {
                    ExecResult r = exec("getprop", "debug.graphics.game_default_frame_rate.disabled");
                    out.put("fps_unlocked", "true".equalsIgnoreCase(r.stdout.trim()));
                } catch (Throwable t) {
                    out.put("fps_unlocked", false);
                }
            } else {
                out.put("fps_unlocked", false);
            }
        } catch (Throwable t) {
            try { out.put("error", t.getMessage()); } catch (Throwable ignored) {}
        }
        return out;
    }
}
