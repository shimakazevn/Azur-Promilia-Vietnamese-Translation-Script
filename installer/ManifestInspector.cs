using System;
using System.Collections.Generic;
using System.IO;
using System.Text;
using System.Text.RegularExpressions;

namespace AzurPromiliaVIInstaller
{
    internal static class ManifestInspector
    {
        public static readonly string[] KnownPackages = new string[]
        {
            "raw_base_package",
            "raw_streaming_package",
            "default_package",
            "static_package"
        };

        public static Dictionary<string, string> ReadPackageContentBuilds(string dataRoot)
        {
            var result = new Dictionary<string, string>(StringComparer.OrdinalIgnoreCase);
            if (string.IsNullOrEmpty(dataRoot)) return result;
            string resDir = Path.Combine(dataRoot, ".res");
            if (!Directory.Exists(resDir)) return result;

            foreach (string pkg in KnownPackages)
            {
                string bestVer = ReadHighestPackageManifestVersion(resDir, pkg);
                if (!string.IsNullOrEmpty(bestVer))
                {
                    result[pkg] = bestVer;
                }
            }
            return result;
        }

        private static string ReadHighestPackageManifestVersion(string resDir, string pkg)
        {
            try
            {
                string mfDir = Path.Combine(resDir, pkg, "ManifestFiles");
                if (!Directory.Exists(mfDir)) return "";
                long best = -1;
                string bestStr = "";
                Regex rx = new Regex("^0release_" + Regex.Escape(pkg) + @"_(\d+)$");
                foreach (string f in Directory.GetFiles(mfDir, "0release_" + pkg + "_*.bytes"))
                {
                    string name = Path.GetFileNameWithoutExtension(f);
                    Match m = rx.Match(name);
                    long v;
                    if (m.Success && long.TryParse(m.Groups[1].Value, out v) && v > best)
                    {
                        best = v;
                        bestStr = m.Groups[1].Value;
                    }
                }
                return bestStr;
            }
            catch
            {
                return "";
            }
        }

        public static string GetGameResourceVersion(string dataRoot)
        {
            if (string.IsNullOrEmpty(dataRoot)) return "";
            string resDir = Path.Combine(dataRoot, ".res");
            if (!Directory.Exists(resDir)) return "";

            string rawBase = ReadHighestPackageManifestVersion(resDir, "raw_base_package");
            if (!string.IsNullOrEmpty(rawBase)) return rawBase;

            long best = -1;
            string bestStr = "";
            try
            {
                Regex rx = new Regex(@"^0release_.+_(\d+)$");
                foreach (string pkgDir in Directory.GetDirectories(resDir))
                {
                    string mfDir = Path.Combine(pkgDir, "ManifestFiles");
                    if (!Directory.Exists(mfDir)) continue;
                    foreach (string f in Directory.GetFiles(mfDir, "0release_*.bytes"))
                    {
                        string name = Path.GetFileNameWithoutExtension(f);
                        Match m = rx.Match(name);
                        long v;
                        if (m.Success && long.TryParse(m.Groups[1].Value, out v) && v > best)
                        {
                            best = v;
                            bestStr = m.Groups[1].Value;
                        }
                    }
                }
            }
            catch { }
            return bestStr;
        }

        public static List<string> DetectPartialUpdateTempFiles(string dataRoot)
        {
            var found = new List<string>();
            if (string.IsNullOrEmpty(dataRoot)) return found;
            string resDir = Path.Combine(dataRoot, ".res");
            if (!Directory.Exists(resDir)) return found;
            try
            {
                foreach (string pkgDir in Directory.GetDirectories(resDir))
                {
                    foreach (string sub in new[] { "ManifestFiles", "BundleFiles" })
                    {
                        string subDir = Path.Combine(pkgDir, sub);
                        if (!Directory.Exists(subDir)) continue;
                        foreach (string f in Directory.GetFiles(subDir))
                        {
                            string low = Path.GetFileName(f).ToLowerInvariant();
                            if (low.EndsWith(".tmp") || low.EndsWith(".downloading") || low.EndsWith(".part"))
                            {
                                found.Add(Path.GetFileName(pkgDir) + "/" + sub + "/" + Path.GetFileName(f));
                                if (found.Count >= 12) return found;
                            }
                        }
                    }
                }
            }
            catch { }
            return found;
        }

        public static string SummarizeContentBuildDiff(Dictionary<string, string> live, Dictionary<string, string> remote)
        {
            if (live == null || live.Count == 0) return "Chưa đọc được manifest package nào.";
            var sb = new StringBuilder();
            var changedPkgs = new List<string>();
            foreach (string pkg in KnownPackages)
            {
                string lv = live.ContainsKey(pkg) ? live[pkg] : "";
                string rv = (remote != null && remote.ContainsKey(pkg)) ? remote[pkg] : "";
                if (string.IsNullOrEmpty(lv) && string.IsNullOrEmpty(rv)) continue;
                if (sb.Length > 0) sb.Append(", ");
                sb.Append(pkg.Replace("_package", "")).Append(": ").Append(string.IsNullOrEmpty(lv) ? "-" : lv);
                if (!string.IsNullOrEmpty(rv) && !string.IsNullOrEmpty(lv) && lv != rv)
                {
                    sb.Append(" (gói ").Append(rv).Append(")");
                    changedPkgs.Add(pkg);
                }
            }
            if (changedPkgs.Count == 1 && changedPkgs[0] == "default_package")
            {
                sb.Append(" -> Chỉ default_package đổi (giữ nguyên Việt hóa, chỉ kiểm tra Uncensored)");
            }
            return sb.ToString();
        }
    }
}
