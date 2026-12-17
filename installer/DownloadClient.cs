using System;
using System.Collections.Generic;
using System.IO;
using System.Net;
using System.Text;

namespace AzurPromiliaVIInstaller
{
    internal static class DownloadClient
    {
        public static void InitTls()
        {
            try
            {
                ServicePointManager.SecurityProtocol =
                    SecurityProtocolType.Tls12 | (SecurityProtocolType)3072 | SecurityProtocolType.Tls11 | SecurityProtocolType.Tls;
            }
            catch { }
        }

        public static string DownloadString(string url, int timeoutMs)
        {
            InitTls();
            HttpWebRequest req = (HttpWebRequest)WebRequest.Create(url);
            req.Method = "GET";
            req.UserAgent = "AzurPromilia-VI-Setup/1.0";
            req.Timeout = timeoutMs;
            req.ReadWriteTimeout = timeoutMs;
            using (HttpWebResponse resp = (HttpWebResponse)req.GetResponse())
            using (StreamReader sr = new StreamReader(resp.GetResponseStream(), Encoding.UTF8))
            {
                return sr.ReadToEnd();
            }
        }

        public static string DownloadStringWithFallback(string[] urls, string[] labels, int timeoutMs, out string usedSource)
        {
            InitTls();
            usedSource = "";
            Exception lastErr = null;
            for (int i = 0; i < urls.Length; i++)
            {
                string u = urls[i];
                if (string.IsNullOrWhiteSpace(u)) continue;
                try
                {
                    string body = DownloadString(u, timeoutMs);
                    if (!string.IsNullOrWhiteSpace(body))
                    {
                        usedSource = (labels != null && i < labels.Length) ? labels[i] : u;
                        return body;
                    }
                }
                catch (Exception ex)
                {
                    lastErr = ex;
                }
            }
            if (lastErr != null) throw lastErr;
            throw new Exception("Không có URL khả dụng.");
        }

        public static void DownloadFileWithMirrors(
            string[] urls,
            string destPath,
            Action<long, long> onProgress,
            Action<string> onLog)
        {
            InitTls();
            List<string> valid = new List<string>();
            if (urls != null)
            {
                foreach (string u in urls)
                {
                    if (!string.IsNullOrWhiteSpace(u) && !valid.Contains(u.Trim()))
                    {
                        valid.Add(u.Trim());
                    }
                }
            }
            if (valid.Count == 0)
            {
                throw new ArgumentException("Danh sách URL tải về trống.");
            }

            Exception lastErr = null;
            for (int idx = 0; idx < valid.Count; idx++)
            {
                string url = valid[idx];
                if (idx > 0 && onLog != null)
                {
                    onLog(string.Format("Chuyển sang mirror dự phòng #{0}: {1}", idx + 1, url));
                }
                try
                {
                    DownloadFileWithProgress(url, destPath, onProgress);
                    return;
                }
                catch (Exception ex)
                {
                    lastErr = ex;
                    if (onLog != null)
                    {
                        onLog("Lỗi tải từ " + url + ": " + ex.Message);
                    }
                }
            }
            if (lastErr != null) throw lastErr;
        }

        public static void DownloadFileWithProgress(string url, string destPath, Action<long, long> onProgress)
        {
            InitTls();
            string temp = destPath + ".part";
            string dir = Path.GetDirectoryName(destPath);
            if (!string.IsNullOrEmpty(dir)) Directory.CreateDirectory(dir);
            for (int attempt = 0; attempt < 2; attempt++)
            {
                long existing = File.Exists(temp) ? new FileInfo(temp).Length : 0;
                HttpWebRequest req = (HttpWebRequest)WebRequest.Create(url);
                req.Method = "GET";
                req.UserAgent = "AzurPromilia-VI-Setup/1.0";
                req.Timeout = 30000;
                req.ReadWriteTimeout = 60000;
                if (existing > 0) req.AddRange(existing);
                try
                {
                    using (HttpWebResponse resp = (HttpWebResponse)req.GetResponse())
                    {
                        bool append = (existing > 0 && resp.StatusCode == HttpStatusCode.PartialContent);
                        long total = append && resp.ContentLength > 0 ? existing + resp.ContentLength : resp.ContentLength;
                        long received = append ? existing : 0;
                        using (Stream input = resp.GetResponseStream())
                        using (FileStream output = new FileStream(temp, append ? FileMode.Append : FileMode.Create, FileAccess.Write, FileShare.None))
                        {
                            byte[] buf = new byte[1024 * 128];
                            int read;
                            while ((read = input.Read(buf, 0, buf.Length)) > 0)
                            {
                                output.Write(buf, 0, read);
                                received += read;
                                if (onProgress != null) onProgress(received, total);
                            }
                        }
                    }
                    break;
                }
                catch (WebException wex)
                {
                    HttpWebResponse errResp = wex.Response as HttpWebResponse;
                    if (attempt == 0 && errResp != null && (int)errResp.StatusCode == 416 && File.Exists(temp))
                    {
                        try { File.Delete(temp); } catch { }
                        continue;
                    }
                    throw;
                }
            }
            if (File.Exists(destPath)) File.Delete(destPath);
            File.Move(temp, destPath);
        }
    }
}
