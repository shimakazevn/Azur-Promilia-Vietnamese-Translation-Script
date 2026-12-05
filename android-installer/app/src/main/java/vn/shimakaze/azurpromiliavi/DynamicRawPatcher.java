package vn.shimakaze.azurpromiliavi;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.CRC32;
import java.util.zip.GZIPInputStream;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Version-independent VStringPool + Language Table dynamic patcher (pure JDK/Android stdlib, no UnityPy).
 */
final class DynamicRawPatcher {

    static final class PatchResult {
        final int totalRows;
        final int translatedRows;
        final int poolSize;
        final long poolCrc32;
        final String poolSha256;
        final int tableSize;
        final long tableCrc32;
        final String tableSha256;
        final int swapsApplied;

        PatchResult(int totalRows, int translatedRows,
                    int poolSize, long poolCrc32, String poolSha256,
                    int tableSize, long tableCrc32, String tableSha256, int swapsApplied) {
            this.totalRows = totalRows;
            this.translatedRows = translatedRows;
            this.poolSize = poolSize;
            this.poolCrc32 = poolCrc32;
            this.poolSha256 = poolSha256;
            this.tableSize = tableSize;
            this.tableCrc32 = tableCrc32;
            this.tableSha256 = tableSha256;
            this.swapsApplied = swapsApplied;
        }
    }

    private static final byte[] MMAP_MAGIC = new byte[]{0x01, 0x00, 0x00, 0x00, 0x10, 0x10, 0x00, 0x00};

    // NOTE: The MMap AES key (32 bytes) + IV (16 bytes) are NOT stored in
    // source control. They are loaded at runtime from a ".env" file:
    //   MMAP_KEY=<base64 of 32-byte key>
    //   MMAP_IV=<base64 of 16-byte IV>
    // The build bundles this file in the app assets; it is never committed.
    private static byte[] mmapKey;
    private static byte[] mmapIv;

    // Load the key from raw bytes (e.g. decoded from a .env file).
    // Call once at startup, before any patching.
    public static synchronized void setKey(byte[] key, byte[] iv) {
        if (key == null || key.length != 32) throw new IllegalArgumentException("MMap key must be 32 bytes");
        if (iv == null || iv.length != 16) throw new IllegalArgumentException("MMap IV must be 16 bytes");
        mmapKey = key.clone();
        mmapIv = iv.clone();
    }

    // Parse a .env text (lines MMAP_KEY=<base64> and MMAP_IV=<base64>).
    public static synchronized void loadEnv(String envText) throws IOException {
        String keyB64 = null;
        String ivB64 = null;
        for (String rawLine : envText.split("\n")) {
            String line = rawLine.trim();
            if (line.startsWith("MMAP_KEY=")) keyB64 = line.substring("MMAP_KEY=".length()).trim();
            else if (line.startsWith("MMAP_IV=")) ivB64 = line.substring("MMAP_IV=".length()).trim();
        }
        if (keyB64 == null || keyB64.isEmpty() || ivB64 == null || ivB64.isEmpty())
            throw new IOException(".env thieu MMAP_KEY hoac MMAP_IV (base64).");
        byte[] key = android.util.Base64.decode(keyB64, android.util.Base64.DEFAULT);
        byte[] iv = android.util.Base64.decode(ivB64, android.util.Base64.DEFAULT);
        if (key.length != 32 || iv.length != 16)
            throw new IOException("MMAP_KEY phai giai ma ra 32 byte, MMAP_IV ra 16 byte.");
        mmapKey = key;
        mmapIv = iv;
    }

    // Load the key from a .env file.
    public static synchronized void loadEnvFile(File f) throws IOException {
        byte[] all = readAllBytesFromFile(f);
        loadEnv(new String(all, StandardCharsets.UTF_8));
    }

    private static synchronized void ensureKeyLoaded() throws IOException {
        if (mmapKey != null && mmapIv != null) return;
        throw new IOException("Thieu key giai ma (.env chua MMAP_KEY/MMAP_IV base64). App phai goi setKey/loadEnv luc khoi dong; file nay khong dua len git.");
    }

    private static final int[] POOL_CAPACITIES = new int[]{
            1048573, 786433, 524287, 393209, 262139, 196597, 131071, 65521
    };

    private static final long[] CRC_TABLE = buildCrcTable();
    private static final GF2Mat MATRIX_T = buildMatrixT();
    private static final long[] BASE_COLS = buildBaseCols();

    private DynamicRawPatcher() {
    }

    private static final class GF2Mat {
        final long[] cols;

        GF2Mat(long[] cols) {
            this.cols = cols;
        }

        static GF2Mat identity() {
            long[] c = new long[32];
            for (int i = 0; i < 32; i++) c[i] = 1L << i;
            return new GF2Mat(c);
        }

        long apply(long v) {
            long r = 0L;
            long rem = v & 0xFFFFFFFFL;
            for (int i = 0; rem != 0L; i++, rem >>>= 1) {
                if ((rem & 1L) != 0L) r ^= cols[i];
            }
            return r & 0xFFFFFFFFL;
        }

        GF2Mat mul(GF2Mat other) {
            long[] c = new long[32];
            for (int i = 0; i < 32; i++) c[i] = apply(other.cols[i]);
            return new GF2Mat(c);
        }

        GF2Mat power(long n) {
            GF2Mat r = identity();
            GF2Mat b = this;
            while (n > 0L) {
                if ((n & 1L) != 0L) r = r.mul(b);
                n >>>= 1;
                if (n > 0L) b = b.mul(b);
            }
            return r;
        }
    }

    private static long[] buildCrcTable() {
        long[] table = new long[256];
        for (int i = 0; i < 256; i++) {
            long c = i;
            for (int j = 0; j < 8; j++) {
                c = ((c & 1L) != 0L) ? ((c >>> 1) ^ 0xEDB88320L) : (c >>> 1);
            }
            table[i] = c & 0xFFFFFFFFL;
        }
        return table;
    }

    private static GF2Mat buildMatrixT() {
        long[] cols = new long[32];
        for (int i = 0; i < 32; i++) {
            long s = 1L << i;
            cols[i] = ((s >>> 8) ^ CRC_TABLE[(int) (s & 0xFFL)]) & 0xFFFFFFFFL;
        }
        return new GF2Mat(cols);
    }

    private static long[] buildBaseCols() {
        long[] cols = new long[32];
        GF2Mat t1 = MATRIX_T;
        GF2Mat t2 = t1.mul(t1);
        GF2Mat t3 = t2.mul(t1);
        GF2Mat[] tp = new GF2Mat[]{GF2Mat.identity(), t1, t2, t3};
        for (int i = 0; i < 32; i++) {
            int byteIdx = i / 8;
            int bitIdx = i % 8;
            cols[i] = tp[3 - byteIdx].apply(CRC_TABLE[1 << bitIdx]);
        }
        return cols;
    }

    static long computeCrc32(byte[] data) {
        CRC32 crc = new CRC32();
        crc.update(data);
        return crc.getValue() & 0xFFFFFFFFL;
    }

    private static long computeCrc32Raw(byte[] data, int off, int len) {
        long state = 0L;
        int end = off + len;
        for (int i = off; i < end; i++) {
            int idx = (int) ((state ^ (data[i] & 0xFFL)) & 0xFFL);
            state = ((state >>> 8) ^ CRC_TABLE[idx]) & 0xFFFFFFFFL;
        }
        return state;
    }

    private static long crc32Delta(byte[] diff, int tailLen) {
        long raw = computeCrc32Raw(diff, 0, diff.length);
        if (tailLen <= 0) return raw;
        return MATRIX_T.power(tailLen).apply(raw);
    }

    private static long solveLinear32(long[] cols, long rhs) {
        long[] rows = new long[32];
        long targetRhs = rhs & 0xFFFFFFFFL;
        for (int r = 0; r < 32; r++) {
            long mask = 0L;
            for (int c = 0; c < 32; c++) {
                if (((cols[c] >>> r) & 1L) != 0L) mask |= (1L << c);
            }
            if (((targetRhs >>> r) & 1L) != 0L) mask |= (1L << 32);
            rows[r] = mask;
        }

        int[] where = new int[32];
        Arrays.fill(where, -1);

        int row = 0;
        for (int col = 0; col < 32; col++) {
            long bit = 1L << col;
            int piv = -1;
            for (int r = row; r < 32; r++) {
                if ((rows[r] & bit) != 0L) {
                    piv = r;
                    break;
                }
            }
            if (piv < 0) continue;
            long tmp = rows[row];
            rows[row] = rows[piv];
            rows[piv] = tmp;
            long pivRow = rows[row];
            for (int r = 0; r < 32; r++) {
                if (r != row && (rows[r] & bit) != 0L) rows[r] ^= pivRow;
            }
            where[col] = row;
            row++;
        }

        long x = 0L;
        long check = 0L;
        for (int col = 0; col < 32; col++) {
            int w = where[col];
            if (w >= 0 && ((rows[w] >>> 32) & 1L) != 0L) {
                x |= (1L << col);
                check ^= cols[col];
            }
        }
        if ((check & 0xFFFFFFFFL) != targetRhs) return -1L;
        return x & 0xFFFFFFFFL;
    }

    private static boolean patchCrc(byte[] data, long targetCrc, int pos) {
        int n = data.length;
        if (pos < 0 || pos > n - 4) return false;
        int tailLen = n - pos - 4;
        GF2Mat tTail = MATRIX_T.power(tailLen);
        long[] cols = new long[32];
        for (int i = 0; i < 32; i++) cols[i] = tTail.apply(BASE_COLS[i]);

        data[pos] = 0;
        data[pos + 1] = 0;
        data[pos + 2] = 0;
        data[pos + 3] = 0;
        long z = computeCrc32(data);
        long rhs = (targetCrc ^ z) & 0xFFFFFFFFL;
        long x = solveLinear32(cols, rhs);
        if (x < 0L) return false;

        writeUInt32LE(data, pos, x);
        return computeCrc32(data) == (targetCrc & 0xFFFFFFFFL);
    }

    private static boolean[] solveSwapColumns(long[] cols, long rhs) {
        int nCols = cols.length;
        if (nCols > 128) throw new IllegalArgumentException("Too many swap columns: " + nCols);
        long[] lo = new long[32];
        long[] hi = new long[32];
        boolean[] rhsBits = new boolean[32];
        long targetRhs = rhs & 0xFFFFFFFFL;
        for (int r = 0; r < 32; r++) {
            long mLo = 0L, mHi = 0L;
            for (int c = 0; c < nCols; c++) {
                if (((cols[c] >>> r) & 1L) != 0L) {
                    if (c < 64) mLo |= (1L << c);
                    else mHi |= (1L << (c - 64));
                }
            }
            lo[r] = mLo;
            hi[r] = mHi;
            rhsBits[r] = ((targetRhs >>> r) & 1L) != 0L;
        }

        int[] where = new int[nCols];
        Arrays.fill(where, -1);

        int row = 0;
        for (int col = 0; col < nCols && row < 32; col++) {
            int piv = -1;
            if (col < 64) {
                long bit = 1L << col;
                for (int r = row; r < 32; r++) {
                    if ((lo[r] & bit) != 0L) { piv = r; break; }
                }
            } else {
                long bit = 1L << (col - 64);
                for (int r = row; r < 32; r++) {
                    if ((hi[r] & bit) != 0L) { piv = r; break; }
                }
            }
            if (piv < 0) continue;

            long tLo = lo[row]; lo[row] = lo[piv]; lo[piv] = tLo;
            long tHi = hi[row]; hi[row] = hi[piv]; hi[piv] = tHi;
            boolean tRhs = rhsBits[row]; rhsBits[row] = rhsBits[piv]; rhsBits[piv] = tRhs;

            long pLo = lo[row], pHi = hi[row];
            boolean pRhs = rhsBits[row];
            for (int r = 0; r < 32; r++) {
                if (r == row) continue;
                boolean has = (col < 64) ? ((lo[r] & (1L << col)) != 0L) : ((hi[r] & (1L << (col - 64))) != 0L);
                if (has) {
                    lo[r] ^= pLo;
                    hi[r] ^= pHi;
                    if (pRhs) rhsBits[r] = !rhsBits[r];
                }
            }
            where[col] = row;
            row++;
        }

        boolean[] selected = new boolean[nCols];
        long check = 0L;
        for (int col = 0; col < nCols; col++) {
            int w = where[col];
            if (w >= 0 && rhsBits[w]) {
                selected[col] = true;
                check ^= cols[col];
            }
        }
        if ((check & 0xFFFFFFFFL) != targetRhs) return null;
        return selected;
    }

    private static boolean hasMMapMagic(byte[] header) {
        if (header == null || header.length < 4120) return false;
        for (int i = 0; i < MMAP_MAGIC.length; i++) {
            if (header[i] != MMAP_MAGIC[i]) return false;
        }
        return true;
    }

    private static byte[] getKeystream(byte[] raw) throws Exception {
        if (!hasMMapMagic(raw)) throw new IOException("Invalid MMap magic");
        Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
        ensureKeyLoaded();
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(mmapKey, "AES"), new IvParameterSpec(mmapIv));
        byte[] ks = cipher.doFinal(raw, 8, 4112);
        if (ks.length != 4096) throw new IOException("Unexpected keystream len: " + ks.length);
        return ks;
    }

    private static void xorMMapRange(byte[] buf, int bufOff, int dataLen, byte[] ks, int filePosStart) {
        int pos = filePosStart;
        int off = bufOff;
        int rem = dataLen;
        while (rem > 0) {
            int page = pos >>> 12;
            int inPage = pos & 0xFFF;
            int take = 0x1000 - inPage;
            if (take > rem) take = rem;
            int kstart = ((ks[page & 0xFF] & 0xFF) + inPage) & 0xFFF;
            for (int k = 0; k < take; k++) {
                buf[off + k] ^= ks[(kstart + k) & 0xFFF];
            }
            pos += take;
            off += take;
            rem -= take;
        }
    }

    private static long readUInt32LE(byte[] b, int o) {
        return (b[o] & 0xFFL)
                | ((b[o + 1] & 0xFFL) << 8)
                | ((b[o + 2] & 0xFFL) << 16)
                | ((b[o + 3] & 0xFFL) << 24);
    }

    private static int readInt32LE(byte[] b, int o) {
        return (b[o] & 0xFF)
                | ((b[o + 1] & 0xFF) << 8)
                | ((b[o + 2] & 0xFF) << 16)
                | ((b[o + 3] & 0xFF) << 24);
    }

    private static long readUInt32BE(byte[] b, int o) {
        return ((b[o] & 0xFFL) << 24)
                | ((b[o + 1] & 0xFFL) << 16)
                | ((b[o + 2] & 0xFFL) << 8)
                | (b[o + 3] & 0xFFL);
    }

    private static long readInt64LE(byte[] b, int o) {
        return (readUInt32LE(b, o) & 0xFFFFFFFFL) | (readUInt32LE(b, o + 4) << 32);
    }

    private static void writeUInt32LE(byte[] b, int o, long v) {
        b[o] = (byte) (v & 0xFFL);
        b[o + 1] = (byte) ((v >>> 8) & 0xFFL);
        b[o + 2] = (byte) ((v >>> 16) & 0xFFL);
        b[o + 3] = (byte) ((v >>> 24) & 0xFFL);
    }

    private static void writeInt32LE(byte[] b, int o, int v) {
        writeUInt32LE(b, o, v & 0xFFFFFFFFL);
    }

    private static void writeUInt64LE(byte[] b, int o, long v) {
        writeUInt32LE(b, o, v & 0xFFFFFFFFL);
        writeUInt32LE(b, o + 4, (v >>> 32) & 0xFFFFFFFFL);
    }

    static boolean isVStringPoolFile(File f) {
        if (f == null || !f.isFile() || f.length() < 10000000L || f.length() > Integer.MAX_VALUE) return false;
        try (FileInputStream fis = new FileInputStream(f)) {
            byte[] head = new byte[4120 + 64];
            if (readFully(fis, head) < head.length || !hasMMapMagic(head)) return false;
            byte[] ks = getKeystream(head);
            xorMMapRange(head, 4120, 64, ks, 4120);
            long ht = readUInt32LE(head, 4120);
            long b0 = readUInt32LE(head, 4124);
            long os0 = readUInt32LE(head, 4128);
            long cnt0 = readUInt32LE(head, 4140);
            if (b0 != 4120L || os0 != 4144L) return false;
            long stringTblPos = 4120L + ht;
            if (stringTblPos < 4144L || stringTblPos + 20L > f.length()) return false;
            fis.getChannel().position(stringTblPos);
            byte[] stHdr = new byte[20];
            if (readFully(fis, stHdr) < 20) return false;
            xorMMapRange(stHdr, 0, 20, ks, (int) stringTblPos);
            long stTotal = readUInt32LE(stHdr, 0);
            long stCnt = readUInt32LE(stHdr, 16);
            return cnt0 == stCnt && (ht + stTotal == f.length() - 4120L);
        } catch (Throwable t) {
            return false;
        }
    }

    private static final class TableIndex {
        final Map<String, Map<String, Long>> langTables = new HashMap<>();
    }

    private static TableIndex readTableIndex(byte[] buf, int baseOff, int plainLen) {
        TableIndex ti = new TableIndex();
        int end = baseOff + plainLen;
        int pos = baseOff;
        if (pos + 4 > end) return null;
        long baseCnt = readUInt32LE(buf, pos);
        pos += 4;
        if (baseCnt > 20000L) return null;
        for (long i = 0; i < baseCnt; i++) {
            if (pos + 4 > end) return null;
            long sz = readUInt32LE(buf, pos);
            pos += 4;
            if (sz > 512L || pos + (int) sz + 4 > end) return null;
            pos += (int) sz + 4;
        }
        if (pos + 4 > end) return null;
        long langCnt = readUInt32LE(buf, pos);
        pos += 4;
        if (langCnt > 64L) return null;
        for (long li = 0; li < langCnt; li++) {
            if (pos + 4 > end) return null;
            long lsz = readUInt32LE(buf, pos);
            pos += 4;
            if (lsz > 64L || pos + (int) lsz + 4 > end) return null;
            String lname = new String(buf, pos, (int) lsz, StandardCharsets.UTF_8);
            pos += (int) lsz;
            long tcnt = readUInt32LE(buf, pos);
            pos += 4;
            if (tcnt > 20000L) return null;
            Map<String, Long> tabs = new HashMap<>();
            for (long tIdx = 0; tIdx < tcnt; tIdx++) {
                if (pos + 4 > end) return null;
                long tsz = readUInt32LE(buf, pos);
                pos += 4;
                if (tsz > 512L || pos + (int) tsz + 4 > end) return null;
                String tname = new String(buf, pos, (int) tsz, StandardCharsets.UTF_8);
                pos += (int) tsz;
                long toff = readUInt32LE(buf, pos);
                pos += 4;
                tabs.put(tname, toff);
            }
            ti.langTables.put(lname, tabs);
        }
        return ti;
    }

    private static final long YOO_MAGIC = 0x00594F4FL;
    private static final String B38_ALPHA = " 0123456789abcdefghijklmnopqrstuvwxyz.";

    static String decodeBase38(long unsignedVal) {
        if (unsignedVal == 0L) return "";
        StringBuilder sb = new StringBuilder(16);
        long n = unsignedVal;
        while (n != 0L) {
            long rem = Long.remainderUnsigned(n, 38L);
            n = Long.divideUnsigned(n, 38L);
            sb.append(B38_ALPHA.charAt((int) rem));
        }
        return sb.reverse().toString();
    }

    private static int skipYooString(byte[] raw, java.nio.ByteBuffer buf, int pos) {
        if (pos < 0 || pos + 2 > raw.length) return -1;
        int len = buf.getShort(pos) & 0xFFFF;
        int next = pos + 2 + len;
        return (next <= raw.length) ? next : -1;
    }

    private static byte[] readManifestBytesAutoInflate(File manifestFile) throws IOException {
        byte[] raw = readAllBytesCapped(manifestFile, 64 * 1024 * 1024);
        if (raw.length >= 2 && (raw[0] & 0xFF) == 0x1F && (raw[1] & 0xFF) == 0x8B) {
            try (java.util.zip.GZIPInputStream gis = new java.util.zip.GZIPInputStream(new java.io.ByteArrayInputStream(raw));
                 ByteArrayOutputStream bos = new ByteArrayOutputStream(Math.max(4096, raw.length * 2))) {
                byte[] buf = new byte[16384];
                int r;
                while ((r = gis.read(buf)) >= 0) {
                    if (bos.size() + r > 64 * 1024 * 1024) {
                        throw new IOException("Manifest vượt quá giới hạn 64MB sau giải nén");
                    }
                    bos.write(buf, 0, r);
                }
                return bos.toByteArray();
            }
        }
        return raw;
    }

    private static byte[] readAllBytesCapped(File f, int maxBytes) throws IOException {
        long len = f.length();
        if (len <= 0 || len > maxBytes) {
            throw new IOException("Kích thước file bất thường: " + len);
        }
        byte[] data = new byte[(int) len];
        try (FileInputStream fis = new FileInputStream(f)) {
            int off = 0;
            while (off < data.length) {
                int r = fis.read(data, off, data.length - off);
                if (r < 0) break;
                off += r;
            }
            if (off != data.length) {
                return java.util.Arrays.copyOf(data, off);
            }
        }
        return data;
    }

    /**
     * Phân tích manifest nhị phân YooAsset 2.3.1 (OOY\0) để lấy danh sách tên pack .r đang active.
     * Pack ứng với preferredBundleIndex (nếu hợp lệ và đủ minPackSize) được đặt lên đầu danh sách.
     */
    static List<String> parseYooManifestActivePacks(File manifestFile, long minPackSize, int preferredBundleIndex) {
        List<String> out = new ArrayList<>();
        if (manifestFile == null || !manifestFile.isFile()) return out;
        try {
            byte[] raw = readManifestBytesAutoInflate(manifestFile);
            if (raw.length < 24) return out;
            java.nio.ByteBuffer buf = java.nio.ByteBuffer.wrap(raw).order(java.nio.ByteOrder.LITTLE_ENDIAN);
            if ((buf.getInt(0) & 0xFFFFFFFFL) != YOO_MAGIC) return out;

            int pos = skipYooString(raw, buf, 4); // format
            if (pos < 0 || pos + 11 > raw.length) return out;
            pos += 3; // 3 flags bytes
            pos += 8; // name_style + bundle_type
            for (int i = 0; i < 4; i++) { // pipeline, package, version, note
                pos = skipYooString(raw, buf, pos);
                if (pos < 0) return out;
            }

            if (pos + 4 > raw.length) return out;
            int assetCount = buf.getInt(pos);
            pos += 4;
            if (assetCount < 0 || (long) assetCount * 24L > raw.length - pos) return out;
            pos += assetCount * 24;

            if (pos + 4 > raw.length) return out;
            int adpCount = buf.getInt(pos);
            pos += 4;
            if (adpCount < 0 || (long) adpCount * 4L > raw.length - pos) return out;
            pos += adpCount * 4;

            if (pos + 4 > raw.length) return out;
            int bundleCount = buf.getInt(pos);
            pos += 4;
            if (bundleCount < 0 || (long) bundleCount * 56L > raw.length - pos) return out;
            int bundlesStart = pos;
            pos += bundleCount * 56;

            if (pos + 4 > raw.length) return out;
            int brpCount = buf.getInt(pos);
            pos += 4;
            if (brpCount < 0 || (long) brpCount * 4L > raw.length - pos) return out;
            pos += brpCount * 4;

            if (pos + 4 > raw.length) return out;
            int hashCount = buf.getInt(pos);
            pos += 4;
            if (hashCount < 0 || (long) hashCount * 16L > raw.length - pos) return out;
            pos += hashCount * 16;

            if (pos + 4 > raw.length) return out;
            int packCount = buf.getInt(pos);
            pos += 4;
            if (packCount < 0 || (long) packCount * 48L > raw.length - pos) return out;
            int packsStart = pos;

            java.util.LinkedHashSet<String> seen = new java.util.LinkedHashSet<>();
            if (preferredBundleIndex >= 0 && preferredBundleIndex < bundleCount) {
                int prefPackId = buf.getInt(bundlesStart + preferredBundleIndex * 56 + 32);
                if (prefPackId >= 0 && prefPackId < packCount) {
                    int pkOff = packsStart + prefPackId * 48;
                    long pkSize = buf.getLong(pkOff + 32);
                    if (pkSize >= minPackSize) {
                        String pName = (decodeBase38(buf.getLong(pkOff)) + decodeBase38(buf.getLong(pkOff + 8))).trim();
                        if (!pName.isEmpty()) {
                            if (!pName.endsWith(".r")) pName = pName + ".r";
                            seen.add(pName);
                        }
                    }
                }
            }

            List<long[]> candidates = new ArrayList<>();
            for (int i = 0; i < packCount; i++) {
                int pkOff = packsStart + i * 48;
                long pkSize = buf.getLong(pkOff + 32);
                if (pkSize >= minPackSize) {
                    candidates.add(new long[]{i, pkSize});
                }
            }
            java.util.Collections.sort(candidates, (a, b) -> Long.compare(b[1], a[1]));
            for (long[] c : candidates) {
                int pkOff = packsStart + (int) c[0] * 48;
                String pName = (decodeBase38(buf.getLong(pkOff)) + decodeBase38(buf.getLong(pkOff + 8))).trim();
                if (!pName.isEmpty()) {
                    if (!pName.endsWith(".r")) pName = pName + ".r";
                    seen.add(pName);
                }
            }
            out.addAll(seen);
        } catch (Throwable ignored) {
        }
        return out;
    }

    static boolean isLangTableFile(File f, String langKey) {
        if (f == null || !f.isFile() || f.length() < 5000000L || f.length() > Integer.MAX_VALUE) return false;
        int probeLen = (int) Math.min(f.length(), 4120L + 524288L);
        byte[] head = new byte[probeLen];
        try (FileInputStream fis = new FileInputStream(f)) {
            int got = readFully(fis, head);
            if (got < 4120 + 64 || !hasMMapMagic(head)) return false;
            byte[] ks = getKeystream(head);
            xorMMapRange(head, 4120, got - 4120, ks, 4120);
            TableIndex idx = readTableIndex(head, 4120, got - 4120);
            return idx != null && idx.langTables.containsKey(langKey);
        } catch (Throwable t) {
            return false;
        }
    }

    static Map<String, String> loadVid1Dict(File gzFile) throws IOException {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(new FileInputStream(gzFile)), 65536))) {
            byte[] magic = new byte[4];
            in.readFully(magic);
            if (magic[0] != 'V' || magic[1] != 'I' || magic[2] != 'D' || magic[3] != '1') {
                throw new IOException("Invalid VID1 dictionary magic");
            }
            int count = Integer.reverseBytes(in.readInt());
            Map<String, String> map = new HashMap<>(Math.min(Math.max(count, 16), 150000));
            for (int i = 0; i < count; i++) {
                int slen = Integer.reverseBytes(in.readInt());
                byte[] sb = new byte[slen];
                in.readFully(sb);
                int vlen = Integer.reverseBytes(in.readInt());
                byte[] vb = new byte[vlen];
                in.readFully(vb);
                String src = new String(sb, StandardCharsets.UTF_8);
                String vi = new String(vb, StandardCharsets.UTF_8);
                if (!src.isEmpty() && !vi.isEmpty() && !src.equals(vi)) {
                    map.put(src, vi);
                }
            }
            return map;
        }
    }

    private static int readFully(InputStream in, byte[] dst) throws IOException {
        int off = 0;
        while (off < dst.length) {
            int n = in.read(dst, off, dst.length - off);
            if (n <= 0) break;
            off += n;
        }
        return off;
    }

    private static byte[] readAllBytesFromFile(File f) throws IOException {
        int len = (int) f.length();
        byte[] data = new byte[len];
        try (FileInputStream in = new FileInputStream(f)) {
            int got = readFully(in, data);
            if (got != len) throw new IOException("Short read on " + f.getName() + ": " + got + " != " + len);
        }
        return data;
    }

    private static boolean containsVietnameseDiacritic(String s) {
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch >= '\u1E00' && ch <= '\u1EFF') return true;
            if (ch == '\u0110' || ch == '\u0111' || ch == '\u0102' || ch == '\u0103'
                    || ch == '\u01A0' || ch == '\u01A1' || ch == '\u01AF' || ch == '\u01B0') {
                return true;
            }
        }
        return false;
    }

    static double measureViRatioFromPair(File poolFile, File tableFile, String langKey) throws Exception {
        byte[] tablePlain = readAllBytesFromFile(tableFile);
        byte[] tKs = getKeystream(tablePlain);
        xorMMapRange(tablePlain, 4120, tablePlain.length - 4120, tKs, 4120);
        int[] kids = collectUniqueLangKids(tablePlain, langKey);
        tablePlain = null;

        byte[] pHead = new byte[4120 + 64];
        try (FileInputStream fis = new FileInputStream(poolFile)) {
            readFully(fis, pHead);
            byte[] pKs = getKeystream(pHead);
            xorMMapRange(pHead, 4120, 64, pKs, 4120);
            int ht = (int) readUInt32LE(pHead, 4120);

            byte[] fullPool = readAllBytesFromFile(poolFile);
            xorMMapRange(fullPool, 4120, fullPool.length - 4120, pKs, 4120);
            int stOffs = (int) readUInt32LE(fullPool, 4120 + ht + 8);
            int stCnt = (int) readUInt32LE(fullPool, 4120 + ht + 16);

            int sampleLimit = Math.min(kids.length, 400);
            int step = kids.length > sampleLimit ? Math.max(1, kids.length / sampleLimit) : 1;
            int checked = 0, viHits = 0;
            for (int i = 0; i < kids.length && checked < sampleLimit; i += step) {
                int kid = kids[i];
                if (kid < 0 || kid >= stCnt) continue;
                int strOff = readInt32LE(fullPool, stOffs + kid * 4);
                if (strOff >= 4120 && strOff + 4 <= fullPool.length) {
                    int slen = readInt32LE(fullPool, strOff);
                    if (slen > 0 && slen < 100000 && strOff + 4 + slen <= fullPool.length) {
                        String s = new String(fullPool, strOff + 4, slen, StandardCharsets.UTF_8);
                        if (!s.isEmpty()) {
                            if (containsVietnameseDiacritic(s)) viHits++;
                            checked++;
                        }
                    }
                }
            }
            return checked > 0 ? ((double) viHits / checked) : 0.0;
        }
    }

    private static int[] collectUniqueLangKids(byte[] tablePlain, String langKey) throws IOException {
        TableIndex ti = readTableIndex(tablePlain, 4120, tablePlain.length - 4120);
        if (ti == null || !ti.langTables.containsKey(langKey)) {
            throw new IOException("Language '" + langKey + "' not found in table");
        }
        Set<Integer> kidSet = new HashSet<>(80000);
        for (long toff : ti.langTables.get(langKey).values()) {
            int p = (int) toff;
            int n = (int) readUInt32LE(tablePlain, p);
            int tStart = p + 4;
            long lenSum = 0;
            for (int i = 0; i < 4; i++) lenSum += readUInt32BE(tablePlain, tStart + 16 + i * 4);
            int s = tStart + 36 + (int) lenSum;
            int idxSz = (int) readUInt32LE(tablePlain, s + 4);
            int dPos = s + 8 + idxSz;
            int dEnd = tStart + n;
            for (int pos = dPos; pos < dEnd; pos += 12) {
                int kid = readInt32LE(tablePlain, pos + 8);
                if (kid >= 0) kidSet.add(kid);
            }
        }
        int[] arr = new int[kidSet.size()];
        int k = 0;
        for (int v : kidSet) arr[k++] = v;
        Arrays.sort(arr);
        return arr;
    }

    /**
     * Memory-frugal full Pool + Table patch: peaks at ~165 MB even for 134 MB pool + 28 MB table.
     */
    static PatchResult patchPoolAndTable(
            File poolSrc, File tableSrc, File poolOut, File tableOut,
            Map<String, String> transMap, String langKey) throws Exception {

        // Step 1: Extract needed kid IDs from table
        byte[] tData = readAllBytesFromFile(tableSrc);
        long origTableCrc = computeCrc32(tData);
        byte[] tKs = getKeystream(tData);
        xorMMapRange(tData, 4120, tData.length - 4120, tKs, 4120);
        int[] sortedKids = collectUniqueLangKids(tData, langKey);
        tData = null;

        // Step 2: Patch Pool completely in-place and write poolOut before reloading table
        byte[] buf = readAllBytesFromFile(poolSrc);
        long origPoolCrc = computeCrc32(buf);
        int poolLen = buf.length;
        byte[] pKs = getKeystream(buf);
        xorMMapRange(buf, 4120, poolLen - 4120, pKs, 4120);

        int ht = (int) readUInt32LE(buf, 4120);
        long b0 = readUInt32LE(buf, 4124);
        long os0 = readUInt32LE(buf, 4128);
        int cap0 = (int) readUInt32LE(buf, 4136);
        int cnt0 = (int) readUInt32LE(buf, 4140);

        int stHdr = 4120 + ht;
        long stTotal = readUInt32LE(buf, stHdr);
        int stOffs = (int) readUInt32LE(buf, stHdr + 8);
        int stStart = (int) readUInt32LE(buf, stHdr + 12);
        int stCnt = (int) readUInt32LE(buf, stHdr + 16);
        if (b0 != 4120L || os0 != 4144L || cnt0 != stCnt || (long) ht + stTotal != poolLen - 4120L) {
            throw new IOException("Unexpected VStringPool layout");
        }

        // Count total hash items first to allocate compact primitive arrays
        int hashItemTotal = 0;
        for (int bi = 0; bi < cap0; bi++) {
            int bo = (int) readUInt32LE(buf, (int) os0 + bi * 4);
            if (bo != 0) hashItemTotal += (int) readUInt32LE(buf, bo);
        }
        long[] itemHashes = new long[hashItemTotal];
        int[] itemKids = new int[hashItemTotal];
        int itemPos = 0;
        for (int bi = 0; bi < cap0; bi++) {
            int bo = (int) readUInt32LE(buf, (int) os0 + bi * 4);
            if (bo == 0) continue;
            int c = (int) readUInt32LE(buf, bo);
            for (int j = 0; j < c; j++) {
                int entryOff = bo + 4 + 12 * j;
                itemHashes[itemPos] = readInt64LE(buf, entryOff);
                itemKids[itemPos] = readInt32LE(buf, entryOff + 8);
                itemPos++;
            }
        }

        int[] oldStringOffsets = new int[stCnt];
        for (int i = 0; i < stCnt; i++) {
            oldStringOffsets[i] = readInt32LE(buf, stOffs + i * 4);
        }
        int oldPayloadOff = stStart;
        int oldPayloadLen = poolLen - oldPayloadOff;

        Map<String, Integer> viToNewId = new HashMap<>(sortedKids.length);
        Map<Integer, Integer> kidMap = new HashMap<>(sortedKids.length);
        List<Integer> newOffsetsRel = new ArrayList<>(sortedKids.length);
        ByteArrayOutputStream newPayloadMs = new ByteArrayOutputStream(8 * 1024 * 1024);
        int curEnd = oldPayloadLen;
        int translatedRows = 0;

        for (int oldKid : sortedKids) {
            if (oldKid < 0 || oldKid >= stCnt) continue;
            int strOff = oldStringOffsets[oldKid];
            if (strOff < 4120 || strOff + 4 > poolLen) continue;
            int slen = readInt32LE(buf, strOff);
            if (slen <= 0 || slen >= 100000 || strOff + 4 + slen > poolLen) continue;
            String src = new String(buf, strOff + 4, slen, StandardCharsets.UTF_8);
            String vi = transMap.get(src);
            if (vi == null || vi.isEmpty() || vi.equals(src)) continue;

            Integer newIdObj = viToNewId.get(vi);
            int newId;
            if (newIdObj == null) {
                newId = stCnt + viToNewId.size();
                viToNewId.put(vi, newId);
                byte[] vb = vi.getBytes(StandardCharsets.UTF_8);
                newOffsetsRel.add(curEnd);
                byte[] lh = new byte[4];
                writeInt32LE(lh, 0, vb.length);
                newPayloadMs.write(lh);
                newPayloadMs.write(vb);
                curEnd += 4 + vb.length;
            } else {
                newId = newIdObj;
            }
            kidMap.put(oldKid, newId);
            translatedRows++;
        }

        byte[] newPayloadBytes = newPayloadMs.toByteArray();
        newPayloadMs = null;

        int newCnt = stCnt + viToNewId.size();
        viToNewId = null;

        long fullPayloadLen = (long) oldPayloadLen + newPayloadBytes.length;
        long stringTotal = 20L + 4L * newCnt + fullPayloadLen;
        long desired = poolLen - 4120L;
        long hashTotal = desired - stringTotal;

        int chosenCap = -1;
        long chosenUsed = -1L;
        int[] bucketCounts = null;
        for (int cap : POOL_CAPACITIES) {
            int[] counts = new int[cap];
            int occupied = 0;
            for (int i = 0; i < hashItemTotal; i++) {
                int bIdx = (int) Long.remainderUnsigned(itemHashes[i], cap);
                if (counts[bIdx] == 0) occupied++;
                counts[bIdx]++;
            }
            long used = 24L + 4L * cap + 4L * occupied + 12L * hashItemTotal;
            if (hashTotal - used >= 4L) {
                chosenCap = cap;
                chosenUsed = used;
                bucketCounts = counts;
                break;
            }
        }
        if (chosenCap < 0) {
            throw new IOException("Không đủ chỗ trống trong VStringPool (hash_total=" + hashTotal + ")");
        }

        int newStBase = 4120 + (int) hashTotal;
        int newStOffs = newStBase + 20;
        int newStringStart = newStOffs + 4 * newCnt;
        if (newStringStart > oldPayloadOff) {
            throw new IOException("Pool string section shifted right unexpectedly");
        }

        // Shift oldPayload LEFT in-place inside buf BEFORE clearing/writing earlier header/hash bytes!
        System.arraycopy(buf, oldPayloadOff, buf, newStringStart, oldPayloadLen);
        System.arraycopy(newPayloadBytes, 0, buf, newStringStart + oldPayloadLen, newPayloadBytes.length);
        newPayloadBytes = null;

        // Zero [4120 .. newStringStart] before writing hash/offset structures
        Arrays.fill(buf, 4120, newStringStart, (byte) 0);

        int hashStart = 4120 + 24 + 4 * chosenCap;
        writeUInt32LE(buf, 4120, hashTotal);
        writeUInt32LE(buf, 4124, 4120L);
        writeUInt32LE(buf, 4128, 4144L);
        writeUInt32LE(buf, 4132, hashStart);
        writeUInt32LE(buf, 4136, chosenCap);
        writeUInt32LE(buf, 4140, newCnt);

        // Compute deterministic bucket write positions in ascending bucket order without allocating objects
        int[] bucketWriteCur = new int[chosenCap];
        int bucketPos = hashStart;
        for (int bi = 0; bi < chosenCap; bi++) {
            int cnt = bucketCounts[bi];
            if (cnt > 0) {
                writeUInt32LE(buf, 4144 + bi * 4, bucketPos);
                writeUInt32LE(buf, bucketPos, cnt);
                bucketWriteCur[bi] = bucketPos + 4;
                bucketPos += 4 + 12 * cnt;
            }
        }
        if (bucketPos != 4120 + (int) chosenUsed) {
            throw new IOException("Bucket layout mismatch: " + bucketPos + " != " + (4120 + chosenUsed));
        }
        for (int i = 0; i < hashItemTotal; i++) {
            long h = itemHashes[i];
            int k = itemKids[i];
            int bIdx = (int) Long.remainderUnsigned(h, chosenCap);
            int wPos = bucketWriteCur[bIdx];
            writeUInt64LE(buf, wPos, h);
            writeInt32LE(buf, wPos + 8, k);
            bucketWriteCur[bIdx] = wPos + 12;
        }
        itemHashes = null;
        itemKids = null;
        bucketCounts = null;
        bucketWriteCur = null;

        int delta = newStringStart - stStart;
        writeUInt32LE(buf, newStBase, stringTotal);
        writeUInt32LE(buf, newStBase + 4, newStBase);
        writeUInt32LE(buf, newStBase + 8, newStOffs);
        writeUInt32LE(buf, newStBase + 12, newStringStart);
        writeUInt32LE(buf, newStBase + 16, newCnt);

        for (int i = 0; i < stCnt; i++) {
            writeUInt32LE(buf, newStOffs + i * 4, (oldStringOffsets[i] + delta) & 0xFFFFFFFFL);
        }
        for (int i = 0; i < newOffsetsRel.size(); i++) {
            writeUInt32LE(buf, newStOffs + (stCnt + i) * 4, (newStringStart + newOffsetsRel.get(i)) & 0xFFFFFFFFL);
        }
        oldStringOffsets = null;
        newOffsetsRel = null;

        xorMMapRange(buf, 4120, poolLen - 4120, pKs, 4120);
        int fixupPos = 4120 + (int) chosenUsed;
        if (!patchCrc(buf, origPoolCrc, fixupPos)) {
            throw new IOException("Pool CRC32 patch failed");
        }
        String poolSha = sha256AndWrite(buf, poolOut);
        buf = null;

        // Step 3: Patch Language Table & balance CRC32
        byte[] tBuf = readAllBytesFromFile(tableSrc);
        int tableLen = tBuf.length;
        xorMMapRange(tBuf, 4120, tableLen - 4120, tKs, 4120);

        TableIndex ti = readTableIndex(tBuf, 4120, tableLen - 4120);
        if (ti == null || !ti.langTables.containsKey(langKey)) {
            throw new IOException("Language '" + langKey + "' missing in table");
        }
        for (long toff : ti.langTables.get(langKey).values()) {
            int p = (int) toff;
            int n = (int) readUInt32LE(tBuf, p);
            int tStart = p + 4;
            long lenSum = 0;
            for (int i = 0; i < 4; i++) lenSum += readUInt32BE(tBuf, tStart + 16 + i * 4);
            int s = tStart + 36 + (int) lenSum;
            int idxSz = (int) readUInt32LE(tBuf, s + 4);
            int dPos = s + 8 + idxSz;
            int dEnd = tStart + n;
            for (int pos = dPos; pos < dEnd; pos += 12) {
                int oldKid = readInt32LE(tBuf, pos + 8);
                Integer newKid = kidMap.get(oldKid);
                if (newKid != null) {
                    writeInt32LE(tBuf, pos + 8, newKid);
                }
            }
        }
        kidMap = null;

        int nIdx = (int) readUInt32LE(tBuf, 4120);
        int ePos = 4124;
        int[] entStarts = new int[nIdx];
        int[] entEnds = new int[nIdx];
        for (int i = 0; i < nIdx; i++) {
            entStarts[i] = ePos;
            int sz = readInt32LE(tBuf, ePos);
            ePos += 4 + sz + 4;
            entEnds[i] = ePos;
        }

        int swapLimit = Math.min(192, nIdx - 1);
        List<int[]> swaps = new ArrayList<>();
        List<byte[]> replList = new ArrayList<>();
        long[] swapColsTmp = new long[(swapLimit + 1) / 2];
        int swapCount = 0;
        for (int i = 0; i < swapLimit; i += 2) {
            int a = entStarts[i];
            int m = entEnds[i];
            int b = entEnds[i + 1];
            int span = b - a;
            byte[] repl = new byte[span];
            int leftLen = m - a;
            int rightLen = b - m;
            System.arraycopy(tBuf, m, repl, 0, rightLen);
            System.arraycopy(tBuf, a, repl, rightLen, leftLen);
            byte[] diff = new byte[span];
            for (int k = 0; k < span; k++) diff[k] = (byte) (tBuf[a + k] ^ repl[k]);
            swapColsTmp[swapCount] = crc32Delta(diff, tableLen - b);
            swaps.add(new int[]{a, b});
            replList.add(repl);
            swapCount++;
        }
        long[] swapCols = Arrays.copyOf(swapColsTmp, swapCount);

        byte[] cand = Arrays.copyOf(tBuf, tableLen);
        xorMMapRange(cand, 4120, tableLen - 4120, tKs, 4120);
        long baseCrc = computeCrc32(cand);
        cand = null;

        long rhs = (origTableCrc ^ baseCrc) & 0xFFFFFFFFL;
        boolean[] selected = solveSwapColumns(swapCols, rhs);
        if (selected == null) {
            throw new IOException("Table CRC32 swap solve failed");
        }
        int swapsApplied = 0;
        for (int i = 0; i < swapCount; i++) {
            if (selected[i]) {
                int[] ab = swaps.get(i);
                byte[] repl = replList.get(i);
                System.arraycopy(repl, 0, tBuf, ab[0], repl.length);
                swapsApplied++;
            }
        }

        xorMMapRange(tBuf, 4120, tableLen - 4120, tKs, 4120);
        if (computeCrc32(tBuf) != origTableCrc) {
            throw new IOException("Final table CRC32 check failed");
        }
        String tableSha = sha256AndWrite(tBuf, tableOut);

        return new PatchResult(sortedKids.length, translatedRows,
                poolLen, origPoolCrc, poolSha,
                tableLen, origTableCrc, tableSha, swapsApplied);
    }

    private static String sha256AndWrite(byte[] data, File outFile) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        md.update(data);
        byte[] d = md.digest();
        StringBuilder sb = new StringBuilder(64);
        for (byte b : d) sb.append(String.format(Locale.ROOT, "%02x", b & 0xFF));

        File parent = outFile.getParentFile();
        if (parent != null && !parent.isDirectory()) parent.mkdirs();
        File tmp = new File(parent, outFile.getName() + ".tmp");
        try (FileOutputStream fos = new FileOutputStream(tmp)) {
            fos.write(data);
        }
        if (outFile.exists()) outFile.delete();
        if (!tmp.renameTo(outFile)) throw new IOException("Rename failed: " + outFile.getAbsolutePath());
        return sb.toString();
    }
}
