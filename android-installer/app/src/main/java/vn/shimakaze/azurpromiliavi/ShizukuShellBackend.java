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
     * Đọc trạng thái version trực tiếp từ ManifestFiles qua shell. Nhiều manifest,
     * file tạm, hoặc .hash sai đều bị chặn — không tin một manifest đơn lẻ.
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
                    + "det=\"\"; cnt=0; hash=1; tmp=0\n"
                    + "for f in \"$d\"/0release_raw_base_package_*.bytes; do\n"
                    + "  [ -f \"$f\" ] || continue\n"
                    + "  cnt=$((cnt + 1))\n"
                    + "  n=\"${f##*/}\"; n=\"${n#0release_raw_base_package_}\"; n=\"${n%.bytes}\"\n"
                    + "  case \"$n\" in\n"
                    + "    ''|*[!0-9]*) ;;\n"
                    + "    *) if [ -z \"$det\" ] || [ \"$n\" -gt \"$det\" ]; then det=\"$n\"; fi ;;\n"
                    + "  esac\n"
                    + "  h=\"${f%.bytes}.hash\"\n"
                    + "  if [ ! -f \"$h\" ]; then\n"
                    + "    hash=0\n"
                    + "  else\n"
                    + "    want=$(cat \"$h\" | tr -d '[:space:]')\n"
                    + "    got=$(md5sum \"$f\" | while read x _; do echo \"$x\"; break; done)\n"
                    + "    [ \"$want\" = \"$got\" ] || hash=0\n"
                    + "  fi\n"
                    + "done\n"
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
        } else if (tempCount > 0 || manifestCount > 1) {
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
                    + "i=0\n"
                    + "for rel in \"$@\"; do\n"
                    + "  p=\"$res/$rel\"; b=\"$bakroot/$rel\"\n"
                    + "  if [ ! -f \"$b\" ]; then\n"
                    + "    for d in \"$gf/.vi-android-dynamic-backup-$ver\" \"$gf\"/.vi-android-backup-* \"$gf\"/.vi-android-*-backup*; do\n"
                    + "      if [ -f \"$d/$rel\" ]; then b=\"$d/$rel\"; break; fi\n"
                    + "    done\n"
                    + "  fi\n"
                    + "  if [ -f \"$p\" ]; then\n"
                    + "    ds=$(stat -c %s \"$p\" 2>/dev/null || wc -c < \"$p\")\n"
                    + "    dh=$(sha256sum \"$p\" | while read h _; do echo \"$h\"; break; done)\n"
                    + "    echo \"D|$i|1|$ds|$dh\"\n"
                    + "  else\n"
                    + "    echo \"D|$i|0|0|\"\n"
                    + "  fi\n"
                    + "  if [ -f \"$b\" ]; then\n"
                    + "    bs=$(stat -c %s \"$b\" 2>/dev/null || wc -c < \"$b\")\n"
                    + "    bh=$(sha256sum \"$b\" | while read h _; do echo \"$h\"; break; done)\n"
                    + "    echo \"B|$i|1|$bs|$bh\"\n"
                    + "  else\n"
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
            Map<Integer, String[]> bakMap = new HashMap<>();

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
                        if (parts[0].equals("D")) destMap.put(idx, parts);
                        else bakMap.put(idx, parts);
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
            int backupCount = 0;

            for (int i = 0; i < total; i++) {
                JSONObject item = arr.getJSONObject(i);
                long size = item.getLong("size");
                String srcSha = item.getString("source_sha256").toLowerCase(Locale.ROOT);
                String tgtSha = item.getString("target_sha256").toLowerCase(Locale.ROOT);
                String perfSha = item.optString("perf_target_sha256", "").toLowerCase(Locale.ROOT);
                String perfAltSha = item.optString("perf_target_sha256_alt", "").toLowerCase(Locale.ROOT);

                String[] d = destMap.get(i);
                if (d == null || !"1".equals(d[2])) {
                    missingCount++;
                } else {
                    long dSize = parseLongSafe(d[3], -1);
                    String dHash = d[4].trim().toLowerCase(Locale.ROOT);
                    if (dSize != size) {
                        mismatchCount++;
                    } else if (dHash.equals(tgtSha)) {
                        viCount++;
                    } else if ((!perfSha.isEmpty() && dHash.equals(perfSha)) || (!perfAltSha.isEmpty() && dHash.equals(perfAltSha))) {
                        viCount++;
                        perfCount++;
                    } else if (dHash.equals(srcSha)) {
                        origCount++;
                    } else {
                        mismatchCount++;
                    }
                }

                String[] b = bakMap.get(i);
                if (b != null && "1".equals(b[2])) {
                    long bSize = parseLongSafe(b[3], -1);
                    String bHash = b[4].trim().toLowerCase(Locale.ROOT);
                    if (bSize == size && bHash.equals(srcSha)) {
                        backupCount++;
                    }
                }
            }

            out.put("total", total);
            out.put("vi_count", viCount);
            out.put("perf_count", perfCount);
            out.put("orig_count", origCount);
            out.put("missing_count", missingCount);
            out.put("mismatch_count", mismatchCount);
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
            if ("newer".equals(state) && !allowLegacy) {
                return "ERR:VERSION_NEWER:Game mới hơn gói dịch (máy " + vs.optString("detected_version")
                        + ", gói hỗ trợ " + supportedVer + "). Chưa cài để tránh lệch nội dung.";
            }
            boolean legacy = "newer".equals(state) && allowLegacy;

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
            List<Boolean> crcBadList = new ArrayList<>(arr.length());
            for (int i = 0; i < arr.length(); i++) {
                JSONObject item = arr.getJSONObject(i);
                String rel = item.getString("relative_path").replace('\\', '/');
                long size = item.getLong("size");
                String tgtSha = item.getString("target_sha256").toLowerCase(Locale.ROOT);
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

            // Step 2: Backup originals and write patched files atomically as UID 2000
            String script = "set -e\n"
                    + "gf=\"$1\"; ver=\"$2\"; rel=\"$3\"; stg=\"$4\"; src_sha=\"$5\"; tgt_sha=\"$6\"; exp_sz=\"$7\"; alt_sha=\"$8\"; skip_mode=\"$9\"; alt_sha2=\"${10}\"\n"
                    + "dest=\"$gf/.res/$rel\"\n"
                    + "bak=\"$gf/.vi-android-backup-$ver/$rel\"\n"
                    + "if [ ! -f \"$dest\" ]; then\n"
                    + "  [ \"$skip_mode\" = \"1\" ] && { echo \"SKIP:MISSING\"; exit 0; }\n"
                    + "  echo \"ERR:MISSING\"; exit 1\n"
                    + "fi\n"
                    + "cur=$(sha256sum \"$dest\" | while read h _; do echo \"$h\"; break; done)\n"
                    + "if [ \"$cur\" = \"$src_sha\" ]; then\n"
                    + "  need_bak=1\n"
                    + "  if [ -f \"$bak\" ]; then\n"
                    + "    bh=$(sha256sum \"$bak\" | while read h _; do echo \"$h\"; break; done)\n"
                    + "    [ \"$bh\" = \"$src_sha\" ] && need_bak=0\n"
                    + "  fi\n"
                    + "  if [ \"$need_bak\" -eq 1 ]; then\n"
                    + "    mkdir -p \"${bak%/*}\"\n"
                    + "    cp -f \"$dest\" \"$bak\" || { [ \"$skip_mode\" = \"1\" ] && { echo \"SKIP:BAKFAIL\"; exit 0; }; echo \"ERR:BAKFAIL\"; exit 1; }\n"
                    + "    bh=$(sha256sum \"$bak\" | while read h _; do echo \"$h\"; break; done)\n"
                    + "    [ \"$bh\" = \"$src_sha\" ] || { [ \"$skip_mode\" = \"1\" ] && { echo \"SKIP:BAKSHA\"; exit 0; }; echo \"ERR:BAKSHA\"; exit 1; }\n"
                    + "  fi\n"
                    + "elif [ \"$cur\" != \"$tgt_sha\" ] && { [ -z \"$alt_sha\" ] || [ \"$cur\" != \"$alt_sha\" ]; } && { [ -z \"$alt_sha2\" ] || [ \"$cur\" != \"$alt_sha2\" ]; }; then\n"
                    + "  [ \"$skip_mode\" = \"1\" ] && { echo \"SKIP:MISMATCH\"; exit 0; }\n"
                    + "  echo \"ERR:MISMATCH\"; exit 1\n"
                    + "fi\n"
                    + "if [ \"$cur\" = \"$tgt_sha\" ]; then echo \"OK:SKIP\"; exit 0; fi\n"
                    + "tmp=\"${dest}.vitmp\"\n"
                    + "cp -f \"$stg\" \"$tmp\" || { rm -f \"$tmp\"; echo \"ERR:CPTMP\"; exit 1; }\n"
                    + "ts=$(stat -c %s \"$tmp\" 2>/dev/null || wc -c < \"$tmp\")\n"
                    + "th=$(sha256sum \"$tmp\" | while read h _; do echo \"$h\"; break; done)\n"
                    + "[ \"$ts\" = \"$exp_sz\" ] && [ \"$th\" = \"$tgt_sha\" ] || { rm -f \"$tmp\"; echo \"ERR:TMPSHA\"; exit 1; }\n"
                    + "mv -f \"$tmp\" \"$dest\" || { rm -f \"$dest\" && mv -f \"$tmp\" \"$dest\"; } || { cp -f \"$stg\" \"$dest\" && rm -f \"$tmp\"; }\n"
                    + "fs=$(stat -c %s \"$dest\" 2>/dev/null || wc -c < \"$dest\")\n"
                    + "fh=$(sha256sum \"$dest\" | while read h _; do echo \"$h\"; break; done)\n"
                    + "[ \"$fs\" = \"$exp_sz\" ] && [ \"$fh\" = \"$tgt_sha\" ] || { echo \"ERR:FINALSHA\"; exit 1; }\n"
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
                boolean crcBad = Boolean.TRUE.equals(crcBadList.get(i));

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

                ExecResult r = exec("sh", "-c", script, "sh",
                        gameFilesDir, targetVer, rel, staged.getAbsolutePath(),
                        srcSha, tgtSha, Long.toString(size), altSha, legacy ? "1" : "0", altSha2);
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
                    if (out.contains("ERR:MISMATCH")) {
                        return "ERR:File gốc trên máy không khớp baseline (" + rel + "), hãy Verify tài nguyên trong game trước.";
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
            if (st == null) return "ERR:Không tìm thấy trạng thái Việt hóa Động để khôi phục.";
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
                    return "ERR:Thiếu hoặc hỏng file sao lưu Động: " + pair[0];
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
                    return "ERR:Khôi phục thất bại: " + pair[0];
                }
                restored++;
            }
            exec("sh", "-c", "rm -f \"$1/.vi-android-dynamic-state.json\"", "sh", gameFilesDir);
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

    private static String formatDownscaleArg(double scale) {
        if (scale >= 0.99 && scale <= 1.01) return "disable";
        // Snap to 0.05 step and trim trailing .0 zeros ("0.60" -> "0.6") for strict Android 13 parsers
        double snapped = Math.round(scale * 20.0) / 20.0;
        String s = String.format(Locale.ROOT, "%.2f", snapped);
        if (s.endsWith("0")) s = s.substring(0, s.length() - 1);
        return s;
    }

    static String applyGameMode(String packageName, String downscaleArg, int fps) {
        try {
            boolean noScale = downscaleArg == null || downscaleArg.isEmpty()
                    || "disable".equalsIgnoreCase(downscaleArg)
                    || "1.0".equals(downscaleArg) || "1.00".equals(downscaleArg);
            if (noScale && fps <= 0) {
                return resetGameMode(packageName);
            }
            exec("cmd", "game", "reset", packageName);

            ExecResult setRes = runCmdGameSet(packageName, noScale ? "disable" : downscaleArg, fps);
            String out = (setRes.stdout + " " + setRes.stderr).trim();
            if (setRes.exitCode != 0 || out.toLowerCase(Locale.ROOT).contains("error")) {
                // On strict Android 13/14 ROMs, values > 0.9 may be rejected; fallback to native "disable"
                double parsed = -1;
                try { if (!noScale) parsed = Double.parseDouble(downscaleArg); } catch (NumberFormatException ignored) {}
                if (parsed > 0.9) {
                    setRes = runCmdGameSet(packageName, "disable", fps);
                    out = (setRes.stdout + " " + setRes.stderr).trim();
                }
                if (setRes.exitCode != 0 || out.toLowerCase(Locale.ROOT).contains("error")) {
                    return "ERR:Thiết bị không chấp nhận cấu hình (" + (out.isEmpty() ? "exit " + setRes.exitCode : out) + ")";
                }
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

    private static ExecResult runCmdGameSet(String packageName, String scaleArg, int fps) throws Exception {
        List<String> argv = new ArrayList<>();
        argv.add("cmd");
        argv.add("game");
        argv.add("set");
        argv.add("--downscale");
        argv.add(scaleArg);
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
    // Universal Multi-Layer Performance Engine (Weak devices + Gaming devices)
    // =========================================================================

    static double presetScaleForIndex(int presetIdx, double customScale) {
        switch (presetIdx) {
            case 0: return 0.60; // Máy yếu / Chống lag
            case 1: return 0.75; // Cân bằng mượt
            case 2: return 1.00; // Nguyên bản
            case 3: return 1.00; // Gaming Max
            default: return Math.max(0.45, Math.min(1.50, customScale));
        }
    }

    static int[] computeScaledWmDimensions(int nw, int nh, int nd, double scale) {
        if (nw <= 0 || nh <= 0 || scale >= 0.99) return new int[]{nw, nh, nd};
        int tw = Math.max(360, ((int) Math.round(nw * scale) / 8) * 8);
        int th = Math.max(640, ((int) Math.round(nh * scale) / 8) * 8);
        if (tw >= nw) tw = ((int) Math.round(nw * scale) / 4) * 4;
        if (th >= nh) th = ((int) Math.round(nh * scale) / 4) * 4;
        int td = nd > 0 ? Math.max(160, (int) Math.round(nd * scale)) : 0;
        return new int[]{tw, th, td};
    }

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
     * Áp dụng preset hiệu năng cross-device.
     */
    static String applyUniversalPreset(String packageName, JSONObject caps,
                                        int presetIdx, double customScale, int fpsTarget,
                                        boolean allowWmResize, boolean thermalOverride, boolean clearRam) {
        try {
            double scale = presetScaleForIndex(presetIdx, customScale);
            String presetName;
            switch (presetIdx) {
                case 0: presetName = "Máy yếu / Chống lag"; break;
                case 1: presetName = "Cân bằng mượt"; break;
                case 2: presetName = "Nguyên bản"; break;
                case 3: presetName = "Gaming Max"; break;
                default: presetName = "Tùy chỉnh"; break;
            }

            boolean hasGameMode  = caps.optBoolean("has_game_mode", false);
            boolean hasDc        = caps.optBoolean("has_device_config", false);
            boolean hasWm        = caps.optBoolean("has_wm", false);
            boolean hasThermal   = caps.optBoolean("has_thermal", false);
            boolean hasFpsUnlock = caps.optBoolean("has_fps_unlock", false);

            StringBuilder applied = new StringBuilder();
            boolean gameModeOk = false;
            boolean dcOk = false;

            // === Layer 1: Per-app GameMode (Pixel / AOSP GameManager) ===
            if (hasGameMode) {
                try {
                    String downscaleArg = (presetIdx == 2 || presetIdx == 3)
                            ? "disable"
                            : formatDownscaleArg(scale);
                    String gmRes = applyGameMode(packageName, downscaleArg, fpsTarget);
                    if (gmRes.startsWith("OK:")) {
                        gameModeOk = true;
                        applied.append("GameMode(")
                                .append("disable".equals(downscaleArg) ? "1.0×" : (downscaleArg + "×"))
                                .append(fpsTarget > 0 ? "/" + fpsTarget + "fps" : "")
                                .append(")");
                    }
                } catch (Throwable ignored) {
                }
            }

            // === Layer 2: device_config game_overlay (fallback Android 12/13 with game service) ===
            if (!gameModeOk && hasDc) {
                try {
                    if (presetIdx == 2 && fpsTarget <= 0) {
                        exec("device_config", "delete", "game_overlay", packageName);
                        dcOk = true;
                        applied.append("DeviceConfig(Reset)");
                    } else {
                        StringBuilder cfg = new StringBuilder();
                        cfg.append("mode=").append(presetIdx == 0 ? 3 : 2);
                        if (scale < 0.99) {
                            cfg.append(",downscaleFactor=").append(formatDownscaleArg(scale));
                        }
                        if (fpsTarget > 0) {
                            cfg.append(",fps=").append(fpsTarget);
                        }
                        ExecResult r = exec("device_config", "put", "game_overlay", packageName, cfg.toString());
                        String s = (r.stdout + " " + r.stderr).toLowerCase(Locale.ROOT);
                        if (r.exitCode == 0 && !s.contains("exception") && !s.contains("permission denial") && !s.contains("error")) {
                            dcOk = true;
                            applied.append("DeviceConfig");
                        }
                    }
                } catch (Throwable ignored) {
                }
            }

            // === Layer 3: WM Resolution Scaling (Universal fallback for non-GameMode devices) ===
            if (!gameModeOk && !dcOk && hasWm) {
                JSONObject st = probeUniversalPerfState(packageName, caps);
                boolean currentlyOverridden = st.optBoolean("wm_override", false) || st.optBoolean("wm_density_override", false);
                if (scale < 0.99 && allowWmResize) {
                    int nw = caps.optInt("native_width", 0);
                    int nh = caps.optInt("native_height", 0);
                    int nd = caps.optInt("native_density", 0);
                    int[] dim = computeScaledWmDimensions(nw, nh, nd, scale);
                    if (dim[0] > 0 && dim[1] > 0) {
                        ExecResult r1 = exec("wm", "size", dim[0] + "x" + dim[1]);
                        if (r1.exitCode == 0) {
                            if (dim[2] > 0) exec("wm", "density", Integer.toString(dim[2]));
                            if (applied.length() > 0) applied.append(" + ");
                            applied.append("WM(").append(dim[0]).append("×").append(dim[1]).append(")");
                        }
                    }
                } else if (currentlyOverridden && (scale >= 0.99 || !allowWmResize)) {
                    exec("wm", "size", "reset");
                    exec("wm", "density", "reset");
                    if (applied.length() > 0) applied.append(" + ");
                    applied.append("WM(Gốc)");
                }
            }

            // === Layer 4: Thermal Unlock (cmd thermalservice — Snapdragon / MediaTek / Pixel) ===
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
                } else {
                    try {
                        JSONObject st = probeUniversalPerfState(packageName, caps);
                        if (st.optBoolean("thermal_override", false)) {
                            exec("cmd", "thermalservice", "reset");
                            if (applied.length() > 0) applied.append(" + ");
                            applied.append("ThermalAuto");
                        }
                    } catch (Throwable ignored) {
                    }
                }
            }

            // === Layer 5: Android 15+ 60Hz Game Cap Unlock (all OEMs) ===
            if (hasFpsUnlock) {
                boolean wantUnlock = fpsTarget > 60 || (presetIdx == 3 && fpsTarget == 0);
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

            // === Layer 6: Background RAM Purge (Universal — helps 4GB/6GB/8GB phones) ===
            if (clearRam && presetIdx != 2) {
                try {
                    ExecResult r = exec("am", "kill-all");
                    if (r.exitCode == 0) {
                        if (applied.length() > 0) applied.append(" + ");
                        applied.append("DọnRAM");
                    }
                } catch (Throwable ignored) {
                }
            }

            if (applied.length() == 0) {
                if (presetIdx == 2) {
                    return "OK:Nguyên bản";
                }
                return "ERR:Không áp dụng được layer hệ thống nào trên ROM này. Hãy dùng Mod Mở Khóa Đồ Họa In-Game bên dưới!";
            }
            return "OK:" + applied + " · " + presetName
                    + (fpsTarget > 0 ? " (" + fpsTarget + " FPS)" : "");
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
