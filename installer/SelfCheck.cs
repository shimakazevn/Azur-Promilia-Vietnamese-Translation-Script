using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.Text;

namespace AzurPromiliaVIInstaller
{
    internal sealed class SelfCheckReport
    {
        public readonly List<string> Lines = new List<string>();
        public int ErrorCount = 0;
        public int WarningCount = 0;
        public string Recommendation = "";

        public void Ok(string msg)
        {
            Lines.Add("[OK] " + msg);
        }

        public void Warn(string msg)
        {
            WarningCount++;
            Lines.Add("[CẢNH BÁO] " + msg);
        }

        public void Fail(string msg)
        {
            ErrorCount++;
            Lines.Add("[LỖI] " + msg);
        }

        public string BuildSummaryText()
        {
            var sb = new StringBuilder();
            foreach (string line in Lines) sb.AppendLine(line);
            if (!string.IsNullOrEmpty(Recommendation))
            {
                sb.AppendLine();
                sb.Append("Khuyến nghị: ").AppendLine(Recommendation);
            }
            return sb.ToString().TrimEnd();
        }
    }

    internal static class SelfCheck
    {
        public static SelfCheckReport RunDiagnostics(
            string gameDir,
            string launcherDir,
            string packRoot,
            RemoteRelease remote,
            bool tw)
        {
            var report = new SelfCheckReport();
            string dataRoot = Helpers.ResolveGameDataDir(gameDir, tw);

            // 1. Game & Launcher folders + write permission
            if (string.IsNullOrEmpty(gameDir) || string.IsNullOrEmpty(dataRoot) || !Directory.Exists(dataRoot))
            {
                report.Fail("Chưa tìm thấy thư mục dữ liệu game hợp lệ (" + (tw ? "TW" : "JP") + ").");
            }
            else
            {
                bool canWrite = Helpers.CanWriteDir(dataRoot);
                report.Ok("Thư mục game: " + gameDir + (canWrite ? " (Ghi trực tiếp OK)" : " (Cần UAC Admin khi patch)"));
            }

            if (!string.IsNullOrEmpty(launcherDir))
            {
                string resPath = Path.Combine(launcherDir, "resources");
                if (Directory.Exists(resPath))
                    report.Ok("Thư mục Launcher: " + launcherDir);
                else
                    report.Warn("Không thấy thư mục resources/ trong Launcher đã chọn.");
            }

            // 2. Disk free space check
            string spaceTarget = !string.IsNullOrEmpty(dataRoot) && Directory.Exists(dataRoot)
                ? dataRoot
                : Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData);
            try
            {
                string rootPath = Path.GetPathRoot(Path.GetFullPath(spaceTarget));
                if (!string.IsNullOrEmpty(rootPath))
                {
                    DriveInfo di = new DriveInfo(rootPath);
                    long freeMb = di.AvailableFreeSpace / (1024 * 1024);
                    if (freeMb < 300)
                        report.Fail("Ổ đĩa " + rootPath + " chỉ còn " + freeMb + " MB (< 300 MB) — không đủ để sao lưu/patch!");
                    else if (freeMb < 1024)
                        report.Warn("Ổ đĩa " + rootPath + " còn " + freeMb + " MB (< 1 GB). Nên dọn bớt cache nếu tải gói Full.");
                    else
                        report.Ok("Dung lượng trống ổ " + rootPath + ": " + freeMb + " MB.");
                }
            }
            catch { }

            // 3. Running game / launcher process lock check
            string gameProc = tw ? "AzurPromilia" : "AzurPromiliaJP";
            Process[] gProcs = Process.GetProcessesByName(gameProc);
            if (gProcs != null && gProcs.Length > 0)
            {
                foreach (Process p in gProcs) { try { p.Dispose(); } catch { } }
                report.Warn("Tiến trình " + gameProc + ".exe đang chạy (sẽ cần đóng trước khi patch/khôi phục).");
            }
            else
            {
                report.Ok("Game không chạy (không bị khóa file).");
            }

            // 4. Partial update temp files check
            if (!string.IsNullOrEmpty(dataRoot) && Directory.Exists(dataRoot))
            {
                List<string> temps = ManifestInspector.DetectPartialUpdateTempFiles(dataRoot);
                if (temps.Count > 0)
                    report.Warn("Phát hiện " + temps.Count + " file tải dở (" + string.Join(", ", temps.ToArray()) + "). Hãy mở Launcher gốc tải xong trước.");
                else
                    report.Ok("Không có file tải cập nhật dở dang trong .res/.");
            }

            // 5. Per-package content_build comparison
            if (!string.IsNullOrEmpty(dataRoot) && Directory.Exists(dataRoot))
            {
                Dictionary<string, string> liveCb = ManifestInspector.ReadPackageContentBuilds(dataRoot);
                Dictionary<string, string> remoteCb = remote != null ? (tw ? remote.tw_content_build : remote.jp_content_build) : null;
                string diffSummary = ManifestInspector.SummarizeContentBuildDiff(liveCb, remoteCb);
                report.Ok("Content-Build: " + diffSummary);

                // Backup check (Static / Dynamic / Dynamic Deblur)
                bool dynOk = DynamicRawPatcher.HasDynamicState(gameDir, tw);
                bool stBackupOk = Directory.Exists(Path.Combine(gameDir, tw ? ".vi-tw-3464812-backup" : ".vi-jp-crc-readonly-3219598-backup")) ||
                    HasAnyBackupFolder(gameDir);
                if (dynOk || stBackupOk)
                    report.Ok("Bản sao lưu gốc: Sẵn sàng khôi phục (" + (dynOk ? "Dynamic" : "Static") + ").");
                else
                    report.Ok("Bản sao lưu gốc: Chưa patch (sẽ tự sao lưu ở lần cài đầu).");
            }

            // 6. GitHub / Mirror state
            if (remote != null && !string.IsNullOrEmpty(remote.version))
                report.Ok("Kết nối máy chủ phát hành OK (" + remote.version + " qua " + remote.source + ").");
            else
                report.Warn("Chưa kết nối được GitHub/Mirror (vẫn dùng được gói/từ điển cục bộ nếu đã tải trước).");

            if (report.ErrorCount > 0)
                report.Recommendation = "Khắc phục các mục [LỖI] ở trên rồi chạy lại.";
            else if (report.WarningCount > 0)
                report.Recommendation = "Có thể bấm Cài đặt ngay, chú ý các mục [CẢNH BÁO].";
            else
                report.Recommendation = "Môi trường hoàn hảo — sẵn sàng Cài đặt / Cập nhật Việt hóa!";

            return report;
        }

        private static bool HasAnyBackupFolder(string gameDir)
        {
            if (string.IsNullOrEmpty(gameDir) || !Directory.Exists(gameDir)) return false;
            try
            {
                foreach (string d in Directory.GetDirectories(gameDir))
                {
                    string name = Path.GetFileName(d);
                    if (!string.IsNullOrEmpty(name) && name.StartsWith(".vi-", StringComparison.OrdinalIgnoreCase))
                        return true;
                }
            }
            catch { }
            return false;
        }
    }
}
