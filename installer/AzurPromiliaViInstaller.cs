using System;
using System.Collections;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.IO.Compression;
using System.Net;
using System.Reflection;
using System.Runtime.InteropServices;
using System.Security.Cryptography;
using System.Security.Principal;
using System.Text;
using System.Threading;
using System.Web.Script.Serialization;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Interop;
using System.Windows.Media;
using System.Windows.Media.Effects;
using System.Windows.Media.Imaging;
using WF = System.Windows.Forms;

[assembly: AssemblyTitle("Azur Promilia VI Installer & Auto-Updater")]
[assembly: AssemblyDescription("Bo cai dat & tu dong cap nhat Viet hoa Azur Promilia (JP & TW)")]
[assembly: AssemblyCompany("shimakazevn")]
[assembly: AssemblyProduct("AzurPromilia-VI-Setup")]
[assembly: AssemblyVersion("1.0.44.0")]
[assembly: AssemblyFileVersion("1.0.44.0")]

namespace AzurPromiliaVIInstaller
{
    internal static class Config
    {
        public const string RepoSlug = "shimakazevn/Azur-Promilia-Vietnamese-Translation-Script";
        public const string ReleaseLatestJsonUrl = "https://github.com/" + RepoSlug + "/releases/latest/download/latest-vi.json";
        public const string LatestJsonUrl = "https://raw.githubusercontent.com/" + RepoSlug + "/main/latest-vi.json";
        public const string JsDelivrLatestJsonUrl = "https://cdn.jsdelivr.net/gh/" + RepoSlug + "@main/latest-vi.json";
        public const string ReleasesApiUrl = "https://api.github.com/repos/" + RepoSlug + "/releases/latest";
        public const string CurrentInstallerVersion = "v1.0.44";
        public const string MessengerSupportUrl = "https://m.me/104012065482041";
        public static readonly string AppDataDir = Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
            "AzurPromiliaVI"
        );
        public static readonly string StatePath = Path.Combine(AppDataDir, "state.json");
        public static readonly string CacheRoot = Path.Combine(AppDataDir, "cache");
        public static readonly string MediaRoot = Path.Combine(AppDataDir, "media");
    }

    internal class InstallerState
    {
        public string selected_server = "jp";
        public string installed_version = "";
        public string jp_game_path = "";
        public string jp_launcher_path = "";
        public string tw_game_path = "";
        public string tw_launcher_path = "";
        public bool auto_update_on_launch = true;
        public bool enable_bgm = true;
        public bool enable_video = true;
        public string last_checked_utc = "";
    }

    internal class RemoteRelease
    {
        public string version = "";
        public string dict_version = "";
        public string published_at = "";
        public string jp_resource_version = "";
        public string jp_launcher_version = "";
        public Dictionary<string, string> jp_content_build = new Dictionary<string, string>(StringComparer.OrdinalIgnoreCase);
        public string full_zip_name = "";
        public string full_zip_url = "";
        public List<string> full_zip_mirrors = new List<string>();
        public string full_zip_sha256 = "";
        public long full_zip_size = 0;
        public string tw_resource_version = "";
        public Dictionary<string, string> tw_content_build = new Dictionary<string, string>(StringComparer.OrdinalIgnoreCase);
        public string tw_zip_name = "";
        public string tw_zip_url = "";
        public List<string> tw_zip_mirrors = new List<string>();
        public string tw_zip_sha256 = "";
        public long tw_zip_size = 0;
        public string installer_url = "";
        public string installer_sha256 = "";
        public string dict_jp_url = "";
        public List<string> dict_jp_mirrors = new List<string>();
        public string dict_jp_sha256 = "";
        public long dict_jp_size = 0;
        public string dict_tw_url = "";
        public List<string> dict_tw_mirrors = new List<string>();
        public string dict_tw_sha256 = "";
        public long dict_tw_size = 0;
        public string notes = "";
        public string source = "";
    }

    internal static class Helpers
    {
        public static readonly JavaScriptSerializer Json = new JavaScriptSerializer { MaxJsonLength = 16 * 1024 * 1024 };

        public static void InitTls()
        {
            DownloadClient.InitTls();
        }

        public static int CompareVersions(string a, string b)
        {
            int[] pa = ParseVersionParts(a);
            int[] pb = ParseVersionParts(b);
            int max = Math.Max(pa.Length, pb.Length);
            for (int i = 0; i < max; i++)
            {
                int va = i < pa.Length ? pa[i] : 0;
                int vb = i < pb.Length ? pb[i] : 0;
                if (va != vb) return va > vb ? 1 : -1;
            }
            return 0;
        }

        private static int[] ParseVersionParts(string ver)
        {
            if (string.IsNullOrWhiteSpace(ver)) return new int[0];
            string s = ver.Trim();
            if (s.StartsWith("v", StringComparison.OrdinalIgnoreCase)) s = s.Substring(1);
            int dash = s.IndexOf('-');
            if (dash >= 0) s = s.Substring(0, dash);
            string[] tokens = s.Split('.');
            List<int> nums = new List<int>();
            foreach (string tok in tokens)
            {
                int n;
                if (int.TryParse(tok.Trim(), out n)) nums.Add(n);
            }
            return nums.ToArray();
        }

        public static BitmapImage LoadEmbeddedImage(string resourceName)
        {
            try
            {
                using (Stream s = Assembly.GetExecutingAssembly().GetManifestResourceStream(resourceName))
                {
                    if (s == null) return null;
                    MemoryStream ms = new MemoryStream();
                    s.CopyTo(ms);
                    ms.Position = 0;
                    BitmapImage bmp = new BitmapImage();
                    bmp.BeginInit();
                    bmp.CacheOption = BitmapCacheOption.OnLoad;
                    bmp.StreamSource = ms;
                    bmp.EndInit();
                    bmp.Freeze();
                    ms.Dispose();
                    return bmp;
                }
            }
            catch { return null; }
        }

        public static ImageSource LoadEmbeddedIcon(string resourceName)
        {
            try
            {
                using (Stream s = Assembly.GetExecutingAssembly().GetManifestResourceStream(resourceName))
                {
                    if (s == null) return null;
                    MemoryStream ms = new MemoryStream();
                    s.CopyTo(ms);
                    ms.Position = 0;
                    BitmapDecoder dec = BitmapDecoder.Create(ms, BitmapCreateOptions.PreservePixelFormat, BitmapCacheOption.OnLoad);
                    if (dec.Frames.Count > 0)
                    {
                        BitmapFrame frame = dec.Frames[0];
                        frame.Freeze();
                        ms.Dispose();
                        return frame;
                    }
                    ms.Dispose();
                }
            }
            catch { }
            return null;
        }

        public static string ExtractEmbeddedMedia(string resourceName, string fileName)
        {
            try
            {
                using (Stream s = Assembly.GetExecutingAssembly().GetManifestResourceStream(resourceName))
                {
                    if (s == null) return "";
                    Directory.CreateDirectory(Config.MediaRoot);
                    string dest = Path.Combine(Config.MediaRoot, fileName);
                    long expectedLen = s.Length;
                    if (File.Exists(dest))
                    {
                        FileInfo fi = new FileInfo(dest);
                        if (fi.Length == expectedLen) return dest;
                    }
                    string tmp = dest + ".tmp";
                    using (FileStream fs = File.Create(tmp))
                        s.CopyTo(fs);
                    if (File.Exists(dest)) File.Delete(dest);
                    File.Move(tmp, dest);
                    return dest;
                }
            }
            catch { return ""; }
        }

        public static string Sha256File(string path)
        {
            using (FileStream fs = File.OpenRead(path))
            using (SHA256 sha = SHA256.Create())
            {
                byte[] hash = sha.ComputeHash(fs);
                StringBuilder sb = new StringBuilder(64);
                for (int i = 0; i < hash.Length; i++)
                    sb.Append(hash[i].ToString("x2"));
                return sb.ToString();
            }
        }

        public static bool IsAdmin()
        {
            try
            {
                using (WindowsIdentity id = WindowsIdentity.GetCurrent())
                {
                    WindowsPrincipal p = new WindowsPrincipal(id);
                    return p.IsInRole(WindowsBuiltInRole.Administrator);
                }
            }
            catch { return false; }
        }

        public static bool CanWriteDir(string dir)
        {
            if (string.IsNullOrEmpty(dir) || !Directory.Exists(dir)) return false;
            string probe = Path.Combine(dir, ".vi-write-probe-" + Guid.NewGuid().ToString("N") + ".tmp");
            try
            {
                File.WriteAllText(probe, "1");
                File.Delete(probe);
                return true;
            }
            catch { return false; }
            finally
            {
                try { if (File.Exists(probe)) File.Delete(probe); } catch { }
            }
        }

        public static InstallerState LoadState()
        {
            try
            {
                if (File.Exists(Config.StatePath))
                {
                    string raw = File.ReadAllText(Config.StatePath, Encoding.UTF8);
                    InstallerState st = Json.Deserialize<InstallerState>(raw);
                    if (st != null) return st;
                }
            }
            catch { }
            return new InstallerState();
        }

        public static void SaveState(InstallerState st)
        {
            Directory.CreateDirectory(Config.AppDataDir);
            string json = Json.Serialize(st);
            File.WriteAllText(Config.StatePath, json, new UTF8Encoding(false));
        }

        public static string FindJpGameRoot(string hint)
        {
            List<string> candidates = new List<string>();
            if (!string.IsNullOrWhiteSpace(hint))
            {
                try
                {
                    string h = Path.GetFullPath(hint.Trim().Trim('"'));
                    if (File.Exists(h)) h = Path.GetDirectoryName(h);
                    candidates.Add(h);
                    if (string.Equals(Path.GetFileName(h), "AzurPromiliaJP_Data", StringComparison.OrdinalIgnoreCase))
                        candidates.Add(Path.GetDirectoryName(h));
                    candidates.Add(Path.Combine(h, "AZUPRO_JP"));
                    candidates.Add(Path.Combine(h, "YostarGames", "AZUPRO_JP"));
                }
                catch { }
            }
            foreach (DriveInfo d in DriveInfo.GetDrives())
            {
                if (d.DriveType != DriveType.Fixed && d.DriveType != DriveType.Removable) continue;
                string root = d.RootDirectory.FullName;
                candidates.Add(Path.Combine(root, "YostarGames", "AZUPRO_JP"));
                candidates.Add(Path.Combine(root, "Games", "YostarGames", "AZUPRO_JP"));
                candidates.Add(Path.Combine(root, "AZUPRO_JP"));
                candidates.Add(Path.Combine(root, "Program Files", "YostarGames", "AZUPRO_JP"));
                candidates.Add(Path.Combine(root, "Program Files (x86)", "YostarGames", "AZUPRO_JP"));
            }
            foreach (string c in candidates)
            {
                try
                {
                    if (File.Exists(Path.Combine(c, "AzurPromiliaJP.exe")) &&
                        Directory.Exists(Path.Combine(c, "AzurPromiliaJP_Data")))
                        return Path.GetFullPath(c);
                }
                catch { }
            }
            return "";
        }

        public static string ResolveTwDataDir(string gameRoot)
        {
            if (string.IsNullOrEmpty(gameRoot)) return "";
            string defaultDataDir = Path.Combine(gameRoot, "AzurPromilia_Data");
            if (Directory.Exists(defaultDataDir)) return defaultDataDir;
            string twDataDir = Path.Combine(gameRoot, "AzurPromiliaTW_Data");
            if (Directory.Exists(twDataDir)) return twDataDir;
            return "";
        }

        public static string ResolveGameDataDir(string gameRoot, bool tw)
        {
            if (string.IsNullOrEmpty(gameRoot)) return "";
            return tw ? ResolveTwDataDir(gameRoot) : Path.Combine(gameRoot, "AzurPromiliaJP_Data");
        }

        public static string GetGameResourceVersion(string dataRoot)
        {
            return ManifestInspector.GetGameResourceVersion(dataRoot);
        }

        public static string GetPlanResourceVersion(string packRoot, bool tw)
        {
            string planFile = tw ? "tw-deployment-vi.json" : "jp-deployment-vi.json";
            try
            {
                string planPath = !string.IsNullOrEmpty(packRoot)
                    ? Path.Combine(packRoot, "tools", planFile)
                    : Path.Combine(AppDomain.CurrentDomain.BaseDirectory, "tools", planFile);
                if (!File.Exists(planPath))
                    planPath = Path.Combine(AppDomain.CurrentDomain.BaseDirectory, "tools", planFile);
                if (File.Exists(planPath))
                {
                    var doc = Json.Deserialize<Dictionary<string, object>>(File.ReadAllText(planPath, Encoding.UTF8));
                    if (doc != null && doc.ContainsKey("resource_version"))
                    {
                        string rv = Convert.ToString(doc["resource_version"]);
                        if (!string.IsNullOrWhiteSpace(rv)) return rv.Trim();
                    }
                }
            }
            catch { }
            return tw ? "36053139" : "36345835";
        }

        public static string GetTwPlanResourceVersion(string packRoot)
        {
            return GetPlanResourceVersion(packRoot, true);
        }

        public static string FindTwGameRoot(string hint)
        {
            List<string> candidates = new List<string>();
            if (!string.IsNullOrWhiteSpace(hint))
            {
                try
                {
                    string h = Path.GetFullPath(hint.Trim().Trim('"'));
                    if (File.Exists(h)) h = Path.GetDirectoryName(h);
                    candidates.Add(h);
                    string leaf = Path.GetFileName(h);
                    if (string.Equals(leaf, "AzurPromilia_Data", StringComparison.OrdinalIgnoreCase) ||
                        string.Equals(leaf, "AzurPromiliaTW_Data", StringComparison.OrdinalIgnoreCase))
                        candidates.Add(Path.GetDirectoryName(h));
                    candidates.Add(Path.Combine(h, "AzurPromilia_TC"));
                    candidates.Add(Path.Combine(h, "AzurPromilia_TC_game"));
                    candidates.Add(Path.Combine(h, "AzurPromilia_TC", "AzurPromilia_TC_game"));
                }
                catch { }
            }
            foreach (DriveInfo d in DriveInfo.GetDrives())
            {
                if (d.DriveType != DriveType.Fixed && d.DriveType != DriveType.Removable) continue;
                string root = d.RootDirectory.FullName;
                candidates.Add(Path.Combine(root, "AzurPromilia_TC", "AzurPromilia_TC_game"));
                candidates.Add(Path.Combine(root, "AzurPromilia_TC"));
                candidates.Add(Path.Combine(root, "Games", "AzurPromilia_TC", "AzurPromilia_TC_game"));
                candidates.Add(Path.Combine(root, "Games", "AzurPromilia_TC"));
                candidates.Add(Path.Combine(root, "Game", "AzurPromilia_TC", "AzurPromilia_TC_game"));
                candidates.Add(Path.Combine(root, "Game", "AzurPromilia_TC"));
                candidates.Add(Path.Combine(root, "AzurPromilia_TC_game"));
                candidates.Add(Path.Combine(root, "AzurPromilia"));
            }
            foreach (string c in candidates)
            {
                try
                {
                    if (File.Exists(Path.Combine(c, "AzurPromilia.exe")) &&
                        !string.IsNullOrEmpty(ResolveTwDataDir(c)))
                        return Path.GetFullPath(c);
                }
                catch { }
            }
            return "";
        }

        public static string FindJpLauncherRoot(string hint, string gameRoot)
        {
            List<string> candidates = new List<string>();
            if (!string.IsNullOrWhiteSpace(hint))
            {
                try
                {
                    string h = Path.GetFullPath(hint.Trim().Trim('"'));
                    if (File.Exists(h)) h = Path.GetDirectoryName(h);
                    candidates.Add(h);
                    candidates.Add(Path.Combine(h, "AZUPRO_JP_Gamelauncher"));
                }
                catch { }
            }
            if (!string.IsNullOrWhiteSpace(gameRoot))
            {
                try
                {
                    string parent = Path.GetDirectoryName(gameRoot);
                    if (!string.IsNullOrEmpty(parent))
                        candidates.Add(Path.Combine(parent, "AZUPRO_JP_Gamelauncher"));
                }
                catch { }
            }
            foreach (DriveInfo d in DriveInfo.GetDrives())
            {
                if (d.DriveType != DriveType.Fixed && d.DriveType != DriveType.Removable) continue;
                string root = d.RootDirectory.FullName;
                candidates.Add(Path.Combine(root, "YostarGames", "AZUPRO_JP_Gamelauncher"));
                candidates.Add(Path.Combine(root, "Games", "YostarGames", "AZUPRO_JP_Gamelauncher"));
                candidates.Add(Path.Combine(root, "AZUPRO_JP_Gamelauncher"));
                candidates.Add(Path.Combine(root, "Program Files", "YostarGames", "AZUPRO_JP_Gamelauncher"));
            }
            foreach (string c in candidates)
            {
                try
                {
                    if (File.Exists(Path.Combine(c, "AZUPRO_JP_Gamelauncher.exe")) &&
                        File.Exists(Path.Combine(c, "resources", "app.asar")))
                        return Path.GetFullPath(c);
                }
                catch { }
            }
            return "";
        }

        public static string FindTwLauncherRoot(string hint, string gameRoot)
        {
            List<string> candidates = new List<string>();
            Action<string> addTree = (dir) =>
            {
                if (string.IsNullOrWhiteSpace(dir)) return;
                try
                {
                    string p = Path.GetFullPath(dir.Trim().Trim('"'));
                    if (File.Exists(p)) p = Path.GetDirectoryName(p);
                    candidates.Add(p);
                    if (Directory.Exists(p))
                    {
                        foreach (string sub in Directory.GetDirectories(p))
                            candidates.Add(sub);
                    }
                }
                catch { }
            };
            addTree(hint);
            if (!string.IsNullOrWhiteSpace(gameRoot))
            {
                try { addTree(Path.GetDirectoryName(gameRoot)); } catch { }
            }
            foreach (string regRoot in new[] {
                @"HKEY_CURRENT_USER\Software\Microsoft\Windows\CurrentVersion\Uninstall",
                @"HKEY_LOCAL_MACHINE\Software\Microsoft\Windows\CurrentVersion\Uninstall",
                @"HKEY_LOCAL_MACHINE\SOFTWARE\WOW6432Node\Microsoft\Windows\CurrentVersion\Uninstall"
            })
            {
                try
                {
                    using (var rk = regRoot.StartsWith("HKEY_CURRENT_USER")
                        ? Microsoft.Win32.Registry.CurrentUser.OpenSubKey(regRoot.Substring(18))
                        : Microsoft.Win32.Registry.LocalMachine.OpenSubKey(regRoot.Substring(19)))
                    {
                        if (rk == null) continue;
                        foreach (string subName in rk.GetSubKeyNames())
                        {
                            using (var sk = rk.OpenSubKey(subName))
                            {
                                if (sk == null) continue;
                                string dn = Convert.ToString(sk.GetValue("DisplayName"));
                                string icon = Convert.ToString(sk.GetValue("DisplayIcon"));
                                string loc = Convert.ToString(sk.GetValue("InstallLocation"));
                                if ((dn ?? "").IndexOf("AzurPromilia", StringComparison.OrdinalIgnoreCase) >= 0 ||
                                    (dn ?? "").IndexOf("藍色星原") >= 0 || (dn ?? "").IndexOf("蓝色星原") >= 0 ||
                                    (loc ?? "").IndexOf("AzurPromilia_TC", StringComparison.OrdinalIgnoreCase) >= 0)
                                {
                                    addTree(icon);
                                    addTree(loc);
                                }
                            }
                        }
                    }
                }
                catch { }
            }
            foreach (DriveInfo d in DriveInfo.GetDrives())
            {
                if (d.DriveType != DriveType.Fixed && d.DriveType != DriveType.Removable) continue;
                string root = d.RootDirectory.FullName;
                addTree(Path.Combine(root, "AzurPromilia_TC"));
                addTree(Path.Combine(root, "Games", "AzurPromilia_TC"));
                addTree(Path.Combine(root, "Game", "AzurPromilia_TC"));
            }
            string best = "";
            foreach (string c in candidates)
            {
                try
                {
                    if (File.Exists(Path.Combine(c, "launcher.exe")) &&
                        File.Exists(Path.Combine(c, "resources", "app.asar")))
                    {
                        string full = Path.GetFullPath(c);
                        if (string.IsNullOrEmpty(best) || StringComparer.OrdinalIgnoreCase.Compare(full, best) > 0)
                            best = full;
                    }
                }
                catch { }
            }
            return best;
        }

        public static string DetectVersionInDir(string dir, string exeDir)
        {
            if (string.IsNullOrEmpty(dir)) return "";
            string verFile = Path.Combine(dir, "VERSION.txt");
            if (File.Exists(verFile))
                return File.ReadAllText(verFile, Encoding.UTF8).Trim();
            string latestFile = Path.Combine(dir, "latest-vi.json");
            if (File.Exists(latestFile))
            {
                try
                {
                    var doc = Json.Deserialize<Dictionary<string, object>>(File.ReadAllText(latestFile, Encoding.UTF8));
                    if (doc != null && doc.ContainsKey("version"))
                    {
                        string v = Convert.ToString(doc["version"]);
                        if (!string.IsNullOrWhiteSpace(v)) return v.Trim();
                    }
                }
                catch { }
            }
            if (!string.IsNullOrEmpty(exeDir) && string.Equals(Path.GetFullPath(dir), Path.GetFullPath(exeDir), StringComparison.OrdinalIgnoreCase))
                return Config.CurrentInstallerVersion;
            return "";
        }

        public static bool IsValidPackRoot(string dir, bool tw)
        {
            if (string.IsNullOrEmpty(dir)) return false;
            if (tw)
            {
                return File.Exists(Path.Combine(dir, "tools", "Apply-CRCZH.ps1")) &&
                       File.Exists(Path.Combine(dir, "tools", "tw-deployment-vi.json")) &&
                       File.Exists(Path.Combine(dir, "payload-vi", "tw_game", "resources.assets"));
            }
            return File.Exists(Path.Combine(dir, "tools", "Apply-JPCRCZH.ps1")) &&
                   File.Exists(Path.Combine(dir, "tools", "jp-deployment-vi.json")) &&
                   File.Exists(Path.Combine(dir, "payload-vi", "jp_game", "resources.assets"));
        }

        public static string FindPayloadPackRoot(out string detectedVersion, bool tw = false)
        {
            detectedVersion = "";
            string exeDir = Path.GetDirectoryName(Assembly.GetExecutingAssembly().Location);
            List<string> candidates = new List<string>
            {
                exeDir,
                Path.GetDirectoryName(exeDir),
                Path.Combine(Config.AppDataDir, "active")
            };
            if (Directory.Exists(Config.CacheRoot))
            {
                string[] dirs = Directory.GetDirectories(Config.CacheRoot);
                Array.Sort(dirs, StringComparer.OrdinalIgnoreCase);
                Array.Reverse(dirs);
                foreach (string d in dirs) candidates.Add(d);
            }
            foreach (string c in candidates)
            {
                if (string.IsNullOrEmpty(c)) continue;
                if (IsValidPackRoot(c, tw))
                {
                    detectedVersion = DetectVersionInDir(c, exeDir);
                    return Path.GetFullPath(c);
                }
                try
                {
                    foreach (string sub in Directory.GetDirectories(c))
                    {
                        if (IsValidPackRoot(sub, tw))
                        {
                            detectedVersion = DetectVersionInDir(sub, exeDir);
                            return Path.GetFullPath(sub);
                        }
                    }
                }
                catch { }
            }
            return "";
        }

        private static byte[] HexToBytesCSharp(string hex)
        {
            if (string.IsNullOrEmpty(hex) || (hex.Length % 2) != 0) return null;
            byte[] res = new byte[hex.Length / 2];
            for (int i = 0; i < res.Length; i++)
                res[i] = Convert.ToByte(hex.Substring(i * 2, 2), 16);
            return res;
        }

        private static bool TestManifestRangesCSharp(string filePath, IEnumerable ranges, string referencePath = null)
        {
            try
            {
                byte[] buf = File.ReadAllBytes(filePath);
                byte[] refBuf = !string.IsNullOrEmpty(referencePath) && File.Exists(referencePath) ? File.ReadAllBytes(referencePath) : null;
                if (refBuf != null && refBuf.Length != buf.Length) return false;
                foreach (Dictionary<string, object> r in ranges)
                {
                    int off = Convert.ToInt32(r["offset"]);
                    int len = Convert.ToInt32(r["length"]);
                    if (off < 0 || len <= 0 || off + len > buf.Length) return false;
                    if (refBuf != null)
                    {
                        for (int i = 0; i < len; i++)
                            if (buf[off + i] != refBuf[off + i]) return false;
                    }
                    else
                    {
                        byte[] exp = HexToBytesCSharp(Convert.ToString(r["target_hex"]));
                        if (exp == null || exp.Length != len) return false;
                        for (int i = 0; i < len; i++)
                            if (buf[off + i] != exp[i]) return false;
                    }
                }
                return true;
            }
            catch { return false; }
        }

        private static bool TestManifestHashCSharp(string dataRoot, string hashPath, string manifestRel)
        {
            try
            {
                string mfPath = Path.Combine(dataRoot, manifestRel.Replace('/', '\\'));
                if (!File.Exists(mfPath) || !File.Exists(hashPath)) return false;
                byte[] mfBytes = File.ReadAllBytes(mfPath);
                string hex;
                using (MD5 md5 = MD5.Create())
                {
                    byte[] dig = md5.ComputeHash(mfBytes);
                    StringBuilder sb = new StringBuilder(32);
                    for (int i = 0; i < dig.Length; i++) sb.Append(dig[i].ToString("x2"));
                    hex = sb.ToString();
                }
                string actual = File.ReadAllText(hashPath, Encoding.ASCII).Trim();
                return string.Equals(actual, hex, StringComparison.OrdinalIgnoreCase);
            }
            catch { return false; }
        }

        private static string CheckNewerVersionFallback(string packRoot, string dataRoot, bool tw)
        {
            string liveVer = GetGameResourceVersion(dataRoot);
            string planVer = GetPlanResourceVersion(packRoot, tw);
            long liveNum, planNum;
            if (!string.IsNullOrEmpty(liveVer) && !string.IsNullOrEmpty(planVer) &&
                long.TryParse(liveVer, out liveNum) && long.TryParse(planVer, out planNum) &&
                liveNum > planNum)
            {
                return "Bản gốc #" + liveVer + " (Hỗ trợ cài Động)";
            }
            return "";
        }

        public static string CheckGameStatus(string packRoot, string gameRoot, bool tw = false)
        {
            string dataRoot = ResolveGameDataDir(gameRoot, tw);
            string planName = tw ? "tw-deployment-vi.json" : "jp-deployment-vi.json";
            string defaultBk = tw ? ".vi-tw-3273850-backup" : ".vi-jp-crc-readonly-3219598-backup";
            string origLabel = tw ? "Bản gốc Đài (Chưa Việt hóa)" : "Bản gốc Nhật (Chưa Việt hóa)";

            if (string.IsNullOrEmpty(gameRoot) || string.IsNullOrEmpty(dataRoot) || !Directory.Exists(dataRoot))
                return "Chưa tìm thấy";

            string dynStatus = DynamicRawPatcher.CheckDynamicStatus(gameRoot, dataRoot, tw);
            if (!string.IsNullOrEmpty(dynStatus))
                return dynStatus;

            if (string.IsNullOrEmpty(packRoot) || !File.Exists(Path.Combine(packRoot, "tools", planName)))
                return "Đã nhận diện thư mục (chưa có gói kiểm tra)";
            try
            {
                var plan = Json.Deserialize<Dictionary<string, object>>(
                    File.ReadAllText(Path.Combine(packRoot, "tools", planName), Encoding.UTF8)
                );
                string backupDirName = plan.ContainsKey("backup_dir") && !string.IsNullOrWhiteSpace(Convert.ToString(plan["backup_dir"]))
                    ? Convert.ToString(plan["backup_dir"])
                    : defaultBk;
                string backupRoot = Path.Combine(gameRoot, backupDirName);

                var guards = (IEnumerable)plan["readonly_files"];
                foreach (Dictionary<string, object> g in guards)
                {
                    if (g.ContainsKey("skip_validation") && Convert.ToBoolean(g["skip_validation"])) continue;
                    string p = Path.Combine(dataRoot, ((string)g["relative_path"]).Replace('/', '\\'));
                    if (!File.Exists(p) || !string.Equals(Sha256File(p), (string)g["sha256"], StringComparison.OrdinalIgnoreCase))
                    {
                        string newerMsg = CheckNewerVersionFallback(packRoot, dataRoot, tw);
                        if (!string.IsNullOrEmpty(newerMsg)) return newerMsg;
                        return !File.Exists(p) ? "Thiếu file dữ liệu gốc" : "Game đã cập nhật phiên bản mới (chờ patch mới)";
                    }
                }
                var files = (ICollection)plan["files"];
                var nonHash = new List<Dictionary<string, object>>();
                var hashes = new List<Dictionary<string, object>>();
                foreach (Dictionary<string, object> f in files)
                {
                    if (f.ContainsKey("manifest_hash_for") && !string.IsNullOrWhiteSpace(Convert.ToString(f["manifest_hash_for"])))
                        hashes.Add(f);
                    else
                        nonHash.Add(f);
                }
                var ordered = new List<Dictionary<string, object>>(nonHash);
                ordered.AddRange(hashes);
                var rangeStates = new Dictionary<string, bool>(StringComparer.OrdinalIgnoreCase);

                int loc = 0, orig = 0;
                foreach (Dictionary<string, object> f in ordered)
                {
                    string rel = (string)f["relative_path"];
                    string p = Path.Combine(dataRoot, rel.Replace('/', '\\'));
                    if (!File.Exists(p))
                    {
                        string newerMsg = CheckNewerVersionFallback(packRoot, dataRoot, tw);
                        return !string.IsNullOrEmpty(newerMsg) ? newerMsg : ("Thiếu file " + rel);
                    }

                    if (f.ContainsKey("manifest_ranges") && f["manifest_ranges"] is IEnumerable)
                    {
                        long expSize = Convert.ToInt64(f["size"]);
                        if (new FileInfo(p).Length != expSize)
                        {
                            string newerMsg = CheckNewerVersionFallback(packRoot, dataRoot, tw);
                            return !string.IsNullOrEmpty(newerMsg) ? newerMsg : ("File không khớp (" + Path.GetFileName(p) + ")");
                        }
                        if (TestManifestRangesCSharp(p, (IEnumerable)f["manifest_ranges"]))
                        {
                            loc++;
                            rangeStates[rel] = true;
                        }
                        else if (f.ContainsKey("source_sha256") && string.Equals(Sha256File(p), (string)f["source_sha256"], StringComparison.OrdinalIgnoreCase))
                        {
                            orig++;
                            rangeStates[rel] = false;
                        }
                        else
                        {
                            string bkPath = Path.Combine(backupRoot, rel.Replace('/', '\\'));
                            if (File.Exists(bkPath) && !TestManifestRangesCSharp(p, (IEnumerable)f["manifest_ranges"], bkPath))
                                return "File không khớp (" + Path.GetFileName(p) + ")";
                            orig++;
                            rangeStates[rel] = false;
                        }
                    }
                    else if (f.ContainsKey("manifest_hash_for") && !string.IsNullOrWhiteSpace(Convert.ToString(f["manifest_hash_for"])))
                    {
                        string mfFor = Convert.ToString(f["manifest_hash_for"]);
                        if (!TestManifestHashCSharp(dataRoot, p, mfFor))
                            return "File không khớp (" + Path.GetFileName(p) + ")";
                        bool isLoc;
                        if (rangeStates.TryGetValue(mfFor, out isLoc))
                        {
                            if (isLoc) loc++; else orig++;
                        }
                        else if (f.ContainsKey("source_sha256") && string.Equals(Sha256File(p), (string)f["source_sha256"], StringComparison.OrdinalIgnoreCase))
                            orig++;
                        else
                            loc++;
                    }
                    else
                    {
                        string h = Sha256File(p);
                        if (string.Equals(h, (string)f["target_sha256"], StringComparison.OrdinalIgnoreCase)) loc++;
                        else if (string.Equals(h, (string)f["source_sha256"], StringComparison.OrdinalIgnoreCase)) orig++;
                        else
                        {
                            string newerMsg = CheckNewerVersionFallback(packRoot, dataRoot, tw);
                            return !string.IsNullOrEmpty(newerMsg) ? newerMsg : ("File không khớp (" + Path.GetFileName(p) + ")");
                        }
                    }
                }
                if (loc == files.Count) return string.Format("Đã cài Việt hóa ({0}/{1})", loc, files.Count);
                if (orig == files.Count) return origLabel;
                return string.Format("Cài dở dang ({0}/{1})", loc, files.Count);
            }
            catch (Exception ex)
            {
                return "Lỗi kiểm tra: " + ex.Message;
            }
        }

        public static string CheckLauncherStatus(string packRoot, string launcherRoot, bool tw = false)
        {
            if (string.IsNullOrEmpty(launcherRoot) || !File.Exists(Path.Combine(launcherRoot, "resources", "app.asar")))
                return "Chưa tìm thấy";
            if (string.IsNullOrEmpty(packRoot) || !File.Exists(Path.Combine(packRoot, "tools", "launcher-deployment-vi.json")))
                return "Đã nhận diện thư mục";
            string targetId = tw ? "tw_launcher" : "jp_launcher";
            string origLabel = tw ? "Bản gốc Đài (Chưa Việt hóa)" : "Bản gốc Nhật (Chưa Việt hóa)";
            try
            {
                var plan = Json.Deserialize<Dictionary<string, object>>(
                    File.ReadAllText(Path.Combine(packRoot, "tools", "launcher-deployment-vi.json"), Encoding.UTF8)
                );
                foreach (Dictionary<string, object> item in (IEnumerable)plan["launchers"])
                {
                    if ((string)item["id"] != targetId) continue;
                    string asar = Path.Combine(launcherRoot, "resources", "app.asar");
                    string h = Sha256File(asar);
                    if (string.Equals(h, (string)item["target_sha256"], StringComparison.OrdinalIgnoreCase))
                        return "Đã cài Việt hóa";
                    if (string.Equals(h, (string)item["source_sha256"], StringComparison.OrdinalIgnoreCase))
                        return origLabel;
                    object prevObj;
                    if (item.TryGetValue("previous_sha256", out prevObj) && prevObj is IEnumerable)
                    {
                        foreach (object pv in (IEnumerable)prevObj)
                        {
                            if (string.Equals(h, Convert.ToString(pv), StringComparison.OrdinalIgnoreCase))
                                return "Bản Việt hóa cũ (Cần cập nhật)";
                        }
                    }
                    return "Phiên bản Launcher khác";
                }
            }
            catch { }
            return "Không rõ";
        }

        private static readonly string[][] FallbackDeblurEntries = new string[][] { };

        public static bool HasDeblurPayload(string packRoot, bool tw = false)
        {
            if (string.IsNullOrEmpty(packRoot)) return false;
            if (tw)
            {
                if (!File.Exists(Path.Combine(packRoot, "tools", "Apply-TWDeblur.ps1"))) return false;
                if (!File.Exists(Path.Combine(packRoot, "tools", "tw-deblur-deployment.json"))) return false;
                string twViDir = Path.Combine(packRoot, "payload-vi", "tw_deblur");
                string twZhDir = Path.Combine(packRoot, "payload", "tw_deblur");
                return (Directory.Exists(twViDir) && Directory.GetFiles(twViDir, "*.r", SearchOption.AllDirectories).Length > 0)
                    || (Directory.Exists(twZhDir) && Directory.GetFiles(twZhDir, "*.r", SearchOption.AllDirectories).Length > 0);
            }
            if (!File.Exists(Path.Combine(packRoot, "tools", "Apply-JPDeblur.ps1"))) return false;
            if (!File.Exists(Path.Combine(packRoot, "tools", "jp-deblur-deployment.json"))) return false;
            string jpViDir = Path.Combine(packRoot, "payload-vi", "jp_deblur");
            string jpZhDir = Path.Combine(packRoot, "payload", "jp_deblur");
            return (Directory.Exists(jpViDir) && Directory.GetFiles(jpViDir, "*.r", SearchOption.AllDirectories).Length > 0)
                || (Directory.Exists(jpZhDir) && Directory.GetFiles(jpZhDir, "*.r", SearchOption.AllDirectories).Length > 0);
        }

        public static string CheckDeblurStatus(string packRoot, string gameRoot, bool tw = false)
        {
            string dataRoot = ResolveGameDataDir(gameRoot, tw);
            string planName = tw ? "tw-deblur-deployment.json" : "jp-deblur-deployment.json";
            string defaultBk = tw ? ".tw-deblur-3273850-backup" : ".jp-deblur-1.0.2-backup";

            if (string.IsNullOrEmpty(gameRoot) || string.IsNullOrEmpty(dataRoot) || !Directory.Exists(dataRoot))
                return "Chưa tìm thấy";
            if (!tw)
            {
                string dynDeb = DynamicDeblurPatcher.CheckDynamicDeblurStatus(dataRoot);
                if (!string.IsNullOrEmpty(dynDeb)) return dynDeb;
            }
            try
            {
                string planPath = !string.IsNullOrEmpty(packRoot) ? Path.Combine(packRoot, "tools", planName) : "";
                if (!string.IsNullOrEmpty(planPath) && File.Exists(planPath))
                {
                    var plan = Json.Deserialize<Dictionary<string, object>>(File.ReadAllText(planPath, Encoding.UTF8));
                    string backupDirName = plan.ContainsKey("backup_dir") && !string.IsNullOrWhiteSpace(Convert.ToString(plan["backup_dir"]))
                        ? Convert.ToString(plan["backup_dir"])
                        : defaultBk;
                    string backupRoot = Path.Combine(gameRoot, backupDirName);

                    var rawFiles = (ICollection)plan["files"];
                    var nonHash = new List<Dictionary<string, object>>();
                    var hashes = new List<Dictionary<string, object>>();
                    foreach (Dictionary<string, object> f in rawFiles)
                    {
                        if (f.ContainsKey("manifest_hash_for") && !string.IsNullOrWhiteSpace(Convert.ToString(f["manifest_hash_for"])))
                            hashes.Add(f);
                        else
                            nonHash.Add(f);
                    }
                    var ordered = new List<Dictionary<string, object>>(nonHash);
                    ordered.AddRange(hashes);
                    var rangeStates = new Dictionary<string, bool>(StringComparer.OrdinalIgnoreCase);

                    int on = 0, off = 0;
                    foreach (Dictionary<string, object> f in ordered)
                    {
                        string rel = (string)f["relative_path"];
                        string p = Path.Combine(dataRoot, rel.Replace('/', '\\'));
                        if (!File.Exists(p))
                            return (!tw && !string.IsNullOrEmpty(GetGameResourceVersion(dataRoot)))
                                ? "Đang TẮT (Sẵn sàng Patch Động)"
                                : ("Thiếu file " + Path.GetFileName(p));

                        if (f.ContainsKey("manifest_ranges") && f["manifest_ranges"] is IEnumerable)
                        {
                            long expSize = Convert.ToInt64(f["size"]);
                            if (new FileInfo(p).Length != expSize) return "File khác (" + Path.GetFileName(p) + ")";
                            if (TestManifestRangesCSharp(p, (IEnumerable)f["manifest_ranges"]))
                            {
                                on++;
                                rangeStates[rel] = true;
                            }
                            else if (f.ContainsKey("source_sha256") && string.Equals(Sha256File(p), (string)f["source_sha256"], StringComparison.OrdinalIgnoreCase))
                            {
                                off++;
                                rangeStates[rel] = false;
                            }
                            else
                            {
                                string bkPath = Path.Combine(backupRoot, rel.Replace('/', '\\'));
                                if (File.Exists(bkPath) && !TestManifestRangesCSharp(p, (IEnumerable)f["manifest_ranges"], bkPath))
                                    return "File khác (" + Path.GetFileName(p) + ")";
                                off++;
                                rangeStates[rel] = false;
                            }
                        }
                        else if (f.ContainsKey("manifest_hash_for") && !string.IsNullOrWhiteSpace(Convert.ToString(f["manifest_hash_for"])))
                        {
                            string mfFor = Convert.ToString(f["manifest_hash_for"]);
                            if (!TestManifestHashCSharp(dataRoot, p, mfFor))
                                return "File khác (" + Path.GetFileName(p) + ")";
                            bool isOn;
                            if (rangeStates.TryGetValue(mfFor, out isOn))
                            {
                                if (isOn) on++; else off++;
                            }
                            else if (f.ContainsKey("source_sha256") && string.Equals(Sha256File(p), (string)f["source_sha256"], StringComparison.OrdinalIgnoreCase))
                                off++;
                            else
                                on++;
                        }
                        else
                        {
                            string h = Sha256File(p);
                            if (string.Equals(h, (string)f["target_sha256"], StringComparison.OrdinalIgnoreCase)) on++;
                            else if (string.Equals(h, (string)f["source_sha256"], StringComparison.OrdinalIgnoreCase)) off++;
                            else
                            {
                                if (!tw && !string.IsNullOrEmpty(GetGameResourceVersion(dataRoot)))
                                    return "Đang TẮT (Sẵn sàng Patch Động)";
                                return "File khác (" + Path.GetFileName(p) + ")";
                            }
                        }
                    }
                    if (rawFiles.Count == 0) return (!tw && !string.IsNullOrEmpty(GetGameResourceVersion(dataRoot))) ? "Đang TẮT (Sẵn sàng Patch Động)" : "Chưa hỗ trợ bản này";
                    if (on == rawFiles.Count) return string.Format("Đang BẬT ({0}/{1})", on, rawFiles.Count);
                    if (off == rawFiles.Count) return string.Format("Đang TẮT ({0}/{1})", off, rawFiles.Count);
                    return string.Format("Bật dở dang ({0}/{1})", on, rawFiles.Count);
                }

                if (!tw && !string.IsNullOrEmpty(GetGameResourceVersion(dataRoot)))
                    return "Đang TẮT (Sẵn sàng Patch Động)";
                if (tw) return "Chờ tải gói TW";
                if (FallbackDeblurEntries.Length == 0) return "Chưa hỗ trợ bản này";
                int fOn = 0, fOff = 0;
                foreach (string[] e in FallbackDeblurEntries)
                {
                    string p = Path.Combine(dataRoot, e[0]);
                    if (!File.Exists(p)) return "Thiếu file " + Path.GetFileName(p);
                    string h = Sha256File(p);
                    if (string.Equals(h, e[2], StringComparison.OrdinalIgnoreCase)) fOn++;
                    else if (string.Equals(h, e[1], StringComparison.OrdinalIgnoreCase)) fOff++;
                    else return "File khác (" + Path.GetFileName(p) + ")";
                }
                if (fOn == FallbackDeblurEntries.Length) return string.Format("Đang BẬT ({0}/{1})", fOn, FallbackDeblurEntries.Length);
                if (fOff == FallbackDeblurEntries.Length) return string.Format("Đang TẮT ({0}/{1})", fOff, FallbackDeblurEntries.Length);
                return string.Format("Bật dở dang ({0}/{1})", fOn, FallbackDeblurEntries.Length);
            }
            catch (Exception ex)
            {
                return "Lỗi kiểm tra: " + ex.Message;
            }
        }

        private static Dictionary<string, string> ReadStringMap(Dictionary<string, object> parent, string key)
        {
            var map = new Dictionary<string, string>(StringComparer.OrdinalIgnoreCase);
            if (parent != null && parent.ContainsKey(key) && parent[key] is Dictionary<string, object>)
            {
                foreach (var kv in (Dictionary<string, object>)parent[key])
                {
                    if (kv.Value != null) map[kv.Key] = Convert.ToString(kv.Value);
                }
            }
            return map;
        }

        private static List<string> ReadStringList(Dictionary<string, object> parent, string key)
        {
            var list = new List<string>();
            if (parent != null && parent.ContainsKey(key) && parent[key] is IEnumerable && !(parent[key] is string))
            {
                foreach (object item in (IEnumerable)parent[key])
                {
                    string s = Convert.ToString(item);
                    if (!string.IsNullOrWhiteSpace(s)) list.Add(s.Trim());
                }
            }
            return list;
        }

        private static RemoteRelease ParseLatestJson(string raw, string sourceLabel)
        {
            var doc = Json.Deserialize<Dictionary<string, object>>(raw);
            var full = (Dictionary<string, object>)doc["full_package"];
            RemoteRelease rr = new RemoteRelease
            {
                version = Convert.ToString(doc["version"]),
                dict_version = doc.ContainsKey("dict_version") ? Convert.ToString(doc["dict_version"]) : Convert.ToString(doc["version"]),
                published_at = doc.ContainsKey("published_at") ? Convert.ToString(doc["published_at"]) : "",
                jp_resource_version = doc.ContainsKey("jp_resource_version") ? Convert.ToString(doc["jp_resource_version"]) : "",
                jp_launcher_version = doc.ContainsKey("jp_launcher_version") ? Convert.ToString(doc["jp_launcher_version"]) : "",
                jp_content_build = ReadStringMap(doc, "jp_content_build"),
                full_zip_name = Convert.ToString(full["filename"]),
                full_zip_url = Convert.ToString(full["url"]),
                full_zip_mirrors = ReadStringList(full, "mirror_urls"),
                full_zip_sha256 = Convert.ToString(full["sha256"]),
                full_zip_size = Convert.ToInt64(full["size"]),
                notes = doc.ContainsKey("notes") ? Convert.ToString(doc["notes"]) : "",
                source = sourceLabel
            };
            if (doc.ContainsKey("tw_package") && doc["tw_package"] is Dictionary<string, object>)
            {
                var twp = (Dictionary<string, object>)doc["tw_package"];
                rr.tw_resource_version = twp.ContainsKey("resource_version") ? Convert.ToString(twp["resource_version"]) : "36053139";
                rr.tw_content_build = ReadStringMap(twp, "content_build");
                rr.tw_zip_name = twp.ContainsKey("filename") ? Convert.ToString(twp["filename"]) : "";
                rr.tw_zip_url = twp.ContainsKey("url") ? Convert.ToString(twp["url"]) : "";
                rr.tw_zip_mirrors = ReadStringList(twp, "mirror_urls");
                rr.tw_zip_sha256 = twp.ContainsKey("sha256") ? Convert.ToString(twp["sha256"]) : "";
                rr.tw_zip_size = twp.ContainsKey("size") ? Convert.ToInt64(twp["size"]) : 0;
            }
            if (doc.ContainsKey("installer") && doc["installer"] is Dictionary<string, object>)
            {
                var inst = (Dictionary<string, object>)doc["installer"];
                rr.installer_url = inst.ContainsKey("url") ? Convert.ToString(inst["url"]) : "";
                rr.installer_sha256 = inst.ContainsKey("sha256") ? Convert.ToString(inst["sha256"]) : "";
            }
            if (doc.ContainsKey("dict_jp") && doc["dict_jp"] is Dictionary<string, object>)
            {
                var d = (Dictionary<string, object>)doc["dict_jp"];
                rr.dict_jp_url = d.ContainsKey("url") ? Convert.ToString(d["url"]) : "";
                rr.dict_jp_mirrors = ReadStringList(d, "mirror_urls");
                rr.dict_jp_sha256 = d.ContainsKey("sha256") ? Convert.ToString(d["sha256"]) : "";
                rr.dict_jp_size = d.ContainsKey("size") ? Convert.ToInt64(d["size"]) : 0;
            }
            if (doc.ContainsKey("dict_tw") && doc["dict_tw"] is Dictionary<string, object>)
            {
                var d = (Dictionary<string, object>)doc["dict_tw"];
                rr.dict_tw_url = d.ContainsKey("url") ? Convert.ToString(d["url"]) : "";
                rr.dict_tw_mirrors = ReadStringList(d, "mirror_urls");
                rr.dict_tw_sha256 = d.ContainsKey("sha256") ? Convert.ToString(d["sha256"]) : "";
                rr.dict_tw_size = d.ContainsKey("size") ? Convert.ToInt64(d["size"]) : 0;
            }
            return rr;
        }

        public static RemoteRelease FetchLatestRelease(int timeoutMs)
        {
            InitTls();
            // 1. Try GitHub Release latest asset -> raw main -> jsDelivr mirror
            string[] jsonUrls = new[]
            {
                Config.ReleaseLatestJsonUrl,
                Config.LatestJsonUrl + "?t=" + DateTimeOffset.UtcNow.ToUnixTimeSeconds(),
                Config.JsDelivrLatestJsonUrl
            };
            string[] jsonLabels = new[] { "GitHub Release", "latest-vi.json", "jsDelivr Mirror" };
            for (int i = 0; i < jsonUrls.Length; i++)
            {
                try
                {
                    string raw = DownloadClient.DownloadString(jsonUrls[i], timeoutMs);
                    if (!string.IsNullOrWhiteSpace(raw) && raw.TrimStart().StartsWith("{"))
                        return ParseLatestJson(raw, jsonLabels[i]);
                }
                catch { }
            }

            // Fallback to GitHub Releases API
            string apiRaw = DownloadString(Config.ReleasesApiUrl, timeoutMs);
            var rel = Json.Deserialize<Dictionary<string, object>>(apiRaw);
            RemoteRelease res = new RemoteRelease
            {
                version = Convert.ToString(rel["tag_name"]),
                published_at = rel.ContainsKey("published_at") ? Convert.ToString(rel["published_at"]) : "",
                notes = rel.ContainsKey("body") ? Convert.ToString(rel["body"]) : "",
                source = "GitHub Releases API"
            };
            object assetsObj;
            if (rel.TryGetValue("assets", out assetsObj) && assetsObj is IEnumerable)
            {
                foreach (Dictionary<string, object> a in (IEnumerable)assetsObj)
                {
                    string name = Convert.ToString(a["name"]);
                    string url = Convert.ToString(a["browser_download_url"]);
                    if (name.IndexOf("-Full-vi-", StringComparison.OrdinalIgnoreCase) >= 0 && name.EndsWith(".zip", StringComparison.OrdinalIgnoreCase))
                    {
                        res.full_zip_name = name;
                        res.full_zip_url = url;
                        res.full_zip_size = Convert.ToInt64(a["size"]);
                    }
                    else if (name.IndexOf("-TW-vi-", StringComparison.OrdinalIgnoreCase) >= 0 && name.EndsWith(".zip", StringComparison.OrdinalIgnoreCase))
                    {
                        res.tw_zip_name = name;
                        res.tw_zip_url = url;
                        res.tw_zip_size = Convert.ToInt64(a["size"]);
                        res.tw_resource_version = "36053139";
                    }
                    else if (string.Equals(name, "AzurPromilia-VI-Setup.exe", StringComparison.OrdinalIgnoreCase))
                    {
                        res.installer_url = url;
                    }
                    else if (string.Equals(name, "vi-dict-jp.bin.gz", StringComparison.OrdinalIgnoreCase))
                    {
                        res.dict_jp_url = url;
                        res.dict_jp_size = Convert.ToInt64(a["size"]);
                    }
                    else if (string.Equals(name, "vi-dict-tw.bin.gz", StringComparison.OrdinalIgnoreCase))
                    {
                        res.dict_tw_url = url;
                        res.dict_tw_size = Convert.ToInt64(a["size"]);
                    }
                    else if (string.Equals(name, "SHA256SUMS.txt", StringComparison.OrdinalIgnoreCase))
                    {
                        try
                        {
                            string sums = DownloadString(url, timeoutMs);
                            foreach (string line in sums.Split(new[] { '\r', '\n' }, StringSplitOptions.RemoveEmptyEntries))
                            {
                                string[] parts = line.Trim().Split(new[] { ' ', '\t' }, StringSplitOptions.RemoveEmptyEntries);
                                if (parts.Length >= 2)
                                {
                                    if (parts[1].IndexOf("-Full-vi-", StringComparison.OrdinalIgnoreCase) >= 0)
                                        res.full_zip_sha256 = parts[0].ToLowerInvariant();
                                    else if (parts[1].IndexOf("-TW-vi-", StringComparison.OrdinalIgnoreCase) >= 0)
                                        res.tw_zip_sha256 = parts[0].ToLowerInvariant();
                                    else if (string.Equals(parts[1], "vi-dict-jp.bin.gz", StringComparison.OrdinalIgnoreCase))
                                        res.dict_jp_sha256 = parts[0].ToLowerInvariant();
                                    else if (string.Equals(parts[1], "vi-dict-tw.bin.gz", StringComparison.OrdinalIgnoreCase))
                                        res.dict_tw_sha256 = parts[0].ToLowerInvariant();
                                }
                            }
                        }
                        catch { }
                    }
                }
            }
            return res;
        }

        private static string DownloadString(string url, int timeoutMs)
        {
            return DownloadClient.DownloadString(url, timeoutMs);
        }

        public static void DownloadFileWithProgress(string url, string destPath, Action<long, long> onProgress)
        {
            DownloadClient.DownloadFileWithProgress(url, destPath, onProgress);
        }

        public static string ExtractPackageZip(string zipPath, string versionTag, bool tw = false)
        {
            string safeTag = string.IsNullOrWhiteSpace(versionTag) ? "latest" : versionTag.Replace('/', '_').Replace('\\', '_');
            string dest = Path.Combine(Config.CacheRoot, (tw ? "tw-" : "") + safeTag);
            if (Directory.Exists(dest)) Directory.Delete(dest, true);
            Directory.CreateDirectory(dest);
            ZipFile.ExtractToDirectory(zipPath, dest);
            if (IsValidPackRoot(dest, tw))
            {
                File.WriteAllText(Path.Combine(dest, "VERSION.txt"), safeTag, Encoding.UTF8);
                return dest;
            }
            foreach (string sub in Directory.GetDirectories(dest))
            {
                if (IsValidPackRoot(sub, tw))
                {
                    File.WriteAllText(Path.Combine(sub, "VERSION.txt"), safeTag, Encoding.UTF8);
                    return sub;
                }
            }
            throw new InvalidDataException("Goi tai ve khong dung cau truc payload-vi/tools.");
        }

        private static readonly string[][] PsLogMap = new[]
        {
            new[] { "通过 [原版定位] ", "Đạt [Bản gốc - Hotfix] " },
            new[] { "通过 [已汉化定位] ", "Đạt [Đã Việt hóa - Hotfix] " },
            new[] { "通过 [原版] ", "Đạt [Bản gốc] " },
            new[] { "通过 [已汉化] ", "Đạt [Đã Việt hóa] " },
            new[] { "通过 ", "Đạt " },
            new[] { "已写入并校验：", "Đã ghi & kiểm tra CRC/SHA256: " },
            new[] { "已写入并校验:", "Đã ghi & kiểm tra CRC/SHA256: " },
            new[] { "完整校验通过，所有只读基线保持原字节。", "Kiểm tra toàn vẹn đạt 100%: toàn bộ file baseline chỉ-đọc đều giữ nguyên từng byte gốc." },
            new[] { "所有文件均已处于目标状态，无需修改。", "Tất cả file đã ở đúng trạng thái mục tiêu, không cần ghi đè." },
            new[] { "Apply 完成。资源大小、段 CRC、整包 CRC 和只读基线均通过。", "Cài đặt hoàn tất: dung lượng, CRC từng đoạn, CRC toàn gói và baseline chỉ-đọc đều đạt." },
            new[] { "Restore 完成。资源大小、段 CRC、整包 CRC 和只读基线均通过。", "Khôi phục hoàn tất: dung lượng, CRC từng đoạn, CRC toàn gói và baseline chỉ-đọc đều đạt." },
            new[] { "载荷通过：", "Gói file hợp lệ: " },
            new[] { "全部载荷通过：大小、SHA256、整包 CRC、全部段 CRC。", "Toàn bộ file Việt hóa đạt chuẩn: dung lượng, SHA-256, CRC toàn file và CRC từng đoạn." },
            new[] { "写入目标目录需要管理员权限，正在请求……", "Cần quyền Quản trị viên (UAC) để ghi thư mục game, đang xin cấp quyền..." },
            new[] { "请先完全退出游戏主程序或启动器：", "Vui lòng đóng hoàn toàn game hoặc Launcher đang chạy: " },
            new[] { "请先完全退出启动器：", "Vui lòng đóng hoàn toàn Launcher đang chạy: " },
            new[] { "请先完全退出游戏主程序：", "Vui lòng đóng hoàn toàn game đang chạy: " },
            new[] { "检测到同名进程 ", "Phát hiện tiến trình trùng tên " },
            new[] { " 但无法读取其路径，将继续执行；若文件被占用将自动回滚。", " nhưng không đọc được đường dẫn; sẽ thử chạy tiếp và tự khôi phục nếu file bị khóa." },
            new[] { "游戏资源版本低于补丁基线：", "Phiên bản tài nguyên game cũ hơn bản nền của patch: " },
            new[] { "游戏文件缺失：", "Thiếu file game: " },
            new[] { "文件缺失：", "Thiếu file: " },
            new[] { "缺少原版备份：", "Thiếu file sao lưu bản gốc: " },
            new[] { "原版备份不匹配：", "File sao lưu bản gốc không khớp: " },
            new[] { "原版只读基线不匹配：", "Game đã cập nhật hoặc file baseline chỉ-đọc không khớp: " },
            new[] { "原版只读基线版本过低：", "Phiên bản game quá cũ so với baseline: " },
            new[] { "原版只读基线缺失：", "Thiếu file baseline chỉ-đọc: " },
            new[] { "文件大小不匹配：", "Dung lượng file không khớp: " },
            new[] { "文件版本不匹配：", "Phiên bản file không khớp: " },
            new[] { "文件既非原版也非本版汉化：", "File không khớp cả bản gốc lẫn bản Việt hóa hiện tại: " },
            new[] { "整包 CRC 不匹配：", "CRC toàn file không khớp: " },
            new[] { "段 CRC 不匹配：", "CRC từng đoạn không khớp: " },
            new[] { "SHA256 不匹配：", "Mã SHA-256 không khớp: " },
            new[] { "目标磁盘剩余空间不足", "Dung lượng trống ổ đĩa không đủ" },
            new[] { "已回滚到操作前：", "Đã tự hoàn tác về trạng thái trước khi sửa: " },
            new[] { "操作失败：", "Thao tác thất bại: " },
            new[] { "补丁载荷目录不存在：", "Không tìm thấy thư mục gói Việt hóa: " },
            new[] { "（请下载 Releases 完整包，勿直接下载源码 ZIP）", " (vui lòng tải bản Full ZIP trong Releases, không tải Source ZIP)." }
        };

        public static string TranslatePsLogLine(string raw)
        {
            if (string.IsNullOrEmpty(raw)) return raw;
            string s = raw;
            if (s.StartsWith("ORIGINAL ", StringComparison.Ordinal))
                return "Launcher đang ở bản gốc Nhật (" + s.Substring("ORIGINAL ".Length).Trim() + ")";
            if (s.StartsWith("LOCALIZED ", StringComparison.Ordinal))
                return "Launcher đã cài Việt hóa (" + s.Substring("LOCALIZED ".Length).Trim() + ")";
            if (s.StartsWith("ALREADY_ORIGINAL ", StringComparison.Ordinal))
                return "Launcher đã ở nguyên bản Nhật, không cần khôi phục.";
            if (s.StartsWith("ALREADY_CURRENT ", StringComparison.Ordinal))
                return "Launcher đã ở bản Việt hóa mới nhất.";
            if (s.StartsWith("APPLY_OK ", StringComparison.Ordinal))
                return "Đã cài Việt hóa Launcher thành công (" + s.Substring("APPLY_OK ".Length).Trim() + ").";
            if (s.StartsWith("RESTORE_OK ", StringComparison.Ordinal))
                return "Đã khôi phục Launcher về bản gốc thành công (" + s.Substring("RESTORE_OK ".Length).Trim() + ").";
            if (s.StartsWith("PAYLOAD_OK ", StringComparison.Ordinal))
                return "Gói Launcher hợp lệ (" + s.Substring("PAYLOAD_OK ".Length).Trim() + ").";

            for (int i = 0; i < PsLogMap.Length; i++)
            {
                if (s.IndexOf(PsLogMap[i][0], StringComparison.Ordinal) >= 0)
                    s = s.Replace(PsLogMap[i][0], PsLogMap[i][1]);
            }
            return s;
        }

        public static int RunPsScript(string scriptPath, string args, Action<string> onLog, bool elevateIfNeeded)
        {
            string ps = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.Windows),
                "System32", "WindowsPowerShell", "v1.0", "powershell.exe");
            ProcessStartInfo psi = new ProcessStartInfo
            {
                FileName = ps,
                Arguments = "-NoProfile -ExecutionPolicy Bypass -File \"" + scriptPath + "\" " + args,
                UseShellExecute = elevateIfNeeded,
                CreateNoWindow = !elevateIfNeeded
            };
            if (!elevateIfNeeded)
            {
                psi.RedirectStandardOutput = true;
                psi.RedirectStandardError = true;
                psi.StandardOutputEncoding = Encoding.UTF8;
                psi.StandardErrorEncoding = Encoding.UTF8;
                using (Process p = Process.Start(psi))
                {
                    p.OutputDataReceived += (s, e) => { if (e.Data != null && onLog != null) onLog(TranslatePsLogLine(e.Data)); };
                    p.ErrorDataReceived += (s, e) => { if (e.Data != null && onLog != null) onLog("[ERR] " + TranslatePsLogLine(e.Data)); };
                    p.BeginOutputReadLine();
                    p.BeginErrorReadLine();
                    p.WaitForExit();
                    return p.ExitCode;
                }
            }
            else
            {
                psi.Verb = "runas";
                using (Process p = Process.Start(psi))
                {
                    p.WaitForExit();
                    return p.ExitCode;
                }
            }
        }

        public static int RunSelfCli(string args, Action<string> onLog, bool elevateIfNeeded)
        {
            string exe = Assembly.GetExecutingAssembly().Location;
            ProcessStartInfo psi = new ProcessStartInfo
            {
                FileName = exe,
                Arguments = args,
                UseShellExecute = elevateIfNeeded,
                CreateNoWindow = !elevateIfNeeded
            };
            if (!elevateIfNeeded)
            {
                psi.RedirectStandardOutput = true;
                psi.RedirectStandardError = true;
                psi.StandardOutputEncoding = Encoding.UTF8;
                psi.StandardErrorEncoding = Encoding.UTF8;
                using (Process p = Process.Start(psi))
                {
                    p.OutputDataReceived += (s, e) => { if (e.Data != null && onLog != null) onLog(e.Data); };
                    p.ErrorDataReceived += (s, e) => { if (e.Data != null && onLog != null) onLog("[ERR] " + e.Data); };
                    p.BeginOutputReadLine();
                    p.BeginErrorReadLine();
                    p.WaitForExit();
                    return p.ExitCode;
                }
            }
            else
            {
                psi.Verb = "runas";
                using (Process p = Process.Start(psi))
                {
                    p.WaitForExit();
                    return p.ExitCode;
                }
            }
        }

        public static void CreateDesktopShortcut(string setupExePath)
        {
            string desktop = Environment.GetFolderPath(Environment.SpecialFolder.DesktopDirectory);
            string lnk = Path.Combine(desktop, "Azur Promilia (Việt Hóa).lnk");
            string exeDir = Path.GetDirectoryName(setupExePath);
            string psScript =
                "$ws = New-Object -ComObject WScript.Shell; " +
                "$sc = $ws.CreateShortcut('" + lnk.Replace("'", "''") + "'); " +
                "$sc.TargetPath = '" + setupExePath.Replace("'", "''") + "'; " +
                "$sc.Arguments = '--auto-launch'; " +
                "$sc.WorkingDirectory = '" + exeDir.Replace("'", "''") + "'; " +
                "$sc.IconLocation = '" + setupExePath.Replace("'", "''") + ",0'; " +
                "$sc.Description = 'Azur Promilia - Kiem tra cap nhat Viet hoa & Mo game'; " +
                "$sc.Save()";
            string ps = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.Windows),
                "System32", "WindowsPowerShell", "v1.0", "powershell.exe");
            Process.Start(new ProcessStartInfo
            {
                FileName = ps,
                Arguments = "-NoProfile -ExecutionPolicy Bypass -Command \"" + psScript + "\"",
                UseShellExecute = false,
                CreateNoWindow = true
            }).WaitForExit();
        }

        public static string SyncInstalledExe(string packRoot)
        {
            Directory.CreateDirectory(Config.AppDataDir);
            string installedExe = Path.Combine(Config.AppDataDir, "AzurPromilia-VI-Setup.exe");
            string selfExe = Path.GetFullPath(Assembly.GetExecutingAssembly().Location);
            string preferred = selfExe;
            if (!string.IsNullOrEmpty(packRoot))
            {
                string cand = Path.Combine(packRoot, "AzurPromilia-VI-Setup.exe");
                if (File.Exists(cand)) preferred = Path.GetFullPath(cand);
            }
            string destFull = Path.GetFullPath(installedExe);
            if (!string.Equals(selfExe, destFull, StringComparison.OrdinalIgnoreCase))
            {
                try
                {
                    if (!File.Exists(destFull) || !string.Equals(Sha256File(preferred), Sha256File(destFull), StringComparison.OrdinalIgnoreCase))
                        File.Copy(preferred, destFull, true);
                }
                catch { }
            }
            else if (!string.Equals(preferred, selfExe, StringComparison.OrdinalIgnoreCase) && File.Exists(preferred))
            {
                try
                {
                    if (!string.Equals(Sha256File(preferred), Sha256File(selfExe), StringComparison.OrdinalIgnoreCase))
                    {
                        string staged = destFull + ".new";
                        File.Copy(preferred, staged, true);
                        string cmd = "/c ping -n 2 127.0.0.1 >nul & move /y \"" + staged + "\" \"" + destFull + "\"";
                        Process.Start(new ProcessStartInfo { FileName = "cmd.exe", Arguments = cmd, UseShellExecute = false, CreateNoWindow = true });
                    }
                }
                catch { }
            }
            return installedExe;
        }
    }

    internal class LauncherWindow : Window
    {
        [DllImport("dwmapi.dll")]
        private static extern int DwmSetWindowAttribute(IntPtr hwnd, int attr, ref int attrValue, int attrSize);

        private MediaElement _videoBg;
        private MediaPlayer _bgmPlayer;
        private bool _bgmLoaded = false;
        private bool _videoLoaded = false;

        private TextBox _txtGamePath;
        private TextBox _txtLauncherPath;
        private TextBlock _lblGameLabel;
        private TextBlock _lblGameStatus;
        private TextBlock _lblLauncherStatus;
        private TextBlock _lblDeblurStatus;
        private TextBlock _lblVersionInfo;
        private Grid _launcherLabelRow;
        private Grid _launcherInputRow;
        private Button _btnServerJp;
        private Button _btnServerTw;
        private CheckBox _chkShortcut;
        private CheckBox _chkAutoLaunch;
        private Border _progressTrack;
        private Border _progressFill;
        private TextBlock _lblProgress;
        private TextBox _txtLog;
        private Button _btnInstall;
        private Button _btnCheckUpdate;
        private Button _btnRestore;
        private Button _btnVerify;
        private Button _btnLaunch;
        private Button _btnDeblurToggle;
        private Button _btnBgmToggle;
        private Button _btnVideoToggle;

        private InstallerState _state;
        private string _packRoot = "";
        private string _localVersion = "";
        private RemoteRelease _remote;
        private bool _busy = false;
        private double _progressPct = 0;

        private bool IsTwMode
        {
            get { return _state != null && string.Equals(_state.selected_server, "tw", StringComparison.OrdinalIgnoreCase); }
        }

        public LauncherWindow()
        {
            _state = Helpers.LoadState();
            InitializeUi();
            SourceInitialized += (s, e) => ApplyWin11WindowChrome();
            ContentRendered += (s, e) =>
            {
                StartMediaAsync();
                RefreshStateAndCheckAsync(true);
            };
            Closed += (s, e) => DisposeMedia();
        }

        private void ApplyWin11WindowChrome()
        {
            try
            {
                IntPtr hwnd = new WindowInteropHelper(this).Handle;
                int dark = 1;
                if (DwmSetWindowAttribute(hwnd, 20, ref dark, sizeof(int)) != 0)
                    DwmSetWindowAttribute(hwnd, 19, ref dark, sizeof(int));
                int cornerPref = 2; // DWMWA_WINDOW_CORNER_PREFERENCE = 33, DWMWCP_ROUND = 2
                DwmSetWindowAttribute(hwnd, 33, ref cornerPref, sizeof(int));
                int borderColor = 0x00784828; // DWMWA_BORDER_COLOR = 34 (BGR subtle midnight blue)
                DwmSetWindowAttribute(hwnd, 34, ref borderColor, sizeof(int));
            }
            catch { }
        }

        private void DragWindow(object sender, MouseButtonEventArgs e)
        {
            if (e.LeftButton == MouseButtonState.Pressed)
            {
                try { DragMove(); } catch { }
            }
        }

        private void InitializeUi()
        {
            Title = "Azur Promilia — Cài đặt & Tự động cập nhật Việt hóa (" + Config.CurrentInstallerVersion + ")";
            WindowStyle = WindowStyle.None;
            Width = 910;
            Height = 636;
            WindowStartupLocation = WindowStartupLocation.CenterScreen;
            ResizeMode = ResizeMode.CanMinimize;
            Background = new SolidColorBrush(Color.FromRgb(14, 17, 26));
            Foreground = new SolidColorBrush(Color.FromRgb(236, 240, 248));
            FontFamily = new FontFamily("Segoe UI");
            FontSize = 12.5;

            ImageSource winIcon = Helpers.LoadEmbeddedIcon("AzurPromiliaVI.app.ico");
            if (winIcon != null) Icon = winIcon;

            Grid root = new Grid { ClipToBounds = true };

            // Layer 0: Crisp embedded 16:9 key art (instant frame 0 + offline fallback)
            ImageSource posterImg = Helpers.LoadEmbeddedImage("AzurPromiliaVI.kv-poster.jpg");
            if (posterImg != null)
            {
                Image imgBg = new Image
                {
                    Source = posterImg,
                    Stretch = Stretch.UniformToFill,
                    HorizontalAlignment = HorizontalAlignment.Center,
                    VerticalAlignment = VerticalAlignment.Top
                };
                imgBg.MouseLeftButtonDown += DragWindow;
                RenderOptions.SetBitmapScalingMode(imgBg, BitmapScalingMode.HighQuality);
                root.Children.Add(imgBg);
            }

            // Layer 1: Live hardware-accelerated MP4 background loop
            _videoBg = new MediaElement
            {
                LoadedBehavior = MediaState.Manual,
                UnloadedBehavior = MediaState.Close,
                IsMuted = true,
                Stretch = Stretch.UniformToFill,
                HorizontalAlignment = HorizontalAlignment.Center,
                VerticalAlignment = VerticalAlignment.Top,
                Visibility = Visibility.Collapsed
            };
            _videoBg.MouseLeftButtonDown += DragWindow;
            _videoBg.MediaOpened += (s, e) =>
            {
                if (_state.enable_video)
                {
                    _videoBg.Visibility = Visibility.Visible;
                    try { _videoBg.Play(); } catch { }
                }
            };
            _videoBg.MediaEnded += (s, e) =>
            {
                if (_state.enable_video)
                {
                    try
                    {
                        _videoBg.Position = TimeSpan.FromMilliseconds(1);
                        _videoBg.Play();
                    }
                    catch { }
                }
            };
            _videoBg.MediaFailed += (s, e) =>
            {
                _videoBg.Visibility = Visibility.Collapsed;
            };
            root.Children.Add(_videoBg);

            // Layer 2: Atmospheric vignette keeping top character art bright & lower dashboard legible
            LinearGradientBrush scrim = new LinearGradientBrush
            {
                StartPoint = new Point(0, 0),
                EndPoint = new Point(0, 1)
            };
            scrim.GradientStops.Add(new GradientStop(Color.FromArgb(42, 8, 10, 18), 0.00));
            scrim.GradientStops.Add(new GradientStop(Color.FromArgb(6, 8, 10, 18), 0.28));
            scrim.GradientStops.Add(new GradientStop(Color.FromArgb(135, 11, 14, 24), 0.45));
            scrim.GradientStops.Add(new GradientStop(Color.FromArgb(222, 12, 16, 28), 0.64));
            scrim.GradientStops.Add(new GradientStop(Color.FromArgb(245, 10, 13, 22), 1.00));
            root.Children.Add(new System.Windows.Shapes.Rectangle { Fill = scrim, IsHitTestVisible = false });

            // Layer 3: Foreground Dashboard
            Grid layout = new Grid { Margin = new Thickness(18, 14, 18, 14) };
            layout.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });              // Top HUD bar
            layout.RowDefinitions.Add(new RowDefinition { Height = new GridLength(172) });         // Hero art showcase + drag zone
            layout.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });              // Frosted paths + deblur card
            layout.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });              // Action buttons
            layout.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });              // Gold launcher progress bar
            layout.RowDefinitions.Add(new RowDefinition { Height = new GridLength(1, GridUnitType.Star) }); // Console log

            // --- Row 0: Top HUD Overlay ---
            Grid topBar = new Grid();
            topBar.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
            topBar.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
            topBar.MouseLeftButtonDown += DragWindow;

            Border titlePill = new Border
            {
                Background = new SolidColorBrush(Color.FromArgb(182, 11, 15, 26)),
                BorderBrush = new SolidColorBrush(Color.FromArgb(80, 120, 200, 255)),
                BorderThickness = new Thickness(1),
                CornerRadius = new CornerRadius(9),
                Padding = new Thickness(11, 5, 12, 5),
                HorizontalAlignment = HorizontalAlignment.Left,
                Effect = new DropShadowEffect { Color = Colors.Black, BlurRadius = 12, ShadowDepth = 2, Opacity = 0.55 }
            };
            titlePill.MouseLeftButtonDown += DragWindow;
            StackPanel titleStack = new StackPanel();
            titleStack.Children.Add(new TextBlock
            {
                Text = "AZUR PROMILIA — VIỆT HÓA TIẾNG VIỆT (JP CLIENT) · " + Config.CurrentInstallerVersion,
                FontSize = 14,
                FontWeight = FontWeights.Bold,
                Foreground = new SolidColorBrush(Color.FromRgb(126, 214, 255))
            });
            _lblVersionInfo = new TextBlock
            {
                Text = "App: " + Config.CurrentInstallerVersion + "  |  Đang kiểm tra trạng thái & GitHub...",
                FontSize = 11.2,
                Margin = new Thickness(0, 2, 0, 0),
                Foreground = new SolidColorBrush(Color.FromRgb(212, 222, 240))
            };
            titleStack.Children.Add(_lblVersionInfo);
            titlePill.Child = titleStack;
            Grid.SetColumn(titlePill, 0);
            topBar.Children.Add(titlePill);

            StackPanel hudPills = new StackPanel
            {
                Orientation = Orientation.Horizontal,
                VerticalAlignment = VerticalAlignment.Top,
                HorizontalAlignment = HorizontalAlignment.Right
            };
            _btnBgmToggle = MakeButton(_state.enable_bgm ? "🔊 Nhạc: BẬT" : "🔇 Nhạc: TẮT", 104, 30,
                Color.FromArgb(196, 16, 22, 36), Color.FromArgb(196, 12, 16, 28), Color.FromArgb(90, 255, 255, 255), false);
            _btnBgmToggle.Margin = new Thickness(0, 0, 6, 0);
            _btnBgmToggle.Click += (s, e) => ToggleBgm();

            _btnVideoToggle = MakeButton(_state.enable_video ? "🎬 Động" : "🖼️ Tĩnh", 78, 30,
                Color.FromArgb(196, 16, 22, 36), Color.FromArgb(196, 12, 16, 28), Color.FromArgb(90, 255, 255, 255), false);
            _btnVideoToggle.Margin = new Thickness(0, 0, 6, 0);
            _btnVideoToggle.Click += (s, e) => ToggleVideo();

            _btnCheckUpdate = MakeButton("Cập nhật", 84, 30,
                Color.FromArgb(215, 24, 52, 92), Color.FromArgb(215, 18, 38, 68), Color.FromArgb(115, 110, 195, 255), false);
            _btnCheckUpdate.Margin = new Thickness(0, 0, 6, 0);
            _btnCheckUpdate.Click += (s, e) => RefreshStateAndCheckAsync(true);

            Button btnClearCache = MakeButton("Xóa Cache", 84, 30,
                Color.FromArgb(205, 42, 50, 68), Color.FromArgb(205, 30, 36, 52), Color.FromArgb(95, 180, 195, 220), false);
            btnClearCache.Margin = new Thickness(0, 0, 6, 0);
            btnClearCache.Click += (s, e) => ClearAppCache();

            Button btnSupport = MakeButton("Báo lỗi", 72, 30,
                Color.FromArgb(215, 20, 74, 152), Color.FromArgb(215, 14, 54, 114), Color.FromArgb(120, 96, 175, 255), false);
            btnSupport.ToolTip = "Nhắn tin ngay nếu thấy có lỗi: m.me/104012065482041";
            btnSupport.Margin = new Thickness(0, 0, 8, 0);
            btnSupport.Click += (s, e) => OpenSupportWithLog();

            Button btnMin = MakeButton("—", 32, 30,
                Color.FromArgb(196, 18, 24, 38), Color.FromArgb(196, 12, 16, 28), Color.FromArgb(85, 255, 255, 255), false);
            btnMin.Margin = new Thickness(0, 0, 5, 0);
            btnMin.Click += (s, e) => { WindowState = WindowState.Minimized; };

            Button btnClose = MakeButton("✕", 32, 30,
                Color.FromArgb(210, 140, 42, 46), Color.FromArgb(210, 108, 30, 34), Color.FromArgb(110, 255, 130, 130), true);
            btnClose.Click += (s, e) => Close();

            hudPills.Children.Add(_btnBgmToggle);
            hudPills.Children.Add(_btnVideoToggle);
            hudPills.Children.Add(_btnCheckUpdate);
            hudPills.Children.Add(btnClearCache);
            hudPills.Children.Add(btnSupport);
            hudPills.Children.Add(btnMin);
            hudPills.Children.Add(btnClose);
            Grid.SetColumn(hudPills, 1);
            topBar.Children.Add(hudPills);

            Grid.SetRow(topBar, 0);
            layout.Children.Add(topBar);

            // Transparent drag catcher over Row 1 open hero showcase
            Border heroDrag = new Border { Background = Brushes.Transparent };
            heroDrag.MouseLeftButtonDown += DragWindow;
            Grid.SetRow(heroDrag, 1);
            layout.Children.Add(heroDrag);

            // --- Row 2: Frosted Glass Paths & Settings Card ---
            Border card = new Border
            {
                Background = new SolidColorBrush(Color.FromArgb(204, 16, 21, 34)),
                BorderBrush = new SolidColorBrush(Color.FromArgb(72, 185, 215, 255)),
                BorderThickness = new Thickness(1),
                CornerRadius = new CornerRadius(10),
                Padding = new Thickness(14, 10, 14, 10),
                Effect = new DropShadowEffect { Color = Colors.Black, BlurRadius = 18, ShadowDepth = 4, Opacity = 0.6 }
            };
            Grid cardGrid = new Grid();
            for (int i = 0; i < 7; i++)
                cardGrid.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });

            // Server + Game Path Row
            Grid gameLblRow = new Grid { Margin = new Thickness(0, 0, 0, 3) };
            gameLblRow.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
            gameLblRow.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
            StackPanel srvLeft = new StackPanel { Orientation = Orientation.Horizontal, VerticalAlignment = VerticalAlignment.Center };
            _btnServerJp = MakeButton("JP (" + Helpers.GetPlanResourceVersion(_packRoot, false) + ")", 88, 22,
                Color.FromRgb(42, 138, 245), Color.FromRgb(25, 96, 198), Color.FromArgb(120, 135, 215, 255), true);
            _btnServerJp.FontSize = 11;
            _btnServerJp.Margin = new Thickness(0, 0, 5, 0);
            _btnServerJp.Click += (s, e) => SwitchServer("jp");
            _btnServerTw = MakeButton("TW (" + Helpers.GetTwPlanResourceVersion(_packRoot) + ")", 88, 22,
                Color.FromRgb(44, 52, 72), Color.FromRgb(34, 41, 58), Color.FromArgb(75, 255, 255, 255), false);
            _btnServerTw.FontSize = 11;
            _btnServerTw.Margin = new Thickness(0, 0, 10, 0);
            _btnServerTw.Click += (s, e) => SwitchServer("tw");
            _lblGameLabel = new TextBlock
            {
                Text = "Thư mục Game JP (AZUPRO_JP):",
                Foreground = new SolidColorBrush(Color.FromRgb(190, 204, 228)),
                VerticalAlignment = VerticalAlignment.Center
            };
            srvLeft.Children.Add(_btnServerJp);
            srvLeft.Children.Add(_btnServerTw);
            srvLeft.Children.Add(_lblGameLabel);
            _lblGameStatus = new TextBlock
            {
                Text = "...",
                HorizontalAlignment = HorizontalAlignment.Right,
                VerticalAlignment = VerticalAlignment.Center,
                FontWeight = FontWeights.SemiBold,
                Foreground = new SolidColorBrush(Color.FromRgb(120, 230, 160))
            };
            Grid.SetColumn(srvLeft, 0);
            Grid.SetColumn(_lblGameStatus, 1);
            gameLblRow.Children.Add(srvLeft);
            gameLblRow.Children.Add(_lblGameStatus);
            Grid.SetRow(gameLblRow, 0);
            cardGrid.Children.Add(gameLblRow);

            Grid gameInputRow = BuildPathInputRow(out _txtGamePath, true, 1);
            cardGrid.Children.Add(gameInputRow);

            // Launcher Path Row
            _launcherLabelRow = BuildLabelStatusRow("Thư mục Launcher JP (AZUPRO_JP_Gamelauncher):", out _lblLauncherStatus, 2);
            _launcherLabelRow.Margin = new Thickness(0, 8, 0, 3);
            cardGrid.Children.Add(_launcherLabelRow);
            _launcherInputRow = BuildPathInputRow(out _txtLauncherPath, false, 3);
            cardGrid.Children.Add(_launcherInputRow);

            // Options Checkboxes
            Grid optRow = new Grid { Margin = new Thickness(0, 8, 0, 6) };
            optRow.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
            optRow.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
            _chkShortcut = new CheckBox
            {
                Content = "Tạo shortcut Desktop \"Azur Promilia (Việt Hóa)\"",
                IsChecked = true,
                Foreground = new SolidColorBrush(Color.FromRgb(215, 224, 242)),
                VerticalContentAlignment = VerticalAlignment.Center
            };
            _chkAutoLaunch = new CheckBox
            {
                Content = "Tự kiểm tra & cập nhật khi mở Launcher",
                IsChecked = _state.auto_update_on_launch,
                Foreground = new SolidColorBrush(Color.FromRgb(215, 224, 242)),
                VerticalContentAlignment = VerticalAlignment.Center
            };
            Grid.SetColumn(_chkShortcut, 0);
            Grid.SetColumn(_chkAutoLaunch, 1);
            optRow.Children.Add(_chkShortcut);
            optRow.Children.Add(_chkAutoLaunch);
            Grid.SetRow(optRow, 4);
            cardGrid.Children.Add(optRow);

            // Divider
            Border div = new Border
            {
                Height = 1,
                Background = new SolidColorBrush(Color.FromArgb(52, 255, 255, 255)),
                Margin = new Thickness(0, 2, 0, 7)
            };
            Grid.SetRow(div, 5);
            cardGrid.Children.Add(div);

            // Deblur Row (Default OFF — single clean toggle button)
            Grid deblurRow = new Grid();
            deblurRow.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
            deblurRow.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
            deblurRow.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });

            TextBlock lblDeblurHint = new TextBlock
            {
                Text = "Uncensored (gỡ mờ — tắt hiệu ứng mờ khi zoom sát, mặc định Tắt):",
                Foreground = new SolidColorBrush(Color.FromRgb(200, 212, 232)),
                VerticalAlignment = VerticalAlignment.Center
            };
            _lblDeblurStatus = new TextBlock
            {
                Text = "...",
                HorizontalAlignment = HorizontalAlignment.Right,
                VerticalAlignment = VerticalAlignment.Center,
                Margin = new Thickness(10, 0, 12, 0),
                Foreground = new SolidColorBrush(Color.FromRgb(170, 185, 210))
            };
            _btnDeblurToggle = MakeButton("Bật Uncensored", 142, 27,
                Color.FromRgb(52, 62, 84), Color.FromRgb(42, 50, 70), Color.FromArgb(65, 255, 255, 255), false);
            _btnDeblurToggle.Click += (s, e) => ToggleDeblurAsync();

            Grid.SetColumn(lblDeblurHint, 0);
            Grid.SetColumn(_lblDeblurStatus, 1);
            Grid.SetColumn(_btnDeblurToggle, 2);
            deblurRow.Children.Add(lblDeblurHint);
            deblurRow.Children.Add(_lblDeblurStatus);
            deblurRow.Children.Add(_btnDeblurToggle);
            Grid.SetRow(deblurRow, 6);
            cardGrid.Children.Add(deblurRow);

            card.Child = cardGrid;
            Grid.SetRow(card, 2);
            layout.Children.Add(card);

            // --- Row 3: Action Buttons ---
            Grid actGrid = new Grid { Margin = new Thickness(0, 10, 0, 8) };
            actGrid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(2.2, GridUnitType.Star) });
            actGrid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(10) });
            actGrid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1.4, GridUnitType.Star) });
            actGrid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(10) });
            actGrid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1.15, GridUnitType.Star) });
            actGrid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(10) });
            actGrid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1.45, GridUnitType.Star) });

            _btnInstall = MakeButton("Cài đặt / Cập nhật Việt hóa", 0, 39,
                Color.FromRgb(42, 138, 245), Color.FromRgb(25, 96, 198), Color.FromArgb(95, 135, 215, 255), true);
            _btnInstall.FontSize = 13.5;
            _btnInstall.Click += (s, e) => StartInstallOrUpdate();

            _btnRestore = MakeButton("Khôi phục bản gốc", 0, 39,
                Color.FromRgb(148, 60, 62), Color.FromRgb(116, 42, 44), Color.FromArgb(75, 255, 160, 160), false);
            _btnRestore.Click += (s, e) => StartRestore();

            _btnVerify = MakeButton("Chẩn đoán & CRC", 0, 39,
                Color.FromRgb(56, 70, 96), Color.FromRgb(42, 53, 75), Color.FromArgb(65, 200, 220, 255), false);
            _btnVerify.Click += (s, e) => StartVerify();

            _btnLaunch = MakeButton("Mở Launcher", 0, 39,
                Color.FromRgb(40, 152, 102), Color.FromRgb(26, 118, 78), Color.FromArgb(85, 130, 245, 185), true);
            _btnLaunch.FontSize = 13.5;
            _btnLaunch.Click += (s, e) => LaunchGame();

            Grid.SetColumn(_btnInstall, 0);
            Grid.SetColumn(_btnRestore, 2);
            Grid.SetColumn(_btnVerify, 4);
            Grid.SetColumn(_btnLaunch, 6);
            actGrid.Children.Add(_btnInstall);
            actGrid.Children.Add(_btnRestore);
            actGrid.Children.Add(_btnVerify);
            actGrid.Children.Add(_btnLaunch);
            Grid.SetRow(actGrid, 3);
            layout.Children.Add(actGrid);

            // --- Row 4: Official-Launcher-Style Gold Progress Bar + Status ---
            StackPanel progWrap = new StackPanel { Margin = new Thickness(0, 0, 0, 8) };
            _lblProgress = new TextBlock
            {
                Text = "Sẵn sàng.",
                FontSize = 11.5,
                Margin = new Thickness(2, 0, 0, 4),
                Foreground = new SolidColorBrush(Color.FromRgb(205, 218, 240))
            };
            _progressTrack = new Border
            {
                Height = 8,
                CornerRadius = new CornerRadius(4),
                Background = new SolidColorBrush(Color.FromArgb(50, 255, 255, 255)),
                ClipToBounds = true
            };
            LinearGradientBrush goldFill = new LinearGradientBrush
            {
                StartPoint = new Point(0, 0),
                EndPoint = new Point(1, 0)
            };
            goldFill.GradientStops.Add(new GradientStop(Color.FromRgb(236, 186, 36), 0.0));
            goldFill.GradientStops.Add(new GradientStop(Color.FromRgb(252, 222, 92), 1.0));
            _progressFill = new Border
            {
                Height = 8,
                Width = 0,
                CornerRadius = new CornerRadius(4),
                HorizontalAlignment = HorizontalAlignment.Left,
                Background = goldFill
            };
            _progressTrack.Child = _progressFill;
            _progressTrack.SizeChanged += (s, e) => ApplyProgressWidth();

            progWrap.Children.Add(_lblProgress);
            progWrap.Children.Add(_progressTrack);
            Grid.SetRow(progWrap, 4);
            layout.Children.Add(progWrap);

            // --- Row 5: Log Console ---
            _txtLog = new TextBox
            {
                IsReadOnly = true,
                AcceptsReturn = true,
                TextWrapping = TextWrapping.Wrap,
                VerticalScrollBarVisibility = ScrollBarVisibility.Auto,
                Background = new SolidColorBrush(Color.FromArgb(224, 10, 12, 19)),
                Foreground = new SolidColorBrush(Color.FromRgb(215, 224, 242)),
                BorderBrush = new SolidColorBrush(Color.FromArgb(52, 255, 255, 255)),
                BorderThickness = new Thickness(1),
                Padding = new Thickness(8, 6, 8, 6),
                FontFamily = new FontFamily("Consolas"),
                FontSize = 11.5
            };
            Grid.SetRow(_txtLog, 5);
            layout.Children.Add(_txtLog);

            root.Children.Add(layout);
            Content = root;
        }

        private Grid BuildLabelStatusRow(string labelText, out TextBlock statusBlock, int rowIdx)
        {
            Grid g = new Grid { Margin = new Thickness(0, 0, 0, 3) };
            g.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
            g.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });

            TextBlock lbl = new TextBlock
            {
                Text = labelText,
                Foreground = new SolidColorBrush(Color.FromRgb(190, 204, 228)),
                VerticalAlignment = VerticalAlignment.Center
            };
            statusBlock = new TextBlock
            {
                Text = "...",
                HorizontalAlignment = HorizontalAlignment.Right,
                VerticalAlignment = VerticalAlignment.Center,
                FontWeight = FontWeights.SemiBold,
                Foreground = new SolidColorBrush(Color.FromRgb(120, 230, 160))
            };
            Grid.SetColumn(lbl, 0);
            Grid.SetColumn(statusBlock, 1);
            g.Children.Add(lbl);
            g.Children.Add(statusBlock);
            Grid.SetRow(g, rowIdx);
            return g;
        }

        private Grid BuildPathInputRow(out TextBox box, bool isGame, int rowIdx)
        {
            Grid g = new Grid();
            g.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
            g.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(8) });
            g.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });

            box = new TextBox
            {
                Height = 27,
                VerticalContentAlignment = VerticalAlignment.Center,
                Padding = new Thickness(7, 0, 7, 0),
                Background = new SolidColorBrush(Color.FromArgb(228, 12, 15, 24)),
                Foreground = Brushes.White,
                BorderBrush = new SolidColorBrush(Color.FromArgb(72, 160, 188, 230)),
                BorderThickness = new Thickness(1)
            };
            TextBox capturedBox = box;
            Button btnBrowse = MakeButton("Chọn...", 82, 27,
                Color.FromRgb(52, 62, 84), Color.FromRgb(42, 50, 70), Color.FromArgb(65, 255, 255, 255), false);
            btnBrowse.Click += (s, e) => BrowseFolder(capturedBox, isGame);

            Grid.SetColumn(box, 0);
            Grid.SetColumn(btnBrowse, 2);
            g.Children.Add(box);
            g.Children.Add(btnBrowse);
            Grid.SetRow(g, rowIdx);
            return g;
        }

        private static Button MakeButton(string text, double width, double height, Color topBg, Color botBg, Color borderColor, bool bold)
        {
            LinearGradientBrush grad = new LinearGradientBrush
            {
                StartPoint = new Point(0, 0),
                EndPoint = new Point(0, 1)
            };
            grad.GradientStops.Add(new GradientStop(topBg, 0.0));
            grad.GradientStops.Add(new GradientStop(botBg, 1.0));

            Color hoverTop = Color.FromArgb(topBg.A,
                (byte)Math.Min(255, topBg.R + 22),
                (byte)Math.Min(255, topBg.G + 22),
                (byte)Math.Min(255, topBg.B + 22));
            Color hoverBot = Color.FromArgb(botBg.A,
                (byte)Math.Min(255, botBg.R + 18),
                (byte)Math.Min(255, botBg.G + 18),
                (byte)Math.Min(255, botBg.B + 18));
            LinearGradientBrush hoverGrad = new LinearGradientBrush
            {
                StartPoint = new Point(0, 0),
                EndPoint = new Point(0, 1)
            };
            hoverGrad.GradientStops.Add(new GradientStop(hoverTop, 0.0));
            hoverGrad.GradientStops.Add(new GradientStop(hoverBot, 1.0));

            FrameworkElementFactory borderFactory = new FrameworkElementFactory(typeof(Border), "bd");
            borderFactory.SetValue(Border.BackgroundProperty, new TemplateBindingExtension(Control.BackgroundProperty));
            borderFactory.SetValue(Border.BorderBrushProperty, new TemplateBindingExtension(Control.BorderBrushProperty));
            borderFactory.SetValue(Border.BorderThicknessProperty, new TemplateBindingExtension(Control.BorderThicknessProperty));
            borderFactory.SetValue(Border.CornerRadiusProperty, new CornerRadius(7));

            FrameworkElementFactory contentFactory = new FrameworkElementFactory(typeof(ContentPresenter));
            contentFactory.SetValue(ContentPresenter.HorizontalAlignmentProperty, HorizontalAlignment.Center);
            contentFactory.SetValue(ContentPresenter.VerticalAlignmentProperty, VerticalAlignment.Center);
            contentFactory.SetValue(ContentPresenter.MarginProperty, new Thickness(8, 0, 8, 0));
            borderFactory.AppendChild(contentFactory);

            ControlTemplate tpl = new ControlTemplate(typeof(Button));
            tpl.VisualTree = borderFactory;

            Trigger trigHover = new Trigger { Property = UIElement.IsMouseOverProperty, Value = true };
            trigHover.Setters.Add(new Setter(Border.BackgroundProperty, hoverGrad, "bd"));
            tpl.Triggers.Add(trigHover);

            Trigger trigDisabled = new Trigger { Property = UIElement.IsEnabledProperty, Value = false };
            trigDisabled.Setters.Add(new Setter(UIElement.OpacityProperty, 0.48, "bd"));
            tpl.Triggers.Add(trigDisabled);

            Button b = new Button
            {
                Content = text,
                Height = height,
                Background = grad,
                Foreground = Brushes.White,
                BorderBrush = new SolidColorBrush(borderColor),
                BorderThickness = new Thickness(1),
                FontWeight = bold ? FontWeights.Bold : FontWeights.SemiBold,
                Cursor = Cursors.Hand,
                Template = tpl
            };
            if (width > 0) b.Width = width;
            return b;
        }

        private void StartMediaAsync()
        {
            ThreadPool.QueueUserWorkItem(_ =>
            {
                string mp4 = Helpers.ExtractEmbeddedMedia("AzurPromiliaVI.kv-loop.mp4", "kv-loop.mp4");
                string mp3 = Helpers.ExtractEmbeddedMedia("AzurPromiliaVI.bgm.mp3", "bgm.mp3");
                RunOnUi(() =>
                {
                    if (!string.IsNullOrEmpty(mp4) && File.Exists(mp4))
                    {
                        try
                        {
                            _videoBg.Source = new Uri(mp4, UriKind.Absolute);
                            _videoLoaded = true;
                            if (_state.enable_video)
                            {
                                _videoBg.Visibility = Visibility.Visible;
                                _videoBg.Play();
                            }
                        }
                        catch { _videoBg.Visibility = Visibility.Collapsed; }
                    }
                    if (!string.IsNullOrEmpty(mp3) && File.Exists(mp3))
                    {
                        try
                        {
                            _bgmPlayer = new MediaPlayer();
                            _bgmPlayer.Volume = 0.36;
                            _bgmPlayer.MediaEnded += (s2, e2) =>
                            {
                                if (_state.enable_bgm && _bgmPlayer != null)
                                {
                                    try { _bgmPlayer.Position = TimeSpan.Zero; _bgmPlayer.Play(); } catch { }
                                }
                            };
                            _bgmPlayer.Open(new Uri(mp3, UriKind.Absolute));
                            _bgmLoaded = true;
                            if (_state.enable_bgm) _bgmPlayer.Play();
                        }
                        catch { _bgmLoaded = false; }
                    }
                });
            });
        }

        private void ClearAppCache()
        {
            if (_busy)
            {
                WF.MessageBox.Show("Đang xử lý tác vụ khác, vui lòng đợi xong rồi xóa cache.", "Thông báo",
                    WF.MessageBoxButtons.OK, WF.MessageBoxIcon.Information);
                return;
            }
            try
            {
                long bytes = 0;
                if (Directory.Exists(Config.CacheRoot))
                {
                    foreach (string f in Directory.GetFiles(Config.CacheRoot, "*", SearchOption.AllDirectories))
                    {
                        try { bytes += new FileInfo(f).Length; } catch { }
                    }
                    Directory.Delete(Config.CacheRoot, true);
                }
                Directory.CreateDirectory(Config.CacheRoot);
                double mb = bytes / (1024.0 * 1024.0);
                Log(string.Format("🧹 Đã xóa cache tải về (giải phóng {0:F1} MB). Đường dẫn game & backup gốc vẫn giữ nguyên.", mb));
                WF.MessageBox.Show(
                    string.Format("Đã xóa cache thành công (giải phóng {0:F1} MB).\nĐường dẫn game & bản sao lưu gốc vẫn được giữ nguyên.", mb),
                    "Xóa Cache", WF.MessageBoxButtons.OK, WF.MessageBoxIcon.Information);
            }
            catch (Exception ex)
            {
                Log("❌ Lỗi xóa cache: " + ex.Message);
                WF.MessageBox.Show("Không thể xóa hết cache: " + ex.Message, "Lỗi",
                    WF.MessageBoxButtons.OK, WF.MessageBoxIcon.Warning);
            }
        }

        private void ToggleBgm()
        {
            _state.enable_bgm = !_state.enable_bgm;
            Helpers.SaveState(_state);
            _btnBgmToggle.Content = _state.enable_bgm ? "🔊 Nhạc: BẬT" : "🔇 Nhạc: TẮT";
            if (_bgmLoaded && _bgmPlayer != null)
            {
                try
                {
                    if (_state.enable_bgm) _bgmPlayer.Play();
                    else _bgmPlayer.Pause();
                }
                catch { }
            }
        }

        private void ToggleVideo()
        {
            _state.enable_video = !_state.enable_video;
            Helpers.SaveState(_state);
            _btnVideoToggle.Content = _state.enable_video ? "🎬 Động" : "🖼️ Tĩnh";
            if (_videoLoaded)
            {
                try
                {
                    if (_state.enable_video)
                    {
                        _videoBg.Visibility = Visibility.Visible;
                        _videoBg.Play();
                    }
                    else
                    {
                        _videoBg.Pause();
                        _videoBg.Visibility = Visibility.Collapsed;
                    }
                }
                catch { }
            }
        }

        private void PauseBgmForGameLaunch()
        {
            if (_bgmLoaded && _bgmPlayer != null && _state.enable_bgm)
            {
                try
                {
                    _bgmPlayer.Pause();
                    _btnBgmToggle.Content = "🔇 Nhạc (tạm dừng)";
                }
                catch { }
            }
        }

        private void DisposeMedia()
        {
            try
            {
                if (_bgmPlayer != null) { _bgmPlayer.Stop(); _bgmPlayer.Close(); _bgmPlayer = null; }
            }
            catch { }
            try
            {
                if (_videoBg != null) { _videoBg.Stop(); _videoBg.Close(); }
            }
            catch { }
        }

        private void RunOnUi(Action action)
        {
            if (Dispatcher.CheckAccess()) action();
            else Dispatcher.BeginInvoke(action);
        }

        private void BrowseFolder(TextBox target, bool isGame)
        {
            using (WF.FolderBrowserDialog dlg = new WF.FolderBrowserDialog())
            {
                dlg.Description = isGame
                    ? (IsTwMode ? "Chọn thư mục Game TW (AzurPromilia_TC)" : "Chọn thư mục AZUPRO_JP")
                    : (IsTwMode ? "Chọn thư mục JIMI Launcher TW (có launcher.exe)" : "Chọn thư mục AZUPRO_JP_Gamelauncher");
                if (Directory.Exists(target.Text)) dlg.SelectedPath = target.Text;
                if (dlg.ShowDialog() == WF.DialogResult.OK)
                {
                    target.Text = isGame
                        ? (IsTwMode
                            ? (Helpers.FindTwGameRoot(dlg.SelectedPath) != "" ? Helpers.FindTwGameRoot(dlg.SelectedPath) : dlg.SelectedPath)
                            : (Helpers.FindJpGameRoot(dlg.SelectedPath) != "" ? Helpers.FindJpGameRoot(dlg.SelectedPath) : dlg.SelectedPath))
                        : (IsTwMode
                            ? (Helpers.FindTwLauncherRoot(dlg.SelectedPath, _txtGamePath.Text) != "" ? Helpers.FindTwLauncherRoot(dlg.SelectedPath, _txtGamePath.Text) : dlg.SelectedPath)
                            : (Helpers.FindJpLauncherRoot(dlg.SelectedPath, _txtGamePath.Text) != "" ? Helpers.FindJpLauncherRoot(dlg.SelectedPath, _txtGamePath.Text) : dlg.SelectedPath));
                    RefreshLocalStatuses();
                    SyncLocalVersionFromStatus(null);
                }
            }
        }

        private void Log(string line)
        {
            RunOnUi(() =>
            {
                _txtLog.AppendText("[" + DateTime.Now.ToString("HH:mm:ss") + "] " + line + Environment.NewLine);
                _txtLog.ScrollToEnd();
            });
        }

        private void SetProgress(double pct, string status)
        {
            RunOnUi(() =>
            {
                _progressPct = Math.Max(0, Math.Min(100, pct));
                ApplyProgressWidth();
                if (!string.IsNullOrEmpty(status)) _lblProgress.Text = status;
            });
        }

        private void ApplyProgressWidth()
        {
            if (_progressTrack == null || _progressFill == null) return;
            double w = _progressTrack.ActualWidth;
            if (w <= 0) w = 850;
            _progressFill.Width = w * (_progressPct / 100.0);
        }

        private void SetBusy(bool busy, string status)
        {
            RunOnUi(() =>
            {
                _busy = busy;
                _btnInstall.IsEnabled = !busy;
                _btnRestore.IsEnabled = !busy;
                _btnVerify.IsEnabled = !busy;
                _btnCheckUpdate.IsEnabled = !busy;
                _btnLaunch.IsEnabled = !busy;
                _btnDeblurToggle.IsEnabled = !busy;
                if (_btnServerJp != null) _btnServerJp.IsEnabled = !busy;
                if (_btnServerTw != null) _btnServerTw.IsEnabled = !busy;
                if (!string.IsNullOrEmpty(status)) _lblProgress.Text = status;
            });
        }

        private void ApplyServerButtonStyles()
        {
            if (_btnServerJp == null || _btnServerTw == null) return;
            bool tw = IsTwMode;
            Action<Button, bool> styleBtn = (btn, active) =>
            {
                LinearGradientBrush g = new LinearGradientBrush { StartPoint = new Point(0, 0), EndPoint = new Point(0, 1) };
                if (active)
                {
                    g.GradientStops.Add(new GradientStop(Color.FromRgb(42, 138, 245), 0.0));
                    g.GradientStops.Add(new GradientStop(Color.FromRgb(25, 96, 198), 1.0));
                    btn.BorderBrush = new SolidColorBrush(Color.FromArgb(145, 145, 220, 255));
                    btn.FontWeight = FontWeights.Bold;
                }
                else
                {
                    g.GradientStops.Add(new GradientStop(Color.FromRgb(44, 52, 72), 0.0));
                    g.GradientStops.Add(new GradientStop(Color.FromRgb(34, 41, 58), 1.0));
                    btn.BorderBrush = new SolidColorBrush(Color.FromArgb(75, 255, 255, 255));
                    btn.FontWeight = FontWeights.SemiBold;
                }
                btn.Background = g;
            };
            styleBtn(_btnServerJp, !tw);
            styleBtn(_btnServerTw, tw);
            _lblGameLabel.Text = tw ? "Thư mục Game TW (AzurPromilia_TC):" : "Thư mục Game JP (AZUPRO_JP):";
            TextBlock lLbl = _launcherLabelRow != null && _launcherLabelRow.Children.Count > 0 ? (_launcherLabelRow.Children[0] as TextBlock) : null;
            if (lLbl != null)
                lLbl.Text = tw ? "Thư mục Launcher TW (JIMI launcher.exe):" : "Thư mục Launcher JP (AZUPRO_JP_Gamelauncher):";
            _launcherInputRow.IsEnabled = true;
            _launcherLabelRow.Opacity = 1.0;
            _btnLaunch.Content = "Mở Launcher";
        }

        private void SwitchServer(string server)
        {
            if (_busy) return;
            string next = string.Equals(server, "tw", StringComparison.OrdinalIgnoreCase) ? "tw" : "jp";
            if (IsTwMode)
            {
                _state.tw_game_path = _txtGamePath.Text.Trim();
                _state.tw_launcher_path = _txtLauncherPath.Text.Trim();
            }
            else
            {
                _state.jp_game_path = _txtGamePath.Text.Trim();
                _state.jp_launcher_path = _txtLauncherPath.Text.Trim();
            }
            _state.selected_server = next;
            Helpers.SaveState(_state);

            ApplyServerButtonStyles();
            bool tw = IsTwMode;
            _txtGamePath.Text = tw
                ? Helpers.FindTwGameRoot(_state.tw_game_path)
                : Helpers.FindJpGameRoot(_state.jp_game_path);
            _txtLauncherPath.Text = tw
                ? Helpers.FindTwLauncherRoot(_state.tw_launcher_path, _txtGamePath.Text)
                : Helpers.FindJpLauncherRoot(_state.jp_launcher_path, _txtGamePath.Text);

            string detectedVer;
            _packRoot = Helpers.FindPayloadPackRoot(out detectedVer, tw);
            if (_btnServerJp != null)
                _btnServerJp.Content = "JP (" + Helpers.GetPlanResourceVersion(_packRoot, false) + ")";
            if (_btnServerTw != null)
                _btnServerTw.Content = "TW (" + Helpers.GetPlanResourceVersion(_packRoot, true) + ")";
            RefreshLocalStatuses();
            SyncLocalVersionFromStatus(!string.IsNullOrEmpty(detectedVer) ? detectedVer : Config.CurrentInstallerVersion);
            Log("Đã chuyển sang Server " + (tw ? "Đài Loan TW (Resource " + Helpers.GetPlanResourceVersion(_packRoot, true) + ")." : "Nhật Bản JP (Resource " + Helpers.GetPlanResourceVersion(_packRoot, false) + ")."));
        }

        private void RefreshLocalStatuses()
        {
            bool tw = IsTwMode;
            string g = _txtGamePath.Text.Trim();
            string l = _txtLauncherPath.Text.Trim();
            string gs = Helpers.CheckGameStatus(_packRoot, g, tw);
            string ls = Helpers.CheckLauncherStatus(_packRoot, l, tw);
            string ds = Helpers.CheckDeblurStatus(_packRoot, g, tw);
            _lblGameStatus.Text = gs;
            _lblGameStatus.Foreground = new SolidColorBrush(
                gs.IndexOf("Đã cài") >= 0 ? Color.FromRgb(110, 235, 160) :
                gs.IndexOf("Hỗ trợ cài Động") >= 0 ? Color.FromRgb(125, 215, 255) :
                gs.IndexOf("Chưa tìm") >= 0 || gs.IndexOf("chờ patch") >= 0 ? Color.FromRgb(255, 195, 95) :
                Color.FromRgb(150, 210, 255));
            _lblLauncherStatus.Text = ls;
            _lblLauncherStatus.Foreground = new SolidColorBrush(
                ls.IndexOf("Đã cài") >= 0 ? Color.FromRgb(110, 235, 160) : Color.FromRgb(150, 210, 255));

            bool deblurOn = ds.IndexOf("Đang BẬT") >= 0;
            bool deblurUnsupported = ds.IndexOf("Chưa hỗ trợ") >= 0;
            _lblDeblurStatus.Text = ds;
            _lblDeblurStatus.Foreground = new SolidColorBrush(
                deblurUnsupported ? Color.FromRgb(170, 185, 210) :
                deblurOn ? Color.FromRgb(255, 200, 100) :
                ds.IndexOf("Đang TẮT") >= 0 ? Color.FromRgb(145, 215, 175) :
                Color.FromRgb(170, 185, 210));
            _btnDeblurToggle.Content = deblurUnsupported ? "Chưa hỗ trợ" : (deblurOn ? "Tắt Uncensored" : "Bật Uncensored");
            _btnDeblurToggle.IsEnabled = !_busy && !deblurUnsupported;
        }

        private void SyncLocalVersionFromStatus(string preferredVersion)
        {
            if (_lblGameStatus.Text.IndexOf("Đã cài") >= 0 || _lblLauncherStatus.Text.IndexOf("Đã cài") >= 0)
            {
                if (!string.IsNullOrEmpty(preferredVersion))
                {
                    _localVersion = preferredVersion;
                }
                else if (string.IsNullOrEmpty(_localVersion))
                {
                    string tmpVer;
                    Helpers.FindPayloadPackRoot(out tmpVer, IsTwMode);
                    _localVersion = !string.IsNullOrEmpty(tmpVer)
                        ? tmpVer
                        : (!string.IsNullOrEmpty(_state.installed_version) ? _state.installed_version : Config.CurrentInstallerVersion);
                }
                if (_state.installed_version != _localVersion)
                {
                    _state.installed_version = _localVersion;
                    Helpers.SaveState(_state);
                }
            }
            else
            {
                _localVersion = "";
            }
            UpdateHeaderLabel(_lblGameStatus.Text);
        }

        private void UpdateHeaderLabel(string gameStatus)
        {
            bool gameInstalled = !string.IsNullOrEmpty(gameStatus) && gameStatus.IndexOf("Đã cài") >= 0;
            bool fileMismatch = !string.IsNullOrEmpty(gameStatus) && (gameStatus.IndexOf("File không khớp") >= 0 || gameStatus.IndexOf("Cài dở dang") >= 0);

            string gameVerDesc;
            if (gameInstalled)
            {
                gameVerDesc = !string.IsNullOrEmpty(_localVersion) ? _localVersion : Config.CurrentInstallerVersion;
            }
            else if (fileMismatch)
            {
                gameVerDesc = string.IsNullOrEmpty(_state.installed_version)
                    ? "bản cũ (cần cập nhật)"
                    : (_state.installed_version + " (cần cập nhật)");
            }
            else if (!string.IsNullOrEmpty(gameStatus) && gameStatus.IndexOf("Chưa tìm") >= 0)
            {
                gameVerDesc = "chưa thấy thư mục game";
            }
            else
            {
                gameVerDesc = "chưa cài";
            }

            if (_remote != null && !string.IsNullOrEmpty(_remote.version))
            {
                bool installerOutdated = Helpers.CompareVersions(_remote.version, Config.CurrentInstallerVersion) > 0;
                bool gameOutdated = gameInstalled && !string.IsNullOrEmpty(_localVersion) && Helpers.CompareVersions(_remote.version, _localVersion) > 0;

                string updateNote;
                if (installerOutdated || gameOutdated || fileMismatch)
                    updateNote = " (CÓ BẢN MỚI!)";
                else if (!gameInstalled)
                    updateNote = " (Sẵn sàng cài)";
                else
                    updateNote = " (Đã mới nhất)";

                _lblVersionInfo.Text = string.Format("App: {0}  |  Việt hóa: {1}  |  GitHub: {2}{3}",
                    Config.CurrentInstallerVersion, gameVerDesc, _remote.version, updateNote);
            }
            else
            {
                _lblVersionInfo.Text = string.Format("App: {0}  |  Việt hóa: {1}  |  Đang check GitHub...",
                    Config.CurrentInstallerVersion, gameVerDesc);
            }
        }

        private void RefreshStateAndCheckAsync(bool fetchOnline)
        {
            bool tw = IsTwMode;
            ApplyServerButtonStyles();
            string detectedVer;
            _packRoot = Helpers.FindPayloadPackRoot(out detectedVer, tw);
            Helpers.SyncInstalledExe(_packRoot);
            if (string.IsNullOrEmpty(_txtGamePath.Text))
                _txtGamePath.Text = tw ? Helpers.FindTwGameRoot(_state.tw_game_path) : Helpers.FindJpGameRoot(_state.jp_game_path);
            if (string.IsNullOrEmpty(_txtLauncherPath.Text))
                _txtLauncherPath.Text = tw ? Helpers.FindTwLauncherRoot(_state.tw_launcher_path, _txtGamePath.Text) : Helpers.FindJpLauncherRoot(_state.jp_launcher_path, _txtGamePath.Text);
            RefreshLocalStatuses();
            SyncLocalVersionFromStatus(!string.IsNullOrEmpty(detectedVer) ? detectedVer : Config.CurrentInstallerVersion);

            if (!fetchOnline) return;
            ThreadPool.QueueUserWorkItem(_ =>
            {
                try
                {
                    RemoteRelease rr = Helpers.FetchLatestRelease(8000);
                    _remote = rr;
                    RunOnUi(() =>
                    {
                        UpdateHeaderLabel(_lblGameStatus.Text);
                        Log("Đã kiểm tra GitHub (" + rr.source + "): bản mới nhất = " + rr.version +
                            (string.IsNullOrEmpty(rr.jp_resource_version) ? "" : " (JP #" + rr.jp_resource_version +
                            (string.IsNullOrEmpty(rr.tw_resource_version) ? ")" : ", TW #" + rr.tw_resource_version + ")")));
                    });
                }
                catch (Exception ex)
                {
                    RunOnUi(() =>
                    {
                        string localTxt = string.IsNullOrEmpty(_packRoot) ? "Chưa có payload" : "Payload cục bộ sẵn sàng";
                        _lblVersionInfo.Text = string.Format("App: {0}  |  {1} (Offline)", Config.CurrentInstallerVersion, localTxt);
                        Log("Không kiểm tra được GitHub (sẽ dùng gói cục bộ nếu có): " + ex.Message);
                    });
                }
            });
        }

        private string EnsurePackageAvailable(bool requireDeblur, bool tw)
        {
            string localVer;
            string localRoot = Helpers.FindPayloadPackRoot(out localVer, tw);
            bool needDownload = string.IsNullOrEmpty(localRoot);

            if (requireDeblur && !string.IsNullOrEmpty(localRoot) && !Helpers.HasDeblurPayload(localRoot, tw))
                needDownload = true;

            if (_remote != null && !string.IsNullOrEmpty(_remote.version))
            {
                string rUrl = tw ? _remote.tw_zip_url : _remote.full_zip_url;
                if (!string.IsNullOrEmpty(rUrl) &&
                    (string.IsNullOrEmpty(localRoot) || (!string.IsNullOrEmpty(localVer) && Helpers.CompareVersions(_remote.version, localVer) > 0)))
                    needDownload = true;
            }

            if (!needDownload && !string.IsNullOrEmpty(localRoot))
            {
                Log("Sử dụng bộ cài Việt hóa sẵn có tại: " + localRoot);
                return localRoot;
            }

            if (_remote == null)
            {
                try { _remote = Helpers.FetchLatestRelease(12000); }
                catch (Exception ex)
                {
                    if (!string.IsNullOrEmpty(localRoot) && (!requireDeblur || Helpers.HasDeblurPayload(localRoot, tw)))
                    {
                        Log("Lỗi tải online (" + ex.Message + "), quay lại dùng gói cục bộ.");
                        return localRoot;
                    }
                    throw new Exception("Không tìm thấy gói payload-vi cục bộ và không tải được từ GitHub: " + ex.Message);
                }
            }

            string dlUrl = tw ? _remote.tw_zip_url : _remote.full_zip_url;
            string dlName = tw ? _remote.tw_zip_name : _remote.full_zip_name;
            long dlSize = tw ? _remote.tw_zip_size : _remote.full_zip_size;
            string dlSha = tw ? _remote.tw_zip_sha256 : _remote.full_zip_sha256;

            if (string.IsNullOrEmpty(dlUrl))
            {
                if (!string.IsNullOrEmpty(localRoot) && (!requireDeblur || Helpers.HasDeblurPayload(localRoot, tw))) return localRoot;
                throw new Exception(tw ? "GitHub Release chưa có asset gói TW-vi-*.zip." : "GitHub Release chưa có asset gói Full-vi-*.zip.");
            }

            string zipPath = Path.Combine(Config.CacheRoot, dlName);
            Log("Đang tải " + dlName + " (" + (dlSize / 1048576.0).ToString("0.0") + " MB)...");
            var dlWatch = System.Diagnostics.Stopwatch.StartNew();
            long dlBaseBytes = File.Exists(zipPath + ".part") ? new FileInfo(zipPath + ".part").Length : 0;
            var pkgUrls = new List<string> { dlUrl };
            List<string> pkgMirrors = tw ? _remote.tw_zip_mirrors : _remote.full_zip_mirrors;
            if (pkgMirrors != null) pkgUrls.AddRange(pkgMirrors);
            DownloadClient.DownloadFileWithMirrors(pkgUrls.ToArray(), zipPath, (rec, tot) =>
            {
                int pct = tot > 0 ? (int)Math.Min(100, rec * 100 / tot) : 0;
                double secs = Math.Max(0.2, dlWatch.Elapsed.TotalSeconds);
                double mbps = Math.Max(0.0, (rec - dlBaseBytes) / (1048576.0 * secs));
                SetProgress(pct, string.Format("Đang tải gói Việt hóa... {0}% ({1:0.0} / {2:0.0} MB · {3:0.1} MB/s)",
                    pct, rec / 1048576.0, Math.Max(tot, rec) / 1048576.0, mbps));
            }, Log);

            if (!string.IsNullOrEmpty(dlSha))
            {
                Log("Đang kiểm tra SHA256 file tải về...");
                string got = Helpers.Sha256File(zipPath);
                if (!string.Equals(got, dlSha, StringComparison.OrdinalIgnoreCase))
                    throw new Exception("File tải về bị hỏng SHA256! Mong đợi " + dlSha + ", nhận được " + got);
                Log("SHA256 khớp 100%.");
            }

            SetProgress(92, "Đang giải nén gói Việt hóa...");
            string extracted = Helpers.ExtractPackageZip(zipPath, _remote.version, tw);
            _packRoot = extracted;
            _localVersion = _remote.version;
            return extracted;
        }

        private string EnsureDictAvailable(string packRoot, bool tw)
        {
            string dictName = tw ? "vi-dict-tw.bin.gz" : "vi-dict-jp.bin.gz";
            if (_remote == null)
            {
                try { _remote = Helpers.FetchLatestRelease(12000); } catch { }
            }
            string dlUrl = _remote != null ? (tw ? _remote.dict_tw_url : _remote.dict_jp_url) : "";
            string dlSha = _remote != null ? (tw ? _remote.dict_tw_sha256 : _remote.dict_jp_sha256) : "";
            long dlSize = _remote != null ? (tw ? _remote.dict_tw_size : _remote.dict_jp_size) : 0;

            string[] localCands = new string[]
            {
                Path.Combine(Config.CacheRoot, dictName),
                !string.IsNullOrEmpty(packRoot) ? Path.Combine(packRoot, "payload-vi", dictName) : "",
                Path.Combine(AppDomain.CurrentDomain.BaseDirectory, "payload-vi", dictName)
            };
            foreach (string c in localCands)
            {
                if (string.IsNullOrEmpty(c) || !File.Exists(c)) continue;
                if (string.IsNullOrEmpty(dlSha) || string.Equals(Helpers.Sha256File(c), dlSha, StringComparison.OrdinalIgnoreCase))
                {
                    Log("Sử dụng từ điển Việt hóa tại: " + c);
                    return c;
                }
            }

            if (!string.IsNullOrEmpty(dlUrl))
            {
                string dest = Path.Combine(Config.CacheRoot, dictName);
                Log("Đang tải từ điển Việt hóa " + dictName + " (" + (Math.Max(dlSize, 1) / 1048576.0).ToString("0.0") + " MB)...");
                var dictWatch = System.Diagnostics.Stopwatch.StartNew();
                long dictBase = File.Exists(dest + ".part") ? new FileInfo(dest + ".part").Length : 0;
                var dictUrls = new List<string> { dlUrl };
                List<string> dictMirrors = tw ? _remote.dict_tw_mirrors : _remote.dict_jp_mirrors;
                if (dictMirrors != null) dictUrls.AddRange(dictMirrors);
                DownloadClient.DownloadFileWithMirrors(dictUrls.ToArray(), dest, (rec, tot) =>
                {
                    int pct = tot > 0 ? (int)Math.Min(100, rec * 100 / tot) : 0;
                    double secs = Math.Max(0.2, dictWatch.Elapsed.TotalSeconds);
                    double mbps = Math.Max(0.0, (rec - dictBase) / (1048576.0 * secs));
                    SetProgress(pct, string.Format("Đang tải từ điển Động... {0}% ({1:0.1} MB/s)", pct, mbps));
                }, Log);
                if (!string.IsNullOrEmpty(dlSha))
                {
                    string got = Helpers.Sha256File(dest);
                    if (!string.Equals(got, dlSha, StringComparison.OrdinalIgnoreCase))
                    {
                        try { File.Delete(dest); } catch { }
                        throw new Exception("SHA256 từ điển không khớp: " + got);
                    }
                }
                return dest;
            }

            foreach (string c in localCands)
            {
                if (!string.IsNullOrEmpty(c) && File.Exists(c)) return c;
            }
            throw new Exception("Không tìm thấy từ điển " + dictName + " cục bộ hoặc trên GitHub Release.");
        }

        private void RunDynamicApplyWithOptionalUac(string gameDir, string dataRoot, string packRoot, string dictPath, bool tw, bool needAdmin)
        {
            if (needAdmin && !Helpers.IsAdmin())
            {
                string packArg = string.IsNullOrEmpty(packRoot) ? "-" : packRoot;
                string cliArgs = "--dynamic-apply \"" + gameDir + "\" \"" + packArg + "\" \"" + dictPath + "\" " + (tw ? "tw" : "jp");
                int rc = Helpers.RunSelfCli(cliArgs, Log, true);
                if (rc != 0) throw new Exception("Patch Động thất bại với mã " + rc);
                Log("Patch Động (UAC) hoàn tất.");
            }
            else
            {
                DynamicRawPatcher.ApplyDynamic(gameDir, dataRoot, packRoot, dictPath, tw, Log);
            }
        }

        private static bool IsHotfixOrVersionMismatchLog(List<string> lines)
        {
            if (lines == null) return false;
            foreach (string line in lines)
            {
                if (string.IsNullOrEmpty(line)) continue;
                if (line.IndexOf("已修改目标资源段", StringComparison.Ordinal) >= 0 ||
                    line.IndexOf("需要新版汉化补丁", StringComparison.Ordinal) >= 0 ||
                    line.IndexOf("版本已更新", StringComparison.Ordinal) >= 0 ||
                    line.IndexOf("khớp phiên bản", StringComparison.OrdinalIgnoreCase) >= 0 ||
                    line.IndexOf("Không tìm thấy manifest", StringComparison.OrdinalIgnoreCase) >= 0 ||
                    line.IndexOf("只读文件被修改", StringComparison.Ordinal) >= 0 ||
                    line.IndexOf("size/crc", StringComparison.OrdinalIgnoreCase) >= 0)
                    return true;
            }
            return false;
        }

        private void ToggleDeblurAsync()
        {
            if (_busy) return;
            bool tw = IsTwMode;
            string procName = tw ? "AzurPromilia" : "AzurPromiliaJP";
            string scriptName = tw ? "Apply-TWDeblur.ps1" : "Apply-JPDeblur.ps1";
            string planName = tw ? "tw-deblur-deployment.json" : "jp-deblur-deployment.json";
            string srvTag = tw ? "TW" : "JP";
            string fileCntStr = tw ? "7" : "6";

            string gameDir = _txtGamePath.Text.Trim();
            string dataRoot = Helpers.ResolveGameDataDir(gameDir, tw);
            if (string.IsNullOrEmpty(gameDir) || string.IsNullOrEmpty(dataRoot) || !Directory.Exists(dataRoot))
            {
                MessageBox.Show(this, "Chưa tìm thấy thư mục Game " + srvTag + " để bật/tắt Uncensored (gỡ mờ)!", "Thiếu đường dẫn", MessageBoxButton.OK, MessageBoxImage.Warning);
                return;
            }

            string curStatus = Helpers.CheckDeblurStatus(_packRoot, gameDir, tw);
            bool currentlyOn = curStatus.IndexOf("Đang BẬT") >= 0;

            if (!currentlyOn)
            {
                if (MessageBox.Show(this,
                    "Bật tính năng Uncensored (gỡ mờ) cho Azur Promilia " + srvTag + "?\n\n" +
                    "• Tắt hiệu ứng làm mờ/ẩn nhân vật khi zoom sát hoặc xoay góc camera từ dưới lên (" + fileCntStr + " file).\n" +
                    "• Tính năng này mặc định TẮT để an toàn tối đa; bạn có thể bấm nút 'Tắt Uncensored' bất kỳ lúc nào để khôi phục nguyên bản.",
                    "Xác nhận Bật Uncensored (gỡ mờ)", MessageBoxButton.YesNo, MessageBoxImage.Question) != MessageBoxResult.Yes)
                {
                    return;
                }
            }
            else
            {
                if (MessageBox.Show(this,
                    "Tắt Uncensored (gỡ mờ) và khôi phục nguyên bản cho " + srvTag + " Game?",
                    "Xác nhận Tắt Uncensored", MessageBoxButton.YesNo, MessageBoxImage.Question) != MessageBoxResult.Yes)
                {
                    return;
                }
            }

            SetBusy(true, currentlyOn ? "Đang tắt Uncensored (khôi phục nguyên bản)..." : "Đang bật Uncensored (gỡ mờ)...");
            if (!EnsureTargetProcessClosed(procName, "Game " + procName + ".exe"))
            {
                SetBusy(false, "Đã hủy thao tác Uncensored.");
                return;
            }
            SetProgress(0, null);

            ThreadPool.QueueUserWorkItem(_ =>
            {
                try
                {
                    bool needAdmin = !Helpers.CanWriteDir(dataRoot);
                    if (needAdmin && !Helpers.IsAdmin())
                        Log("Thư mục game cần quyền Quản trị viên (UAC)...");

                    bool isDynDeblurOn = !tw && !string.IsNullOrEmpty(DynamicDeblurPatcher.CheckDynamicDeblurStatus(dataRoot));
                    if (currentlyOn && isDynDeblurOn)
                    {
                        Log("Đang TẮT Uncensored Động (khôi phục bản gốc đã sao lưu)...");
                        if (needAdmin && !Helpers.IsAdmin())
                        {
                            int drc = Helpers.RunSelfCli("--dynamic-deblur-restore \"" + gameDir + "\"", Log, true);
                            if (drc != 0) throw new Exception("Khôi phục Uncensored Động thất bại với mã " + drc);
                        }
                        else
                        {
                            DynamicDeblurPatcher.RestoreDynamicDeblur(gameDir, dataRoot, Log);
                        }
                    }
                    else
                    {
                        bool hasScriptOnly = !string.IsNullOrEmpty(_packRoot)
                            && File.Exists(Path.Combine(_packRoot, "tools", scriptName))
                            && File.Exists(Path.Combine(_packRoot, "tools", planName));
                        string packRoot = "";
                        bool canSkipZip = !tw;
                        try
                        {
                            packRoot = (currentlyOn && hasScriptOnly) ? _packRoot : EnsurePackageAvailable(true, tw);
                        }
                        catch (Exception pkgEx)
                        {
                            if (!currentlyOn && canSkipZip)
                            {
                                Log("Bỏ qua tải gói cố định (" + pkgEx.Message + ") — kích hoạt Patch Động Uncensored...");
                                packRoot = "";
                            }
                            else throw;
                        }

                        string deblurScript = !string.IsNullOrEmpty(packRoot) ? Path.Combine(packRoot, "tools", scriptName) : "";
                        bool preferDynDeblur = !tw && (string.IsNullOrEmpty(deblurScript) || !File.Exists(deblurScript));
                        if (!currentlyOn && !tw && !preferDynDeblur)
                        {
                            string actVerStr = Helpers.GetGameResourceVersion(dataRoot);
                            string expVerStr = "";
                            string pJsonPath = Path.Combine(packRoot, "tools", planName);
                            if (File.Exists(pJsonPath))
                            {
                                var pj = new System.Web.Script.Serialization.JavaScriptSerializer().Deserialize<Dictionary<string, object>>(File.ReadAllText(pJsonPath, Encoding.UTF8));
                                if (pj != null && pj.ContainsKey("resource_version")) expVerStr = Convert.ToString(pj["resource_version"]);
                            }
                            long av, ev;
                            if (long.TryParse(actVerStr, out av) && long.TryParse(expVerStr, out ev) && av > ev)
                            {
                                Log(string.Format("Phát hiện bản game mới (#{0} > #{1}) — tự động chuyển sang Uncensored Động bất chấp phiên bản!", av, ev));
                                preferDynDeblur = true;
                            }
                        }

                        if (!currentlyOn && preferDynDeblur)
                        {
                            if (needAdmin && !Helpers.IsAdmin())
                            {
                                int drc = Helpers.RunSelfCli("--dynamic-deblur-apply \"" + gameDir + "\"", Log, true);
                                if (drc != 0) throw new Exception("Patch Uncensored Động thất bại với mã " + drc);
                            }
                            else
                            {
                                DynamicDeblurPatcher.ApplyDynamicDeblur(gameDir, dataRoot, Log);
                            }
                        }
                        else
                        {
                            string act = currentlyOn ? "Restore" : "Apply";
                            Log((currentlyOn ? "Đang TẮT" : "Đang BẬT") + " Uncensored (" + scriptName + " -Action " + act + ")...");
                            var debLogs = new List<string>();
                            int rc = Helpers.RunPsScript(
                                deblurScript,
                                "-Action " + act + " -Language vi -Hint \"" + gameDir + "\"",
                                line => { Log(line); lock (debLogs) debLogs.Add(line); },
                                needAdmin && !Helpers.IsAdmin()
                            );
                            if (rc != 0)
                            {
                                if (!currentlyOn && !tw)
                                {
                                    Log("Gói Uncensored tĩnh không khớp (mã " + rc + ") — tự động chuyển sang Patch Uncensored Động theo nội dung...");
                                    if (needAdmin && !Helpers.IsAdmin())
                                    {
                                        int drc = Helpers.RunSelfCli("--dynamic-deblur-apply \"" + gameDir + "\"", Log, true);
                                        if (drc != 0) throw new Exception("Patch Uncensored Động thất bại với mã " + drc);
                                    }
                                    else
                                    {
                                        DynamicDeblurPatcher.ApplyDynamicDeblur(gameDir, dataRoot, Log);
                                    }
                                }
                                else
                                {
                                    throw new Exception(scriptName + " thất bại với mã " + rc);
                                }
                            }
                        }
                    }

                    RunOnUi(() =>
                    {
                        SetProgress(100, null);
                        RefreshLocalStatuses();
                        string msg = currentlyOn ? "Đã TẮT Uncensored (khôi phục nguyên bản)!" : "Đã BẬT Uncensored (gỡ mờ) thành công!";
                        SetBusy(false, msg);
                        MessageBox.Show(this, msg, "Hoàn tất", MessageBoxButton.OK, MessageBoxImage.Information);
                    });
                }
                catch (Exception ex)
                {
                    Log("[LỖI Uncensored] " + ex.Message);
                    RunOnUi(() =>
                    {
                        RefreshLocalStatuses();
                        SetBusy(false, "Thao tác Uncensored thất bại.");
                        ShowErrorWithSupport(ex.Message);
                    });
                }
            });
        }

        private bool EnsureTargetProcessClosed(string procName, string displayLabel)
        {
            Process[] procs = Process.GetProcessesByName(procName);
            if (procs == null || procs.Length == 0) return true;
            try
            {
                if (MessageBox.Show(this,
                    displayLabel + " vẫn đang chạy (có thể đang thu gọn ở khay hệ thống nên khóa file).\n\n" +
                    "Bạn có muốn đóng hoàn toàn " + displayLabel + " ngay bây giờ để tiếp tục không?",
                    "Đóng tiến trình đang chạy", MessageBoxButton.YesNo, MessageBoxImage.Question) != MessageBoxResult.Yes)
                {
                    return false;
                }
                foreach (Process p in procs)
                {
                    try
                    {
                        if (!p.HasExited)
                        {
                            p.Kill();
                            p.WaitForExit(3000);
                        }
                    }
                    catch { }
                }
            }
            finally
            {
                foreach (Process p in procs)
                {
                    try { p.Dispose(); } catch { }
                }
            }
            Thread.Sleep(250);
            Process[] left = Process.GetProcessesByName(procName);
            int remaining = left != null ? left.Length : 0;
            if (left != null)
            {
                foreach (Process p in left) { try { p.Dispose(); } catch { } }
            }
            if (remaining > 0)
            {
                MessageBox.Show(this,
                    "Không thể tự đóng " + displayLabel + " (có thể đang chạy với quyền Administrator). Vui lòng tắt thủ công rồi thử lại.",
                    "Không thể đóng tiến trình", MessageBoxButton.OK, MessageBoxImage.Warning);
                return false;
            }
            return true;
        }

        private static List<Process> GetProcessesInDir(string procName, string dirScope)
        {
            var matched = new List<Process>();
            if (string.IsNullOrEmpty(dirScope)) return matched;
            string prefix;
            try
            {
                prefix = Path.GetFullPath(dirScope).TrimEnd('\\', '/') + "\\";
            }
            catch
            {
                return matched;
            }
            Process[] procs = Process.GetProcessesByName(procName);
            if (procs == null || procs.Length == 0) return matched;
            foreach (Process p in procs)
            {
                bool keep = false;
                try
                {
                    if (!p.HasExited && p.MainModule != null && !string.IsNullOrEmpty(p.MainModule.FileName))
                    {
                        string exePath = Path.GetFullPath(p.MainModule.FileName);
                        if (exePath.StartsWith(prefix, StringComparison.OrdinalIgnoreCase))
                        {
                            keep = true;
                        }
                    }
                }
                catch { }
                if (keep) matched.Add(p);
                else { try { p.Dispose(); } catch { } }
            }
            return matched;
        }

        private bool EnsureProcessInDirClosed(string procName, string dirScope, string displayLabel)
        {
            List<Process> matched = GetProcessesInDir(procName, dirScope);
            if (matched.Count == 0) return true;
            try
            {
                if (MessageBox.Show(this,
                    displayLabel + " vẫn đang chạy trong thư mục cài đặt (có thể đang thu gọn ở khay hệ thống nên khóa file).\n\n" +
                    "Bạn có muốn đóng hoàn toàn " + displayLabel + " ngay bây giờ để tiếp tục không?",
                    "Đóng tiến trình đang chạy", MessageBoxButton.YesNo, MessageBoxImage.Question) != MessageBoxResult.Yes)
                {
                    return false;
                }
                foreach (Process p in matched)
                {
                    try
                    {
                        if (!p.HasExited)
                        {
                            try { p.CloseMainWindow(); } catch { }
                            if (!p.WaitForExit(1500) && !p.HasExited)
                            {
                                p.Kill();
                                p.WaitForExit(4000);
                            }
                        }
                    }
                    catch { }
                }
            }
            finally
            {
                foreach (Process p in matched)
                {
                    try { p.Dispose(); } catch { }
                }
            }
            Thread.Sleep(250);
            List<Process> left = GetProcessesInDir(procName, dirScope);
            int remaining = left.Count;
            foreach (Process p in left)
            {
                try { p.Dispose(); } catch { }
            }
            if (remaining > 0)
            {
                MessageBox.Show(this,
                    "Không thể tự đóng " + displayLabel + " (có thể đang chạy với quyền Administrator). Vui lòng tắt thủ công rồi thử lại.",
                    "Không thể đóng tiến trình", MessageBoxButton.OK, MessageBoxImage.Warning);
                return false;
            }
            return true;
        }

        private void StartInstallOrUpdate()
        {
            if (_busy) return;
            bool tw = IsTwMode;
            string procName = tw ? "AzurPromilia" : "AzurPromiliaJP";
            string applyScript = tw ? "Apply-CRCZH.ps1" : "Apply-JPCRCZH.ps1";
            string srvLabel = tw ? "TW Game" : "JP Game";

            string gameDir = _txtGamePath.Text.Trim();
            string launcherDir = _txtLauncherPath.Text.Trim();
            bool createShortcut = _chkShortcut.IsChecked == true;
            bool autoLaunch = _chkAutoLaunch.IsChecked == true;
            if (string.IsNullOrEmpty(gameDir) && string.IsNullOrEmpty(launcherDir))
            {
                MessageBox.Show(this, tw ? "Chưa chọn thư mục Game TW hoặc JIMI Launcher TW!" : "Chưa chọn thư mục AZUPRO_JP hoặc AZUPRO_JP_Gamelauncher!", "Thiếu đường dẫn", MessageBoxButton.OK, MessageBoxImage.Warning);
                return;
            }
            if (!string.IsNullOrEmpty(gameDir) && Helpers.CheckGameStatus(_packRoot, gameDir, tw).IndexOf("Đã cài") < 0)
            {
                if (!EnsureTargetProcessClosed(procName, "Game " + procName + ".exe")) return;
            }
            if (!tw && !string.IsNullOrEmpty(launcherDir) && Helpers.CheckLauncherStatus(_packRoot, launcherDir, false).IndexOf("Đã cài") < 0)
            {
                if (!EnsureTargetProcessClosed("AZUPRO_JP_Gamelauncher", "Launcher gốc (AZUPRO_JP_Gamelauncher.exe)")) return;
            }
            if (tw && !string.IsNullOrEmpty(launcherDir) && Helpers.CheckLauncherStatus(_packRoot, launcherDir, true).IndexOf("Đã cài") < 0)
            {
                if (!EnsureProcessInDirClosed("launcher", launcherDir, "JIMI Launcher (launcher.exe)")) return;
            }
            SetBusy(true, "Đang chuẩn bị cài đặt...");
            SetProgress(0, null);

            ThreadPool.QueueUserWorkItem(_ =>
            {
                try
                {
                    string packRoot = "";
                    try
                    {
                        packRoot = EnsurePackageAvailable(false, tw);
                    }
                    catch (Exception pkgEx)
                    {
                        string preDataRoot = Helpers.ResolveGameDataDir(gameDir, tw);
                        string preVer = !string.IsNullOrEmpty(gameDir) ? Helpers.GetGameResourceVersion(preDataRoot) : "";
                        string planVer = Helpers.GetPlanResourceVersion(_packRoot, tw);
                        long pActual, pPlan;
                        if (!string.IsNullOrEmpty(gameDir) && long.TryParse(preVer, out pActual) && long.TryParse(planVer, out pPlan) && pActual > pPlan)
                        {
                            Log("Bỏ qua tải trọn bộ ZIP (" + pkgEx.Message + "), chuyển sang tải từ điển Động gọn nhẹ...");
                            packRoot = _packRoot ?? "";
                        }
                        else
                        {
                            throw;
                        }
                    }

                    string dataRoot = Helpers.ResolveGameDataDir(gameDir, tw);
                    long actualNum = 0, expectedNum = 0;
                    bool hasVers = false;
                    if (!string.IsNullOrEmpty(gameDir))
                    {
                        string expectedVer = Helpers.GetPlanResourceVersion(packRoot, tw);
                        string actualVer = Helpers.GetGameResourceVersion(dataRoot);
                        if (string.IsNullOrEmpty(dataRoot) || string.IsNullOrEmpty(actualVer))
                        {
                            string msg = "Không thể đọc phiên bản tài nguyên " + srvLabel + " từ thư mục đã chọn.\n\nVui lòng kiểm tra thư mục game hoặc cập nhật game qua launcher rồi cài lại.";
                            Log("[LỖI] " + msg.Replace("\n\n", " "));
                            RunOnUi(() =>
                            {
                                SetBusy(false, "Không đọc được phiên bản game.");
                                MessageBox.Show(this, msg, "Không xác định được phiên bản " + srvLabel, MessageBoxButton.OK, MessageBoxImage.Warning);
                            });
                            return;
                        }
                        hasVers = long.TryParse(actualVer, out actualNum) && long.TryParse(expectedVer, out expectedNum);
                        if (hasVers && actualNum < expectedNum)
                        {
                            string msg = "Phiên bản " + srvLabel + " hiện tại (" + actualVer + ") thấp hơn phiên bản bản Việt hóa yêu cầu (" + expectedVer + ").\n\nVui lòng cập nhật game qua launcher rồi cài lại.";
                            Log("[LỖI] " + msg.Replace("\n\n", " "));
                            RunOnUi(() =>
                            {
                                SetBusy(false, "Game cần cập nhật.");
                                MessageBox.Show(this, msg, "Cần cập nhật " + srvLabel, MessageBoxButton.OK, MessageBoxImage.Warning);
                            });
                            return;
                        }
                    }
                    bool needAdmin = (!string.IsNullOrEmpty(gameDir) && !string.IsNullOrEmpty(dataRoot) && !Helpers.CanWriteDir(dataRoot)) ||
                                     (!string.IsNullOrEmpty(launcherDir) && !Helpers.CanWriteDir(Path.Combine(launcherDir, "resources")));
                    if (needAdmin && !Helpers.IsAdmin())
                        Log("Thư mục game cần quyền Quản trị viên (UAC), hệ thống sẽ hỏi xác nhận...");

                    if (!string.IsNullOrEmpty(gameDir))
                    {
                        Dictionary<string, string> liveCb = ManifestInspector.ReadPackageContentBuilds(dataRoot);
                        Dictionary<string, string> remCb = _remote != null ? (tw ? _remote.tw_content_build : _remote.jp_content_build) : null;
                        if (liveCb.Count > 0)
                        {
                            Log("[Content-Build] " + ManifestInspector.SummarizeContentBuildDiff(liveCb, remCb));
                        }
                        bool dynInstalled = DynamicRawPatcher.HasDynamicState(gameDir, tw);
                        bool preferDynamic = (hasVers && actualNum > expectedNum) || string.IsNullOrEmpty(packRoot) || dynInstalled;
                        if (preferDynamic)
                        {
                            SetProgress(60, "Đang cài Việt hóa Động (bất chấp phiên bản game)...");
                            Log(string.Format("Phát hiện bản game mới (#{0} > #{1}) — kích hoạt chế độ Patch Động theo nội dung!", actualNum, expectedNum));
                            string dictPath = EnsureDictAvailable(packRoot, tw);
                            SetProgress(80, "Đang giải mã & patch trực tiếp chuỗi văn bản...");
                            RunDynamicApplyWithOptionalUac(gameDir, dataRoot, packRoot, dictPath, tw, needAdmin);
                        }
                        else
                        {
                            SetProgress(94, "Đang cài Việt hóa vào " + srvLabel + "...");
                            Log("Đang áp dụng bản Việt hóa cho " + srvLabel + " (kiểm tra size + SHA256 + CRC32)...");
                            var applyLogs = new List<string>();
                            int rc = Helpers.RunPsScript(
                                Path.Combine(packRoot, "tools", applyScript),
                                "-Action Apply -Language vi -Hint \"" + gameDir + "\"",
                                line => { Log(line); lock (applyLogs) applyLogs.Add(line); },
                                needAdmin && !Helpers.IsAdmin()
                            );
                            if (rc != 0)
                            {
                                if (IsHotfixOrVersionMismatchLog(applyLogs))
                                {
                                    Log("Bản hotfix game đã thay đổi cấu trúc bundle — tự động chuyển sang Patch Động theo nội dung...");
                                    SetProgress(78, "Đang chuyển sang Patch Động theo nội dung...");
                                    string dictPath = EnsureDictAvailable(packRoot, tw);
                                    RunDynamicApplyWithOptionalUac(gameDir, dataRoot, packRoot, dictPath, tw, needAdmin);
                                }
                                else
                                {
                                    throw new Exception(applyScript + " thất bại với mã " + rc);
                                }
                            }
                        }
                    }
                    if (!string.IsNullOrEmpty(launcherDir))
                    {
                        string lTarget = tw ? "tw_launcher" : "jp_launcher";
                        string lName = tw ? "TW Launcher" : "JP Launcher";
                        string lStatus = Helpers.CheckLauncherStatus(packRoot, launcherDir, tw);
                        if (string.Equals(lStatus, "Phiên bản Launcher khác", StringComparison.OrdinalIgnoreCase))
                        {
                            Log("[Lưu ý] " + lName + " đã cập nhật lên phiên bản mới hơn gói Việt hóa Launcher — tự động bỏ qua Việt hóa Launcher (Việt hóa trong Game vẫn hoạt động bình thường).");
                        }
                        else
                        {
                            SetProgress(97, "Đang cài Việt hóa vào " + lName + "...");
                            Log("Đang áp dụng bản Việt hóa cho " + lName + "...");
                            int rc = Helpers.RunPsScript(
                                Path.Combine(packRoot, "tools", "Apply-Launchers.ps1"),
                                "-Action Apply -Target " + lTarget + " -Language vi -Hint \"" + launcherDir + "\"",
                                Log, needAdmin && !Helpers.IsAdmin()
                            );
                            if (rc != 0)
                                Log("[Cảnh báo] Không thể Việt hóa " + lName + " (mã " + rc + " — có thể Launcher đang mở hoặc đã cập nhật bản mới). Việt hóa trong Game vẫn đã cài thành công.");
                        }
                    }

                    string installedExe = Helpers.SyncInstalledExe(packRoot);
                    string packVer = Helpers.DetectVersionInDir(packRoot, Path.GetDirectoryName(Assembly.GetExecutingAssembly().Location));
                    string appliedVer = !string.IsNullOrEmpty(packVer) ? packVer
                        : (_remote != null && !string.IsNullOrEmpty(_remote.version) ? _remote.version : Config.CurrentInstallerVersion);

                    _localVersion = appliedVer;
                    _state.installed_version = appliedVer;
                    if (tw)
                    {
                        _state.tw_game_path = gameDir;
                        _state.tw_launcher_path = launcherDir;
                    }
                    else
                    {
                        _state.jp_game_path = gameDir;
                        _state.jp_launcher_path = launcherDir;
                    }
                    _state.auto_update_on_launch = autoLaunch;
                    _state.last_checked_utc = DateTime.UtcNow.ToString("o");
                    Helpers.SaveState(_state);

                    if (createShortcut)
                    {
                        Helpers.CreateDesktopShortcut(installedExe);
                        Log("Đã tạo shortcut Desktop: \"Azur Promilia (Việt Hóa)\".");
                    }

                    RunOnUi(() =>
                    {
                        SetProgress(100, "Cài đặt Việt hóa thành công!");
                        RefreshLocalStatuses();
                        UpdateHeaderLabel(_lblGameStatus.Text);
                        SetBusy(false, "Cài đặt Việt hóa thành công!");
                        MessageBox.Show(this, "Cài đặt / Cập nhật Việt hóa hoàn tất!", "Thành công", MessageBoxButton.OK, MessageBoxImage.Information);
                    });
                }
                catch (Exception ex)
                {
                    Log("[LỖI] " + ex.Message);
                    RunOnUi(() =>
                    {
                        SetBusy(false, "Cài đặt thất bại.");
                        ShowErrorWithSupport(ex.Message);
                    });
                }
            });
        }

        private void OpenSupportWithLog()
        {
            try
            {
                if (_txtLog != null && !string.IsNullOrEmpty(_txtLog.Text))
                {
                    System.Windows.Clipboard.SetText(_txtLog.Text);
                    Log("Đã sao chép log & mở Messenger hỗ trợ: m.me/104012065482041");
                }
            }
            catch { }
            try
            {
                Process.Start(new ProcessStartInfo
                {
                    FileName = Config.MessengerSupportUrl,
                    UseShellExecute = true
                });
            }
            catch (Exception ex)
            {
                MessageBox.Show(this, "Không mở được trình duyệt (" + ex.Message + "). Hãy truy cập: " + Config.MessengerSupportUrl,
                    "Hỗ trợ", MessageBoxButton.OK, MessageBoxImage.Information);
            }
        }

        private void ShowErrorWithSupport(string errorMessage)
        {
            MessageBoxResult r = MessageBox.Show(this,
                "Lỗi: " + errorMessage + "\n\nNhắn tin ngay nếu thấy có lỗi (m.me/104012065482041).\nBấm [Yes] để sao chép log & mở Messenger ngay.",
                "Thất bại",
                MessageBoxButton.YesNo,
                MessageBoxImage.Error);
            if (r == MessageBoxResult.Yes)
            {
                OpenSupportWithLog();
            }
        }

        private void StartRestore()
        {
            string gameDirCheck = _txtGamePath.Text.Trim();
            bool hasDynState = DynamicRawPatcher.HasDynamicState(gameDirCheck, IsTwMode);
            if (_busy || (string.IsNullOrEmpty(_packRoot) && !hasDynState))
            {
                MessageBox.Show(this, "Cần có thư mục tools/ hoặc gói Việt hóa để chạy Khôi phục an toàn.", "Thông báo", MessageBoxButton.OK, MessageBoxImage.Information);
                return;
            }
            bool tw = IsTwMode;
            string dataRoot = Helpers.ResolveGameDataDir(_txtGamePath.Text.Trim(), tw);
            string procName = tw ? "AzurPromilia" : "AzurPromiliaJP";
            string applyScript = tw ? "Apply-CRCZH.ps1" : "Apply-JPCRCZH.ps1";
            string deblurScriptName = tw ? "Apply-TWDeblur.ps1" : "Apply-JPDeblur.ps1";

            string gameDir = _txtGamePath.Text.Trim();
            string launcherDir = _txtLauncherPath.Text.Trim();
            if (!string.IsNullOrEmpty(gameDir) && !EnsureTargetProcessClosed(procName, "Game " + procName + ".exe")) return;
            if (!tw && !string.IsNullOrEmpty(launcherDir) && !EnsureTargetProcessClosed("AZUPRO_JP_Gamelauncher", "Launcher gốc (AZUPRO_JP_Gamelauncher.exe)")) return;
            if (tw && !string.IsNullOrEmpty(launcherDir) && !EnsureProcessInDirClosed("launcher", launcherDir, "JIMI Launcher (launcher.exe)")) return;
            SetBusy(true, "Đang khôi phục bản gốc...");
            SetProgress(35, "Đang khôi phục bản gốc...");
            ThreadPool.QueueUserWorkItem(_ =>
            {
                try
                {
                    bool needAdmin = (!string.IsNullOrEmpty(gameDir) && !string.IsNullOrEmpty(dataRoot) && !Helpers.CanWriteDir(dataRoot)) ||
                                     (!string.IsNullOrEmpty(launcherDir) && !Helpers.CanWriteDir(Path.Combine(launcherDir, "resources")));
                    if (!string.IsNullOrEmpty(gameDir))
                    {
                        bool restoredDynamic = false;
                        if (DynamicRawPatcher.HasDynamicState(gameDir, tw))
                        {
                            Log("Đang khôi phục bản gốc từ chế độ Patch Động...");
                            if (needAdmin && !Helpers.IsAdmin())
                            {
                                int drc = Helpers.RunSelfCli("--dynamic-restore \"" + gameDir + "\" " + (tw ? "tw" : "jp"), Log, true);
                                if (drc != 0) throw new Exception("Khôi phục Động lỗi mã " + drc);
                                restoredDynamic = true;
                            }
                            else
                            {
                                restoredDynamic = DynamicRawPatcher.RestoreDynamic(gameDir, dataRoot, tw, Log);
                            }
                        }
                        if (!restoredDynamic && !string.IsNullOrEmpty(_packRoot))
                        {
                            var restoreLogs = new List<string>();
                            int rc = Helpers.RunPsScript(Path.Combine(_packRoot, "tools", applyScript),
                                "-Action Restore -Language vi -Hint \"" + gameDir + "\"",
                                line => { Log(line); lock (restoreLogs) restoreLogs.Add(line); },
                                needAdmin && !Helpers.IsAdmin());
                            if (rc != 0)
                            {
                                if (!TryAutoRecoverMissingBackupRestore(_packRoot, gameDir, tw, restoreLogs))
                                    throw new Exception("Restore Game lỗi mã " + rc);
                            }
                        }

                        if (!tw && !string.IsNullOrEmpty(DynamicDeblurPatcher.CheckDynamicDeblurStatus(dataRoot)))
                        {
                            Log("Đang khôi phục các file Uncensored Động...");
                            if (needAdmin && !Helpers.IsAdmin())
                                Helpers.RunSelfCli("--dynamic-deblur-restore \"" + gameDir + "\"", Log, true);
                            else
                                DynamicDeblurPatcher.RestoreDynamicDeblur(gameDir, dataRoot, Log);
                        }
                        if (!string.IsNullOrEmpty(_packRoot))
                        {
                            string deblurScript = Path.Combine(_packRoot, "tools", deblurScriptName);
                            if (File.Exists(deblurScript) && Helpers.CheckDeblurStatus(_packRoot, gameDir, tw).IndexOf("Đang TẮT") < 0)
                            {
                                Log("Đang khôi phục các file Uncensored (nếu có)...");
                                Helpers.RunPsScript(deblurScript, "-Action Restore -Language vi -Hint \"" + gameDir + "\"", Log, needAdmin && !Helpers.IsAdmin());
                            }
                        }
                    }
                    if (!string.IsNullOrEmpty(launcherDir) && !string.IsNullOrEmpty(_packRoot))
                    {
                        string lTarget = tw ? "tw_launcher" : "jp_launcher";
                        string lName = tw ? "TW Launcher" : "JP Launcher";
                        string lStatus = Helpers.CheckLauncherStatus(_packRoot, launcherDir, tw);
                        if (string.Equals(lStatus, "Phiên bản Launcher khác", StringComparison.OrdinalIgnoreCase) ||
                            string.Equals(lStatus, "Chưa tìm thấy", StringComparison.OrdinalIgnoreCase) ||
                            lStatus.StartsWith("Bản gốc", StringComparison.OrdinalIgnoreCase))
                        {
                            Log("Bỏ qua khôi phục " + lName + " (" + lStatus + ").");
                        }
                        else
                        {
                            int rc = Helpers.RunPsScript(Path.Combine(_packRoot, "tools", "Apply-Launchers.ps1"),
                                "-Action Restore -Target " + lTarget + " -Language vi -Hint \"" + launcherDir + "\"", Log, needAdmin && !Helpers.IsAdmin());
                            if (rc != 0)
                                Log("[Cảnh báo] Không thể khôi phục " + lName + " (mã " + rc + "). Game đã được khôi phục nguyên bản.");
                        }
                    }
                    _localVersion = "";
                    _state.installed_version = "";
                    Helpers.SaveState(_state);
                    RunOnUi(() =>
                    {
                        SetProgress(100, "Đã khôi phục nguyên bản!");
                        RefreshLocalStatuses();
                        UpdateHeaderLabel(_lblGameStatus.Text);
                        SetBusy(false, "Đã khôi phục nguyên bản!");
                    });
                }
                catch (Exception ex)
                {
                    Log("[LỖI] " + ex.Message);
                    RunOnUi(() => SetBusy(false, "Khôi phục lỗi."));
                }
            });
        }

        private bool TryAutoRecoverMissingBackupRestore(string packRoot, string gameDir, bool tw, List<string> restoreLogs)
        {
            try
            {
                string dataRoot = Helpers.ResolveGameDataDir(gameDir, tw);
                if (string.IsNullOrEmpty(dataRoot)) return false;
                string planName = tw ? "tw-deployment-vi.json" : "jp-deployment-vi.json";
                string defaultBk = tw ? ".vi-tw-3273850-backup" : ".vi-jp-crc-readonly-3219598-backup";
                string planPath = Path.Combine(packRoot, "tools", planName);
                if (!File.Exists(planPath)) return false;

                var plan = Helpers.Json.Deserialize<Dictionary<string, object>>(File.ReadAllText(planPath, Encoding.UTF8));
                string backupDirName = plan.ContainsKey("backup_dir") && !string.IsNullOrWhiteSpace(Convert.ToString(plan["backup_dir"]))
                    ? Convert.ToString(plan["backup_dir"])
                    : defaultBk;
                string backupRoot = Path.Combine(gameDir, backupDirName);

                var siblingBackupDirs = new List<string>();
                if (Directory.Exists(backupRoot)) siblingBackupDirs.Add(backupRoot);
                try
                {
                    foreach (string dir in Directory.GetDirectories(gameDir))
                    {
                        string dName = Path.GetFileName(dir);
                        if (!string.IsNullOrEmpty(dName) &&
                            (dName.StartsWith(".vi-", StringComparison.OrdinalIgnoreCase) ||
                             dName.StartsWith(".zhcn-", StringComparison.OrdinalIgnoreCase) ||
                             dName.StartsWith(".en-", StringComparison.OrdinalIgnoreCase)) &&
                            !siblingBackupDirs.Contains(dir))
                        {
                            siblingBackupDirs.Add(dir);
                        }
                    }
                }
                catch { }

                var files = (ICollection)plan["files"];
                var toRestore = new List<string[]>(); // [bkPath, gamePath, rel]
                var stillMissing = new List<string>();

                foreach (Dictionary<string, object> f in files)
                {
                    string rel = Convert.ToString(f["relative_path"]);
                    if (string.IsNullOrWhiteSpace(rel)) continue;
                    string gamePath = Path.Combine(dataRoot, rel.Replace('/', '\\'));
                    if (!File.Exists(gamePath)) continue;

                    string srcSha = f.ContainsKey("source_sha256") ? Convert.ToString(f["source_sha256"]) : "";
                    if (!string.IsNullOrEmpty(srcSha) && string.Equals(Helpers.Sha256File(gamePath), srcSha, StringComparison.OrdinalIgnoreCase))
                        continue;

                    string matchedBk = "";
                    foreach (string bDir in siblingBackupDirs)
                    {
                        string cand = Path.Combine(bDir, rel.Replace('/', '\\'));
                        if (File.Exists(cand) && (string.IsNullOrEmpty(srcSha) || string.Equals(Helpers.Sha256File(cand), srcSha, StringComparison.OrdinalIgnoreCase)))
                        {
                            matchedBk = cand;
                            break;
                        }
                    }
                    if (!string.IsNullOrEmpty(matchedBk))
                        toRestore.Add(new[] { matchedBk, gamePath, rel });
                    else
                        stillMissing.Add(rel);
                }

                if (toRestore.Count > 0)
                {
                    if (!Helpers.CanWriteDir(dataRoot) && !Helpers.IsAdmin())
                    {
                        var psCmds = new StringBuilder();
                        foreach (var r in toRestore)
                            psCmds.Append("Copy-Item -LiteralPath '").Append(r[0].Replace("'", "''")).Append("' -Destination '").Append(r[1].Replace("'", "''")).Append("' -Force; ");
                        string encoded = Convert.ToBase64String(Encoding.Unicode.GetBytes(psCmds.ToString()));
                        var psi = new ProcessStartInfo
                        {
                            FileName = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.Windows), "System32", "WindowsPowerShell", "v1.0", "powershell.exe"),
                            Arguments = "-NoProfile -ExecutionPolicy Bypass -EncodedCommand " + encoded,
                            UseShellExecute = true,
                            Verb = "runas"
                        };
                        using (var proc = Process.Start(psi))
                        {
                            proc.WaitForExit();
                            if (proc.ExitCode != 0) throw new Exception("Thao tác khôi phục quyền Admin thất bại (mã " + proc.ExitCode + ").");
                        }
                    }
                    else
                    {
                        foreach (var r in toRestore)
                        {
                            string dir = Path.GetDirectoryName(r[1]);
                            if (!string.IsNullOrEmpty(dir)) Directory.CreateDirectory(dir);
                            File.Copy(r[0], r[1], true);
                        }
                    }
                    foreach (var r in toRestore) Log("[KHÔI PHỤC GỐC TỪ BACKUP] " + r[2]);
                }

                if (stillMissing.Count > 0)
                {
                    var preview = new StringBuilder();
                    int shown = 0;
                    foreach (string rel in stillMissing)
                    {
                        if (shown++ >= 8) { preview.AppendLine("• ... và " + (stillMissing.Count - 8) + " file khác"); break; }
                        preview.AppendLine("• " + rel);
                    }
                    string msg = (toRestore.Count > 0 ? ("Đã khôi phục " + toRestore.Count + " file có bản sao lưu.\n\n") : "")
                        + "Không tìm thấy bản sao lưu gốc cho " + stillMissing.Count + " file sau (sẽ không xóa file game):\n"
                        + preview.ToString().TrimEnd()
                        + "\n\nVui lòng dùng chức năng Repair / Sửa chữa (修復) trong JIMI Launcher hoặc màn hình đăng nhập game để khôi phục các file trên.";
                    Log("[CẢNH BÁO] Thiếu backup gốc cho " + stillMissing.Count + " file — giữ nguyên file hiện tại (không xóa).");
                    Dispatcher.Invoke(new Action(() =>
                        MessageBox.Show(this, msg, "Thiếu bản sao lưu gốc", MessageBoxButton.OK, MessageBoxImage.Warning)));
                    return false;
                }

                return toRestore.Count > 0;
            }
            catch (Exception ex)
            {
                Log("[LỖI KHÔI PHỤC TỰ ĐỘNG] " + ex.Message);
                return false;
            }
        }

        private void StartVerify()
        {
            if (_busy) return;
            bool tw = IsTwMode;
            string applyScript = tw ? "Apply-CRCZH.ps1" : "Apply-JPCRCZH.ps1";
            string deblurScriptName = tw ? "Apply-TWDeblur.ps1" : "Apply-JPDeblur.ps1";
            string gameDir = _txtGamePath.Text.Trim();
            string launcherDir = _txtLauncherPath.Text.Trim();
            SetBusy(true, "Đang chẩn đoán môi trường & kiểm tra CRC32...");
            SetProgress(25, "Đang chạy kiểm tra nhanh (Self-Check)...");
            ThreadPool.QueueUserWorkItem(_ =>
            {
                try
                {
                    SelfCheckReport diag = SelfCheck.RunDiagnostics(gameDir, launcherDir, _packRoot, _remote, tw);
                    foreach (string line in diag.Lines) Log(line);
                    Log("Khuyến nghị: " + diag.Recommendation);

                    SetProgress(55, "Đang kiểm tra toàn bộ CRC32 & SHA256...");
                    if (!string.IsNullOrEmpty(gameDir))
                    {
                        string dataRoot = Helpers.ResolveGameDataDir(gameDir, tw);
                        string dynStatus = DynamicRawPatcher.CheckDynamicStatus(gameDir, dataRoot, tw);
                        if (!string.IsNullOrEmpty(dynStatus))
                        {
                            Log("Chế độ Patch Động: " + dynStatus + " — SHA256 & CRC32 Pool/Table khớp 100%.");
                        }
                        else if (!string.IsNullOrEmpty(_packRoot))
                        {
                            Helpers.RunPsScript(Path.Combine(_packRoot, "tools", applyScript),
                                "-Action Verify -Language vi -Hint \"" + gameDir + "\"", Log, false);
                        }
                        if (!string.IsNullOrEmpty(_packRoot))
                        {
                            string deblurScript = Path.Combine(_packRoot, "tools", deblurScriptName);
                            if (File.Exists(deblurScript))
                                Helpers.RunPsScript(deblurScript, "-Action Verify -Language vi -Hint \"" + gameDir + "\"", Log, false);
                        }
                    }
                    if (!string.IsNullOrEmpty(launcherDir) && !string.IsNullOrEmpty(_packRoot))
                    {
                        string lTarget = tw ? "tw_launcher" : "jp_launcher";
                        Helpers.RunPsScript(Path.Combine(_packRoot, "tools", "Apply-Launchers.ps1"),
                            "-Action Verify -Target " + lTarget + " -Language vi -Hint \"" + launcherDir + "\"", Log, false);
                    }
                    RunOnUi(() =>
                    {
                        SetProgress(100, "Chẩn đoán & kiểm tra hoàn tất.");
                        RefreshLocalStatuses();
                        SyncLocalVersionFromStatus(null);
                        SetBusy(false, "Chẩn đoán & kiểm tra hoàn tất.");
                        MessageBox.Show(this, diag.BuildSummaryText(), "Chẩn đoán nhanh (Self-Check)",
                            MessageBoxButton.OK,
                            diag.ErrorCount > 0 ? MessageBoxImage.Warning : MessageBoxImage.Information);
                    });
                }
                catch (Exception ex)
                {
                    Log("[LỖI] " + ex.Message);
                    RunOnUi(() => SetBusy(false, "Kiểm tra gặp lỗi."));
                }
            });
        }

        private void LaunchGame()
        {
            bool tw = IsTwMode;
            _state.auto_update_on_launch = _chkAutoLaunch.IsChecked == true;
            if (tw)
            {
                string gameDir = _txtGamePath.Text.Trim();
                string lDir = _txtLauncherPath.Text.Trim();
                bool hasGame = !string.IsNullOrEmpty(gameDir) && File.Exists(Path.Combine(gameDir, "AzurPromilia.exe"));
                bool hasLhr = !string.IsNullOrEmpty(lDir) && File.Exists(Path.Combine(lDir, "launcher.exe"));
                if (!hasGame && !hasLhr)
                {
                    MessageBox.Show(this, "Không tìm thấy AzurPromilia.exe hoặc launcher.exe trong thư mục TW!", "Lỗi", MessageBoxButton.OK, MessageBoxImage.Warning);
                    return;
                }
                _state.tw_game_path = gameDir;
                _state.tw_launcher_path = lDir;
                Helpers.SaveState(_state);

                if (_state.auto_update_on_launch && _remote != null && !string.IsNullOrEmpty(_remote.version)
                    && !string.IsNullOrEmpty(_localVersion) && Helpers.CompareVersions(_remote.version, _localVersion) > 0)
                {
                    if (MessageBox.Show(this, "Có bản cập nhật Việt hóa mới (" + _remote.version + "). Cập nhật ngay trước khi mở Game TW?",
                        "Cập nhật Việt hóa", MessageBoxButton.YesNo, MessageBoxImage.Question) == MessageBoxResult.Yes)
                    {
                        StartInstallOrUpdate();
                        return;
                    }
                }
                PauseBgmForGameLaunch();
                Process.Start(new ProcessStartInfo
                {
                    FileName = hasLhr ? Path.Combine(lDir, "launcher.exe") : Path.Combine(gameDir, "AzurPromilia.exe"),
                    WorkingDirectory = hasLhr ? lDir : gameDir,
                    UseShellExecute = true
                });
                return;
            }

            string launcherDir = _txtLauncherPath.Text.Trim();
            if (string.IsNullOrEmpty(launcherDir) || !File.Exists(Path.Combine(launcherDir, "AZUPRO_JP_Gamelauncher.exe")))
            {
                MessageBox.Show(this, "Không tìm thấy AZUPRO_JP_Gamelauncher.exe!", "Lỗi", MessageBoxButton.OK, MessageBoxImage.Warning);
                return;
            }
            _state.jp_game_path = _txtGamePath.Text.Trim();
            _state.jp_launcher_path = launcherDir;
            Helpers.SaveState(_state);

            if (_state.auto_update_on_launch && _remote != null && !string.IsNullOrEmpty(_remote.version)
                && !string.IsNullOrEmpty(_localVersion) && Helpers.CompareVersions(_remote.version, _localVersion) > 0)
            {
                if (MessageBox.Show(this, "Có bản cập nhật Việt hóa mới (" + _remote.version + "). Cập nhật ngay trước khi mở Launcher?",
                    "Cập nhật Việt hóa", MessageBoxButton.YesNo, MessageBoxImage.Question) == MessageBoxResult.Yes)
                {
                    StartInstallOrUpdate();
                    return;
                }
            }
            PauseBgmForGameLaunch();
            Process.Start(new ProcessStartInfo
            {
                FileName = Path.Combine(launcherDir, "AZUPRO_JP_Gamelauncher.exe"),
                WorkingDirectory = launcherDir,
                UseShellExecute = true
            });
        }
    }

    internal static class Program
    {
        [DllImport("user32.dll")]
        private static extern bool SetProcessDPIAware();

        private static void RunGui()
        {
            Application app = new Application();
            app.Run(new LauncherWindow());
        }

        [STAThread]
        private static int Main(string[] args)
        {
            try { SetProcessDPIAware(); } catch { }
            try { Console.OutputEncoding = Encoding.UTF8; } catch { }

            List<string> argList = new List<string>(args);
            if (argList.Contains("--check"))
            {
                InstallerState st = Helpers.LoadState();
                string ver;
                string pr = Helpers.FindPayloadPackRoot(out ver, false);
                string verTw;
                string prTw = Helpers.FindPayloadPackRoot(out verTw, true);
                string g = Helpers.FindJpGameRoot(st.jp_game_path);
                string l = Helpers.FindJpLauncherRoot(st.jp_launcher_path, g);
                string gt = Helpers.FindTwGameRoot(st.tw_game_path);
                string lt = Helpers.FindTwLauncherRoot(st.tw_launcher_path, gt);
                Console.WriteLine("PACK_ROOT=" + pr);
                Console.WriteLine("PACK_VER=" + ver);
                Console.WriteLine("JP_GAME=" + g + " | " + Helpers.CheckGameStatus(pr, g, false));
                Console.WriteLine("JP_LAUNCHER=" + l + " | " + Helpers.CheckLauncherStatus(pr, l, false));
                Console.WriteLine("TW_PACK_ROOT=" + prTw);
                Console.WriteLine("TW_GAME=" + gt + " | " + Helpers.CheckGameStatus(prTw, gt, true));
                Console.WriteLine("TW_LAUNCHER=" + lt + " | " + Helpers.CheckLauncherStatus(prTw, lt, true));
                return 0;
            }

            if (argList.Contains("--dynamic-apply") && args.Length >= 5)
            {
                try
                {
                    string gDir = args[1];
                    string pRoot = args[2] == "-" ? "" : args[2];
                    string dPath = args[3];
                    bool isTw = string.Equals(args[4], "tw", StringComparison.OrdinalIgnoreCase);
                    string dRoot = Helpers.ResolveGameDataDir(gDir, isTw);
                    DynamicRawPatcher.ApplyDynamic(gDir, dRoot, pRoot, dPath, isTw, s => Console.WriteLine(s));
                    return 0;
                }
                catch (Exception ex)
                {
                    Console.Error.WriteLine(ex.ToString());
                    return 1;
                }
            }

            if (argList.Contains("--dynamic-restore") && args.Length >= 3)
            {
                try
                {
                    string gDir = args[1];
                    bool isTw = string.Equals(args[2], "tw", StringComparison.OrdinalIgnoreCase);
                    string dRoot = Helpers.ResolveGameDataDir(gDir, isTw);
                    DynamicRawPatcher.RestoreDynamic(gDir, dRoot, isTw, s => Console.WriteLine(s));
                    return 0;
                }
                catch (Exception ex)
                {
                    Console.Error.WriteLine(ex.ToString());
                    return 1;
                }
            }

            if (argList.Contains("--dynamic-deblur-apply") && args.Length >= 2)
            {
                try
                {
                    string gDir = args[1];
                    string dRoot = Helpers.ResolveGameDataDir(gDir, false);
                    DynamicDeblurPatcher.ApplyDynamicDeblur(gDir, dRoot, s => Console.WriteLine(s));
                    return 0;
                }
                catch (Exception ex)
                {
                    Console.Error.WriteLine(ex.ToString());
                    return 1;
                }
            }

            if (argList.Contains("--dynamic-deblur-restore") && args.Length >= 2)
            {
                try
                {
                    string gDir = args[1];
                    string dRoot = Helpers.ResolveGameDataDir(gDir, false);
                    DynamicDeblurPatcher.RestoreDynamicDeblur(gDir, dRoot, s => Console.WriteLine(s));
                    return 0;
                }
                catch (Exception ex)
                {
                    Console.Error.WriteLine(ex.ToString());
                    return 1;
                }
            }

            if (argList.Contains("--auto-launch"))
            {
                RunAutoUpdateThenLaunch();
                return 0;
            }

            RunGui();
            return 0;
        }

        private static void RunAutoUpdateThenLaunch()
        {
            InstallerState st = Helpers.LoadState();
            bool tw = string.Equals(st.selected_server, "tw", StringComparison.OrdinalIgnoreCase);
            string ver;
            string pr = Helpers.FindPayloadPackRoot(out ver, tw);
            string g = tw ? Helpers.FindTwGameRoot(st.tw_game_path) : Helpers.FindJpGameRoot(st.jp_game_path);
            string l = tw ? Helpers.FindTwLauncherRoot(st.tw_launcher_path, g) : Helpers.FindJpLauncherRoot(st.jp_launcher_path, g);

            try
            {
                if (st.auto_update_on_launch)
                {
                    RemoteRelease rr = Helpers.FetchLatestRelease(3500);
                    string cur = string.IsNullOrEmpty(ver) ? st.installed_version : ver;
                    string dlUrl = tw ? rr.tw_zip_url : rr.full_zip_url;
                    string dlName = tw ? rr.tw_zip_name : rr.full_zip_name;
                    string dlSha = tw ? rr.tw_zip_sha256 : rr.full_zip_sha256;
                    if (!string.IsNullOrEmpty(rr.version) && Helpers.CompareVersions(rr.version, cur) > 0 && !string.IsNullOrEmpty(dlUrl))
                    {
                        string zipPath = Path.Combine(Config.CacheRoot, dlName);
                        Helpers.DownloadFileWithProgress(dlUrl, zipPath, null);
                        if (string.IsNullOrEmpty(dlSha) ||
                            string.Equals(Helpers.Sha256File(zipPath), dlSha, StringComparison.OrdinalIgnoreCase))
                        {
                            string newPack = Helpers.ExtractPackageZip(zipPath, rr.version, tw);
                            string dataRoot = Helpers.ResolveGameDataDir(g, tw);
                            string applyPs = tw ? "Apply-CRCZH.ps1" : "Apply-JPCRCZH.ps1";
                            bool needAdmin = (!string.IsNullOrEmpty(g) && !string.IsNullOrEmpty(dataRoot) && !Helpers.CanWriteDir(dataRoot)) ||
                                             (!string.IsNullOrEmpty(l) && !Helpers.CanWriteDir(Path.Combine(l, "resources")));
                            if (!string.IsNullOrEmpty(g))
                                Helpers.RunPsScript(Path.Combine(newPack, "tools", applyPs),
                                    "-Action Apply -Language vi -Hint \"" + g + "\"", null, needAdmin && !Helpers.IsAdmin());
                            if (!string.IsNullOrEmpty(l))
                                Helpers.RunPsScript(Path.Combine(newPack, "tools", "Apply-Launchers.ps1"),
                                    "-Action Apply -Target " + (tw ? "tw_launcher" : "jp_launcher") + " -Language vi -Hint \"" + l + "\"", null, needAdmin && !Helpers.IsAdmin());
                            Helpers.SyncInstalledExe(newPack);
                            st.installed_version = rr.version;
                            st.last_checked_utc = DateTime.UtcNow.ToString("o");
                            Helpers.SaveState(st);
                        }
                    }
                }
            }
            catch { /* Never block launching the game when offline */ }

            if (tw && !string.IsNullOrEmpty(l) && File.Exists(Path.Combine(l, "launcher.exe")))
            {
                Process.Start(new ProcessStartInfo
                {
                    FileName = Path.Combine(l, "launcher.exe"),
                    WorkingDirectory = l,
                    UseShellExecute = true
                });
            }
            else if (tw && !string.IsNullOrEmpty(g) && File.Exists(Path.Combine(g, "AzurPromilia.exe")))
            {
                Process.Start(new ProcessStartInfo
                {
                    FileName = Path.Combine(g, "AzurPromilia.exe"),
                    WorkingDirectory = g,
                    UseShellExecute = true
                });
            }
            else if (!tw && !string.IsNullOrEmpty(l) && File.Exists(Path.Combine(l, "AZUPRO_JP_Gamelauncher.exe")))
            {
                Process.Start(new ProcessStartInfo
                {
                    FileName = Path.Combine(l, "AZUPRO_JP_Gamelauncher.exe"),
                    WorkingDirectory = l,
                    UseShellExecute = true
                });
            }
            else
            {
                RunGui();
            }
        }
    }
}
