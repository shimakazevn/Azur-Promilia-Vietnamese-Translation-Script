package vn.shimakaze.azurpromiliavi;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 1-click Android pre-patch and restore-readiness Self-Check diagnostics.
 */
final class SelfCheckDiagnostics {

    static final class Report {
        final List<String> lines = new ArrayList<>();
        int errorCount = 0;
        int warningCount = 0;
        String recommendation = "";

        void ok(String msg) {
            lines.add("[OK] " + msg);
        }

        void warn(String msg) {
            warningCount++;
            lines.add("[CẢNH BÁO] " + msg);
        }

        void fail(String msg) {
            errorCount++;
            lines.add("[LỖI] " + msg);
        }

        String buildText() {
            StringBuilder sb = new StringBuilder();
            for (String line : lines) {
                sb.append(line).append('\n');
            }
            if (!recommendation.isEmpty()) {
                sb.append('\n').append("Khuyến nghị: ").append(recommendation);
            }
            return sb.toString().trim();
        }
    }

    private SelfCheckDiagnostics() {
    }

    static Report run(
            boolean backendReady,
            PatchEngine.ShizukuStatus shizukuStatus,
            boolean gameInstalled,
            String gameFilesDir,
            JSONObject lastProbe,
            JSONObject lastDynamicProbe,
            JSONObject lastDynamicDeblurProbe,
            JSONObject remoteInfo) {
        Report r = new Report();

        // 1. Shizuku status
        if (backendReady) {
            r.ok("Shizuku sẵn sàng (" + shizukuStatus.name() + ").");
        } else {
            r.fail("Shizuku chưa sẵn sàng (" + shizukuStatus.name() + ") — hãy mở Shizuku & cấp quyền.");
        }

        // 2. Game installation
        if (!gameInstalled) {
            r.fail("Chưa tìm thấy Azur Promilia JP (com.Yostar.AzurpromiliaJP) trên máy.");
        } else {
            r.ok("Đã cài Azur Promilia JP.");
        }

        // 3. Shell environment diagnostics (content_build, free space, temp files)
        JSONObject env = backendReady && gameInstalled
                ? ShizukuShellBackend.readEnvironmentDiagnostics(gameFilesDir)
                : new JSONObject();

        long freeMb = env.optLong("free_mb", -1L);
        if (freeMb >= 0) {
            if (freeMb < 300) {
                r.fail("Bộ nhớ trống chỉ còn " + freeMb + " MB (< 300 MB) — không đủ để sao lưu/patch.");
            } else if (freeMb < 1024) {
                r.warn("Bộ nhớ trống còn " + freeMb + " MB (< 1 GB). Nên giữ dư dung lượng.");
            } else {
                r.ok("Bộ nhớ trống vùng dữ liệu game: " + freeMb + " MB.");
            }
        }

        boolean hasTemps = env.optBoolean("has_temp_files", false);
        if (hasTemps) {
            r.warn("Phát hiện file tạm đang cập nhật dở (.tmp/.downloading) trong .res/. Hãy vào game tải xong trước.");
        } else if (backendReady && gameInstalled) {
            r.ok("Không có file tải cập nhật dở dang trong .res/.");
        }

        // 4. Content-build comparison
        Map<String, String> liveCb = ManifestInspector.parseContentBuildMap(env.optJSONObject("content_build"));
        JSONObject remoteAn = remoteInfo != null ? remoteInfo.optJSONObject("android") : null;
        Map<String, String> remoteCb = ManifestInspector.parseContentBuildMap(
                remoteAn != null ? remoteAn.optJSONObject("content_build") : null);
        if (!liveCb.isEmpty()) {
            r.ok("Content-Build: " + ManifestInspector.summarizeDiff(liveCb, remoteCb));
        }

        // 5. Backup & restore readiness
        int staticBak = lastProbe != null ? lastProbe.optInt("backup_count", 0) : 0;
        boolean dynBak = lastDynamicProbe != null && lastDynamicProbe.optBoolean("backup_ok", false);
        boolean ddBak = lastDynamicDeblurProbe != null && lastDynamicDeblurProbe.optBoolean("backup_ok", false);
        if (dynBak || ddBak || staticBak > 0) {
            r.ok("Bản sao lưu gốc: Sẵn sàng khôi phục ("
                    + (dynBak ? "Dynamic VI" : (staticBak > 0 ? "Static " + staticBak + " file" : ""))
                    + (ddBak ? " + Dynamic Deblur" : "") + ").");
        } else {
            r.ok("Bản sao lưu gốc: Chưa patch (sẽ tự tạo bản sao lưu trước khi ghi).");
        }

        // 6. GitHub / Mirror connectivity
        if (remoteInfo != null) {
            r.ok("Kết nối GitHub/Mirror OK (" + remoteInfo.optString("version", "?") + ").");
        } else {
            r.warn("Chưa tải được latest-vi.json (kiểm tra mạng hoặc dùng .ZIP offline).");
        }

        if (r.errorCount > 0) {
            r.recommendation = "Khắc phục các mục [LỖI] ở trên rồi thử lại.";
        } else if (r.warningCount > 0) {
            r.recommendation = "Có thể cài Việt hóa, lưu ý các mục [CẢNH BÁO].";
        } else {
            r.recommendation = "Thiết bị đạt chuẩn — sẵn sàng Cài đặt / Cập nhật Việt hóa!";
        }
        return r;
    }
}
