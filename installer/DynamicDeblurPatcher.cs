using System;
using System.Collections.Generic;
using System.IO;
using System.Reflection;
using System.Security.Cryptography;
using System.Text;
using System.Web.Script.Serialization;

namespace AzurPromiliaVIInstaller
{
    internal sealed class DynamicDeblurResult
    {
        public string ResourceVersion = "";
        public int TargetPacks = 0;
        public int PatchedPacks = 0;
        public int PatchedSegments = 0;
        public int SkippedOverflow = 0;
    }

    internal static class DynamicDeblurPatcher
    {
        // NOTE: DEBLUR_KEY (16 bytes) is NOT stored in source control.
        // It is loaded at runtime from local ".env" or embedded resource "AzurPromiliaVI.mmap.env".
        private static readonly object KeyLock = new object();
        private static byte[] _deblurKey;
        private static string _keyFilePath;
        private static readonly byte[] ManjuuSignature = Encoding.ASCII.GetBytes("#$manjuuunity*!@");

        private static readonly HashSet<string> Float0Keys = new HashSet<string>(StringComparer.Ordinal)
        {
            "void_distance", "hide_distance", "void_npc_distance", "void_npc_radius", "voidNpcRadius"
        };
        private static readonly HashSet<string> FloatN360Keys = new HashSet<string>(StringComparer.Ordinal)
        {
            "void_start_angle", "void_npc_angle", "void_start_angle_mount"
        };
        private static readonly HashSet<string> FloatN361Keys = new HashSet<string>(StringComparer.Ordinal)
        {
            "void_max_angle", "void_max_angle_mount"
        };
        private static readonly HashSet<string> Int0Keys = new HashSet<string>(StringComparer.Ordinal)
        {
            "void_coefficient"
        };
        private static readonly HashSet<string> AllKeys = new HashSet<string>(StringComparer.Ordinal)
        {
            "void_distance", "hide_distance", "void_npc_distance", "void_npc_radius", "voidNpcRadius",
            "void_start_angle", "void_npc_angle", "void_start_angle_mount",
            "void_max_angle", "void_max_angle_mount",
            "void_coefficient", "hidenFx"
        };

        // Stable PC bundle hashes (hashes[bundle.nameIndex]) whose bundles contain camera/void blur MonoBehaviours
        private static readonly HashSet<string> PcTargetBundleHashes = new HashSet<string>(StringComparer.Ordinal)
        {
            "0000004c34da24c4:55ec76bb6f51c0a1",
            "000000c374a1dc1f:2d6a4cb66efadd51",
            "00000195bf3b9ed2:5f201c6b15f52551",
            "000002c1800dff41:36df46fc4dc1ca73",
            "0000037add190ed4:14671ae037141b81",
            "000026cb136426e9:734325b08a154289",
            "00002bc84cc3a9bd:302b52650438cb51",
            "00003008d1344459:2d1deac20c996d6f",
            "000030f9f13e3c18:2c770a4ee5758991",
            "000049066e3693b4:56dc7e0a917ecacf",
            "00004c50076aa4d2:0f7f713bdc2cec95",
            "0000561c174b8d4a:51eab9ac00f3ec9f",
            "00007b81ee157dd1:6162bdc0a48fad1f",
            "000084541f5cc7b5:5dfc08213b0693bb",
            "000084c483d41210:3e271e510d1a7787",
            "000085144561da32:03a5bec03b1d352f",
            "000085e00fceef40:27512ca73cd5cf45",
            "00008d67a5d9a163:6efe8a4fa1439e2b",
            "00009092cfe8e094:6cec33f495b7e595",
            "000090c85af1f1d1:3d60f4aab8b33e7d",
            "0000d02a05ade94d:5323dbec45654929",
            "0001ff57711270fa:4537837cd3efa9a9",
            "0002e23152542818:76d07d6f79dce5d5",
            "0003b83a9baafa75:5b8dc8b0a8c03483",
            "000452a55a3f1ff8:3b54ce43392521a5",
            "000652a7f52a5c49:533986d3604071af",
            "000758723c846914:282375b8dfad1cd7",
            "000769d11fb9aa7d:4a4146ca4b19a57d",
            "00086cb065fac2ea:313295b3b4f7c167",
            "000a2c44a7be5884:3d4b7f3927b265dd",
            "000a8af28856a444:435cde9a310a1455",
            "000c45d54885c891:4e6827cacf499bc3",
            "000d5dfc68345485:3da40abb240b2d59",
            "000ea7243ebe7451:544c0622182e6c39",
            "000f6c87535b9462:0d5be7057ce2f027",
            "001013a1194502fd:287498b398353d45",
            "0010bcc1666fca1f:3811641a047ac901",
            "00116e778f1c7ab2:7036b1f3d135a08f",
            "0011c9f1a785900c:6bfcbbc6ce63b273",
            "0012c387097308cc:638c12239a4b7b7d",
            "00132e802926f2d0:72b56ce3350f79d5",
            "0013507effba9007:75488e82af80de3f"
        };

        private static readonly string[] BuiltinDeblurRelPaths = new string[]
        {
            "StreamingAssets/.res/default_package/vrvljtvqpritdz11tc6eg.r",
            "StreamingAssets/.res/default_package/6ffhq8vxxcxhajv2smenba.r",
            "StreamingAssets/.res/default_package/f4izs5z5g3dowxewfbsww.r"
        };

        private const string Base38Alpha = " 0123456789abcdefghijklmnopqrstuvwxyz.";
        private static readonly uint[] CrcTable = BuildCrcTable();
        private static readonly GF2Mat MatrixT = BuildMatrixT();
        private static readonly uint[] BaseCols = BuildBaseCols();
        private static readonly JavaScriptSerializer Json = new JavaScriptSerializer { MaxJsonLength = 8 * 1024 * 1024 };

        private static readonly Dictionary<uint, string> CommonStrings = BuildCommonStrings();

        public static void SetKeyFile(string path)
        {
            lock (KeyLock) { _keyFilePath = path; _deblurKey = null; }
        }

        private static void ParseEnvLines(IEnumerable<string> lines)
        {
            string keyB64 = null;
            foreach (string rawLine in lines)
            {
                if (rawLine == null) continue;
                string line = rawLine.Trim();
                if (line.StartsWith("DEBLUR_KEY="))
                {
                    keyB64 = line.Substring("DEBLUR_KEY=".Length).Trim();
                    break;
                }
            }
            if (string.IsNullOrEmpty(keyB64))
                throw new InvalidDataException("File .env thieu DEBLUR_KEY (base64 key 16 byte).");
            byte[] key = Convert.FromBase64String(keyB64);
            if (key.Length != 16)
                throw new InvalidDataException("DEBLUR_KEY phai giai ma ra 16 byte.");
            _deblurKey = key;
        }

        private static byte[] EnsureKeyLoaded()
        {
            lock (KeyLock)
            {
                if (_deblurKey != null) return _deblurKey;
                string path = _keyFilePath;
                if (string.IsNullOrEmpty(path))
                    path = Path.Combine(AppDomain.CurrentDomain.BaseDirectory, ".env");
                if (File.Exists(path))
                {
                    ParseEnvLines(File.ReadAllLines(path));
                    return _deblurKey;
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
                        return _deblurKey;
                    }
                }
                throw new FileNotFoundException("Thieu DEBLUR_KEY trong .env hoac tai nguyen nhung.");
            }
        }

        // ---------------- CRC32 + GF(2) Solver ----------------
        private sealed class GF2Mat
        {
            public readonly uint[] Cols;
            public GF2Mat(uint[] cols) { Cols = cols; }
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
                    if ((v & 1u) != 0) r ^= Cols[i];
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
                for (int j = 0; j < 8; j++) c = ((c & 1u) != 0) ? ((c >> 1) ^ 0xEDB88320u) : (c >> 1);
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

        public static uint ComputeCrc32(byte[] data, int offset, int length)
        {
            uint state = 0xFFFFFFFFu;
            int end = offset + length;
            for (int i = offset; i < end; i++)
                state = (state >> 8) ^ CrcTable[(state ^ data[i]) & 0xFFu];
            return state ^ 0xFFFFFFFFu;
        }

        private static uint? SolveLinear32(uint[] cols, uint rhs)
        {
            ulong[] rows = new ulong[32];
            for (int r = 0; r < 32; r++)
            {
                ulong mask = 0;
                for (int c = 0; c < 32; c++)
                    if (((cols[c] >> r) & 1u) != 0) mask |= (1UL << c);
                if (((rhs >> r) & 1u) != 0) mask |= (1UL << 32);
                rows[r] = mask;
            }
            int[] where = new int[32];
            for (int i = 0; i < 32; i++) where[i] = -1;
            int row = 0;
            for (int col = 0; col < 32 && row < 32; col++)
            {
                ulong bit = 1UL << col;
                int piv = -1;
                for (int r = row; r < 32; r++) { if ((rows[r] & bit) != 0) { piv = r; break; } }
                if (piv < 0) continue;
                ulong tmp = rows[piv]; rows[piv] = rows[row]; rows[row] = tmp;
                where[col] = row;
                for (int r = 0; r < 32; r++)
                {
                    if (r != row && (rows[r] & bit) != 0) rows[r] ^= rows[row];
                }
                row++;
            }
            for (int r = row; r < 32; r++)
                if (((rows[r] >> 32) & 1UL) != 0) return null;
            uint x = 0;
            for (int col = 0; col < 32; col++)
                if (where[col] >= 0 && (((rows[where[col]] >> 32) & 1UL) != 0)) x |= (1u << col);
            return x;
        }

        private static bool PatchSegmentCrc32(byte[] buf, int freePos, uint wantCrc)
        {
            if (freePos < 0 || freePos + 4 > buf.Length) return false;
            uint curCrc = ComputeCrc32(buf, 0, buf.Length);
            uint targetDelta = curCrc ^ wantCrc;
            if (targetDelta == 0) return true;
            int tailLen = buf.Length - (freePos + 4);
            GF2Mat tpTail = tailLen > 0 ? MatrixT.Power(tailLen) : GF2Mat.Identity();
            uint[] cols = new uint[32];
            for (int k = 0; k < 32; k++) cols[k] = tpTail.Apply(BaseCols[k]);
            uint? sol = SolveLinear32(cols, targetDelta);
            if (!sol.HasValue) return false;
            uint x = sol.Value;
            for (int b = 0; b < 4; b++) buf[freePos + b] ^= (byte)((x >> (8 * b)) & 0xFFu);
            return ComputeCrc32(buf, 0, buf.Length) == wantCrc;
        }

        // ---------------- Big/Little Endian Binary Helpers ----------------
        private static uint ReadU32BE(byte[] b, int p)
        {
            return ((uint)b[p] << 24) | ((uint)b[p + 1] << 16) | ((uint)b[p + 2] << 8) | b[p + 3];
        }
        private static ushort ReadU16BE(byte[] b, int p)
        {
            return (ushort)(((uint)b[p] << 8) | b[p + 1]);
        }
        private static long ReadI64BE(byte[] b, int p)
        {
            ulong hi = ReadU32BE(b, p);
            ulong lo = ReadU32BE(b, p + 4);
            return unchecked((long)((hi << 32) | lo));
        }
        private static void WriteU32BE(byte[] b, int p, uint v)
        {
            b[p] = (byte)(v >> 24);
            b[p + 1] = (byte)(v >> 16);
            b[p + 2] = (byte)(v >> 8);
            b[p + 3] = (byte)v;
        }
        private static void WriteU64BE(byte[] b, int p, ulong v)
        {
            WriteU32BE(b, p, (uint)(v >> 32));
            WriteU32BE(b, p + 4, (uint)v);
        }
        private static void WriteU16BE(byte[] b, int p, ushort v)
        {
            b[p] = (byte)(v >> 8);
            b[p + 1] = (byte)v;
        }
        private static int ReadCStringEnd(byte[] b, int p)
        {
            int e = p;
            while (e < b.Length && b[e] != 0) e++;
            return e;
        }
        private static uint ReadU32LE(byte[] b, int p) { return BitConverter.ToUInt32(b, p); }
        private static int ReadI32LE(byte[] b, int p) { return BitConverter.ToInt32(b, p); }
        private static long ReadI64LE(byte[] b, int p) { return BitConverter.ToInt64(b, p); }
        private static ulong ReadU64LE(byte[] b, int p) { return BitConverter.ToUInt64(b, p); }

        // ---------------- YooAsset Manifest Scanner ----------------
        private static string DecodeB38(ulong n)
        {
            if (n == 0) return "";
            char[] buf = new char[16];
            int k = 16;
            while (n > 0)
            {
                ulong d = n % 38UL;
                n /= 38UL;
                buf[--k] = Base38Alpha[(int)d];
            }
            return new string(buf, k, 16 - k);
        }

        private static string DetectLatestDefaultManifest(string dataRoot, out string version)
        {
            version = "";
            string mfDir = Path.Combine(dataRoot, ".res", "default_package", "ManifestFiles");
            if (!Directory.Exists(mfDir)) return null;
            string bestPath = null;
            long bestNum = -1;
            foreach (string f in Directory.GetFiles(mfDir, "0release_default_package_*.bytes"))
            {
                string name = Path.GetFileNameWithoutExtension(f);
                string ver = name.Substring("0release_default_package_".Length);
                long v;
                if (long.TryParse(ver, out v) && v > bestNum)
                {
                    bestNum = v;
                    version = ver;
                    bestPath = f;
                }
            }
            return bestPath;
        }

        private static List<string> FindTargetPcPackRelatives(string dataRoot, out string detectedVer)
        {
            string mfPath = DetectLatestDefaultManifest(dataRoot, out detectedVer);
            if (string.IsNullOrEmpty(mfPath))
                throw new FileNotFoundException("Khong tim thay manifest default_package trong " + dataRoot);

            byte[] m = File.ReadAllBytes(mfPath);
            int p = 0;
            uint magic = ReadU32LE(m, p); p += 4;
            if (magic != 0x594F4Fu) throw new InvalidDataException("Manifest khong dung dinh dang YooAsset.");

            Func<string> readStr = () =>
            {
                int n = BitConverter.ToUInt16(m, p); p += 2;
                p += n;
                return "";
            };
            readStr();
            p += 3 + 4 + 4; // flags(3B) + name_style(i32) + bundle_type(i32)
            readStr(); readStr(); readStr(); readStr(); // pipeline, package, version, note

            int assetCnt = ReadI32LE(m, p); p += 4;
            p += assetCnt * 24; // 6 ints per asset
            int depCnt = ReadI32LE(m, p); p += 4;
            p += depCnt * 4;

            int bundleCnt = ReadI32LE(m, p); p += 4;
            int[] bNameIdx = new int[bundleCnt];
            int[] bPackId = new int[bundleCnt];
            for (int i = 0; i < bundleCnt; i++)
            {
                // size(8) + crc(4) + nameIndex(4) + dependCount(4) + refOffset(4) + refCount(4) + assetCount(4) + packId(4) + offset(8) + tags(4) + index(4) + 4B = 56B
                bNameIdx[i] = ReadI32LE(m, p + 12);
                bPackId[i] = ReadI32LE(m, p + 32);
                p += 56;
            }
            int brefCnt = ReadI32LE(m, p); p += 4;
            p += brefCnt * 4;

            int hashCnt = ReadI32LE(m, p); p += 4;
            string[] hashStrs = new string[hashCnt];
            for (int i = 0; i < hashCnt; i++)
            {
                ulong h0 = ReadU64LE(m, p);
                ulong h1 = ReadU64LE(m, p + 8);
                p += 16;
                string key = string.Format("{0:x16}:{1:x16}", h0, h1);
                if (PcTargetBundleHashes.Contains(key))
                    hashStrs[i] = key;
            }

            int packCnt = ReadI32LE(m, p); p += 4;
            string[] packNames = new string[packCnt];
            for (int i = 0; i < packCnt; i++)
            {
                ulong n0 = ReadU64LE(m, p);
                ulong n1 = ReadU64LE(m, p + 8);
                packNames[i] = DecodeB38(n0) + DecodeB38(n1);
                p += 48; // name0(8)+name1(8)+hash0(8)+hash1(8)+size(8)+uid(4)+crc(4)
            }

            var packNameSet = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
            for (int bi = 0; bi < bundleCnt; bi++)
            {
                int ni = bNameIdx[bi];
                if (ni >= 0 && ni < hashCnt && hashStrs[ni] != null)
                {
                    int pid = bPackId[bi];
                    if (pid >= 0 && pid < packCnt)
                        packNameSet.Add(packNames[pid]);
                }
            }

            var rels = new List<string>();
            var added = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
            foreach (string pn in packNameSet)
            {
                string cand1 = "StreamingAssets/.res/default_package/" + pn;
                string cand2 = ".res/default_package/BundleFiles/" + pn;
                if (File.Exists(Path.Combine(dataRoot, cand1.Replace('/', Path.DirectorySeparatorChar))))
                {
                    if (added.Add(cand1)) rels.Add(cand1);
                }
                else if (File.Exists(Path.Combine(dataRoot, cand2.Replace('/', Path.DirectorySeparatorChar))))
                {
                    if (added.Add(cand2)) rels.Add(cand2);
                }
            }
            foreach (string builtin in BuiltinDeblurRelPaths)
            {
                if (File.Exists(Path.Combine(dataRoot, builtin.Replace('/', Path.DirectorySeparatorChar))) && added.Add(builtin))
                    rels.Add(builtin);
            }
            return rels;
        }

        // ---------------- Manjuu ArchiveStorageDecryptor + LZ4 Encryption ----------------
        private sealed class ManjuuDecryptor
        {
            public readonly byte[] Index = new byte[16];
            public readonly byte[] Substitute = new byte[16];
            public readonly byte[] RawHeader;

            private ManjuuDecryptor(byte[] idx, byte[] sub, byte[] rawHeader)
            {
                Array.Copy(idx, Index, 16);
                Array.Copy(sub, Substitute, 16);
                RawHeader = rawHeader;
            }

            private static byte[] DecryptKeyBlock(byte[] keyVec, byte[] dataVec, byte[] aesKey)
            {
                using (Aes aes = Aes.Create())
                {
                    aes.KeySize = 128;
                    aes.Mode = CipherMode.ECB;
                    aes.Padding = PaddingMode.None;
                    aes.Key = aesKey;
                    using (ICryptoTransform enc = aes.CreateEncryptor())
                    {
                        byte[] kOut = enc.TransformFinalBlock(keyVec, 0, 16);
                        byte[] r = new byte[16];
                        for (int i = 0; i < 16; i++) r[i] = (byte)(dataVec[i] ^ kOut[i]);
                        return r;
                    }
                }
            }

            public static ManjuuDecryptor Parse(byte[] raw, int headerEndPos, byte[] aesKey, out int encHeaderEnd)
            {
                int p = headerEndPos + 4; // skip unknown_1 (uint32)
                byte[] data = new byte[16]; Array.Copy(raw, p, data, 0, 16); p += 16;
                byte[] key = new byte[16]; Array.Copy(raw, p, key, 0, 16); p += 16;
                p += 1; // dummy byte
                byte[] dataSig = new byte[16]; Array.Copy(raw, p, dataSig, 0, 16); p += 16;
                byte[] keySig = new byte[16]; Array.Copy(raw, p, keySig, 0, 16); p += 16;
                p += 1; // dummy byte
                encHeaderEnd = p;

                byte[] sig = DecryptKeyBlock(keySig, dataSig, aesKey);
                for (int i = 0; i < 16; i++)
                {
                    if (sig[i] != ManjuuSignature[i])
                        throw new InvalidDataException("Manjuu bundle signature mismatch (sai DEBLUR_KEY?).");
                }

                byte[] dec = DecryptKeyBlock(key, data, aesKey);
                byte[] nibbles = new byte[32];
                for (int i = 0; i < 16; i++)
                {
                    nibbles[i * 2] = (byte)(dec[i] >> 4);
                    nibbles[i * 2 + 1] = (byte)(dec[i] & 0xF);
                }
                byte[] idx = new byte[16];
                Array.Copy(nibbles, 0, idx, 0, 16);
                byte[] sub = new byte[16];
                int k = 0;
                for (int j = 0; j < 4; j++)
                    for (int i = 0; i < 4; i++)
                        sub[k++] = nibbles[16 + i * 4 + j];

                byte[] hdrCopy = new byte[encHeaderEnd - headerEndPos];
                Array.Copy(raw, headerEndPos, hdrCopy, 0, hdrCopy.Length);
                return new ManjuuDecryptor(idx, sub, hdrCopy);
            }

            private byte DecryptByte(byte[] buf, ref int pos, ref int idx)
            {
                int b = Substitute[((idx >> 2) & 3) + 4]
                      + Substitute[idx & 3]
                      + Substitute[((idx >> 4) & 3) + 8]
                      + Substitute[((idx & 255) >> 6) + 12];
                int v = buf[pos];
                byte d = (byte)(((Index[v & 0xF] - b) & 0xF) | (0x10 * ((Index[v >> 4] - b) & 0xF)));
                buf[pos] = d;
                pos++;
                idx++;
                return d;
            }

            public byte[] DecryptBlock(byte[] src, int offset, int count, int blockIndex)
            {
                byte[] buf = new byte[count];
                Array.Copy(src, offset, buf, 0, count);
                int pos = 0;
                int index = blockIndex;
                while (pos < count)
                {
                    int curIdx = index;
                    byte curByte = DecryptByte(buf, ref pos, ref curIdx);
                    int byteHigh = curByte >> 4;
                    int byteLow = curByte & 0xF;
                    if (byteHigh == 0xF)
                    {
                        byte b = 0xFF;
                        while (b == 0xFF && pos < count)
                        {
                            b = DecryptByte(buf, ref pos, ref curIdx);
                            byteHigh += b;
                        }
                    }
                    pos += byteHigh;
                    if (pos < count)
                    {
                        DecryptByte(buf, ref pos, ref curIdx);
                        if (pos < count) DecryptByte(buf, ref pos, ref curIdx);
                        if (byteLow == 0xF)
                        {
                            byte b = 0xFF;
                            while (b == 0xFF && pos < count)
                                b = DecryptByte(buf, ref pos, ref curIdx);
                        }
                    }
                    index++;
                }
                return buf;
            }

            public byte[] EncryptBlock(byte[] plain, int blockIndex)
            {
                byte[] outBuf = new byte[plain.Length];
                Array.Copy(plain, outBuf, plain.Length);
                int[] inv = new int[16];
                for (int i = 0; i < 16; i++) inv[Index[i]] = i;

                int offset = 0;
                int index = blockIndex;
                while (offset < plain.Length)
                {
                    int idx = index;
                    int pos = offset;
                    byte token = EncryptOne(plain, outBuf, inv, ref pos, ref idx);
                    int high = token >> 4;
                    int low = token & 15;
                    if (high == 15)
                    {
                        byte v = 255;
                        while (v == 255 && pos < plain.Length)
                        {
                            v = EncryptOne(plain, outBuf, inv, ref pos, ref idx);
                            high += v;
                        }
                    }
                    pos += high;
                    if (pos < plain.Length)
                    {
                        EncryptOne(plain, outBuf, inv, ref pos, ref idx);
                        if (pos < plain.Length) EncryptOne(plain, outBuf, inv, ref pos, ref idx);
                        if (low == 15)
                        {
                            byte v = 255;
                            while (v == 255 && pos < plain.Length) v = EncryptOne(plain, outBuf, inv, ref pos, ref idx);
                        }
                    }
                    offset = pos;
                    index++;
                }
                return outBuf;
            }

            private byte EncryptOne(byte[] plain, byte[] outBuf, int[] inv, ref int pos, ref int idx)
            {
                int b = Substitute[((idx >> 2) & 3) + 4]
                      + Substitute[idx & 3]
                      + Substitute[((idx >> 4) & 3) + 8]
                      + Substitute[((idx & 255) >> 6) + 12];
                byte v = plain[pos];
                outBuf[pos] = (byte)(inv[((v >> 4) + b) & 15] * 16 + inv[((v & 15) + b) & 15]);
                pos++;
                idx++;
                return v;
            }
        }

        // ---------------- Pure C# LZ4 Block Codec ----------------
        private static byte[] Lz4Decompress(byte[] src, int offset, int srcLen, int uncompressedSize)
        {
            byte[] dst = new byte[uncompressedSize];
            int sp = offset;
            int send = offset + srcLen;
            int dp = 0;
            while (sp < send)
            {
                int token = src[sp++];
                int litLen = token >> 4;
                if (litLen == 15)
                {
                    byte b;
                    do { b = src[sp++]; litLen += b; } while (b == 255);
                }
                if (litLen > 0)
                {
                    Buffer.BlockCopy(src, sp, dst, dp, litLen);
                    sp += litLen;
                    dp += litLen;
                }
                if (sp >= send) break;
                int matchDist = src[sp] | (src[sp + 1] << 8);
                sp += 2;
                int matchLen = token & 0xF;
                if (matchLen == 15)
                {
                    byte b;
                    do { b = src[sp++]; matchLen += b; } while (b == 255);
                }
                matchLen += 4;
                int mp = dp - matchDist;
                for (int i = 0; i < matchLen; i++) dst[dp++] = dst[mp++];
            }
            if (dp != uncompressedSize)
                throw new InvalidDataException("LZ4 decompress size mismatch: " + dp + " != " + uncompressedSize);
            return dst;
        }

        private static byte[] Lz4CompressOptimal(byte[] src)
        {
            int len = src.Length;
            if (len == 0) return new byte[0];
            byte[] dst = new byte[len + (len / 255) + 32];
            int dp = 0;
            if (len < 13)
            {
                EmitLastLiterals(src, 0, len, dst, ref dp);
                byte[] small = new byte[dp];
                Buffer.BlockCopy(dst, 0, small, 0, dp);
                return small;
            }

            const int HashBits = 16;
            const int HashSize = 1 << HashBits;
            int[] head = new int[HashSize];
            for (int i = 0; i < HashSize; i++) head[i] = -1;
            int[] chain = new int[len];

            int[] mp = new int[len + 1];
            int[] lp = new int[len + 1];
            int[] ll = new int[len + 1];
            int[] bestFrom = new int[len + 1];
            int[] bestDist = new int[len + 1];
            bool[] bestWasLit = new bool[len + 1];
            for (int i = 1; i <= len; i++) { mp[i] = int.MaxValue / 2; lp[i] = int.MaxValue / 2; }
            mp[0] = 0;

            int mfLimit = len - 12;
            int matchLimit = len - 5;
            for (int i = 0; i < len; i++)
            {
                if (mp[i] < int.MaxValue / 2)
                {
                    int np = mp[i] + 2;
                    if (np < lp[i + 1] || (np == lp[i + 1] && 1 < ll[i + 1]))
                    {
                        lp[i + 1] = np;
                        ll[i + 1] = 1;
                    }
                }
                if (lp[i] < int.MaxValue / 2)
                {
                    int cLit = ll[i];
                    int step = 1 + ((cLit == 14 || (cLit > 14 && (cLit - 14) % 255 == 0)) ? 1 : 0);
                    int np = lp[i] + step;
                    int nLit = cLit + 1;
                    if (np < lp[i + 1] || (np == lp[i + 1] && nLit < ll[i + 1]))
                    {
                        lp[i + 1] = np;
                        ll[i + 1] = nLit;
                    }
                }

                if (i >= mfLimit) continue;
                uint w = BitConverter.ToUInt32(src, i);
                uint h = (w * 2654435761u) >> (32 - HashBits);
                int cand = head[h];
                chain[i] = cand;
                head[h] = i;

                int fromMatchCost = mp[i] + 3;
                int fromLitCost = lp[i] + 2;
                int baseMatchCost;
                bool useLit;
                if (fromLitCost <= fromMatchCost)
                {
                    baseMatchCost = fromLitCost;
                    useLit = true;
                }
                else
                {
                    baseMatchCost = fromMatchCost;
                    useLit = false;
                }
                if (baseMatchCost >= int.MaxValue / 2) continue;

                int minPos = Math.Max(0, i - 65535);
                int bestLen = 3;
                int maxM = matchLimit - i;
                while (cand >= minPos && bestLen < maxM)
                {
                    if (src[cand + bestLen] == src[i + bestLen] &&
                        src[cand + bestLen - 3] == src[i + bestLen - 3] &&
                        BitConverter.ToUInt32(src, cand) == w)
                    {
                        int m = 4;
                        while (m < maxM && src[cand + m] == src[i + m]) m++;
                        if (m > bestLen)
                        {
                            int off = i - cand;
                            for (int k = bestLen + 1; k <= m; k++)
                            {
                                int mlExtra = (k - 4 >= 15) ? (1 + (k - 4 - 15) / 255) : 0;
                                int np = baseMatchCost + mlExtra;
                                if (np < mp[i + k])
                                {
                                    mp[i + k] = np;
                                    bestFrom[i + k] = i;
                                    bestDist[i + k] = off;
                                    bestWasLit[i + k] = useLit;
                                }
                            }
                            bestLen = m;
                        }
                    }
                    cand = chain[cand];
                }
            }

            // Reconstruct optimal sequences backward from len -> 0
            // Each entry: { litStart, litLen, matchLen, matchDist }
            int lastLits = ll[len];
            var revSeqs = new List<int[]>();
            revSeqs.Add(new int[] { len - lastLits, lastLits, 0, 0 });
            int pos = len - lastLits;
            while (pos > 0)
            {
                int mStart = bestFrom[pos];
                int mLen = pos - mStart;
                int dist = bestDist[pos];
                int lLen = bestWasLit[pos] ? ll[mStart] : 0;
                int lStart = mStart - lLen;
                revSeqs.Add(new int[] { lStart, lLen, mLen, dist });
                pos = lStart;
            }

            for (int si = revSeqs.Count - 1; si >= 0; si--)
            {
                int[] sq = revSeqs[si];
                int lStart = sq[0], litLen = sq[1], mLen = sq[2], mDist = sq[3];
                if (mLen == 0)
                {
                    EmitLastLiterals(src, lStart, litLen, dst, ref dp);
                    break;
                }
                int tokenHigh = litLen >= 15 ? 15 : litLen;
                int encMatch = mLen - 4;
                int tokenLow = encMatch >= 15 ? 15 : encMatch;
                dst[dp++] = (byte)((tokenHigh << 4) | tokenLow);
                if (litLen >= 15)
                {
                    int rem = litLen - 15;
                    while (rem >= 255) { dst[dp++] = 255; rem -= 255; }
                    dst[dp++] = (byte)rem;
                }
                if (litLen > 0)
                {
                    Buffer.BlockCopy(src, lStart, dst, dp, litLen);
                    dp += litLen;
                }
                dst[dp++] = (byte)(mDist & 0xFF);
                dst[dp++] = (byte)(mDist >> 8);
                if (encMatch >= 15)
                {
                    int rem = encMatch - 15;
                    while (rem >= 255) { dst[dp++] = 255; rem -= 255; }
                    dst[dp++] = (byte)rem;
                }
            }

            byte[] res = new byte[dp];
            Buffer.BlockCopy(dst, 0, res, 0, dp);
            return res;
        }

        private static void EmitLastLiterals(byte[] src, int offset, int litLen, byte[] dst, ref int dp)
        {
            int tokenHigh = litLen >= 15 ? 15 : litLen;
            dst[dp++] = (byte)(tokenHigh << 4);
            if (litLen >= 15)
            {
                int rem = litLen - 15;
                while (rem >= 255) { dst[dp++] = 255; rem -= 255; }
                dst[dp++] = (byte)rem;
            }
            if (litLen > 0)
            {
                Buffer.BlockCopy(src, offset, dst, dp, litLen);
                dp += litLen;
            }
        }

        // ---------------- Unity TypeTree + SerializedFile Patcher ----------------
        private sealed class TTNode
        {
            public int Level;
            public string Type;
            public string Name;
            public int ByteSize;
            public int MetaFlag;
            public List<TTNode> Children = new List<TTNode>();
            public bool IsAligned { get { return (MetaFlag & 0x4000) != 0; } }
        }

        private static Dictionary<uint, string> BuildCommonStrings()
        {
            string[] strs = new string[]
            {
                "AABB","AnimationClip","AnimationCurve","AnimationState","Array","Base","BitField","bitset","bool","char",
                "ColorRGBA","Component","data","deque","double","dynamic_array","FastPropertyName","first","float","Font",
                "GameObject","Generic Mono","GradientNEW","GUID","GUIStyle","int","list","long long","map","Matrix4x4f",
                "MdFour","MonoBehaviour","MonoScript","m_ByteSize","m_Curve","m_EditorClassIdentifier","m_EditorHideFlags",
                "m_Enabled","m_ExtensionPtr","m_GameObject","m_Index","m_IsArray","m_IsStatic","m_MetaFlag","m_Name",
                "m_ObjectHideFlags","m_PrefabInternal","m_PrefabParentObject","m_Script","m_StaticEditorFlags","m_Type",
                "m_Version","Object","pair","PPtr<Component>","PPtr<GameObject>","PPtr<Material>","PPtr<MonoBehaviour>",
                "PPtr<MonoScript>","PPtr<Object>","PPtr<Prefab>","PPtr<Sprite>","PPtr<TextAsset>","PPtr<Texture>",
                "PPtr<Texture2D>","PPtr<Transform>","Prefab","Quaternionf","Rectf","RectInt","RectOffset","second","set",
                "short","size","SInt16","SInt32","SInt64","SInt8","staticvector","string","TextAsset","TextMesh","Texture",
                "Texture2D","Transform","TypelessData","UInt16","UInt32","UInt64","UInt8","unsigned int",
                "unsigned long long","unsigned short","vector","Vector2f","Vector3f","Vector4f",
                "m_ScriptingClassIdentifier","Gradient","Type*","int2_storage","int3_storage","BoundsInt",
                "m_CorrespondingSourceObject","m_PrefabInstance","m_PrefabAsset","FileSize","Hash128",
                "RenderingLayerMask","fixed_array","EntityId"
            };
            var d = new Dictionary<uint, string>();
            uint off = 0;
            foreach (string s in strs)
            {
                d[off] = s;
                off += (uint)Encoding.UTF8.GetByteCount(s) + 1u;
            }
            return d;
        }

        private static string ReadTTString(byte[] sb, uint val)
        {
            if ((val & 0x80000000u) == 0)
            {
                int off = (int)val;
                int e = off;
                while (e < sb.Length && sb[e] != 0) e++;
                return Encoding.UTF8.GetString(sb, off, e - off);
            }
            string common;
            return CommonStrings.TryGetValue(val & 0x7FFFFFFFu, out common) ? common : "";
        }

        private static TTNode ParseTypeTreeBlob(byte[] m, ref int p, int version)
        {
            int nodeCount = ReadI32LE(m, p); p += 4;
            int sbSize = ReadI32LE(m, p); p += 4;
            int nodeBytes = (version >= 19) ? 32 : 24;
            int nodesStart = p;
            p += nodeCount * nodeBytes;
            byte[] sb = new byte[sbSize];
            Buffer.BlockCopy(m, p, sb, 0, sbSize);
            p += sbSize;

            TTNode fakeRoot = new TTNode { Level = -1 };
            var stack = new Stack<TTNode>();
            stack.Push(fakeRoot);
            TTNode parent = fakeRoot;
            TTNode prev = fakeRoot;

            for (int i = 0; i < nodeCount; i++)
            {
                int np = nodesStart + i * nodeBytes;
                int lvl = m[np + 2];
                uint typeOff = ReadU32LE(m, np + 4);
                uint nameOff = ReadU32LE(m, np + 8);
                int byteSize = ReadI32LE(m, np + 12);
                int metaFlag = ReadI32LE(m, np + 20);
                var node = new TTNode
                {
                    Level = lvl,
                    Type = ReadTTString(sb, typeOff),
                    Name = ReadTTString(sb, nameOff),
                    ByteSize = byteSize,
                    MetaFlag = metaFlag
                };
                if (node.Level > prev.Level)
                {
                    stack.Push(parent);
                    parent = prev;
                }
                else if (node.Level < prev.Level)
                {
                    while (node.Level <= parent.Level) parent = stack.Pop();
                }
                parent.Children.Add(node);
                prev = node;
            }
            return fakeRoot.Children.Count > 0 ? fakeRoot.Children[0] : null;
        }

        private static bool TypeTreeHasDeblurKeys(TTNode root)
        {
            if (root == null) return false;
            var stack = new Stack<TTNode>();
            stack.Push(root);
            while (stack.Count > 0)
            {
                TTNode n = stack.Pop();
                if (!string.IsNullOrEmpty(n.Name) && AllKeys.Contains(n.Name)) return true;
                for (int i = n.Children.Count - 1; i >= 0; i--) stack.Push(n.Children[i]);
            }
            return false;
        }

        private static int PrimitiveFixedSize(string type)
        {
            switch (type)
            {
                case "SInt8":
                case "UInt8":
                case "char":
                case "bool":
                    return 1;
                case "short":
                case "SInt16":
                case "unsigned short":
                case "UInt16":
                    return 2;
                case "int":
                case "SInt32":
                case "unsigned int":
                case "UInt32":
                case "Type*":
                case "float":
                    return 4;
                case "long long":
                case "SInt64":
                case "unsigned long long":
                case "UInt64":
                case "FileSize":
                case "double":
                    return 8;
                default:
                    return -1;
            }
        }

        private static bool RewriteDeblurObject(TTNode node, byte[] src, ref int rp, int objStart, MemoryStream dst, ref bool changed, ref bool supported)
        {
            bool align = node.IsAligned;
            int primSize = PrimitiveFixedSize(node.Type);

            if (primSize > 0 && node.Children.Count == 0)
            {
                if (rp + primSize > src.Length) { supported = false; return false; }
                if (node.Type == "float" && Float0Keys.Contains(node.Name))
                {
                    float cur = BitConverter.ToSingle(src, rp);
                    if (cur != 0.0f) changed = true;
                    dst.Write(BitConverter.GetBytes(0.0f), 0, 4);
                }
                else if (node.Type == "float" && FloatN360Keys.Contains(node.Name))
                {
                    float cur = BitConverter.ToSingle(src, rp);
                    if (cur != -360.0f) changed = true;
                    dst.Write(BitConverter.GetBytes(-360.0f), 0, 4);
                }
                else if (node.Type == "float" && FloatN361Keys.Contains(node.Name))
                {
                    float cur = BitConverter.ToSingle(src, rp);
                    if (cur != -361.0f) changed = true;
                    dst.Write(BitConverter.GetBytes(-361.0f), 0, 4);
                }
                else if ((node.Type == "int" || node.Type == "SInt32") && Int0Keys.Contains(node.Name))
                {
                    int cur = BitConverter.ToInt32(src, rp);
                    if (cur != 0) changed = true;
                    dst.Write(BitConverter.GetBytes(0), 0, 4);
                }
                else
                {
                    dst.Write(src, rp, primSize);
                }
                rp += primSize;
            }
            else if (node.Type == "string")
            {
                int strLen = ReadI32LE(src, rp);
                rp += 4;
                if (strLen < 0 || rp + strLen > src.Length) { supported = false; return false; }
                dst.Write(BitConverter.GetBytes(strLen), 0, 4);
                dst.Write(src, rp, strLen);
                rp += strLen;
                int pad = (4 - (strLen & 3)) & 3;
                for (int i = 0; i < pad; i++) dst.WriteByte(0);
                rp += pad;
                // Unity TypeTreeHelper aligns string after reading aligned_string if align flag set
            }
            else if (node.Type == "TypelessData")
            {
                int len = ReadI32LE(src, rp); rp += 4;
                if (len < 0 || rp + len > src.Length) { supported = false; return false; }
                dst.Write(BitConverter.GetBytes(len), 0, 4);
                dst.Write(src, rp, len);
                rp += len;
            }
            else if (node.Type == "ReferencedObject" || node.Type == "ManagedReferencesRegistry")
            {
                supported = false;
                return false;
            }
            else if (node.Children.Count > 0 && node.Children[0].Type == "Array")
            {
                TTNode arrNode = node.Children[0];
                if (arrNode.IsAligned) align = true;
                int arrLen = ReadI32LE(src, rp); rp += 4;
                if (arrLen < 0) { supported = false; return false; }
                TTNode subType = arrNode.Children[1];

                if (node.Name == "hidenFx" && arrLen > 0)
                {
                    // Skip all elements in src and write count = 0 to dst
                    using (var sink = new MemoryStream())
                    {
                        bool dummyChanged = false;
                        for (int i = 0; i < arrLen; i++)
                        {
                            if (!RewriteDeblurObject(subType, src, ref rp, objStart, sink, ref dummyChanged, ref supported))
                                return false;
                        }
                    }
                    dst.Write(BitConverter.GetBytes(0), 0, 4);
                    changed = true;
                }
                else
                {
                    dst.Write(BitConverter.GetBytes(arrLen), 0, 4);
                    for (int i = 0; i < arrLen; i++)
                    {
                        if (!RewriteDeblurObject(subType, src, ref rp, objStart, dst, ref changed, ref supported))
                            return false;
                    }
                }
                if (subType.IsAligned)
                {
                    int srcOff = (4 - ((rp - objStart) & 3)) & 3;
                    rp += srcOff;
                    int dstOff = (4 - ((int)dst.Length & 3)) & 3;
                    for (int i = 0; i < dstOff; i++) dst.WriteByte(0);
                }
            }
            else
            {
                foreach (TTNode child in node.Children)
                {
                    if (!RewriteDeblurObject(child, src, ref rp, objStart, dst, ref changed, ref supported))
                        return false;
                }
            }

            if (align)
            {
                int srcPad = (4 - ((rp - objStart) & 3)) & 3;
                rp += srcPad;
                int dstPad = (4 - ((int)dst.Length & 3)) & 3;
                for (int i = 0; i < dstPad; i++) dst.WriteByte(0);
            }
            return true;
        }

        private static byte[] TryPatchSerializedFile(byte[] sfBytes, out bool modified)
        {
            modified = false;
            if (sfBytes.Length < 48) return sfBytes;
            uint sfVer = ReadU32BE(sfBytes, 8);
            if (sfVer < 22) return sfBytes; // all Azur Promilia files are v22
            bool bigEndian = sfBytes[16] != 0;
            if (bigEndian) return sfBytes;

            uint metaSize = ReadU32BE(sfBytes, 20);
            long fileSize = ReadI64BE(sfBytes, 24);
            long dataOffset = ReadI64BE(sfBytes, 32);

            int p = 48;
            int uverEnd = ReadCStringEnd(sfBytes, p); p = uverEnd + 1;
            p += 4; // targetPlatform
            bool enableTypeTree = sfBytes[p++] != 0;
            if (!enableTypeTree) return sfBytes;

            int typeCount = ReadI32LE(sfBytes, p); p += 4;
            TTNode[] typeRoots = new TTNode[typeCount];
            bool[] typeDeblur = new bool[typeCount];
            bool anyTypeHit = false;
            for (int ti = 0; ti < typeCount; ti++)
            {
                int classId = ReadI32LE(sfBytes, p); p += 4;
                p += 1 + 2; // is_stripped(1) + script_type_index(2)
                if (classId == 114) p += 16; // script_id Hash128
                p += 16; // old_type_hash Hash128
                TTNode root = ParseTypeTreeBlob(sfBytes, ref p, (int)sfVer);
                int depCount = ReadI32LE(sfBytes, p); p += 4;
                p += depCount * 4;
                typeRoots[ti] = root;
                if (classId == 114 && TypeTreeHasDeblurKeys(root))
                {
                    typeDeblur[ti] = true;
                    anyTypeHit = true;
                }
            }
            if (!anyTypeHit) return sfBytes;

            int objCount = ReadI32LE(sfBytes, p); p += 4;
            // Align to 4 before first ObjectInfo? Note: ObjectReader aligns BEFORE reading path_id
            int objTableStart = p;
            int[] objEntryPos = new int[objCount];
            long[] objByteStart = new long[objCount];
            uint[] objByteSize = new uint[objCount];
            int[] objTypeId = new int[objCount];
            bool anyObjHit = false;

            for (int oi = 0; oi < objCount; oi++)
            {
                p = (p + 3) & ~3;
                objEntryPos[oi] = p;
                // path_id(8) + byte_start(8) + byte_size(4) + type_id(4) = 24 bytes
                long bStart = ReadI64LE(sfBytes, p + 8);
                uint bSize = ReadU32LE(sfBytes, p + 16);
                int tId = ReadI32LE(sfBytes, p + 20);
                objByteStart[oi] = bStart;
                objByteSize[oi] = bSize;
                objTypeId[oi] = tId;
                if (tId >= 0 && tId < typeCount && typeDeblur[tId]) anyObjHit = true;
                p += 24;
            }
            if (!anyObjHit) return sfBytes;

            // Patch objects (copy original slices except modified MonoBehaviours)
            byte[][] newPayloads = new byte[objCount][];
            bool anySizeDelta = false;
            bool anyGrew = false;
            for (int oi = 0; oi < objCount; oi++)
            {
                int absStart = (int)(dataOffset + objByteStart[oi]);
                int absLen = (int)objByteSize[oi];
                int tId = objTypeId[oi];
                if (tId >= 0 && tId < typeCount && typeDeblur[tId])
                {
                    int rp = absStart;
                    bool objChanged = false;
                    bool supported = true;
                    using (var ms = new MemoryStream(absLen))
                    {
                        if (RewriteDeblurObject(typeRoots[tId], sfBytes, ref rp, absStart, ms, ref objChanged, ref supported)
                            && supported && (rp - absStart) == absLen && objChanged)
                        {
                            newPayloads[oi] = ms.ToArray();
                            modified = true;
                            if (newPayloads[oi].Length != absLen) anySizeDelta = true;
                            if (newPayloads[oi].Length > absLen) anyGrew = true;
                            continue;
                        }
                    }
                }
                newPayloads[oi] = null;
            }
            if (!modified) return sfBytes;

            if (!anySizeDelta || !anyGrew)
            {
                // Keep every object at its exact original offset (shrunk objects zero trailing slack & update ObjectInfo.byteSize).
                byte[] resInPlace = new byte[sfBytes.Length];
                Buffer.BlockCopy(sfBytes, 0, resInPlace, 0, sfBytes.Length);
                for (int oi = 0; oi < objCount; oi++)
                {
                    if (newPayloads[oi] == null) continue;
                    int pos = (int)(dataOffset + objByteStart[oi]);
                    int origSz = (int)objByteSize[oi];
                    int newSz = newPayloads[oi].Length;
                    Buffer.BlockCopy(newPayloads[oi], 0, resInPlace, pos, newSz);
                    for (int k = newSz; k < origSz; k++) resInPlace[pos + k] = 0;
                    if (newSz != origSz)
                    {
                        byte[] szBytes = BitConverter.GetBytes((uint)newSz);
                        Buffer.BlockCopy(szBytes, 0, resInPlace, objEntryPos[oi] + 16, 4);
                    }
                }
                return resInPlace;
            }

            // Rebuild data section sorted by original byteStart (or in table order, preserving 8-byte alignment)
            int[] order = new int[objCount];
            for (int oi = 0; oi < objCount; oi++) order[oi] = oi;
            Array.Sort(order, (a, b) => objByteStart[a].CompareTo(objByteStart[b]));

            byte[] outPrefix = new byte[dataOffset];
            Buffer.BlockCopy(sfBytes, 0, outPrefix, 0, (int)dataOffset);
            using (var dataStream = new MemoryStream())
            {
                for (int idx = 0; idx < objCount; idx++)
                {
                    int oi = order[idx];
                    // Align to 8 bytes between objects
                    while ((dataStream.Length & 7L) != 0) dataStream.WriteByte(0);
                    long relOff = dataStream.Length;
                    byte[] payload = newPayloads[oi];
                    int sz;
                    if (payload != null)
                    {
                        dataStream.Write(payload, 0, payload.Length);
                        sz = payload.Length;
                    }
                    else
                    {
                        sz = (int)objByteSize[oi];
                        dataStream.Write(sfBytes, (int)(dataOffset + objByteStart[oi]), sz);
                    }
                    // Update ObjectInfo entry in outPrefix
                    int ep = objEntryPos[oi];
                    byte[] offBytes = BitConverter.GetBytes(relOff);
                    byte[] szBytes = BitConverter.GetBytes((uint)sz);
                    Buffer.BlockCopy(offBytes, 0, outPrefix, ep + 8, 8);
                    Buffer.BlockCopy(szBytes, 0, outPrefix, ep + 16, 4);
                }
                long newFileSize = dataOffset + dataStream.Length;
                WriteU64BE(outPrefix, 24, (ulong)newFileSize);
                byte[] res = new byte[newFileSize];
                Buffer.BlockCopy(outPrefix, 0, res, 0, (int)dataOffset);
                byte[] dBytes = dataStream.ToArray();
                Buffer.BlockCopy(dBytes, 0, res, (int)dataOffset, dBytes.Length);
                return res;
            }
        }

        // ---------------- UnityFS Segment Walker & Repacker ----------------
        private static byte[] TryPatchUnityFSSegment(byte[] seg, byte[] aesKey, out bool hit, out bool overflow)
        {
            hit = false;
            overflow = false;
            int slot = seg.Length;
            int p = 0;
            int sigEnd = ReadCStringEnd(seg, p);
            string sig = Encoding.ASCII.GetString(seg, p, sigEnd - p);
            if (sig != "UnityFS") return null;
            p = sigEnd + 1 + 4; // skip version(4)
            p = ReadCStringEnd(seg, p) + 1; // version_player
            p = ReadCStringEnd(seg, p) + 1; // version_engine

            int hp = p;
            long size = ReadI64BE(seg, p); p += 8;
            int cs = (int)ReadU32BE(seg, p); p += 4;
            int us = (int)ReadU32BE(seg, p); p += 4;
            uint fl = ReadU32BE(seg, p); p += 4;
            int he = p;

            ManjuuDecryptor dec = null;
            int ep = he;
            if ((fl & 0x400u) != 0)
                dec = ManjuuDecryptor.Parse(seg, he, aesKey, out ep);

            int start = (ep + 15) & ~15;
            int ciOff = ((fl & 128u) != 0) ? (int)(size - cs) : start;
            int blocksStart = ((fl & 128u) != 0) ? start : start + cs;
            if ((fl & 512u) != 0) blocksStart = (blocksStart + 15) & ~15;

            byte[] info;
            uint infoComp = fl & 0x3Fu;
            if (infoComp == 0)
            {
                info = new byte[us];
                Buffer.BlockCopy(seg, ciOff, info, 0, us);
            }
            else if (infoComp == 2 || infoComp == 3)
            {
                info = Lz4Decompress(seg, ciOff, cs, us);
            }
            else
            {
                return null;
            }

            // Parse blocksInfo
            int ip = 16; // skip uncompressedDataHash
            int blockCount = (int)ReadU32BE(info, ip); ip += 4;
            int[] blkU = new int[blockCount];
            int[] blkC = new int[blockCount];
            ushort[] blkF = new ushort[blockCount];
            int totalPlain = 0;
            for (int i = 0; i < blockCount; i++)
            {
                blkU[i] = (int)ReadU32BE(info, ip);
                blkC[i] = (int)ReadU32BE(info, ip + 4);
                blkF[i] = ReadU16BE(info, ip + 8);
                totalPlain += blkU[i];
                ip += 10;
            }
            int dirInfoStart = ip;
            int dirCount = (int)ReadU32BE(info, ip); ip += 4;
            long[] dirOff = new long[dirCount];
            long[] dirSize = new long[dirCount];
            uint[] dirFlags = new uint[dirCount];
            string[] dirPath = new string[dirCount];
            for (int i = 0; i < dirCount; i++)
            {
                dirOff[i] = ReadI64BE(info, ip);
                dirSize[i] = ReadI64BE(info, ip + 8);
                dirFlags[i] = ReadU32BE(info, ip + 16);
                ip += 20;
                int pe = ReadCStringEnd(info, ip);
                dirPath[i] = Encoding.UTF8.GetString(info, ip, pe - ip);
                ip = pe + 1;
            }

            // Decompress (+ decrypt) all blocks into plainStream while tracking original block spans
            byte[] plainStream = new byte[totalPlain];
            int[] origBlkOff = new int[blockCount];
            int[] origPlainOff = new int[blockCount];
            int bp = blocksStart;
            int pp = 0;
            for (int i = 0; i < blockCount; i++)
            {
                origBlkOff[i] = bp;
                origPlainOff[i] = pp;
                byte[] blkBytes = seg;
                int blkOff = bp;
                if ((blkF[i] & 0x100) != 0)
                {
                    if (dec == null) return null;
                    blkBytes = dec.DecryptBlock(seg, bp, blkC[i], i);
                    blkOff = 0;
                }
                uint cType = (uint)(blkF[i] & 0x3F);
                if (cType == 0)
                {
                    Buffer.BlockCopy(blkBytes, blkOff, plainStream, pp, blkU[i]);
                }
                else if (cType == 2 || cType == 3)
                {
                    byte[] d = Lz4Decompress(blkBytes, blkOff, blkC[i], blkU[i]);
                    Buffer.BlockCopy(d, 0, plainStream, pp, d.Length);
                }
                else
                {
                    return null;
                }
                bp += blkC[i];
                pp += blkU[i];
            }

            // Patch SerializedFile entries inside plainStream
            bool anySfMod = false;
            var newFiles = new byte[dirCount][];
            for (int i = 0; i < dirCount; i++)
            {
                byte[] fSlice = new byte[(int)dirSize[i]];
                Buffer.BlockCopy(plainStream, (int)dirOff[i], fSlice, 0, fSlice.Length);
                if ((dirFlags[i] & 4u) != 0)
                {
                    bool sfMod;
                    byte[] patchedSf = TryPatchSerializedFile(fSlice, out sfMod);
                    if (sfMod) anySfMod = true;
                    newFiles[i] = patchedSf;
                }
                else
                {
                    newFiles[i] = fSlice;
                }
            }
            if (!anySfMod) return null;
            hit = true;

            // Rebuild plainStream and update directory offsets/sizes
            byte[] newPlain;
            byte[] newDirBytes;
            using (var pms = new MemoryStream())
            using (var dms = new MemoryStream())
            {
                byte[] cntB = new byte[4]; WriteU32BE(cntB, 0, (uint)dirCount);
                dms.Write(cntB, 0, 4);
                byte[] tmp8 = new byte[8];
                byte[] tmp4 = new byte[4];
                for (int i = 0; i < dirCount; i++)
                {
                    long offVal = pms.Length;
                    byte[] fb = newFiles[i];
                    long szVal = fb.Length;
                    pms.Write(fb, 0, fb.Length);

                    WriteU64BE(tmp8, 0, (ulong)offVal); dms.Write(tmp8, 0, 8);
                    WriteU64BE(tmp8, 0, (ulong)szVal); dms.Write(tmp8, 0, 8);
                    WriteU32BE(tmp4, 0, dirFlags[i]); dms.Write(tmp4, 0, 4);
                    byte[] pathB = Encoding.UTF8.GetBytes(dirPath[i]);
                    dms.Write(pathB, 0, pathB.Length);
                    dms.WriteByte(0);
                }
                newPlain = pms.ToArray();
                newDirBytes = dms.ToArray();
            }

            // Compress only changed chunks; copy untouched chunks directly from original segment!
            const int BlockSize = 131072;
            var compBlocks = new List<byte[]>();
            var blkMetaU = new List<int>();
            var blkMetaC = new List<int>();
            var blkMetaF = new List<ushort>();
            int biIdx = 0;
            for (int off = 0; off < newPlain.Length; off += BlockSize)
            {
                int chunkLen = Math.Min(BlockSize, newPlain.Length - off);
                bool canReuseOrig = newPlain.Length == totalPlain
                    && biIdx < blockCount
                    && origPlainOff[biIdx] == off
                    && blkU[biIdx] == chunkLen;
                if (canReuseOrig)
                {
                    for (int k = 0; k < chunkLen; k++)
                    {
                        if (newPlain[off + k] != plainStream[off + k]) { canReuseOrig = false; break; }
                    }
                }
                if (canReuseOrig)
                {
                    byte[] origBlk = new byte[blkC[biIdx]];
                    Buffer.BlockCopy(seg, origBlkOff[biIdx], origBlk, 0, blkC[biIdx]);
                    compBlocks.Add(origBlk);
                    blkMetaU.Add(blkU[biIdx]);
                    blkMetaC.Add(blkC[biIdx]);
                    blkMetaF.Add(blkF[biIdx]);
                    biIdx++;
                    continue;
                }

                byte[] chunk = new byte[chunkLen];
                Buffer.BlockCopy(newPlain, off, chunk, 0, chunkLen);
                byte[] comp = Lz4CompressOptimal(chunk);
                if (comp.Length >= chunkLen)
                {
                    compBlocks.Add(chunk);
                    blkMetaU.Add(chunkLen);
                    blkMetaC.Add(chunkLen);
                    blkMetaF.Add(0);
                }
                else
                {
                    byte[] encBlk = (dec != null) ? dec.EncryptBlock(comp, biIdx) : comp;
                    compBlocks.Add(encBlk);
                    blkMetaU.Add(chunkLen);
                    blkMetaC.Add(encBlk.Length);
                    blkMetaF.Add((ushort)(dec != null ? 0x103 : 0x03));
                }
                biIdx++;
            }

            // Build new blocksInfo
            byte[] ni;
            using (var ims = new MemoryStream())
            {
                byte[] hashZero = new byte[16];
                Buffer.BlockCopy(info, 0, hashZero, 0, 16);
                ims.Write(hashZero, 0, 16);
                byte[] b4 = new byte[4]; WriteU32BE(b4, 0, (uint)compBlocks.Count); ims.Write(b4, 0, 4);
                byte[] b2 = new byte[2];
                for (int i = 0; i < compBlocks.Count; i++)
                {
                    WriteU32BE(b4, 0, (uint)blkMetaU[i]); ims.Write(b4, 0, 4);
                    WriteU32BE(b4, 0, (uint)blkMetaC[i]); ims.Write(b4, 0, 4);
                    WriteU16BE(b2, 0, blkMetaF[i]); ims.Write(b2, 0, 2);
                }
                ims.Write(newDirBytes, 0, newDirBytes.Length);
                ni = ims.ToArray();
            }

            byte[] ci = Lz4CompressOptimal(ni);
            uint outFlags = dec != null ? 0x643u : 0x243u;
            if (ci.Length >= ni.Length)
            {
                ci = ni;
                outFlags = dec != null ? 0x640u : 0x240u;
            }

            byte[] outSeg = new byte[slot];
            int wp = 0;
            Buffer.BlockCopy(seg, 0, outSeg, 0, he);
            wp = he;
            WriteU64BE(outSeg, hp, (ulong)slot);
            WriteU32BE(outSeg, hp + 8, (uint)ci.Length);
            WriteU32BE(outSeg, hp + 12, (uint)ni.Length);
            WriteU32BE(outSeg, hp + 16, outFlags);

            if (dec != null)
            {
                Buffer.BlockCopy(dec.RawHeader, 0, outSeg, wp, dec.RawHeader.Length);
                wp += dec.RawHeader.Length;
            }
            int freePos = wp;
            int pad0 = ((wp + 15) & ~15) - wp;
            wp += pad0;

            int ciAlignedEnd = (wp + ci.Length + 15) & ~15;
            long totalBlocksBytes = 0;
            foreach (byte[] cb in compBlocks) totalBlocksBytes += cb.Length;
            long actualEnd = ciAlignedEnd + totalBlocksBytes;
            if (actualEnd > slot)
            {
                overflow = true;
                return null;
            }

            Buffer.BlockCopy(ci, 0, outSeg, wp, ci.Length);
            wp = ciAlignedEnd;
            foreach (byte[] cb in compBlocks)
            {
                Buffer.BlockCopy(cb, 0, outSeg, wp, cb.Length);
                wp += cb.Length;
            }

            int crcPos = (pad0 >= 4) ? freePos : ((slot - wp >= 4) ? wp : -1);
            if (crcPos < 0 || !PatchSegmentCrc32(outSeg, crcPos, ComputeCrc32(seg, 0, slot)))
            {
                overflow = true;
                return null;
            }
            return outSeg;
        }

        public static byte[] PatchPackBytes(byte[] srcPack, byte[] aesKey, out int patchedSegments, out int skippedOverflow)
        {
            patchedSegments = 0;
            skippedOverflow = 0;
            byte[] outPack = new byte[srcPack.Length];
            Buffer.BlockCopy(srcPack, 0, outPack, 0, srcPack.Length);

            int p = 0;
            int n = srcPack.Length;
            while (p + 32 <= n)
            {
                bool isUnityFs = true;
                byte[] magic = Encoding.ASCII.GetBytes("UnityFS");
                for (int k = 0; k < magic.Length; k++)
                {
                    if (srcPack[p + k] != magic[k]) { isUnityFs = false; break; }
                }
                if (!isUnityFs) break;

                int q = p + 12;
                for (int k = 0; k < 2; k++)
                {
                    while (q < n && srcPack[q] != 0) q++;
                    q++;
                }
                if (q + 8 > n) break;
                long segSize = ReadI64BE(srcPack, q);
                if (segSize <= 0 || p + segSize > n) break;

                byte[] segSlice = new byte[(int)segSize];
                Buffer.BlockCopy(srcPack, p, segSlice, 0, (int)segSize);
                bool hit, overflow;
                byte[] patchedSeg = TryPatchUnityFSSegment(segSlice, aesKey, out hit, out overflow);
                if (hit)
                {
                    if (overflow || patchedSeg == null)
                    {
                        skippedOverflow++;
                    }
                    else
                    {
                        Buffer.BlockCopy(patchedSeg, 0, outPack, p, (int)segSize);
                        patchedSegments++;
                    }
                }
                p += (int)segSize;
            }
            return outPack;
        }

        // ---------------- Public Apply / Restore / Status API ----------------
        private static string GetBackupRoot(string dataRoot)
        {
            return Path.Combine(dataRoot, ".vi-dynamic-deblur-backup");
        }

        private static string GetStatePath(string dataRoot)
        {
            return Path.Combine(dataRoot, ".vi-dynamic-deblur-state.json");
        }

        private static string Sha256File(string path)
        {
            using (var sha = SHA256.Create())
            using (var fs = File.OpenRead(path))
            {
                byte[] h = sha.ComputeHash(fs);
                var sb = new StringBuilder(h.Length * 2);
                foreach (byte b in h) sb.Append(b.ToString("x2"));
                return sb.ToString();
            }
        }

        private static string Sha256Bytes(byte[] data)
        {
            using (var sha = SHA256.Create())
            {
                byte[] h = sha.ComputeHash(data);
                var sb = new StringBuilder(h.Length * 2);
                foreach (byte b in h) sb.Append(b.ToString("x2"));
                return sb.ToString();
            }
        }

        public static string CheckDynamicDeblurStatus(string dataRoot)
        {
            try
            {
                if (string.IsNullOrEmpty(dataRoot) || !Directory.Exists(dataRoot)) return null;
                string stPath = GetStatePath(dataRoot);
                if (!File.Exists(stPath)) return null;
                var st = Json.Deserialize<Dictionary<string, object>>(File.ReadAllText(stPath, Encoding.UTF8));
                var files = st != null && st.ContainsKey("files") ? st["files"] as System.Collections.ArrayList : null;
                if (files == null || files.Count == 0) return null;
                int on = 0, tot = files.Count;
                foreach (object item in files)
                {
                    var d = item as Dictionary<string, object>;
                    if (d == null) continue;
                    string rel = Convert.ToString(d["relative_path"]);
                    string tgtSha = Convert.ToString(d["target_sha256"]);
                    string p = Path.Combine(dataRoot, rel.Replace('/', Path.DirectorySeparatorChar));
                    if (File.Exists(p) && string.Equals(Sha256File(p), tgtSha, StringComparison.OrdinalIgnoreCase))
                        on++;
                }
                if (on == tot) return string.Format("Đang BẬT (Động {0}/{1})", on, tot);
                if (on == 0) return string.Format("Đang TẮT (Động 0/{0})", tot);
                return string.Format("Bật dở dang (Động {0}/{1})", on, tot);
            }
            catch { return null; }
        }

        public static DynamicDeblurResult ApplyDynamicDeblur(string gameDir, string dataRoot, Action<string> log)
        {
            byte[] aesKey = EnsureKeyLoaded();
            string detectedVer;
            List<string> rels = FindTargetPcPackRelatives(dataRoot, out detectedVer);
            if (rels.Count == 0)
                throw new Exception("Khong tim thay file .r nao chua thiet lap Uncensored trong " + dataRoot);

            if (log != null)
                log(string.Format("[Dynamic Uncensored] Phát hiện resource #{0} — tìm thấy {1} pack cần xử lý...", detectedVer, rels.Count));

            string bkRoot = GetBackupRoot(dataRoot);
            Directory.CreateDirectory(bkRoot);
            var stateFiles = new List<Dictionary<string, object>>();
            var res = new DynamicDeblurResult { ResourceVersion = detectedVer, TargetPacks = rels.Count };

            foreach (string rel in rels)
            {
                string target = Path.Combine(dataRoot, rel.Replace('/', Path.DirectorySeparatorChar));
                string bk = Path.Combine(bkRoot, rel.Replace('/', Path.DirectorySeparatorChar));
                string bkDir = Path.GetDirectoryName(bk);
                if (!Directory.Exists(bkDir)) Directory.CreateDirectory(bkDir);

                byte[] srcBytes = File.Exists(bk) ? File.ReadAllBytes(bk) : File.ReadAllBytes(target);
                uint origCrc = ComputeCrc32(srcBytes, 0, srcBytes.Length);
                string origSha = Sha256Bytes(srcBytes);

                int segDone, segOver;
                byte[] outBytes = PatchPackBytes(srcBytes, aesKey, out segDone, out segOver);
                res.SkippedOverflow += segOver;

                if (segDone == 0)
                    continue;

                if (outBytes.Length != srcBytes.Length || ComputeCrc32(outBytes, 0, outBytes.Length) != origCrc)
                    throw new Exception("Kiem tra size/CRC32 sau patch dong that bai: " + rel);

                if (!File.Exists(bk))
                {
                    string tmpBk = bk + ".tmp-" + Guid.NewGuid().ToString("N");
                    File.WriteAllBytes(tmpBk, srcBytes);
                    File.Move(tmpBk, bk);
                }

                string tgtSha = Sha256Bytes(outBytes);
                if (!string.Equals(Sha256File(target), tgtSha, StringComparison.OrdinalIgnoreCase))
                {
                    string tmp = target + ".vi-deblur-tmp-" + Guid.NewGuid().ToString("N");
                    File.WriteAllBytes(tmp, outBytes);
                    if (File.Exists(target)) File.Delete(target);
                    File.Move(tmp, target);
                }

                res.PatchedPacks++;
                res.PatchedSegments += segDone;
                stateFiles.Add(new Dictionary<string, object>
                {
                    { "relative_path", rel },
                    { "size", outBytes.Length },
                    { "crc32", origCrc },
                    { "source_sha256", origSha },
                    { "target_sha256", tgtSha }
                });
                if (log != null)
                    log(string.Format("[Dynamic Uncensored] Đã patch {0} ({1} segment, CRC32 khớp 100%).", rel, segDone));
            }

            if (res.PatchedPacks == 0)
                throw new Exception("Khong co pack nao duoc patch (da bat hoac khong tim thay MonoBehaviour muc tieu).");

            var stateObj = new Dictionary<string, object>
            {
                { "format", 1 },
                { "mode", "dynamic_deblur" },
                { "resource_version", detectedVer },
                { "updated_utc", DateTime.UtcNow.ToString("o") },
                { "files", stateFiles }
            };
            File.WriteAllText(GetStatePath(dataRoot), Json.Serialize(stateObj), new UTF8Encoding(false));
            return res;
        }

        public static int RestoreDynamicDeblur(string gameDir, string dataRoot, Action<string> log)
        {
            string stPath = GetStatePath(dataRoot);
            if (!File.Exists(stPath)) return 0;
            var st = Json.Deserialize<Dictionary<string, object>>(File.ReadAllText(stPath, Encoding.UTF8));
            var files = st != null && st.ContainsKey("files") ? st["files"] as System.Collections.ArrayList : null;
            string bkRoot = GetBackupRoot(dataRoot);
            int restored = 0;

            if (files != null)
            {
                foreach (object item in files)
                {
                    var d = item as Dictionary<string, object>;
                    if (d == null) continue;
                    string rel = Convert.ToString(d["relative_path"]);
                    string srcSha = Convert.ToString(d["source_sha256"]);
                    string target = Path.Combine(dataRoot, rel.Replace('/', Path.DirectorySeparatorChar));
                    string bk = Path.Combine(bkRoot, rel.Replace('/', Path.DirectorySeparatorChar));
                    if (!File.Exists(bk))
                        throw new FileNotFoundException("Thieu file sao luu deblur dong: " + bk);
                    if (!string.Equals(Sha256File(bk), srcSha, StringComparison.OrdinalIgnoreCase))
                        throw new InvalidDataException("File sao luu deblur dong bi hong: " + bk);

                    if (!File.Exists(target) || !string.Equals(Sha256File(target), srcSha, StringComparison.OrdinalIgnoreCase))
                    {
                        string tmp = target + ".vi-deblur-rest-" + Guid.NewGuid().ToString("N");
                        File.Copy(bk, tmp, true);
                        if (File.Exists(target)) File.Delete(target);
                        File.Move(tmp, target);
                        restored++;
                    }
                    if (log != null) log("[Dynamic Uncensored] Đã khôi phục: " + rel);
                }
            }
            try { File.Delete(stPath); } catch { }
            return restored;
        }
    }
}
