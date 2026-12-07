using System;
using System.Collections;
using System.Collections.Generic;
using System.IO;
using System.IO.Compression;
using System.Reflection;
using System.Security.Cryptography;
using System.Text;
using System.Web.Script.Serialization;

namespace AzurPromiliaVIInstaller
{
    internal sealed class DynamicPatchResult
    {
        public string ResourceVersion = "";
        public string PoolRel = "";
        public string TableRel = "";
        public int TotalRows = 0;
        public int TranslatedRows = 0;
        public int UntranslatedRows = 0;
        public int StaticApplied = 0;
        public int StaticSkipped = 0;
    }

    internal static class DynamicRawPatcher
    {
        private static readonly byte[] MMapMagic = new byte[] { 0x01, 0x00, 0x00, 0x00, 0x10, 0x10, 0x00, 0x00 };

        // NOTE: The MMap AES key (32 bytes) + IV (16 bytes) are NOT stored in
        // source control. They are read at runtime from a local ".env" file:
        //   MMAP_KEY=<base64 of 32-byte key>
        //   MMAP_IV=<base64 of 16-byte IV>
        // The build bundles this file with the installer; it is never committed.
        private static readonly object KeyLock = new object();
        private static byte[] _mmapKey;
        private static byte[] _mmapIv;
        private static string _keyFilePath;

        // Point the patcher at the .env file. Call once at startup.
        // If never called, the loader looks for .env next to the exe.
        public static void SetKeyFile(string path)
        {
            lock (KeyLock) { _keyFilePath = path; _mmapKey = null; _mmapIv = null; }
        }

        private static void ParseEnvLines(IEnumerable<string> lines)
        {
            string keyB64 = null;
            string ivB64 = null;
            foreach (string rawLine in lines)
            {
                if (rawLine == null) continue;
                string line = rawLine.Trim();
                if (line.StartsWith("MMAP_KEY=")) keyB64 = line.Substring("MMAP_KEY=".Length).Trim();
                else if (line.StartsWith("MMAP_IV=")) ivB64 = line.Substring("MMAP_IV=".Length).Trim();
            }
            if (string.IsNullOrEmpty(keyB64) || string.IsNullOrEmpty(ivB64))
                throw new InvalidDataException("File .env thieu MMAP_KEY hoac MMAP_IV. Dinh dang: MMAP_KEY=<base64 key 32 byte>, MMAP_IV=<base64 IV 16 byte>.");
            byte[] key = Convert.FromBase64String(keyB64);
            byte[] iv = Convert.FromBase64String(ivB64);
            if (key.Length != 32 || iv.Length != 16)
                throw new InvalidDataException("MMAP_KEY phai giai ma ra 32 byte, MMAP_IV ra 16 byte.");
            _mmapKey = key;
            _mmapIv = iv;
        }

        private static void EnsureKeyLoaded()
        {
            lock (KeyLock)
            {
                if (_mmapKey != null && _mmapIv != null) return;
                string path = _keyFilePath;
                if (string.IsNullOrEmpty(path))
                {
                    string exeDir = AppDomain.CurrentDomain.BaseDirectory;
                    path = Path.Combine(exeDir, ".env");
                }
                if (File.Exists(path))
                {
                    ParseEnvLines(File.ReadAllLines(path));
                    return;
                }
                using (Stream resStream = Assembly.GetExecutingAssembly().GetManifestResourceStream("AzurPromiliaVI.mmap.env"))
                {
                    if (resStream != null)
                    {
                        var lines = new List<string>();
                        using (var reader = new StreamReader(resStream, Encoding.UTF8))
                        {
                            string l;
                            while ((l = reader.ReadLine()) != null) lines.Add(l);
                        }
                        ParseEnvLines(lines);
                        return;
                    }
                }
                throw new FileNotFoundException("Thieu file .env chua MMAP_KEY va MMAP_IV (base64). File nay khong dua len git, build phai bundle no cung Setup.exe. Duong dan da thu: " + path);
            }
        }

        private static readonly int[] PoolCapacities = new int[]
        {
            1048573, 786433, 524287, 393209, 262139, 196597, 131071, 65521
        };

        private static readonly uint[] CrcTable = BuildCrcTable();
        private static readonly GF2Mat MatrixT = BuildMatrixT();
        private static readonly uint[] BaseCols = BuildBaseCols();
        private static readonly JavaScriptSerializer Json = new JavaScriptSerializer { MaxJsonLength = 16 * 1024 * 1024 };

        private sealed class GF2Mat
        {
            public readonly uint[] Cols;

            public GF2Mat(uint[] cols)
            {
                Cols = cols;
            }

            public static GF2Mat Identity()
            {
                uint[] c = new uint[32];
                for (int i = 0; i < 32; i++) c[i] = 1u << i;
                return new GF2Mat(c);
            }

            public uint Apply(uint v)
            {
                uint r = 0;
                for (int i = 0; v != 0; i++, v >>= 1)
                {
                    if ((v & 1u) != 0) r ^= Cols[i];
                }
                return r;
            }

            public GF2Mat Mul(GF2Mat other)
            {
                uint[] c = new uint[32];
                for (int i = 0; i < 32; i++) c[i] = Apply(other.Cols[i]);
                return new GF2Mat(c);
            }

            public GF2Mat Power(long n)
            {
                GF2Mat r = Identity();
                GF2Mat b = this;
                while (n > 0)
                {
                    if ((n & 1L) != 0) r = r.Mul(b);
                    n >>= 1;
                    if (n > 0) b = b.Mul(b);
                }
                return r;
            }
        }

        private static uint[] BuildCrcTable()
        {
            uint[] table = new uint[256];
            for (uint i = 0; i < 256; i++)
            {
                uint c = i;
                for (int j = 0; j < 8; j++)
                {
                    c = ((c & 1u) != 0) ? ((c >> 1) ^ 0xEDB88320u) : (c >> 1);
                }
                table[i] = c;
            }
            return table;
        }

        private static GF2Mat BuildMatrixT()
        {
            uint[] cols = new uint[32];
            for (int i = 0; i < 32; i++)
            {
                uint s = 1u << i;
                cols[i] = (s >> 8) ^ CrcTable[s & 0xFFu];
            }
            return new GF2Mat(cols);
        }

        private static uint[] BuildBaseCols()
        {
            uint[] cols = new uint[32];
            GF2Mat t1 = MatrixT;
            GF2Mat t2 = t1.Mul(t1);
            GF2Mat t3 = t2.Mul(t1);
            GF2Mat[] tp = new GF2Mat[] { GF2Mat.Identity(), t1, t2, t3 };
            for (int i = 0; i < 32; i++)
            {
                int byteIdx = i / 8;
                int bitIdx = i % 8;
                cols[i] = tp[3 - byteIdx].Apply(CrcTable[1u << bitIdx]);
            }
            return cols;
        }

        public static uint ComputeCrc32(byte[] data)
        {
            return ComputeCrc32(data, 0, data.Length);
        }

        public static uint ComputeCrc32(byte[] data, int offset, int length)
        {
            uint state = 0xFFFFFFFFu;
            int end = offset + length;
            for (int i = offset; i < end; i++)
            {
                state = (state >> 8) ^ CrcTable[(state ^ data[i]) & 0xFFu];
            }
            return state ^ 0xFFFFFFFFu;
        }

        private static uint ComputeCrc32Raw(byte[] data, int offset, int length)
        {
            uint state = 0u;
            int end = offset + length;
            for (int i = offset; i < end; i++)
            {
                state = (state >> 8) ^ CrcTable[(state ^ data[i]) & 0xFFu];
            }
            return state;
        }

        private static uint Crc32Delta(byte[] diff, int tailLen)
        {
            uint raw = ComputeCrc32Raw(diff, 0, diff.Length);
            if (tailLen <= 0) return raw;
            return MatrixT.Power(tailLen).Apply(raw);
        }

        private static uint? SolveLinear32(uint[] cols, uint rhs)
        {
            ulong[] rows = new ulong[32];
            for (int r = 0; r < 32; r++)
            {
                ulong mask = 0;
                for (int c = 0; c < 32; c++)
                {
                    if (((cols[c] >> r) & 1u) != 0) mask |= (1UL << c);
                }
                if (((rhs >> r) & 1u) != 0) mask |= (1UL << 32);
                rows[r] = mask;
            }

            int[] where = new int[32];
            for (int i = 0; i < 32; i++) where[i] = -1;

            int row = 0;
            for (int col = 0; col < 32; col++)
            {
                ulong bit = 1UL << col;
                int piv = -1;
                for (int r = row; r < 32; r++)
                {
                    if ((rows[r] & bit) != 0)
                    {
                        piv = r;
                        break;
                    }
                }
                if (piv < 0) continue;
                ulong tmp = rows[row];
                rows[row] = rows[piv];
                rows[piv] = tmp;
                ulong pivRow = rows[row];
                for (int r = 0; r < 32; r++)
                {
                    if (r != row && (rows[r] & bit) != 0) rows[r] ^= pivRow;
                }
                where[col] = row;
                row++;
            }

            uint x = 0;
            uint check = 0;
            for (int col = 0; col < 32; col++)
            {
                int w = where[col];
                if (w >= 0 && ((rows[w] >> 32) & 1UL) != 0)
                {
                    x |= (1u << col);
                    check ^= cols[col];
                }
            }
            if (check != rhs) return null;
            return x;
        }

        private static bool PatchCrc(byte[] data, uint targetCrc, int pos)
        {
            int n = data.Length;
            if (pos < 0 || pos > n - 4) return false;
            int tailLen = n - pos - 4;
            GF2Mat tTail = MatrixT.Power(tailLen);
            uint[] cols = new uint[32];
            for (int i = 0; i < 32; i++) cols[i] = tTail.Apply(BaseCols[i]);

            data[pos] = 0;
            data[pos + 1] = 0;
            data[pos + 2] = 0;
            data[pos + 3] = 0;
            uint z = ComputeCrc32(data);
            uint rhs = targetCrc ^ z;
            uint? x = SolveLinear32(cols, rhs);
            if (!x.HasValue) return false;

            WriteUInt32LE(data, pos, x.Value);
            return ComputeCrc32(data) == targetCrc;
        }

        private static bool[] SolveSwapColumns(uint[] cols, uint rhs)
        {
            int nCols = cols.Length;
            if (nCols > 128) throw new ArgumentException("Too many swap columns: " + nCols);
            ulong[] lo = new ulong[32];
            ulong[] hi = new ulong[32];
            bool[] rhsBits = new bool[32];
            for (int r = 0; r < 32; r++)
            {
                ulong mLo = 0, mHi = 0;
                for (int c = 0; c < nCols; c++)
                {
                    if (((cols[c] >> r) & 1u) != 0)
                    {
                        if (c < 64) mLo |= (1UL << c);
                        else mHi |= (1UL << (c - 64));
                    }
                }
                lo[r] = mLo;
                hi[r] = mHi;
                rhsBits[r] = ((rhs >> r) & 1u) != 0;
            }

            int[] where = new int[nCols];
            for (int i = 0; i < nCols; i++) where[i] = -1;

            int row = 0;
            for (int col = 0; col < nCols && row < 32; col++)
            {
                int piv = -1;
                if (col < 64)
                {
                    ulong bit = 1UL << col;
                    for (int r = row; r < 32; r++)
                    {
                        if ((lo[r] & bit) != 0) { piv = r; break; }
                    }
                }
                else
                {
                    ulong bit = 1UL << (col - 64);
                    for (int r = row; r < 32; r++)
                    {
                        if ((hi[r] & bit) != 0) { piv = r; break; }
                    }
                }
                if (piv < 0) continue;

                ulong tLo = lo[row]; lo[row] = lo[piv]; lo[piv] = tLo;
                ulong tHi = hi[row]; hi[row] = hi[piv]; hi[piv] = tHi;
                bool tRhs = rhsBits[row]; rhsBits[row] = rhsBits[piv]; rhsBits[piv] = tRhs;

                ulong pLo = lo[row], pHi = hi[row];
                bool pRhs = rhsBits[row];
                for (int r = 0; r < 32; r++)
                {
                    if (r == row) continue;
                    bool has = (col < 64) ? ((lo[r] & (1UL << col)) != 0) : ((hi[r] & (1UL << (col - 64))) != 0);
                    if (has)
                    {
                        lo[r] ^= pLo;
                        hi[r] ^= pHi;
                        if (pRhs) rhsBits[r] = !rhsBits[r];
                    }
                }
                where[col] = row;
                row++;
            }

            bool[] selected = new bool[nCols];
            uint check = 0;
            for (int col = 0; col < nCols; col++)
            {
                int w = where[col];
                if (w >= 0 && rhsBits[w])
                {
                    selected[col] = true;
                    check ^= cols[col];
                }
            }
            if (check != rhs) return null;
            return selected;
        }

        private static bool HasMMapMagic(byte[] header)
        {
            if (header == null || header.Length < 4120) return false;
            for (int i = 0; i < MMapMagic.Length; i++)
            {
                if (header[i] != MMapMagic[i]) return false;
            }
            return true;
        }

        private static byte[] GetKeystream(byte[] raw)
        {
            if (!HasMMapMagic(raw)) throw new InvalidDataException("Invalid MMap header magic.");
            using (Aes aes = Aes.Create())
            {
                aes.KeySize = 256;
                aes.Mode = CipherMode.CBC;
                aes.Padding = PaddingMode.PKCS7;
                EnsureKeyLoaded();
                aes.Key = _mmapKey;
                aes.IV = _mmapIv;
                using (ICryptoTransform dec = aes.CreateDecryptor())
                {
                    byte[] ks = dec.TransformFinalBlock(raw, 8, 4112);
                    if (ks.Length != 4096)
                        throw new InvalidDataException("Unexpected MMap keystream length: " + ks.Length);
                    return ks;
                }
            }
        }

        private static void XorMMapRange(byte[] buf, int bufOffset, int dataLen, byte[] ks, int filePosStart)
        {
            int pos = filePosStart;
            int off = bufOffset;
            int rem = dataLen;
            while (rem > 0)
            {
                int page = pos >> 12;
                int inPage = pos & 0xFFF;
                int take = 0x1000 - inPage;
                if (take > rem) take = rem;
                int kstart = (ks[page & 0xFF] + inPage) & 0xFFF;
                for (int k = 0; k < take; k++)
                {
                    buf[off + k] ^= ks[(kstart + k) & 0xFFF];
                }
                pos += take;
                off += take;
                rem -= take;
            }
        }

        private static uint ReadUInt32LE(byte[] b, int o)
        {
            return (uint)b[o]
                | ((uint)b[o + 1] << 8)
                | ((uint)b[o + 2] << 16)
                | ((uint)b[o + 3] << 24);
        }

        private static int ReadInt32LE(byte[] b, int o)
        {
            return unchecked((int)ReadUInt32LE(b, o));
        }

        private static uint ReadUInt32BE(byte[] b, int o)
        {
            return ((uint)b[o] << 24)
                | ((uint)b[o + 1] << 16)
                | ((uint)b[o + 2] << 8)
                | (uint)b[o + 3];
        }

        private static long ReadInt64LE(byte[] b, int o)
        {
            uint lo = ReadUInt32LE(b, o);
            uint hi = ReadUInt32LE(b, o + 4);
            return unchecked((long)(((ulong)hi << 32) | lo));
        }

        private static void WriteUInt32LE(byte[] b, int o, uint v)
        {
            b[o] = (byte)(v & 0xFFu);
            b[o + 1] = (byte)((v >> 8) & 0xFFu);
            b[o + 2] = (byte)((v >> 16) & 0xFFu);
            b[o + 3] = (byte)((v >> 24) & 0xFFu);
        }

        private static void WriteInt32LE(byte[] b, int o, int v)
        {
            WriteUInt32LE(b, o, unchecked((uint)v));
        }

        private static void WriteUInt64LE(byte[] b, int o, ulong v)
        {
            WriteUInt32LE(b, o, unchecked((uint)(v & 0xFFFFFFFFUL)));
            WriteUInt32LE(b, o + 4, unchecked((uint)(v >> 32)));
        }

        private static bool IsPoolFileCandidate(string path)
        {
            try
            {
                FileInfo fi = new FileInfo(path);
                if (!fi.Exists || fi.Length < 10000000L || fi.Length > int.MaxValue) return false;
                byte[] head = new byte[4120 + 64];
                using (FileStream fs = File.OpenRead(path))
                {
                    int got = 0;
                    while (got < head.Length)
                    {
                        int r = fs.Read(head, got, head.Length - got);
                        if (r <= 0) break;
                        got += r;
                    }
                    if (got < head.Length) return false;
                    if (!HasMMapMagic(head)) return false;
                    byte[] ks = GetKeystream(head);
                    XorMMapRange(head, 4120, 64, ks, 4120);
                    uint ht = ReadUInt32LE(head, 4120);
                    uint b0 = ReadUInt32LE(head, 4124);
                    uint os0 = ReadUInt32LE(head, 4128);
                    uint cnt0 = ReadUInt32LE(head, 4140);
                    if (b0 != 4120u || os0 != 4144u) return false;
                    long stringTblFilePos = 4120L + ht;
                    if (stringTblFilePos < 4144L || stringTblFilePos + 20L > fi.Length) return false;

                    byte[] stHdr = new byte[20];
                    fs.Seek(stringTblFilePos, SeekOrigin.Begin);
                    int sgot = 0;
                    while (sgot < 20)
                    {
                        int r = fs.Read(stHdr, sgot, 20 - sgot);
                        if (r <= 0) break;
                        sgot += r;
                    }
                    if (sgot < 20) return false;
                    XorMMapRange(stHdr, 0, 20, ks, (int)stringTblFilePos);
                    uint stTotal = ReadUInt32LE(stHdr, 0);
                    uint stCnt = ReadUInt32LE(stHdr, 16);
                    return cnt0 == stCnt && ((long)ht + stTotal == fi.Length - 4120L);
                }
            }
            catch
            {
                return false;
            }
        }

        private sealed class TableIndexInfo
        {
            public readonly Dictionary<string, uint> BaseTables = new Dictionary<string, uint>(StringComparer.Ordinal);
            public readonly Dictionary<string, Dictionary<string, uint>> LangTables = new Dictionary<string, Dictionary<string, uint>>(StringComparer.Ordinal);
        }

        private static TableIndexInfo ReadTableIndex(byte[] buf, int baseOffset, int plainLen)
        {
            TableIndexInfo info = new TableIndexInfo();
            int pos = baseOffset;
            if (pos + 4 > baseOffset + plainLen) return null;
            uint baseCnt = ReadUInt32LE(buf, pos);
            pos += 4;
            if (baseCnt > 20000u) return null;
            for (uint i = 0; i < baseCnt; i++)
            {
                if (pos + 4 > baseOffset + plainLen) return null;
                uint sz = ReadUInt32LE(buf, pos);
                pos += 4;
                if (sz > 512u || pos + (int)sz + 4 > baseOffset + plainLen) return null;
                string name = Encoding.UTF8.GetString(buf, pos, (int)sz);
                pos += (int)sz;
                uint off = ReadUInt32LE(buf, pos);
                pos += 4;
                info.BaseTables[name] = off;
            }
            if (pos + 4 > baseOffset + plainLen) return null;
            uint langCnt = ReadUInt32LE(buf, pos);
            pos += 4;
            if (langCnt > 64u) return null;
            for (uint li = 0; li < langCnt; li++)
            {
                if (pos + 4 > baseOffset + plainLen) return null;
                uint lsz = ReadUInt32LE(buf, pos);
                pos += 4;
                if (lsz > 64u || pos + (int)lsz + 4 > baseOffset + plainLen) return null;
                string lname = Encoding.UTF8.GetString(buf, pos, (int)lsz);
                pos += (int)lsz;
                uint tcnt = ReadUInt32LE(buf, pos);
                pos += 4;
                if (tcnt > 20000u) return null;
                var tabs = new Dictionary<string, uint>(StringComparer.Ordinal);
                for (uint ti = 0; ti < tcnt; ti++)
                {
                    if (pos + 4 > baseOffset + plainLen) return null;
                    uint tsz = ReadUInt32LE(buf, pos);
                    pos += 4;
                    if (tsz > 512u || pos + (int)tsz + 4 > baseOffset + plainLen) return null;
                    string tname = Encoding.UTF8.GetString(buf, pos, (int)tsz);
                    pos += (int)tsz;
                    uint toff = ReadUInt32LE(buf, pos);
                    pos += 4;
                    tabs[tname] = toff;
                }
                info.LangTables[lname] = tabs;
            }
            return info;
        }

        private static bool IsTableFileCandidate(string path, string langKey)
        {
            try
            {
                FileInfo fi = new FileInfo(path);
                if (!fi.Exists || fi.Length < 5000000L || fi.Length > int.MaxValue) return false;
                int probeLen = (int)Math.Min(fi.Length, 4120L + 524288L);
                byte[] head = new byte[probeLen];
                using (FileStream fs = File.OpenRead(path))
                {
                    int got = 0;
                    while (got < probeLen)
                    {
                        int r = fs.Read(head, got, probeLen - got);
                        if (r <= 0) break;
                        got += r;
                    }
                    if (got < 4120 + 64 || !HasMMapMagic(head)) return false;
                    byte[] ks = GetKeystream(head);
                    XorMMapRange(head, 4120, got - 4120, ks, 4120);
                    TableIndexInfo idx = ReadTableIndex(head, 4120, got - 4120);
                    return idx != null && idx.LangTables.ContainsKey(langKey);
                }
            }
            catch
            {
                return false;
            }
        }

        private const uint YooMagic = 0x00594F4FU;
        private const string Base38Alphabet = " 0123456789abcdefghijklmnopqrstuvwxyz.";

        private static string DecodeBase38(ulong value)
        {
            if (value == 0UL) return "";
            var chars = new char[16];
            int idx = chars.Length;
            ulong n = value;
            while (n != 0UL)
            {
                ulong rem = n % 38UL;
                n = n / 38UL;
                chars[--idx] = Base38Alphabet[(int)rem];
            }
            return new string(chars, idx, chars.Length - idx);
        }

        private static ushort ReadYooUInt16LE(byte[] b, int p)
        {
            return (ushort)(b[p] | (b[p + 1] << 8));
        }

        private static int ReadYooInt32LE(byte[] b, int p)
        {
            return b[p] | (b[p + 1] << 8) | (b[p + 2] << 16) | (b[p + 3] << 24);
        }

        private static uint ReadYooUInt32LE(byte[] b, int p)
        {
            return (uint)ReadYooInt32LE(b, p);
        }

        private static long ReadYooInt64LE(byte[] b, int p)
        {
            uint lo = ReadYooUInt32LE(b, p);
            uint hi = ReadYooUInt32LE(b, p + 4);
            return unchecked((long)(((ulong)hi << 32) | lo));
        }

        private static ulong ReadYooUInt64LE(byte[] b, int p)
        {
            return unchecked((ulong)ReadYooInt64LE(b, p));
        }

        private static int SkipYooString(byte[] raw, int pos)
        {
            if (pos < 0 || pos + 2 > raw.Length) return -1;
            int len = ReadYooUInt16LE(raw, pos);
            int next = pos + 2 + len;
            return (next <= raw.Length) ? next : -1;
        }

        private static byte[] ReadManifestBytesAutoInflate(string manifestPath)
        {
            byte[] raw = File.ReadAllBytes(manifestPath);
            if (raw.Length >= 2 && raw[0] == 0x1F && raw[1] == 0x8B)
            {
                using (var ms = new MemoryStream(raw))
                using (var gz = new GZipStream(ms, CompressionMode.Decompress))
                using (var outMs = new MemoryStream(Math.Max(4096, raw.Length * 2)))
                {
                    gz.CopyTo(outMs);
                    return outMs.ToArray();
                }
            }
            return raw;
        }

        internal static string ResolveManifestFile(string dataRoot, string pkgName, string liveVer)
        {
            try
            {
                string pkgDir = Path.Combine(dataRoot, ".res", pkgName);
                string mfDir = Path.Combine(pkgDir, "ManifestFiles");
                if (!string.IsNullOrEmpty(liveVer) && !string.Equals(liveVer, "unknown", StringComparison.OrdinalIgnoreCase))
                {
                    string exactMf = Path.Combine(mfDir, "0release_" + pkgName + "_" + liveVer + ".bytes");
                    if (File.Exists(exactMf)) return exactMf;
                    string exactPkg = Path.Combine(pkgDir, "0release_" + pkgName + "_" + liveVer + ".bytes");
                    if (File.Exists(exactPkg)) return exactPkg;
                }

                var candInfos = new List<FileInfo>();
                if (Directory.Exists(mfDir))
                {
                    foreach (string f in Directory.GetFiles(mfDir, "0release_" + pkgName + "_*.bytes"))
                        candInfos.Add(new FileInfo(f));
                }
                if (Directory.Exists(pkgDir))
                {
                    foreach (string f in Directory.GetFiles(pkgDir, "0release_" + pkgName + "_*.bytes"))
                        candInfos.Add(new FileInfo(f));
                }
                if (candInfos.Count > 0)
                {
                    candInfos.Sort((a, b) => DateTime.Compare(b.LastWriteTimeUtc, a.LastWriteTimeUtc));
                    return candInfos[0].FullName;
                }
            }
            catch { }
            return "";
        }

        internal static List<string> ParseYooManifestActivePacks(string manifestPath, long minPackSize, int preferredBundleIndex)
        {
            var result = new List<string>();
            if (string.IsNullOrEmpty(manifestPath) || !File.Exists(manifestPath)) return result;
            try
            {
                byte[] raw = ReadManifestBytesAutoInflate(manifestPath);
                if (raw.Length < 24 || ReadYooUInt32LE(raw, 0) != YooMagic) return result;

                int pos = SkipYooString(raw, 4); // format
                if (pos < 0 || pos + 11 > raw.Length) return result;
                pos += 3; // 3 flags bytes
                pos += 8; // name_style + bundle_type
                for (int i = 0; i < 4; i++) // pipeline, package, version, note
                {
                    pos = SkipYooString(raw, pos);
                    if (pos < 0) return result;
                }

                if (pos + 4 > raw.Length) return result;
                int assetCount = ReadYooInt32LE(raw, pos);
                pos += 4;
                if (assetCount < 0 || (long)assetCount * 24L > raw.Length - pos) return result;
                pos += assetCount * 24;

                if (pos + 4 > raw.Length) return result;
                int adpCount = ReadYooInt32LE(raw, pos);
                pos += 4;
                if (adpCount < 0 || (long)adpCount * 4L > raw.Length - pos) return result;
                pos += adpCount * 4;

                if (pos + 4 > raw.Length) return result;
                int bundleCount = ReadYooInt32LE(raw, pos);
                pos += 4;
                if (bundleCount < 0 || (long)bundleCount * 56L > raw.Length - pos) return result;
                int bundlesStart = pos;
                pos += bundleCount * 56;

                if (pos + 4 > raw.Length) return result;
                int brpCount = ReadYooInt32LE(raw, pos);
                pos += 4;
                if (brpCount < 0 || (long)brpCount * 4L > raw.Length - pos) return result;
                pos += brpCount * 4;

                if (pos + 4 > raw.Length) return result;
                int hashCount = ReadYooInt32LE(raw, pos);
                pos += 4;
                if (hashCount < 0 || (long)hashCount * 16L > raw.Length - pos) return result;
                pos += hashCount * 16;

                if (pos + 4 > raw.Length) return result;
                int packCount = ReadYooInt32LE(raw, pos);
                pos += 4;
                if (packCount < 0 || (long)packCount * 48L > raw.Length - pos) return result;
                int packsStart = pos;

                var seen = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
                if (preferredBundleIndex >= 0 && preferredBundleIndex < bundleCount)
                {
                    int prefPackId = ReadYooInt32LE(raw, bundlesStart + preferredBundleIndex * 56 + 32);
                    if (prefPackId >= 0 && prefPackId < packCount)
                    {
                        int pkOff = packsStart + prefPackId * 48;
                        long pkSize = ReadYooInt64LE(raw, pkOff + 32);
                        if (pkSize >= minPackSize)
                        {
                            string pName = (DecodeBase38(ReadYooUInt64LE(raw, pkOff)) + DecodeBase38(ReadYooUInt64LE(raw, pkOff + 8))).Trim();
                            if (!string.IsNullOrEmpty(pName))
                            {
                                if (!pName.EndsWith(".r", StringComparison.OrdinalIgnoreCase)) pName += ".r";
                                if (seen.Add(pName)) result.Add(pName);
                            }
                        }
                    }
                }

                var candidates = new List<KeyValuePair<int, long>>();
                for (int i = 0; i < packCount; i++)
                {
                    long pkSize = ReadYooInt64LE(raw, packsStart + i * 48 + 32);
                    if (pkSize >= minPackSize)
                        candidates.Add(new KeyValuePair<int, long>(i, pkSize));
                }
                candidates.Sort((a, b) => b.Value.CompareTo(a.Value));
                foreach (var c in candidates)
                {
                    int pkOff = packsStart + c.Key * 48;
                    string pName = (DecodeBase38(ReadYooUInt64LE(raw, pkOff)) + DecodeBase38(ReadYooUInt64LE(raw, pkOff + 8))).Trim();
                    if (!string.IsNullOrEmpty(pName))
                    {
                        if (!pName.EndsWith(".r", StringComparison.OrdinalIgnoreCase)) pName += ".r";
                        if (seen.Add(pName)) result.Add(pName);
                    }
                }
            }
            catch { }
            return result;
        }

        private static string FindMatchingPack(
            string dataRoot, string pkgName, string liveVer, long minBytes, int preferredBundleIndex, Predicate<string> predicate)
        {
            if (string.IsNullOrEmpty(dataRoot)) return "";
            string dir = Path.Combine(dataRoot, ".res", pkgName, "BundleFiles");
            if (!Directory.Exists(dir)) return "";

            var tried = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
            string mfPath = ResolveManifestFile(dataRoot, pkgName, liveVer);
            if (!string.IsNullOrEmpty(mfPath))
            {
                List<string> activeNames = ParseYooManifestActivePacks(mfPath, minBytes, preferredBundleIndex);
                foreach (string name in activeNames)
                {
                    string f = Path.Combine(dir, name);
                    if (File.Exists(f) && tried.Add(f))
                    {
                        if (new FileInfo(f).Length >= minBytes && predicate(f)) return f;
                    }
                }
            }

            string[] files = Directory.GetFiles(dir, "*.r");
            var infos = new List<FileInfo>(files.Length);
            foreach (string f in files)
            {
                if (!tried.Contains(f))
                    infos.Add(new FileInfo(f));
            }
            infos.Sort((a, b) => DateTime.Compare(b.LastWriteTimeUtc, a.LastWriteTimeUtc));
            foreach (FileInfo fi in infos)
            {
                if (fi.Length >= minBytes && predicate(fi.FullName)) return fi.FullName;
            }
            return "";
        }

        public static string FindPoolPack(string dataRoot)
        {
            return FindPoolPack(dataRoot, "");
        }

        public static string FindPoolPack(string dataRoot, string liveVer)
        {
            return FindMatchingPack(dataRoot, "raw_base_package", liveVer, 10000000L, 12, IsPoolFileCandidate);
        }

        public static string FindTablePack(string dataRoot, string langKey)
        {
            return FindTablePack(dataRoot, langKey, "");
        }

        public static string FindTablePack(string dataRoot, string langKey, string liveVer)
        {
            return FindMatchingPack(dataRoot, "raw_streaming_package", liveVer, 5000000L, 0, f => IsTableFileCandidate(f, langKey));
        }

        public static Dictionary<string, string> LoadVid1Dict(string gzPath)
        {
            if (string.IsNullOrEmpty(gzPath) || !File.Exists(gzPath))
                throw new FileNotFoundException("Missing VI dictionary: " + gzPath);
            using (FileStream fs = File.OpenRead(gzPath))
            using (GZipStream gz = new GZipStream(fs, CompressionMode.Decompress))
            using (BinaryReader br = new BinaryReader(gz, Encoding.UTF8))
            {
                byte[] magic = br.ReadBytes(4);
                if (magic.Length != 4 || magic[0] != (byte)'V' || magic[1] != (byte)'I' || magic[2] != (byte)'D' || magic[3] != (byte)'1')
                    throw new InvalidDataException("Invalid VID1 dictionary magic.");
                uint count = br.ReadUInt32();
                var dict = new Dictionary<string, string>((int)Math.Min(count, 200000u), StringComparer.Ordinal);
                for (uint i = 0; i < count; i++)
                {
                    int slen = br.ReadInt32();
                    byte[] sb = br.ReadBytes(slen);
                    if (sb.Length != slen) throw new EndOfStreamException("Truncated VID1 source string.");
                    int vlen = br.ReadInt32();
                    byte[] vb = br.ReadBytes(vlen);
                    if (vb.Length != vlen) throw new EndOfStreamException("Truncated VID1 target string.");
                    string src = Encoding.UTF8.GetString(sb);
                    string vi = Encoding.UTF8.GetString(vb);
                    if (!string.IsNullOrEmpty(src) && !string.IsNullOrEmpty(vi) && src != vi)
                    {
                        dict[src] = vi;
                    }
                }
                return dict;
            }
        }

        private static Dictionary<int, string> ExtractLiveKids(byte[] poolPlainWithHeader, byte[] tablePlainWithHeader, string langKey, out double viRatio)
        {
            uint ht = ReadUInt32LE(poolPlainWithHeader, 4120);
            uint stOffs = ReadUInt32LE(poolPlainWithHeader, 4120 + (int)ht + 8);
            uint stCnt = ReadUInt32LE(poolPlainWithHeader, 4120 + (int)ht + 16);
            int[] offs = new int[stCnt];
            for (int i = 0; i < stCnt; i++)
            {
                offs[i] = ReadInt32LE(poolPlainWithHeader, (int)stOffs + i * 4);
            }

            TableIndexInfo si = ReadTableIndex(tablePlainWithHeader, 4120, tablePlainWithHeader.Length - 4120);
            if (si == null || !si.LangTables.ContainsKey(langKey))
                throw new InvalidDataException("Language '" + langKey + "' not found in table pack.");

            var kids = new Dictionary<int, string>();
            foreach (KeyValuePair<string, uint> kv in si.LangTables[langKey])
            {
                int p = (int)kv.Value;
                uint n = ReadUInt32LE(tablePlainWithHeader, p);
                int tStart = p + 4;
                uint[] lens = new uint[4];
                for (int i = 0; i < 4; i++) lens[i] = ReadUInt32BE(tablePlainWithHeader, tStart + 16 + i * 4);
                long lenSum = 0;
                for (int i = 0; i < 4; i++) lenSum += lens[i];
                int s = tStart + 36 + (int)lenSum;
                uint idxSz = ReadUInt32LE(tablePlainWithHeader, s + 4);
                int dPos = s + 8 + (int)idxSz;
                int dEnd = tStart + (int)n;
                for (int pos = dPos; pos < dEnd; pos += 12)
                {
                    int kid = ReadInt32LE(tablePlainWithHeader, pos + 8);
                    if (kid >= 0 && kid < stCnt && !kids.ContainsKey(kid))
                    {
                        int strOff = offs[kid];
                        if (strOff >= 4120 && strOff + 4 <= poolPlainWithHeader.Length)
                        {
                            int slen = ReadInt32LE(poolPlainWithHeader, strOff);
                            if (slen > 0 && slen < 100000 && strOff + 4 + slen <= poolPlainWithHeader.Length)
                            {
                                kids[kid] = Encoding.UTF8.GetString(poolPlainWithHeader, strOff + 4, slen);
                            }
                        }
                    }
                }
            }

            int checkedCount = 0;
            int viHits = 0;
            foreach (string s in kids.Values)
            {
                if (string.IsNullOrEmpty(s)) continue;
                if (ContainsVietnameseDiacritic(s)) viHits++;
                checkedCount++;
                if (checkedCount >= 400) break;
            }
            viRatio = checkedCount > 0 ? ((double)viHits / checkedCount) : 0.0;
            return kids;
        }

        private static bool ContainsVietnameseDiacritic(string s)
        {
            for (int i = 0; i < s.Length; i++)
            {
                char ch = s[i];
                if (ch >= '\u1E00' && ch <= '\u1EFF') return true;
                if (ch == '\u0110' || ch == '\u0111' || ch == '\u0102' || ch == '\u0103' || ch == '\u01A0' || ch == '\u01A1' || ch == '\u01AF' || ch == '\u01B0')
                    return true;
            }
            return false;
        }

        private static void BuildPoolBytes(
            byte[] poolRawOriginal,
            Dictionary<string, string> transMap,
            Dictionary<int, string> liveKids,
            bool tw,
            out byte[] outPoolRaw,
            out Dictionary<int, int> kidMap,
            out int translatedRows)
        {
            byte[] ks = GetKeystream(poolRawOriginal);
            int fileLen = poolRawOriginal.Length;
            byte[] buf = new byte[fileLen];
            Buffer.BlockCopy(poolRawOriginal, 0, buf, 0, fileLen);
            XorMMapRange(buf, 4120, fileLen - 4120, ks, 4120);

            uint ht = ReadUInt32LE(buf, 4120);
            uint b0 = ReadUInt32LE(buf, 4124);
            uint os0 = ReadUInt32LE(buf, 4128);
            uint cap0 = ReadUInt32LE(buf, 4136);
            uint cnt0 = ReadUInt32LE(buf, 4140);

            int stHeaderOff = 4120 + (int)ht;
            uint stTotal = ReadUInt32LE(buf, stHeaderOff);
            uint stOffs = ReadUInt32LE(buf, stHeaderOff + 8);
            uint stStart = ReadUInt32LE(buf, stHeaderOff + 12);
            uint stCnt = ReadUInt32LE(buf, stHeaderOff + 16);
            if (b0 != 4120u || os0 != 4144u || cnt0 != stCnt || (long)ht + stTotal != fileLen - 4120L)
                throw new InvalidDataException("Unexpected VStringPool structure.");

            var hashItems = new List<KeyValuePair<ulong, int>>();
            for (int bi = 0; bi < (int)cap0; bi++)
            {
                uint bo = ReadUInt32LE(buf, (int)os0 + bi * 4);
                if (bo == 0u) continue;
                int p = (int)bo;
                uint cnt = ReadUInt32LE(buf, p);
                for (uint j = 0; j < cnt; j++)
                {
                    int entryOff = p + 4 + 12 * (int)j;
                    ulong h = unchecked((ulong)ReadInt64LE(buf, entryOff));
                    int k = ReadInt32LE(buf, entryOff + 8);
                    hashItems.Add(new KeyValuePair<ulong, int>(h, k));
                }
            }

            uint[] oldStringOffsets = new uint[stCnt];
            for (int i = 0; i < (int)stCnt; i++)
            {
                oldStringOffsets[i] = ReadUInt32LE(buf, (int)stOffs + i * 4);
            }
            int oldPayloadOff = (int)stStart;
            int oldPayloadLen = fileLen - oldPayloadOff;

            var sortedKids = new List<int>(liveKids.Keys);
            sortedKids.Sort();

            var viToNewId = new Dictionary<string, int>(StringComparer.Ordinal);
            kidMap = new Dictionary<int, int>();
            var newOffsetsRel = new List<int>();
            int curEnd = oldPayloadLen;
            int fixupPos = 0;
            translatedRows = 0;

            using (var newPayloadMs = new MemoryStream())
            {
                foreach (int oldKid in sortedKids)
                {
                    string src = liveKids[oldKid];
                    string vi;
                    if (!transMap.TryGetValue(src, out vi) || string.IsNullOrEmpty(vi) || vi == src)
                        continue;
                    if (tw && src.IndexOf('|') >= 0 && vi.IndexOf('|') < 0)
                        vi = vi + "|" + vi;

                    int newId;
                    if (!viToNewId.TryGetValue(vi, out newId))
                    {
                        newId = (int)stCnt + viToNewId.Count;
                        viToNewId[vi] = newId;
                        byte[] vb = Encoding.UTF8.GetBytes(vi);
                        newOffsetsRel.Add(curEnd);
                        byte[] lenHdr = new byte[4];
                        WriteInt32LE(lenHdr, 0, vb.Length);
                        newPayloadMs.Write(lenHdr, 0, 4);
                        newPayloadMs.Write(vb, 0, vb.Length);
                        curEnd += 4 + vb.Length;
                    }
                    kidMap[oldKid] = newId;
                    translatedRows++;
                }

                byte[] newPayloadBytes = newPayloadMs.ToArray();
                int newCnt = (int)stCnt + viToNewId.Count;
                long fullPayloadLen = (long)oldPayloadLen + newPayloadBytes.Length;
                long stringTotal = 20L + 4L * newCnt + fullPayloadLen;
                long desired = fileLen - 4120L;
                long hashTotal = desired - stringTotal;

                int chosenCap = -1;
                long chosenUsed = -1;
                foreach (int cap in PoolCapacities)
                {
                    var seenBuckets = new HashSet<int>();
                    for (int i = 0; i < hashItems.Count; i++)
                    {
                        seenBuckets.Add((int)(hashItems[i].Key % (uint)cap));
                    }
                    long used = 24L + 4L * cap + 4L * seenBuckets.Count + 12L * hashItems.Count;
                    if (hashTotal - used >= 4L)
                    {
                        chosenCap = cap;
                        chosenUsed = used;
                        break;
                    }
                }
                if (chosenCap < 0)
                    throw new InvalidOperationException("Không đủ không gian hash VStringPool để chèn chuỗi tiếng Việt (hash_total=" + hashTotal + ").");

                var buckets = new SortedDictionary<int, List<KeyValuePair<ulong, int>>>();
                for (int i = 0; i < hashItems.Count; i++)
                {
                    int bIdx = (int)(hashItems[i].Key % (uint)chosenCap);
                    List<KeyValuePair<ulong, int>> lst;
                    if (!buckets.TryGetValue(bIdx, out lst))
                    {
                        lst = new List<KeyValuePair<ulong, int>>();
                        buckets[bIdx] = lst;
                    }
                    lst.Add(hashItems[i]);
                }

                byte[] oldPayloadCopy = new byte[oldPayloadLen];
                Buffer.BlockCopy(buf, oldPayloadOff, oldPayloadCopy, 0, oldPayloadLen);

                Array.Clear(buf, 4120, fileLen - 4120);

                int hashStart = 4120 + 24 + 4 * chosenCap;
                WriteUInt32LE(buf, 4120, (uint)hashTotal);
                WriteUInt32LE(buf, 4124, 4120u);
                WriteUInt32LE(buf, 4128, 4144u);
                WriteUInt32LE(buf, 4132, (uint)hashStart);
                WriteUInt32LE(buf, 4136, (uint)chosenCap);
                WriteUInt32LE(buf, 4140, (uint)newCnt);

                int bucketWritePos = hashStart;
                foreach (KeyValuePair<int, List<KeyValuePair<ulong, int>>> bkv in buckets)
                {
                    WriteUInt32LE(buf, 4144 + bkv.Key * 4, (uint)bucketWritePos);
                    WriteUInt32LE(buf, bucketWritePos, (uint)bkv.Value.Count);
                    bucketWritePos += 4;
                    foreach (KeyValuePair<ulong, int> item in bkv.Value)
                    {
                        WriteUInt64LE(buf, bucketWritePos, item.Key);
                        WriteInt32LE(buf, bucketWritePos + 8, item.Value);
                        bucketWritePos += 12;
                    }
                }
                if (bucketWritePos != 4120 + (int)chosenUsed)
                    throw new InvalidOperationException("Pool bucket layout mismatch.");
                fixupPos = 4120 + (int)chosenUsed;

                int newStBase = 4120 + (int)hashTotal;
                int newStOffs = newStBase + 20;
                int newStringStart = newStOffs + 4 * newCnt;
                int delta = newStringStart - (int)stStart;

                WriteUInt32LE(buf, newStBase, (uint)stringTotal);
                WriteUInt32LE(buf, newStBase + 4, (uint)newStBase);
                WriteUInt32LE(buf, newStBase + 8, (uint)newStOffs);
                WriteUInt32LE(buf, newStBase + 12, (uint)newStringStart);
                WriteUInt32LE(buf, newStBase + 16, (uint)newCnt);

                for (int i = 0; i < (int)stCnt; i++)
                {
                    WriteUInt32LE(buf, newStOffs + i * 4, (uint)((int)oldStringOffsets[i] + delta));
                }
                for (int i = 0; i < newOffsetsRel.Count; i++)
                {
                    WriteUInt32LE(buf, newStOffs + ((int)stCnt + i) * 4, (uint)(newStringStart + newOffsetsRel[i]));
                }

                Buffer.BlockCopy(oldPayloadCopy, 0, buf, newStringStart, oldPayloadLen);
                Buffer.BlockCopy(newPayloadBytes, 0, buf, newStringStart + oldPayloadLen, newPayloadBytes.Length);
                if (newStringStart + oldPayloadLen + newPayloadBytes.Length != fileLen)
                    throw new InvalidOperationException("Pool end offset mismatch.");
            }

            XorMMapRange(buf, 4120, fileLen - 4120, ks, 4120);
            uint targetCrc = ComputeCrc32(poolRawOriginal);
            if (!PatchCrc(buf, targetCrc, fixupPos))
                throw new InvalidOperationException("Cân bằng CRC32 cho VStringPool thất bại.");
            outPoolRaw = buf;
        }

        private static byte[] BuildTableBytes(byte[] tableRawOriginal, string langKey, Dictionary<int, int> kidMap, out int remappedCount, out int swapsApplied)
        {
            byte[] ks = GetKeystream(tableRawOriginal);
            int fileLen = tableRawOriginal.Length;
            byte[] plainBuf = new byte[fileLen];
            Buffer.BlockCopy(tableRawOriginal, 0, plainBuf, 0, fileLen);
            XorMMapRange(plainBuf, 4120, fileLen - 4120, ks, 4120);

            TableIndexInfo si = ReadTableIndex(plainBuf, 4120, fileLen - 4120);
            if (si == null || !si.LangTables.ContainsKey(langKey))
                throw new InvalidDataException("Language '" + langKey + "' not found in table pack.");

            remappedCount = 0;
            foreach (KeyValuePair<string, uint> kv in si.LangTables[langKey])
            {
                int p = (int)kv.Value;
                uint n = ReadUInt32LE(plainBuf, p);
                int tStart = p + 4;
                uint[] lens = new uint[4];
                for (int i = 0; i < 4; i++) lens[i] = ReadUInt32BE(plainBuf, tStart + 16 + i * 4);
                long lenSum = 0;
                for (int i = 0; i < 4; i++) lenSum += lens[i];
                int s = tStart + 36 + (int)lenSum;
                uint idxSz = ReadUInt32LE(plainBuf, s + 4);
                int dPos = s + 8 + (int)idxSz;
                int dEnd = tStart + (int)n;
                for (int pos = dPos; pos < dEnd; pos += 12)
                {
                    int oldKid = ReadInt32LE(plainBuf, pos + 8);
                    int newKid;
                    if (kidMap.TryGetValue(oldKid, out newKid))
                    {
                        WriteInt32LE(plainBuf, pos + 8, newKid);
                        remappedCount++;
                    }
                }
            }

            // Collect base-table index entries inside plain region [4120..]
            uint nIdx = ReadUInt32LE(plainBuf, 4120);
            int ePos = 4124;
            var entries = new List<int[]>((int)nIdx);
            for (uint i = 0; i < nIdx; i++)
            {
                int start = ePos;
                int sz = ReadInt32LE(plainBuf, ePos);
                ePos += 4 + sz + 4;
                entries.Add(new int[] { start, ePos });
            }

            int swapLimit = Math.Min(192, entries.Count - 1);
            var swaps = new List<int[]>();
            var swapCols = new List<uint>();
            var swapRepls = new List<byte[]>();

            for (int i = 0; i < swapLimit; i += 2)
            {
                int a = entries[i][0];
                int m = entries[i][1];
                int b = entries[i + 1][1];
                int span = b - a;
                byte[] repl = new byte[span];
                int leftLen = m - a;
                int rightLen = b - m;
                Buffer.BlockCopy(plainBuf, m, repl, 0, rightLen);
                Buffer.BlockCopy(plainBuf, a, repl, rightLen, leftLen);

                byte[] diff = new byte[span];
                for (int k = 0; k < span; k++) diff[k] = (byte)(plainBuf[a + k] ^ repl[k]);

                uint colCrc = Crc32Delta(diff, fileLen - b);
                swaps.Add(new int[] { a, b });
                swapCols.Add(colCrc);
                swapRepls.Add(repl);
            }

            byte[] cand = new byte[fileLen];
            Buffer.BlockCopy(plainBuf, 0, cand, 0, fileLen);
            XorMMapRange(cand, 4120, fileLen - 4120, ks, 4120);
            uint baseCrc = ComputeCrc32(cand);
            uint origCrc = ComputeCrc32(tableRawOriginal);
            uint rhs = origCrc ^ baseCrc;

            bool[] selected = SolveSwapColumns(swapCols.ToArray(), rhs);
            if (selected == null)
                throw new InvalidOperationException("Cân bằng CRC32 cho Language Table thất bại.");

            swapsApplied = 0;
            for (int i = 0; i < swaps.Count; i++)
            {
                if (selected[i])
                {
                    Buffer.BlockCopy(swapRepls[i], 0, plainBuf, swaps[i][0], swapRepls[i].Length);
                    swapsApplied++;
                }
            }

            XorMMapRange(plainBuf, 4120, fileLen - 4120, ks, 4120);
            if (plainBuf.Length != fileLen || ComputeCrc32(plainBuf) != origCrc)
                throw new InvalidOperationException("Kiểm tra CRC32 Language Table sau cân bằng không khớp.");
            return plainBuf;
        }

        private static string GetRelativeGamePath(string dataRoot, string fullPath)
        {
            string baseDir = Path.GetFullPath(dataRoot).TrimEnd('\\', '/') + "\\";
            string target = Path.GetFullPath(fullPath);
            if (target.StartsWith(baseDir, StringComparison.OrdinalIgnoreCase))
                return target.Substring(baseDir.Length).Replace('\\', '/');
            return Path.GetFileName(target);
        }

        private static string ComputeBytesSha256(byte[] data)
        {
            using (SHA256 sha = SHA256.Create())
            {
                byte[] hash = sha.ComputeHash(data);
                StringBuilder sb = new StringBuilder(64);
                for (int i = 0; i < hash.Length; i++) sb.Append(hash[i].ToString("x2"));
                return sb.ToString();
            }
        }

        private static void WriteAtomicBytesVerified(string destPath, byte[] data, string expectedSha)
        {
            string dir = Path.GetDirectoryName(destPath);
            Directory.CreateDirectory(dir);
            string tmp = destPath + ".vitmp";
            if (File.Exists(tmp))
            {
                try { File.SetAttributes(tmp, FileAttributes.Normal); } catch { }
                File.Delete(tmp);
            }
            File.WriteAllBytes(tmp, data);
            if (new FileInfo(tmp).Length != data.Length ||
                !string.Equals(Helpers.Sha256File(tmp), expectedSha, StringComparison.OrdinalIgnoreCase))
            {
                try { File.Delete(tmp); } catch { }
                throw new IOException("Xác minh file tạm thất bại khi ghi: " + destPath);
            }
            if (File.Exists(destPath))
            {
                try { File.SetAttributes(destPath, FileAttributes.Normal); } catch { }
                File.Delete(destPath);
            }
            File.Move(tmp, destPath);
            if (new FileInfo(destPath).Length != data.Length ||
                !string.Equals(Helpers.Sha256File(destPath), expectedSha, StringComparison.OrdinalIgnoreCase))
            {
                throw new IOException("Xác minh file đích sau khi ghi thất bại: " + destPath);
            }
        }

        private static string GetStatePath(string gameRoot, bool tw)
        {
            return Path.Combine(gameRoot, tw ? ".vi-tw-dynamic-state.json" : ".vi-jp-dynamic-state.json");
        }

        private static string GetBackupBaseDir(string gameRoot, bool tw)
        {
            return Path.Combine(gameRoot, tw ? ".vi-tw-dynamic-backup" : ".vi-jp-dynamic-backup");
        }

        private static Dictionary<string, object> LoadDynamicState(string gameRoot, bool tw)
        {
            try
            {
                string sp = GetStatePath(gameRoot, tw);
                if (!File.Exists(sp)) return null;
                return Json.Deserialize<Dictionary<string, object>>(File.ReadAllText(sp, Encoding.UTF8));
            }
            catch
            {
                return null;
            }
        }

        private static double MeasureViRatio(byte[] poolRaw, byte[] tableRaw, string langKey, out Dictionary<int, string> kids)
        {
            byte[] pPlain = new byte[poolRaw.Length];
            Buffer.BlockCopy(poolRaw, 0, pPlain, 0, poolRaw.Length);
            XorMMapRange(pPlain, 4120, pPlain.Length - 4120, GetKeystream(poolRaw), 4120);

            byte[] tPlain = new byte[tableRaw.Length];
            Buffer.BlockCopy(tableRaw, 0, tPlain, 0, tableRaw.Length);
            XorMMapRange(tPlain, 4120, tPlain.Length - 4120, GetKeystream(tableRaw), 4120);

            double ratio;
            kids = ExtractLiveKids(pPlain, tPlain, langKey, out ratio);
            return ratio;
        }

        private static bool TryFindSiblingCleanPair(
            string gameRoot, string poolRel, string tableRel,
            int poolLen, uint poolCrc, int tableLen, uint tableCrc,
            string langKey, byte[] seedPool, byte[] seedTable,
            out byte[] cleanPool, out byte[] cleanTable, out Dictionary<int, string> cleanKids)
        {
            cleanPool = null;
            cleanTable = null;
            cleanKids = null;
            try
            {
                var backupRoots = new List<DirectoryInfo>();
                foreach (string sub in Directory.GetDirectories(gameRoot))
                {
                    string name = Path.GetFileName(sub);
                    if (string.IsNullOrEmpty(name)) continue;
                    if (name.StartsWith(".vi-", StringComparison.OrdinalIgnoreCase) ||
                        name.StartsWith(".zhcn-", StringComparison.OrdinalIgnoreCase) ||
                        name.StartsWith(".en-", StringComparison.OrdinalIgnoreCase))
                    {
                        backupRoots.Add(new DirectoryInfo(sub));
                        foreach (string inner in Directory.GetDirectories(sub))
                        {
                            backupRoots.Add(new DirectoryInfo(inner));
                        }
                    }
                }
                backupRoots.Sort((a, b) => DateTime.Compare(b.LastWriteTimeUtc, a.LastWriteTimeUtc));

                var poolCands = new List<byte[]>();
                var tableCands = new List<byte[]>();
                var seenSha = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
                if (seedPool != null) poolCands.Add(seedPool);
                if (seedTable != null) tableCands.Add(seedTable);

                foreach (DirectoryInfo dir in backupRoots)
                {
                    if (seedPool == null)
                    {
                        string pf = Path.Combine(dir.FullName, poolRel.Replace('/', '\\'));
                        if (File.Exists(pf) && new FileInfo(pf).Length == poolLen)
                        {
                            byte[] pb = File.ReadAllBytes(pf);
                            if (ComputeCrc32(pb) == poolCrc && seenSha.Add("P:" + ComputeBytesSha256(pb)))
                                poolCands.Add(pb);
                        }
                    }
                    if (seedTable == null)
                    {
                        string tf = Path.Combine(dir.FullName, tableRel.Replace('/', '\\'));
                        if (File.Exists(tf) && new FileInfo(tf).Length == tableLen)
                        {
                            byte[] tb = File.ReadAllBytes(tf);
                            if (ComputeCrc32(tb) == tableCrc && seenSha.Add("T:" + ComputeBytesSha256(tb)))
                                tableCands.Add(tb);
                        }
                    }
                }

                foreach (byte[] pb in poolCands)
                {
                    foreach (byte[] tb in tableCands)
                    {
                        try
                        {
                            Dictionary<int, string> k;
                            double r = MeasureViRatio(pb, tb, langKey, out k);
                            if (r <= 0.05)
                            {
                                cleanPool = pb;
                                cleanTable = tb;
                                cleanKids = k;
                                return true;
                            }
                        }
                        catch { }
                    }
                }
            }
            catch { }
            return false;
        }

        public static DynamicPatchResult ApplyDynamic(
            string gameRoot, string dataRoot, string packRoot, string dictPath, bool tw, Action<string> log)
        {
            if (log == null) log = _ => { };
            string langKey = tw ? "cht" : "jp";
            string liveVer = Helpers.GetGameResourceVersion(dataRoot);
            if (string.IsNullOrEmpty(liveVer)) liveVer = "unknown";

            log("Đang quét tìm VStringPool và bảng ngôn ngữ theo nội dung (chế độ Động #" + liveVer + ")...");
            string poolPath = FindPoolPack(dataRoot, liveVer);
            if (string.IsNullOrEmpty(poolPath))
                throw new FileNotFoundException("Không tìm thấy gói VStringPool (.res/raw_base_package/BundleFiles/*.r). Hãy kiểm tra lại thư mục game.");
            string tablePath = FindTablePack(dataRoot, langKey, liveVer);
            if (string.IsNullOrEmpty(tablePath))
                throw new FileNotFoundException("Không tìm thấy gói bảng ngôn ngữ '" + langKey + "' (.res/raw_streaming_package/BundleFiles/*.r).");

            string poolRel = GetRelativeGamePath(dataRoot, poolPath);
            string tableRel = GetRelativeGamePath(dataRoot, tablePath);
            log("Đã nhận diện Pool: " + poolRel);
            log("Đã nhận diện Table: " + tableRel);

            byte[] livePool = File.ReadAllBytes(poolPath);
            byte[] liveTable = File.ReadAllBytes(tablePath);
            uint poolCrc = ComputeCrc32(livePool);
            uint tableCrc = ComputeCrc32(liveTable);
            string livePoolSha = ComputeBytesSha256(livePool);
            string liveTableSha = ComputeBytesSha256(liveTable);

            string verBackupDir = Path.Combine(GetBackupBaseDir(gameRoot, tw), liveVer);
            string bakPoolPath = Path.Combine(verBackupDir, poolRel.Replace('/', '\\'));
            string bakTablePath = Path.Combine(verBackupDir, tableRel.Replace('/', '\\'));

            byte[] cleanPool = null;
            byte[] cleanTable = null;
            Dictionary<int, string> cleanKids = null;

            Dictionary<string, object> prevState = LoadDynamicState(gameRoot, tw);
            if (prevState != null)
            {
                string prevVer = prevState.ContainsKey("resource_version") ? Convert.ToString(prevState["resource_version"]) : "";
                string prevBakRoot = !string.IsNullOrEmpty(prevVer)
                    ? Path.Combine(GetBackupBaseDir(gameRoot, tw), prevVer)
                    : verBackupDir;
                string prevPoolRel = prevState.ContainsKey("pool_rel") ? Convert.ToString(prevState["pool_rel"]) : "";
                string prevTableRel = prevState.ContainsKey("table_rel") ? Convert.ToString(prevState["table_rel"]) : "";
                string prevPoolPatchSha = prevState.ContainsKey("pool_patched_sha256") ? Convert.ToString(prevState["pool_patched_sha256"]) : "";
                string prevTablePatchSha = prevState.ContainsKey("table_patched_sha256") ? Convert.ToString(prevState["table_patched_sha256"]) : "";
                string prevPoolSrcSha = prevState.ContainsKey("pool_source_sha256") ? Convert.ToString(prevState["pool_source_sha256"]) : "";
                string prevTableSrcSha = prevState.ContainsKey("table_source_sha256") ? Convert.ToString(prevState["table_source_sha256"]) : "";

                string stateBakPool = File.Exists(bakPoolPath) ? bakPoolPath : Path.Combine(prevBakRoot, poolRel.Replace('/', '\\'));
                if (string.Equals(prevPoolRel, poolRel, StringComparison.OrdinalIgnoreCase) &&
                    string.Equals(prevPoolPatchSha, livePoolSha, StringComparison.OrdinalIgnoreCase) &&
                    !string.IsNullOrEmpty(prevPoolSrcSha) && File.Exists(stateBakPool))
                {
                    byte[] bp = File.ReadAllBytes(stateBakPool);
                    if (bp.Length == livePool.Length && ComputeCrc32(bp) == poolCrc &&
                        string.Equals(ComputeBytesSha256(bp), prevPoolSrcSha, StringComparison.OrdinalIgnoreCase))
                    {
                        cleanPool = bp;
                        if (!File.Exists(bakPoolPath))
                            WriteAtomicBytesVerified(bakPoolPath, cleanPool, prevPoolSrcSha);
                        log("Đang dùng lại Pool gốc sạch từ sao lưu trước (#" + liveVer + ")...");
                    }
                }

                string stateBakTable = File.Exists(bakTablePath) ? bakTablePath : Path.Combine(prevBakRoot, tableRel.Replace('/', '\\'));
                if (string.Equals(prevTableRel, tableRel, StringComparison.OrdinalIgnoreCase) &&
                    string.Equals(prevTablePatchSha, liveTableSha, StringComparison.OrdinalIgnoreCase) &&
                    !string.IsNullOrEmpty(prevTableSrcSha) && File.Exists(stateBakTable))
                {
                    byte[] bt = File.ReadAllBytes(stateBakTable);
                    if (bt.Length == liveTable.Length && ComputeCrc32(bt) == tableCrc &&
                        string.Equals(ComputeBytesSha256(bt), prevTableSrcSha, StringComparison.OrdinalIgnoreCase))
                    {
                        cleanTable = bt;
                        if (!File.Exists(bakTablePath))
                            WriteAtomicBytesVerified(bakTablePath, cleanTable, prevTableSrcSha);
                        log("Đang dùng lại Bảng ngôn ngữ gốc sạch từ sao lưu trước (#" + liveVer + ")...");
                    }
                }
            }

            if (cleanPool != null && cleanTable != null)
            {
                MeasureViRatio(cleanPool, cleanTable, langKey, out cleanKids);
            }
            else
            {
                Dictionary<int, string> liveKids;
                double viRatio = MeasureViRatio(livePool, liveTable, langKey, out liveKids);
                if (viRatio <= 0.08)
                {
                    if (cleanPool == null)
                    {
                        cleanPool = livePool;
                        WriteAtomicBytesVerified(bakPoolPath, cleanPool, livePoolSha);
                    }
                    if (cleanTable == null)
                    {
                        cleanTable = liveTable;
                        WriteAtomicBytesVerified(bakTablePath, cleanTable, liveTableSha);
                    }
                    if (ReferenceEquals(cleanPool, livePool) && ReferenceEquals(cleanTable, liveTable))
                        cleanKids = liveKids;
                    else
                        MeasureViRatio(cleanPool, cleanTable, langKey, out cleanKids);
                    log("Đã sao lưu file gốc sạch (#" + liveVer + ") trước khi patch...");
                }
                else
                {
                    log("File hiện tại đang chứa chữ tiếng Việt; đang tìm bản sao lưu gốc sạch...");
                    byte[] seedPool = cleanPool;
                    byte[] seedTable = cleanTable;
                    if (!TryFindSiblingCleanPair(gameRoot, poolRel, tableRel,
                        livePool.Length, poolCrc, liveTable.Length, tableCrc, langKey,
                        seedPool, seedTable,
                        out cleanPool, out cleanTable, out cleanKids))
                    {
                        throw new InvalidOperationException(
                            "File Pool/Table trên máy đã được Việt hóa từ trước nhưng không tìm thấy bản sao lưu gốc cho #" + liveVer +
                            ". Vui lòng dùng nút Repair/Verify trong Launcher game để tải lại file gốc rồi cài lại.");
                    }
                    WriteAtomicBytesVerified(bakPoolPath, cleanPool, ComputeBytesSha256(cleanPool));
                    WriteAtomicBytesVerified(bakTablePath, cleanTable, ComputeBytesSha256(cleanTable));
                }
            }

            log("Đang nạp từ điển Việt hóa (" + Path.GetFileName(dictPath) + ")...");
            Dictionary<string, string> dict = LoadVid1Dict(dictPath);
            log("Đã nạp " + dict.Count + " cặp câu dịch. Đang biên dịch lại VStringPool & Language Table...");

            byte[] patchedPool;
            Dictionary<int, int> kidMap;
            int translatedRows;
            BuildPoolBytes(cleanPool, dict, cleanKids, tw, out patchedPool, out kidMap, out translatedRows);

            int remappedRows, swapsApplied;
            byte[] patchedTable = BuildTableBytes(cleanTable, langKey, kidMap, out remappedRows, out swapsApplied);

            string patchedPoolSha = ComputeBytesSha256(patchedPool);
            string patchedTableSha = ComputeBytesSha256(patchedTable);

            if (!string.Equals(livePoolSha, patchedPoolSha, StringComparison.OrdinalIgnoreCase))
            {
                WriteAtomicBytesVerified(poolPath, patchedPool, patchedPoolSha);
                log("Đã ghi & xác minh CRC/SHA256: " + poolRel);
            }
            if (!string.Equals(liveTableSha, patchedTableSha, StringComparison.OrdinalIgnoreCase))
            {
                WriteAtomicBytesVerified(tablePath, patchedTable, patchedTableSha);
                log("Đã ghi & xác minh CRC/SHA256: " + tableRel);
            }

            // Apply unchanged built-in static files (fonts / resources.assets) if present and unmodified by the game update
            var staticEntries = new List<Dictionary<string, object>>();
            if (prevState != null && prevState.ContainsKey("static_files") && prevState["static_files"] is IEnumerable)
            {
                foreach (Dictionary<string, object> item in (IEnumerable)prevState["static_files"])
                    staticEntries.Add(item);
            }

            int staticApplied = 0;
            int staticSkipped = 0;
            string planName = tw ? "tw-deployment-vi.json" : "jp-deployment-vi.json";
            string subPay = tw ? "tw_game" : "jp_game";
            string planPath = !string.IsNullOrEmpty(packRoot) ? Path.Combine(packRoot, "tools", planName) : "";
            if (!string.IsNullOrEmpty(planPath) && File.Exists(planPath))
            {
                var plan = Json.Deserialize<Dictionary<string, object>>(File.ReadAllText(planPath, Encoding.UTF8));
                foreach (Dictionary<string, object> f in (IEnumerable)plan["files"])
                {
                    string rel = Convert.ToString(f["relative_path"]);
                    if (!rel.StartsWith("StreamingAssets/", StringComparison.OrdinalIgnoreCase) &&
                        !string.Equals(rel, "resources.assets", StringComparison.OrdinalIgnoreCase))
                        continue;

                    string destFile = Path.Combine(dataRoot, rel.Replace('/', '\\'));
                    string srcPayFile = Path.Combine(packRoot, "payload-vi", subPay, rel.Replace('/', '\\'));
                    if (!File.Exists(destFile) || !File.Exists(srcPayFile)) continue;

                    string tgtSha = Convert.ToString(f["target_sha256"]);
                    string srcSha = Convert.ToString(f["source_sha256"]);
                    long expSize = Convert.ToInt64(f["size"]);
                    string curSha = Helpers.Sha256File(destFile);

                    if (string.Equals(curSha, tgtSha, StringComparison.OrdinalIgnoreCase))
                    {
                        staticSkipped++;
                    }
                    else if (string.Equals(curSha, srcSha, StringComparison.OrdinalIgnoreCase) &&
                             new FileInfo(destFile).Length == expSize &&
                             string.Equals(Helpers.Sha256File(srcPayFile), tgtSha, StringComparison.OrdinalIgnoreCase))
                    {
                        string bkStatic = Path.Combine(verBackupDir, rel.Replace('/', '\\'));
                        WriteAtomicBytesVerified(bkStatic, File.ReadAllBytes(destFile), srcSha);
                        WriteAtomicBytesVerified(destFile, File.ReadAllBytes(srcPayFile), tgtSha);
                        log("Đã áp dụng font/tài nguyên tĩnh không đổi: " + rel);

                        bool existsInList = false;
                        foreach (var se in staticEntries)
                        {
                            if (string.Equals(Convert.ToString(se["relative_path"]), rel, StringComparison.OrdinalIgnoreCase))
                            {
                                existsInList = true;
                                break;
                            }
                        }
                        if (!existsInList)
                        {
                            staticEntries.Add(new Dictionary<string, object>
                            {
                                { "relative_path", rel },
                                { "source_sha256", srcSha },
                                { "target_sha256", tgtSha },
                                { "size", expSize }
                            });
                        }
                        staticApplied++;
                    }
                    else
                    {
                        staticSkipped++;
                        log("Bỏ qua file tĩnh đã thay đổi ở bản game mới (giữ nguyên gốc an toàn): " + rel);
                    }
                }
            }

            var newState = new Dictionary<string, object>
            {
                { "schema_version", 1 },
                { "resource_version", liveVer },
                { "region", tw ? "tw" : "jp" },
                { "backup_dir", verBackupDir },
                { "pool_rel", poolRel },
                { "pool_size", cleanPool.Length },
                { "pool_crc32", poolCrc },
                { "pool_source_sha256", ComputeBytesSha256(cleanPool) },
                { "pool_patched_sha256", patchedPoolSha },
                { "table_rel", tableRel },
                { "table_size", cleanTable.Length },
                { "table_crc32", tableCrc },
                { "table_source_sha256", ComputeBytesSha256(cleanTable) },
                { "table_patched_sha256", patchedTableSha },
                { "translated_rows", translatedRows },
                { "total_rows", cleanKids.Count },
                { "static_files", staticEntries },
                { "updated_utc", DateTime.UtcNow.ToString("o") }
            };
            File.WriteAllText(GetStatePath(gameRoot, tw), Json.Serialize(newState), Encoding.UTF8);

            double pct = cleanKids.Count > 0 ? (translatedRows * 100.0 / cleanKids.Count) : 0.0;
            log(string.Format("Hoàn tất Patch Động #{0}: đã dịch {1}/{2} chuỗi ({3:0.0}%), cân bằng CRC32 bảng (rank swaps={4}).",
                liveVer, translatedRows, cleanKids.Count, pct, swapsApplied));

            return new DynamicPatchResult
            {
                ResourceVersion = liveVer,
                PoolRel = poolRel,
                TableRel = tableRel,
                TotalRows = cleanKids.Count,
                TranslatedRows = translatedRows,
                UntranslatedRows = Math.Max(0, cleanKids.Count - translatedRows),
                StaticApplied = staticApplied,
                StaticSkipped = staticSkipped
            };
        }

        public static bool RestoreDynamic(string gameRoot, string dataRoot, bool tw, Action<string> log)
        {
            if (log == null) log = _ => { };
            Dictionary<string, object> state = LoadDynamicState(gameRoot, tw);
            if (state == null) return false;

            string verBackupDir = Convert.ToString(state["backup_dir"]);
            if (string.IsNullOrEmpty(verBackupDir) || !Directory.Exists(verBackupDir))
                throw new DirectoryNotFoundException("Không tìm thấy thư mục sao lưu Động: " + verBackupDir);

            RestoreSingleBackedFile(dataRoot, verBackupDir, Convert.ToString(state["pool_rel"]), Convert.ToString(state["pool_source_sha256"]), log);
            RestoreSingleBackedFile(dataRoot, verBackupDir, Convert.ToString(state["table_rel"]), Convert.ToString(state["table_source_sha256"]), log);

            if (state.ContainsKey("static_files") && state["static_files"] is IEnumerable)
            {
                foreach (Dictionary<string, object> sf in (IEnumerable)state["static_files"])
                {
                    RestoreSingleBackedFile(dataRoot, verBackupDir, Convert.ToString(sf["relative_path"]), Convert.ToString(sf["source_sha256"]), log);
                }
            }

            string sp = GetStatePath(gameRoot, tw);
            if (File.Exists(sp)) File.Delete(sp);
            log("Đã khôi phục nguyên bản toàn bộ file từ chế độ Động!");
            return true;
        }

        private static void RestoreSingleBackedFile(string dataRoot, string backupDir, string rel, string expectedSrcSha, Action<string> log)
        {
            if (string.IsNullOrEmpty(rel)) return;
            string dest = Path.Combine(dataRoot, rel.Replace('/', '\\'));
            string bak = Path.Combine(backupDir, rel.Replace('/', '\\'));
            if (File.Exists(dest) && !string.IsNullOrEmpty(expectedSrcSha) &&
                string.Equals(Helpers.Sha256File(dest), expectedSrcSha, StringComparison.OrdinalIgnoreCase))
            {
                log("Đạt [Bản gốc] " + rel);
                return;
            }
            if (!File.Exists(bak))
                throw new FileNotFoundException("Thiếu file sao lưu gốc: " + bak);
            byte[] b = File.ReadAllBytes(bak);
            string bSha = ComputeBytesSha256(b);
            if (!string.IsNullOrEmpty(expectedSrcSha) && !string.Equals(bSha, expectedSrcSha, StringComparison.OrdinalIgnoreCase))
                throw new InvalidDataException("Bản sao lưu bị hỏng (SHA-256 không khớp): " + rel);
            WriteAtomicBytesVerified(dest, b, bSha);
            log("Đã khôi phục: " + rel);
        }

        public static bool HasDynamicState(string gameRoot, bool tw)
        {
            return !string.IsNullOrEmpty(gameRoot) && File.Exists(GetStatePath(gameRoot, tw));
        }

        public static string CheckDynamicStatus(string gameRoot, string dataRoot, bool tw)
        {
            try
            {
                Dictionary<string, object> state = LoadDynamicState(gameRoot, tw);
                if (state == null || string.IsNullOrEmpty(dataRoot)) return "";

                string poolRel = Convert.ToString(state["pool_rel"]);
                string tableRel = Convert.ToString(state["table_rel"]);
                string poolPatchedSha = Convert.ToString(state["pool_patched_sha256"]);
                string tablePatchedSha = Convert.ToString(state["table_patched_sha256"]);
                string stateVer = Convert.ToString(state["resource_version"]);

                string pPath = Path.Combine(dataRoot, poolRel.Replace('/', '\\'));
                string tPath = Path.Combine(dataRoot, tableRel.Replace('/', '\\'));
                if (!File.Exists(pPath) || !File.Exists(tPath)) return "";

                if (string.Equals(Helpers.Sha256File(pPath), poolPatchedSha, StringComparison.OrdinalIgnoreCase) &&
                    string.Equals(Helpers.Sha256File(tPath), tablePatchedSha, StringComparison.OrdinalIgnoreCase))
                {
                    int tr = state.ContainsKey("translated_rows") ? Convert.ToInt32(state["translated_rows"]) : 0;
                    int tot = state.ContainsKey("total_rows") ? Convert.ToInt32(state["total_rows"]) : 0;
                    if (tot > 0)
                        return string.Format("Đã cài Việt hóa (Động #{0} · {1}/{2})", stateVer, tr, tot);
                    return "Đã cài Việt hóa (Động #" + stateVer + ")";
                }
                return "";
            }
            catch
            {
                return "";
            }
        }
    }
}

