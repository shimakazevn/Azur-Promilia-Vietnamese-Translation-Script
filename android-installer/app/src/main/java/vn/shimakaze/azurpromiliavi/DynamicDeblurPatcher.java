package vn.shimakaze.azurpromiliavi;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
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

import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Version-independent Dynamic Uncensored patcher for Android (AzurPromilia JP).
 * Pure Java stdlib + javax.crypto, no UnityPy. Ported from PC DynamicDeblurPatcher.cs.
 */
final class DynamicDeblurPatcher {

    static final class PatchResult {
        final String resourceVersion;
        final int targetPacks;
        final int patchedPacks;
        final int patchedSegments;
        final int skippedOverflow;

        PatchResult(String resourceVersion, int targetPacks, int patchedPacks, int patchedSegments, int skippedOverflow) {
            this.resourceVersion = resourceVersion;
            this.targetPacks = targetPacks;
            this.patchedPacks = patchedPacks;
            this.patchedSegments = patchedSegments;
            this.skippedOverflow = skippedOverflow;
        }
    }

    private static final byte[] MANJUU_SIGNATURE = "#$manjuuunity*!@".getBytes(StandardCharsets.US_ASCII);
    private static final String BASE38_ALPHA = " 0123456789abcdefghijklmnopqrstuvwxyz.";

    private static final Set<String> FLOAT0_KEYS = new HashSet<>(Arrays.asList(
            "void_distance", "hide_distance", "void_npc_distance", "void_npc_radius", "voidNpcRadius"
    ));
    private static final Set<String> FLOAT_N360_KEYS = new HashSet<>(Arrays.asList(
            "void_start_angle", "void_npc_angle", "void_start_angle_mount"
    ));
    private static final Set<String> FLOAT_N361_KEYS = new HashSet<>(Arrays.asList(
            "void_max_angle", "void_max_angle_mount"
    ));
    private static final Set<String> INT0_KEYS = new HashSet<>(Arrays.asList(
            "void_coefficient"
    ));
    private static final Set<String> ALL_KEYS = new HashSet<>(Arrays.asList(
            "void_distance", "hide_distance", "void_npc_distance", "void_npc_radius", "voidNpcRadius",
            "void_start_angle", "void_npc_angle", "void_start_angle_mount",
            "void_max_angle", "void_max_angle_mount",
            "void_coefficient", "hidenFx"
    ));

    // Stable Android bundle hashes (hashes[bundle.nameIndex]) containing camera/void blur MonoBehaviours.
    private static final Set<String> ANDROID_TARGET_BUNDLE_HASHES = new HashSet<String>(256) {{
        add("00000008d887b6e3:68c109a81908a089");
        add("0000001563d4fac1:44bc50e38f15821b");
        add("000000df6c5668aa:2cb97e338653adcb");
        add("000000fe0a911c51:1794a707efbf0fcd");
        add("0000014dd590db4e:6fa95987d4769c99");
        add("0000017b084092f2:468907bd927ba3df");
        add("000001a94dfe3090:455f0186d3ed88db");
        add("000001e0b3e48c33:2f342c3cec4c9245");
        add("000001e84bb5bf09:072cabc6910c533d");
        add("000001eb54089187:3f6425e633016735");
        add("00000257467c79c5:283a39898bd1e54b");
        add("0000025810b484f4:380239c46404953b");
        add("000002590e620975:3e9f9129b5f1624d");
        add("00000269e38dddfb:3a5b9b5ec68f855d");
        add("000002d145d3b91e:74d974ba73b6d61f");
        add("000002e6379b158c:3c9db74696968f69");
        add("000003116f93df53:4f0fc888d2d29fe9");
        add("0000034429d7c848:79f4f2e3c7902921");
        add("00000362071e66db:3c61e3322ea0b84b");
        add("0000036245b1a3a9:1285f736362de271");
        add("0000037393ebe26a:6ac8634305cd3c57");
        add("00000397a85d12e8:3487de20a714d313");
        add("000003be34de2534:34c49d380aae21c7");
        add("000003d69e5f263b:376f81c6c6eec2ad");
        add("000003d740926ef6:33f713a0cb0029d3");
        add("000005ed55a866ee:5dc62f1fd04c6741");
        add("00000648b720056e:4472458b189ec4d7");
        add("00000b217a36b2eb:4b4144340a5f4175");
        add("00000efa9e3656da:342c92b310d81f3b");
        add("0000102e7bb6a042:2f89fea23def33b7");
        add("000011394460557b:29bff44815f3bb37");
        add("000016d2ee61d356:657d4f7e81ede2e1");
        add("00001783c15823d4:0496e2a341792c3f");
        add("00001c03e4a19d4c:481e18e0c5c4f1dd");
        add("00001c977a9bba52:582b32be1a97a913");
        add("00001d3434b3ae07:116bde065eef474d");
        add("000020f34f5b4305:28db774a1870ef0b");
        add("0000230cb69a369d:732a6bf5abe1048b");
        add("000029d2d42cc1cc:646cb945be1ad1b3");
        add("00002e7f9a63392c:7705070bf7400f91");
        add("00002efccf2face9:3410a764ee787a87");
        add("0000396c95ec304a:64480bbc66059f95");
        add("00003a5d2843dece:5495610fe33806ab");
        add("00003a854a77ab21:647e55acf7fb4fb5");
        add("00003cb9dda58713:183bdb2a68cfef85");
        add("0000435d6c643350:55670b19daff2e5f");
        add("000045f7ec2a67ad:5c8222828cff08dd");
        add("00004670610ed955:651fbb51b55d36c9");
        add("000046dbf4c40d35:1ee2da1695490359");
        add("000049bc8abcc73c:5d98e1420bdcbf3b");
        add("000050a3ade9921f:3c412f40f6895c05");
        add("000050d5b5a51b5e:56c0d7a7095b3b1f");
        add("000050e2cfb65168:78b047e0da7e1a41");
        add("00005126f1bb91d1:37f7537c46b4d913");
        add("00005190d71f923b:2379ff2b1838b355");
        add("000053cabfdf1fbe:68883a17cd1141eb");
        add("000054beedc2a315:5c7c048d90f02c55");
        add("0000584c0cfa4485:5eda63c267b10b43");
        add("0000586db9a757d8:37a420ba984e8e93");
        add("00005a1f00429161:43cf2fff59cbea7b");
        add("00005a39270db7a0:32d2bbb964354035");
        add("00005beca9313fa2:36009c1303c321f9");
        add("00005cd17a5a5166:734d44e3546e3063");
        add("00005e0f93b2faec:52f5d8ed6db01977");
        add("00005e8de5390897:785761f5c7d31fb5");
        add("00005f8ae2c3da34:2fc89cf206137d23");
        add("000061e723b3eb18:3fc4c26f3bb0ca1d");
        add("00006429f0a90f2d:74e928bab1ece2b1");
        add("00006504e13ce28f:476dead1f20cf74f");
        add("00006570d84f1a0c:69aebc8b63f0071b");
        add("0000680c0ea20d2d:6d9cb5b3bf68aeaf");
        add("00006de4f09ff85d:3408b3a92a410ee1");
        add("0000701e4df65f47:2ce91a89704912c9");
        add("000075399fe1ac15:47dc66d84bb1a55b");
        add("0000765ac64f6a97:2221c253e2294831");
        add("000078042cfa4880:61120bc4b9ed79b9");
        add("000078576795f243:4acb61654527e265");
        add("000078ece859e568:07306de76c22420b");
        add("00007ab4a1c3cc54:0b46468e15810b4d");
        add("00007fe8c16d6218:6e41b3c52d7d5301");
        add("0000846b2ae29b66:3533bde4feb56f87");
        add("000085ee9bfcbdfe:3c4398fbedec95af");
        add("000085f7a7c726c1:4a83721747d33c61");
        add("000086544c37ec14:2eab83218edfd9db");
        add("0000871775e087ff:73c87d7de4890635");
        add("000089d8f3ec62ca:25e3db842ba719c7");
        add("00009031205feedb:26c8e24404f0315f");
        add("00009106d46cbd40:3ecb7f02f53f84af");
        add("00010622d77607cc:5589d52c95cd4fbb");
        add("000175e091f6fc34:45a543c2e76ce877");
        add("00020cf016b89b04:70164bfa48af3a71");
        add("00021056b71a9fce:70f7c1eb2b1b7e91");
        add("00026a86a4a4073e:5808c3531e001e37");
        add("00028b6f1fab9fd0:5e756b8aab9ba7ed");
        add("0002b550ed077380:488bf3a3e1177023");
        add("0002be408f51caeb:515e50c0e605f251");
        add("000340f3affe0682:4394a9e766e380d9");
        add("0003923c18a6547c:686c841f54c220f5");
        add("00044520ff29679d:2f1ea1f97649fdcf");
        add("000503664bafabb6:5b726a87f8f3e531");
        add("00057a4d8b5b55a0:55d9447c942632ef");
        add("00062572214ac56e:54ec8a80f59aebe1");
        add("00063c70c0a1b398:291e6f61d01aefb7");
        add("0006a55dbf08092f:3f286ebce7636df1");
        add("0006aa52bb7e8c1d:45e791cebf52dce7");
        add("0006ae4209f4c0d6:62df8658c533f67f");
        add("0006f97e6bb74f5d:71a78d2144114e81");
        add("0006f987861f4ab2:6ee1dee06e5466a5");
        add("00077cd336f90a9c:32fd15f2732beacd");
        add("0007c8cf5a30ba76:083bde4917a67b6b");
        add("0007d60dbe0244b2:43e93f9482459b65");
        add("00082d9473296e9e:574beec0ce4c7227");
        add("00084e238a4c75c4:1cbdecb42f749a3d");
        add("0008c31ccb205f67:5586cce879d3aab9");
        add("000904d896271c2b:09b7a5eb7baf1a11");
        add("0009266be9749848:441da310abcae5a5");
        add("00093be530190a53:6a21b4f5a6051921");
        add("00095722239e7ca4:7909b37af0d5ad1d");
        add("0009810a647ef747:055f3d5409eff8c3");
        add("000ad37da5961a9c:10013f9fa2e643b3");
        add("000b125b2db418ee:5b1479c73dd460d5");
        add("000b1d73c9487d15:16cda04c87248085");
        add("000ba8cb7a6bea3c:51de62f8d1ea6e81");
        add("000cd1f432e2930d:4d9c1a031afb8511");
        add("000cf152aa8b3274:1fc16944d8fd2a69");
        add("000d634de853d7df:730ed560dda5d4a1");
        add("000d9ffe07ccf6eb:468cbbe5eaf8c48f");
        add("000dbbe0e9c16a3f:659ebbbee50b7f4b");
        add("000dbe2add6bbbdf:0a12a44f1486c459");
        add("000e4d30d880db21:2cd77b1e6d98b1e3");
        add("000ee5e795abe6f6:46363e737ab7c999");
        add("000ee71b39df7c68:55c90ecacd405c35");
        add("000ef2230c00fcce:6885f50974d7e2c1");
        add("000f51780d7e0a06:466a825ae6ba4683");
        add("000f928037e62c5e:3dd04590c3a36987");
        add("000fa81a6721898b:6906a203524feb3f");
        add("00102abb222cff67:71e419e2b712daf3");
        add("001036a4a4452557:25fb2c09ea6f6095");
        add("00104e8e5c5051de:3101783d0e75ab05");
        add("00107c3af9421656:4176f73f1f9f799d");
        add("0010dd34101e3e21:264c0c3e7a8140f1");
        add("00110c513fe7fb59:6ee8f5a7748931d5");
        add("00112f157023be37:609bc0e54b919adf");
        add("00113093241f63d8:79c36a6dc022e741");
        add("001133aa82ca02a4:17c5c4907c53c5ed");
        add("0011f0d3a521c4d0:431fe8968a66679b");
        add("001219bd167a2d12:3f54c141628489af");
        add("0012a5c05f5edde3:68dd4bcf72e23451");
        add("00130366120ca37d:1fa8e2a375d35a99");
        add("00132d25d4cf72b6:29fd75908d53c569");
        add("0013445375c25f2d:5d8de27e1082b427");
        add("001366de0df4af2a:201c39af15c3dc71");
        add("001377dabeb5740a:4d9694e0dcabcd6f");
        add("0013ccf803b296fb:0f6eab62a1d7ab17");
        add("0013e0910a622a40:72a3b4fdf0c60925");
        add("0014317f12205240:64a2e11253718103");
        add("001436617b129839:37052c9656cdf607");
        add("001436b011b98de9:3b608ba62d41e979");
        add("001445b6787ea41b:40f5be373cc1f5ad");
        add("001484af479a43ed:6ef24f9b9166ff1f");
        add("0014be2e0671c941:571f33d591518391");
        add("0014f1b2e0e883cf:4a552cd066db15b9");
    }};

    private static final String[] BUILTIN_DEBLUR_REL_PATHS = new String[]{
            ".res/default_package/BundleFiles/2okqfazlezgixsu3ovt5ag.r",
            ".res/default_package/BundleFiles/cc8ernuwe9tsblmuuefgka.r",
            ".res/default_package/BundleFiles/kdjs0nfclk8xhruog5ewlw.r",
            ".res/default_package/BundleFiles/zbrhbkichx7itpnngqgcqa.r",
            ".res/default_package/BundleFiles/8lcyk08ixckqysfxapmw.r",
            ".res/default_package/BundleFiles/rsamrwtupbesnoqole0ca.r"
    };

    private static final long[] CRC_TABLE = buildCrcTable();
    private static final GF2Mat MATRIX_T = buildMatrixT();
    private static final long[] BASE_COLS = buildBaseCols();
    private static final Map<Long, String> COMMON_STRINGS = buildCommonStrings();

    private static final Object KEY_LOCK = new Object();
    private static byte[] deblurKey;

    private DynamicDeblurPatcher() {}

    // ---------------- key loading ----------------
    public static synchronized void setKey(byte[] key) {
        if (key == null || key.length != 16) throw new IllegalArgumentException("DEBLUR_KEY must be 16 bytes");
        synchronized (KEY_LOCK) { deblurKey = key.clone(); }
    }

    public static synchronized void loadEnv(String envText) throws IOException {
        String keyB64 = null;
        for (String rawLine : envText.split("\n")) {
            String line = rawLine.trim();
            if (line.startsWith("DEBLUR_KEY=")) {
                keyB64 = line.substring("DEBLUR_KEY=".length()).trim();
                break;
            }
        }
        if (keyB64 == null || keyB64.isEmpty()) {
            throw new IOException(".env thi?u DEBLUR_KEY (base64 key 16 byte).");
        }
        byte[] key = decodeBase64(keyB64);
        if (key.length != 16) throw new IOException("DEBLUR_KEY ph?i gi?i m? ra 16 byte.");
        synchronized (KEY_LOCK) { deblurKey = key; }
    }

    private static byte[] ensureKeyLoaded() throws IOException {
        synchronized (KEY_LOCK) {
            if (deblurKey != null) return deblurKey;
        }
        throw new IOException("Thi?u DEBLUR_KEY. App ph?i g?i DynamicDeblurPatcher.loadEnv(...) l?c kh?i ??ng.");
    }

    static byte[] ensureKeyLoadedForCaller() throws IOException { return ensureKeyLoaded(); }

    // Pure-Java Base64 decoder (RFC 4648) so this class can be tested without android.util.Base64.
    static byte[] decodeBase64(String s) throws IOException {
        if (s == null) return new byte[0];
        String in = s.trim();
        // Accept URL-safe too just in case.
        in = in.replace('-', '+').replace('_', '/');
        int pad = 0;
        int len = in.length();
        while (len > 0 && in.charAt(len - 1) == '=') { pad++; len--; }
        ByteArrayOutputStream out = new ByteArrayOutputStream((in.length() * 3) / 4 + 4);
        int val = 0;
        int bits = -8;
        for (int i = 0; i < in.length(); i++) {
            char c = in.charAt(i);
            int d;
            if (c >= 'A' && c <= 'Z') d = c - 'A';
            else if (c >= 'a' && c <= 'z') d = c - 'a' + 26;
            else if (c >= '0' && c <= '9') d = c - '0' + 52;
            else if (c == '+') d = 62;
            else if (c == '/') d = 63;
            else if (c == '=' || c == '\r' || c == '\n' || c == ' ' || c == '\t') continue;
            else throw new IOException("Base64 kh?ng h?p l?: k? t? '" + c + "'");
            val = (val << 6) | d;
            bits += 6;
            if (bits >= 0) {
                out.write((val >> bits) & 0xFF);
                bits -= 8;
            }
        }
        return out.toByteArray();
    }

    // ---------------- CRC32 + GF(2) solver ----------------
    private static final class GF2Mat {
        final long[] cols;
        GF2Mat(long[] cols) { this.cols = cols; }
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
            while (n > 0) {
                if ((n & 1L) != 0L) r = r.mul(b);
                n >>>= 1;
                if (n > 0) b = b.mul(b);
            }
            return r;
        }
    }

    private static long[] buildCrcTable() {
        long[] table = new long[256];
        for (int i = 0; i < 256; i++) {
            long c = i;
            for (int j = 0; j < 8; j++) c = ((c & 1L) != 0L) ? ((c >>> 1) ^ 0xEDB88320L) : (c >>> 1);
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

    static long computeCrc32(byte[] data, int off, int len) {
        long state = 0L;
        int end = off + len;
        for (int i = off; i < end; i++) {
            int idx = (int) ((state ^ (data[i] & 0xFFL)) & 0xFFL);
            state = ((state >>> 8) ^ CRC_TABLE[idx]) & 0xFFFFFFFFL;
        }
        return state & 0xFFFFFFFFL;
    }

    private static Long solveLinear32(long[] cols, long rhs) {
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
        for (int col = 0; col < 32 && row < 32; col++) {
            long bit = 1L << col;
            int piv = -1;
            for (int r = row; r < 32; r++) { if ((rows[r] & bit) != 0L) { piv = r; break; } }
            if (piv < 0) continue;
            long tmp = rows[piv]; rows[piv] = rows[row]; rows[row] = tmp;
            long pivRow = rows[row];
            where[col] = row;
            for (int r = 0; r < 32; r++) {
                if (r != row && (rows[r] & bit) != 0L) rows[r] ^= pivRow;
            }
            row++;
        }
        for (int r = row; r < 32; r++) if (((rows[r] >>> 32) & 1L) != 0L) return null;
        long x = 0L;
        for (int col = 0; col < 32; col++) {
            int w = where[col];
            if (w >= 0 && ((rows[w] >>> 32) & 1L) != 0L) x |= (1L << col);
        }
        return x & 0xFFFFFFFFL;
    }

    private static boolean patchSegmentCrc32(byte[] buf, int freePos, long wantCrc) {
        if (freePos < 0 || freePos + 4 > buf.length) return false;
        long curCrc = computeCrc32(buf, 0, buf.length);
        long targetDelta = (curCrc ^ wantCrc) & 0xFFFFFFFFL;
        if (targetDelta == 0L) return true;
        int tailLen = buf.length - (freePos + 4);
        GF2Mat tpTail = tailLen > 0 ? MATRIX_T.power(tailLen) : GF2Mat.identity();
        long[] cols = new long[32];
        for (int k = 0; k < 32; k++) cols[k] = tpTail.apply(BASE_COLS[k]);
        Long sol = solveLinear32(cols, targetDelta);
        if (sol == null) return false;
        long x = sol;
        for (int b = 0; b < 4; b++) {
            int v = buf[freePos + b] & 0xFF;
            v ^= (int) ((x >>> (8 * b)) & 0xFFL);
            buf[freePos + b] = (byte) v;
        }
        return computeCrc32(buf, 0, buf.length) == (wantCrc & 0xFFFFFFFFL);
    }

    // ---------------- endian helpers ----------------
    private static int u16be(byte[] b, int p) { return ((b[p] & 0xFF) << 8) | (b[p + 1] & 0xFF); }
    private static long u32be(byte[] b, int p) { return (((long)(b[p] & 0xFF)) << 24) | (((long)(b[p + 1] & 0xFF)) << 16) | (((long)(b[p + 2] & 0xFF)) << 8) | ((long)(b[p + 3] & 0xFF)); }
    private static long i64be(byte[] b, int p) { return (u32be(b, p) << 32) | u32be(b, p + 4); }
    private static void w32be(byte[] b, int p, long v) { b[p]=(byte)(v>>>24); b[p+1]=(byte)(v>>>16); b[p+2]=(byte)(v>>>8); b[p+3]=(byte)v; }
    private static void w64be(byte[] b, int p, long v) { w32be(b,p,(v>>>32)&0xFFFFFFFFL); w32be(b,p+4,v&0xFFFFFFFFL); }
    private static void w16be(byte[] b, int p, int v) { b[p]=(byte)(v>>>8); b[p+1]=(byte)v; }
    private static int u32leI(byte[] b, int p) { return (b[p] & 0xFF) | ((b[p+1]&0xFF)<<8) | ((b[p+2]&0xFF)<<16) | ((b[p+3]&0xFF)<<24); }
    private static long u32leL(byte[] b, int p) { return ((long)u32leI(b,p)) & 0xFFFFFFFFL; }
    private static int i32le(byte[] b, int p) { return u32leI(b,p); }
    private static long u64le(byte[] b, int p) { return (u32leL(b,p)) | (u32leL(b,p+4) << 32); }
    private static long i64le(byte[] b, int p) { return u64le(b,p); }
    private static int cstrEnd(byte[] b, int p) { int e=p; while (e < b.length && b[e] != 0) e++; return e; }
    private static void w32le(byte[] b, int p, int v) { b[p]=(byte)v; b[p+1]=(byte)(v>>>8); b[p+2]=(byte)(v>>>16); b[p+3]=(byte)(v>>>24); }
    private static void w64le(byte[] b, int p, long v) { w32le(b,p,(int)v); w32le(b,p+4,(int)(v>>>32)); }

    // ---------------- YooAsset manifest scanner (streaming, low RAM) ----------------
    private static final class ManifestTarget {
        final String version;
        final List<String> relPaths;
        ManifestTarget(String version, List<String> relPaths) { this.version = version; this.relPaths = relPaths; }
    }

    private static String detectLatestDefaultManifest(String gf, String[] outVer) {
        String mfDir = gf + "/.res/default_package/ManifestFiles";
        File dir = new File(mfDir);
        File[] list = dir.listFiles();
        if (list == null) return null;
        String bestPath = null;
        long bestNum = -1;
        String bestVer = "";
        for (File f : list) {
            String name = f.getName();
            if (!name.startsWith("0release_default_package_") || !name.endsWith(".bytes")) continue;
            String ver = name.substring("0release_default_package_".length(), name.length() - ".bytes".length());
            try {
                long v = Long.parseLong(ver);
                if (v > bestNum) { bestNum = v; bestVer = ver; bestPath = f.getAbsolutePath(); }
            } catch (NumberFormatException ignored) {}
        }
        if (outVer != null && outVer.length > 0) outVer[0] = bestVer;
        return bestPath;
    }

    private static String decodeB38(long n) {
        if (n == 0) return "";
        char[] buf = new char[16];
        int k = 16;
        long rem = n;
        while (rem != 0L) {
            int d = (int) Long.remainderUnsigned(rem, 38L);
            rem = Long.divideUnsigned(rem, 38L);
            buf[--k] = BASE38_ALPHA.charAt(d);
        }
        return new String(buf, k, 16 - k);
    }

    /**
     * Parse a local manifest file (already copied from device) and return relative pack paths
     * (under game files dir) whose bundle hash matches the known deblur targets.
     * Does NOT check on-device existence; caller should probe via shell.
     */
    static List<String> findTargetAndroidPackRelativesFromManifest(File manifestLocalFile) throws Exception {
        // Stream-parse manifest to avoid 54MB allocation.
        DataInputStream din = new DataInputStream(new BufferedInputStream(new FileInputStream(manifestLocalFile), 1024 * 1024));
        try {
            byte[] u4 = new byte[4];
            byte[] u8 = new byte[8];
            // magic
            readFully(din, u4, 4);
            long magic = u32leL(u4, 0);
            if (magic != 0x594F4FL) throw new IOException("Manifest kh?ng ??ng ??nh d?ng YooAsset.");

            // strings: file_ver, 5 strings
            skipString(din, u4);
            // flags(3B) + name_style(i32) + bundle_type(i32)
            readFully(din, u4, 3); // flags
            readFully(din, u4, 4); readFully(din, u4, 4);
            // pipeline, package, version, note
            skipString(din, u4); skipString(din, u4); skipString(din, u4); skipString(din, u4);

            // assets
            readFully(din, u4, 4);
            int assetCnt = i32le(u4, 0);
            skipFully(din, (long) assetCnt * 24L); // 6 ints per asset

            // dependencies
            readFully(din, u4, 4);
            int depCnt = i32le(u4, 0);
            skipFully(din, (long) depCnt * 4L);

            // bundles
            readFully(din, u4, 4);
            int bundleCnt = i32le(u4, 0);
            int[] bNameIdx = new int[bundleCnt];
            int[] bPackId = new int[bundleCnt];
            byte[] bRec = new byte[56];
            for (int i = 0; i < bundleCnt; i++) {
                readFully(din, bRec, 56);
                bNameIdx[i] = i32le(bRec, 12);
                bPackId[i] = i32le(bRec, 32);
            }

            // bundle_refs
            readFully(din, u4, 4);
            int brefCnt = i32le(u4, 0);
            skipFully(din, (long) brefCnt * 4L);

            // hashes
            readFully(din, u4, 4);
            int hashCnt = i32le(u4, 0);
            boolean[] hashHit = new boolean[hashCnt];
            for (int i = 0; i < hashCnt; i++) {
                readFully(din, u8, 8); long h0 = u64le(u8, 0);
                readFully(din, u8, 8); long h1 = u64le(u8, 0);
                String key = String.format(Locale.ROOT, "%016x:%016x", h0, h1);
                if (ANDROID_TARGET_BUNDLE_HASHES.contains(key)) hashHit[i] = true;
            }

            // packs
            readFully(din, u4, 4);
            int packCnt = i32le(u4, 0);
            String[] packNames = new String[packCnt];
            byte[] pRec = new byte[48];
            for (int i = 0; i < packCnt; i++) {
                readFully(din, pRec, 48);
                long n0 = u64le(pRec, 0);
                long n1 = u64le(pRec, 8);
                packNames[i] = decodeB38(n0) + decodeB38(n1);
            }

            Set<String> packNameSet = new HashSet<String>();
            for (int bi = 0; bi < bundleCnt; bi++) {
                int ni = bNameIdx[bi];
                if (ni >= 0 && ni < hashCnt && hashHit[ni]) {
                    int pid = bPackId[bi];
                    if (pid >= 0 && pid < packCnt) packNameSet.add(packNames[pid]);
                }
            }

            List<String> rels = new ArrayList<String>();
            Set<String> added = new HashSet<String>();
            for (String pn : packNameSet) {
                String cand = ".res/default_package/BundleFiles/" + pn;
                if (added.add(cand)) rels.add(cand);
            }
            // Builtin fallbacks (known names) always included; caller probes existence.
            for (String builtin : BUILTIN_DEBLUR_REL_PATHS) {
                if (added.add(builtin)) rels.add(builtin);
            }
            return rels;
        } finally {
            try { din.close(); } catch (Throwable ignored) {}
        }
    }

    private static void readFully(java.io.InputStream in, byte[] buf, int n) throws IOException {
        int off = 0;
        while (off < n) {
            int r = in.read(buf, off, n - off);
            if (r < 0) throw new IOException("EOF khi ??c manifest");
            off += r;
        }
    }
    private static void skipFully(java.io.InputStream in, long n) throws IOException {
        long left = n;
        while (left > 0) {
            long s = in.skip(left);
            if (s > 0) { left -= s; continue; }
            if (in.read() < 0) throw new IOException("EOF khi skip manifest");
            left--;
        }
    }
    private static void skipString(java.io.InputStream in, byte[] u4) throws IOException {
        readFully(in, u4, 2);
        int n = ((u4[0] & 0xFF) | ((u4[1] & 0xFF) << 8));
        skipFully(in, n);
    }

    // ---------------- Manjuu ArchiveStorageDecryptor + LZ4 encryption ----------------
    private static final class ManjuuDecryptor {
        final int[] index = new int[16];
        final int[] substitute = new int[16];
        final byte[] rawHeader;
        final byte[] aesKey;

        private ManjuuDecryptor(byte[] idx, byte[] sub, byte[] rawHeader, byte[] aesKey) {
            for (int i = 0; i < 16; i++) { index[i] = idx[i] & 0xFF; substitute[i] = sub[i] & 0xFF; }
            this.rawHeader = rawHeader;
            this.aesKey = aesKey;
        }

        private static byte[] decryptKeyBlock(byte[] keyVec, byte[] dataVec, byte[] aesKey) throws Exception {
            Cipher c = Cipher.getInstance("AES/ECB/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(aesKey, "AES"));
            byte[] kOut = c.doFinal(keyVec);
            byte[] r = new byte[16];
            for (int i = 0; i < 16; i++) r[i] = (byte) ((dataVec[i] & 0xFF) ^ (kOut[i] & 0xFF));
            return r;
        }

        static final class ParseResult { final ManjuuDecryptor dec; final int encHeaderEnd; ParseResult(ManjuuDecryptor d, int e){dec=d;encHeaderEnd=e;} }

        static ParseResult parse(byte[] raw, int headerEndPos, byte[] aesKey) throws Exception {
            int p = headerEndPos + 4; // skip unknown_1 (uint32)
            byte[] data = Arrays.copyOfRange(raw, p, p + 16); p += 16;
            byte[] key = Arrays.copyOfRange(raw, p, p + 16); p += 16;
            p += 1; // dummy
            byte[] dataSig = Arrays.copyOfRange(raw, p, p + 16); p += 16;
            byte[] keySig = Arrays.copyOfRange(raw, p, p + 16); p += 16;
            p += 1; // dummy
            int encHeaderEnd = p;

            byte[] sig = decryptKeyBlock(keySig, dataSig, aesKey);
            for (int i = 0; i < 16; i++) {
                if (sig[i] != MANJUU_SIGNATURE[i]) throw new IOException("Sai DEBLUR_KEY (Manjuu signature mismatch).");
            }
            byte[] dec = decryptKeyBlock(key, data, aesKey);
            byte[] nibbles = new byte[32];
            for (int i = 0; i < 16; i++) {
                nibbles[i * 2] = (byte) ((dec[i] & 0xFF) >>> 4);
                nibbles[i * 2 + 1] = (byte) (dec[i] & 0x0F);
            }
            byte[] idx = Arrays.copyOfRange(nibbles, 0, 16);
            byte[] sub = new byte[16];
            int k = 0;
            for (int j = 0; j < 4; j++)
                for (int i = 0; i < 4; i++)
                    sub[k++] = nibbles[16 + i * 4 + j];
            byte[] hdrCopy = Arrays.copyOfRange(raw, headerEndPos, encHeaderEnd);
            return new ParseResult(new ManjuuDecryptor(idx, sub, hdrCopy, aesKey), encHeaderEnd);
        }

        private static final class Cursor { int pos; int idx; Cursor(int p, int i){pos=p;idx=i;} }

        private int decryptByte(byte[] buf, Cursor c) {
            int b = substitute[((c.idx >> 2) & 3) + 4]
                  + substitute[c.idx & 3]
                  + substitute[((c.idx >> 4) & 3) + 8]
                  + substitute[((c.idx & 0xFF) >> 6) + 12];
            int v = buf[c.pos] & 0xFF;
            int d = ((index[v & 0xF] - b) & 0xF) | (0x10 * ((index[(v >>> 4) & 0xF] - b) & 0xF));
            buf[c.pos] = (byte) d;
            c.pos++; c.idx++;
            return d & 0xFF;
        }

        byte[] decryptBlock(byte[] src, int offset, int count, int blockIndex) {
            byte[] buf = new byte[count];
            System.arraycopy(src, offset, buf, 0, count);
            int pos = 0;
            int indexState = blockIndex;
            while (pos < count) {
                Cursor c = new Cursor(pos, indexState);
                int curByte = decryptByte(buf, c);
                int byteHigh = (curByte >>> 4) & 0xF;
                int byteLow = curByte & 0xF;
                if (byteHigh == 0xF) {
                    int b = 0xFF;
                    while (b == 0xFF && c.pos < count) {
                        b = decryptByte(buf, c);
                        byteHigh += b;
                    }
                }
                pos = c.pos;
                indexState = c.idx;
                pos += byteHigh;
                if (pos < count) {
                    c = new Cursor(pos, indexState);
                    decryptByte(buf, c);
                    if (c.pos < count) decryptByte(buf, c);
                    if (byteLow == 0xF) {
                        int b = 0xFF;
                        while (b == 0xFF && c.pos < count) {
                            b = decryptByte(buf, c);
                        }
                    }
                    pos = c.pos;
                    indexState = c.idx;
                }
            }
            return buf;
        }

        private int encryptOne(byte[] plain, byte[] outBuf, int[] inv, Cursor c) {
            int b = substitute[((c.idx >> 2) & 3) + 4]
                  + substitute[c.idx & 3]
                  + substitute[((c.idx >> 4) & 3) + 8]
                  + substitute[((c.idx & 0xFF) >> 6) + 12];
            int v = plain[c.pos] & 0xFF;
            outBuf[c.pos] = (byte) (inv[(((v >>> 4) + b) & 0xF)] * 16 + inv[((v & 0xF) + b) & 0xF]);
            c.pos++; c.idx++;
            return v;
        }

        byte[] encryptBlock(byte[] plain, int blockIndex) {
            byte[] outBuf = Arrays.copyOf(plain, plain.length);
            int[] inv = new int[16];
            for (int i = 0; i < 16; i++) inv[index[i]] = i;
            int offset = 0;
            int indexState = blockIndex;
            while (offset < plain.length) {
                Cursor c = new Cursor(offset, indexState);
                int token = encryptOne(plain, outBuf, inv, c);
                int high = (token >>> 4) & 0xF;
                int low = token & 0xF;
                if (high == 15) {
                    int v = 255;
                    while (v == 255 && c.pos < plain.length) {
                        v = encryptOne(plain, outBuf, inv, c);
                        high += v;
                    }
                }
                c.pos += high;
                if (c.pos < plain.length) {
                    encryptOne(plain, outBuf, inv, c);
                    if (c.pos < plain.length) encryptOne(plain, outBuf, inv, c);
                    if (low == 15) {
                        int v = 255;
                        while (v == 255 && c.pos < plain.length) {
                            v = encryptOne(plain, outBuf, inv, c);
                        }
                    }
                }
                offset = c.pos;
                indexState = c.idx + 0; // keep same counter domain as decrypt
                indexState = indexState - 0; // no-op
                indexState = indexState - (c.idx - c.idx);
                indexState = blockIndex + (indexState - blockIndex);
                // The original logic increments index once per outer loop iteration (curIdx was local and not written back except index++).
                indexState = blockIndex + ((offset == plain.length) ? 0 : 0);
                // Fix: mirror C# exactly: index++ per while iteration
                // We'll restructure below by tracking index separately.
                break; // restructure
            }
            // Re-implement cleanly mirroring C#
            return encryptBlockClean(plain, blockIndex, inv);
        }

        private byte[] encryptBlockClean(byte[] plain, int blockIndex, int[] inv) {
            byte[] outBuf = Arrays.copyOf(plain, plain.length);
            int offset = 0;
            int indexState = blockIndex;
            while (offset < plain.length) {
                int idx = indexState;
                Cursor c = new Cursor(offset, idx);
                int token = encryptOne(plain, outBuf, inv, c);
                int high = (token >>> 4) & 0xF;
                int low = token & 0xF;
                if (high == 15) {
                    int v = 255;
                    while (v == 255 && c.pos < plain.length) {
                        v = encryptOne(plain, outBuf, inv, c);
                        high += v;
                    }
                }
                c.pos += high;
                if (c.pos < plain.length) {
                    encryptOne(plain, outBuf, inv, c);
                    if (c.pos < plain.length) encryptOne(plain, outBuf, inv, c);
                    if (low == 15) {
                        int v = 255;
                        while (v == 255 && c.pos < plain.length) {
                            v = encryptOne(plain, outBuf, inv, c);
                        }
                    }
                }
                offset = c.pos;
                indexState++;
            }
            return outBuf;
        }
    }

    // ---------------- LZ4 block codec ----------------
    private static byte[] lz4Decompress(byte[] src, int offset, int srcLen, int uncompressedSize) {
        byte[] dst = new byte[uncompressedSize];
        int sp = offset;
        int send = offset + srcLen;
        int dp = 0;
        while (sp < send) {
            int token = src[sp++] & 0xFF;
            int litLen = token >>> 4;
            if (litLen == 15) {
                int b;
                do { b = src[sp++] & 0xFF; litLen += b; } while (b == 255);
            }
            if (litLen > 0) {
                System.arraycopy(src, sp, dst, dp, litLen);
                sp += litLen; dp += litLen;
            }
            if (sp >= send) break;
            int matchDist = (src[sp] & 0xFF) | ((src[sp + 1] & 0xFF) << 8);
            sp += 2;
            int matchLen = token & 0xF;
            if (matchLen == 15) {
                int b;
                do { b = src[sp++] & 0xFF; matchLen += b; } while (b == 255);
            }
            matchLen += 4;
            int mp = dp - matchDist;
            for (int i = 0; i < matchLen; i++) dst[dp++] = dst[mp++];
        }
        if (dp != uncompressedSize) throw new RuntimeException("LZ4 decompress size mismatch: " + dp + " != " + uncompressedSize);
        return dst;
    }

    private static final class Seq { int litStart, litLen, matchLen, matchDist; Seq(int a,int b,int c,int d){litStart=a;litLen=b;matchLen=c;matchDist=d;} }

    private static void emitLastLiterals(byte[] src, int offset, int litLen, byte[] dst, int[] dpRef) {
        int dp = dpRef[0];
        int tokenHigh = litLen >= 15 ? 15 : litLen;
        dst[dp++] = (byte) (tokenHigh << 4);
        if (litLen >= 15) {
            int rem = litLen - 15;
            while (rem >= 255) { dst[dp++] = (byte)255; rem -= 255; }
            dst[dp++] = (byte) rem;
        }
        if (litLen > 0) {
            System.arraycopy(src, offset, dst, dp, litLen);
            dp += litLen;
        }
        dpRef[0] = dp;
    }

    private static byte[] lz4CompressOptimal(byte[] src) {
        int len = src.length;
        if (len == 0) return new byte[0];
        byte[] dst = new byte[len + (len / 255) + 32];
        int[] dpRef = new int[]{0};
        if (len < 13) {
            emitLastLiterals(src, 0, len, dst, dpRef);
            return Arrays.copyOf(dst, dpRef[0]);
        }
        final int HashBits = 16;
        final int HashSize = 1 << HashBits;
        int[] head = new int[HashSize];
        Arrays.fill(head, -1);
        int[] chain = new int[len];

        int[] mp = new int[len + 1];
        int[] lp = new int[len + 1];
        int[] llArr = new int[len + 1];
        int[] bestFrom = new int[len + 1];
        int[] bestDist = new int[len + 1];
        boolean[] bestWasLit = new boolean[len + 1];
        int big = Integer.MAX_VALUE / 2;
        Arrays.fill(mp, big); Arrays.fill(lp, big);
        mp[0] = 0;

        int mfLimit = len - 12;
        int matchLimit = len - 5;
        for (int i = 0; i < len; i++) {
            if (mp[i] < big) {
                int np = mp[i] + 2;
                if (np < lp[i + 1] || (np == lp[i + 1] && 1 < llArr[i + 1])) { lp[i + 1] = np; llArr[i + 1] = 1; }
            }
            if (lp[i] < big) {
                int cLit = llArr[i];
                int step = 1 + ((cLit == 14 || (cLit > 14 && (cLit - 14) % 255 == 0)) ? 1 : 0);
                int np = lp[i] + step;
                int nLit = cLit + 1;
                if (np < lp[i + 1] || (np == lp[i + 1] && nLit < llArr[i + 1])) { lp[i + 1] = np; llArr[i + 1] = nLit; }
            }
            if (i >= mfLimit) continue;
            int w = (src[i] & 0xFF) | ((src[i+1]&0xFF)<<8) | ((src[i+2]&0xFF)<<16) | ((src[i+3]&0xFF)<<24);
            int h = (int) (((w * 2654435761L) & 0xFFFFFFFFL) >>> (32 - HashBits));
            int cand = head[h];
            chain[i] = cand;
            head[h] = i;

            int fromMatchCost = mp[i] + 3;
            int fromLitCost = lp[i] + 2;
            int baseMatchCost; boolean useLit;
            if (fromLitCost <= fromMatchCost) { baseMatchCost = fromLitCost; useLit = true; }
            else { baseMatchCost = fromMatchCost; useLit = false; }
            if (baseMatchCost >= big) continue;

            int minPos = Math.max(0, i - 65535);
            int bestLen = 3;
            int maxM = matchLimit - i;
            while (cand >= minPos && bestLen < maxM) {
                if (src[cand + bestLen] == src[i + bestLen]
                        && src[cand + bestLen - 3] == src[i + bestLen - 3]
                        && (src[cand]&0xFF)==(src[i]&0xFF) && (src[cand+1]&0xFF)==(src[i+1]&0xFF)
                        && (src[cand+2]&0xFF)==(src[i+2]&0xFF) && (src[cand+3]&0xFF)==(src[i+3]&0xFF)) {
                    int m = 4;
                    while (m < maxM && src[cand + m] == src[i + m]) m++;
                    if (m > bestLen) {
                        int off = i - cand;
                        for (int k = bestLen + 1; k <= m; k++) {
                            int mlExtra = (k - 4 >= 15) ? (1 + (k - 4 - 15) / 255) : 0;
                            int np = baseMatchCost + mlExtra;
                            if (np < mp[i + k]) { mp[i + k] = np; bestFrom[i + k] = i; bestDist[i + k] = off; bestWasLit[i + k] = useLit; }
                        }
                        bestLen = m;
                    }
                }
                cand = chain[cand];
            }
        }

        int lastLits = llArr[len];
        ArrayList<Seq> revSeqs = new ArrayList<Seq>();
        revSeqs.add(new Seq(len - lastLits, lastLits, 0, 0));
        int pos = len - lastLits;
        while (pos > 0) {
            int mStart = bestFrom[pos];
            int mLen = pos - mStart;
            int dist = bestDist[pos];
            int lLen = bestWasLit[pos] ? llArr[mStart] : 0;
            int lStart = mStart - lLen;
            revSeqs.add(new Seq(lStart, lLen, mLen, dist));
            pos = lStart;
        }

        for (int si = revSeqs.size() - 1; si >= 0; si--) {
            Seq sq = revSeqs.get(si);
            if (sq.matchLen == 0) {
                emitLastLiterals(src, sq.litStart, sq.litLen, dst, dpRef);
                break;
            }
            int dp = dpRef[0];
            int tokenHigh = sq.litLen >= 15 ? 15 : sq.litLen;
            int encMatch = sq.matchLen - 4;
            int tokenLow = encMatch >= 15 ? 15 : encMatch;
            dst[dp++] = (byte) ((tokenHigh << 4) | tokenLow);
            if (sq.litLen >= 15) {
                int rem = sq.litLen - 15;
                while (rem >= 255) { dst[dp++] = (byte)255; rem -= 255; }
                dst[dp++] = (byte) rem;
            }
            if (sq.litLen > 0) { System.arraycopy(src, sq.litStart, dst, dp, sq.litLen); dp += sq.litLen; }
            dst[dp++] = (byte) (sq.matchDist & 0xFF);
            dst[dp++] = (byte) ((sq.matchDist >>> 8) & 0xFF);
            if (encMatch >= 15) {
                int rem = encMatch - 15;
                while (rem >= 255) { dst[dp++] = (byte)255; rem -= 255; }
                dst[dp++] = (byte) rem;
            }
            dpRef[0] = dp;
        }
        return Arrays.copyOf(dst, dpRef[0]);
    }

    // ---------------- Unity TypeTree + SerializedFile patcher ----------------
    private static final class TTNode {
        int level;
        String type;
        String name;
        int byteSize;
        int metaFlag;
        final ArrayList<TTNode> children = new ArrayList<TTNode>();
        boolean isAligned() { return (metaFlag & 0x4000) != 0; }
    }

    private static Map<Long, String> buildCommonStrings() {
        String[] strs = new String[]{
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
        Map<Long, String> d = new HashMap<Long, String>();
        long off = 0;
        for (String s : strs) {
            d.put(off, s);
            off += (long) s.getBytes(StandardCharsets.UTF_8).length + 1L;
        }
        return d;
    }

    private static String readTTString(byte[] sb, long val) {
        if ((val & 0x80000000L) == 0) {
            int off = (int) val;
            int e = off;
            while (e < sb.length && sb[e] != 0) e++;
            return new String(sb, off, e - off, StandardCharsets.UTF_8);
        }
        String common = COMMON_STRINGS.get(val & 0x7FFFFFFFL);
        return common != null ? common : "";
    }

    private static final class IntRef { int v; IntRef(int v){this.v=v;} }

    private static TTNode parseTypeTreeBlob(byte[] m, IntRef pRef, int version) {
        int p = pRef.v;
        int nodeCount = i32le(m, p); p += 4;
        int sbSize = i32le(m, p); p += 4;
        int nodeBytes = (version >= 19) ? 32 : 24;
        int nodesStart = p;
        p += nodeCount * nodeBytes;
        byte[] sb = new byte[sbSize];
        System.arraycopy(m, p, sb, 0, sbSize);
        p += sbSize;
        pRef.v = p;

        TTNode fakeRoot = new TTNode(); fakeRoot.level = -1;
        ArrayList<TTNode> stack = new ArrayList<TTNode>();
        stack.add(fakeRoot);
        TTNode parent = fakeRoot;
        TTNode prev = fakeRoot;

        for (int i = 0; i < nodeCount; i++) {
            int np = nodesStart + i * nodeBytes;
            int lvl = m[np + 2] & 0xFF;
            long typeOff = u32leL(m, np + 4);
            long nameOff = u32leL(m, np + 8);
            int byteSize = i32le(m, np + 12);
            int metaFlag = i32le(m, np + 20);
            TTNode node = new TTNode();
            node.level = lvl;
            node.type = readTTString(sb, typeOff);
            node.name = readTTString(sb, nameOff);
            node.byteSize = byteSize;
            node.metaFlag = metaFlag;
            if (node.level > prev.level) {
                stack.add(parent);
                parent = prev;
            } else if (node.level < prev.level) {
                while (node.level <= parent.level) {
                    parent = stack.remove(stack.size() - 1);
                }
            }
            parent.children.add(node);
            prev = node;
        }
        return fakeRoot.children.size() > 0 ? fakeRoot.children.get(0) : null;
    }

    private static boolean typeTreeHasDeblurKeys(TTNode root) {
        if (root == null) return false;
        ArrayList<TTNode> stack = new ArrayList<TTNode>();
        stack.add(root);
        while (!stack.isEmpty()) {
            TTNode n = stack.remove(stack.size() - 1);
            if (n.name != null && !n.name.isEmpty() && ALL_KEYS.contains(n.name)) return true;
            for (int i = n.children.size() - 1; i >= 0; i--) stack.add(n.children.get(i));
        }
        return false;
    }

    private static int primitiveFixedSize(String type) {
        if ("SInt8".equals(type) || "UInt8".equals(type) || "char".equals(type) || "bool".equals(type)) return 1;
        if ("short".equals(type) || "SInt16".equals(type) || "unsigned short".equals(type) || "UInt16".equals(type)) return 2;
        if ("int".equals(type) || "SInt32".equals(type) || "unsigned int".equals(type) || "UInt32".equals(type) || "Type*".equals(type) || "float".equals(type)) return 4;
        if ("long long".equals(type) || "SInt64".equals(type) || "unsigned long long".equals(type) || "UInt64".equals(type) || "FileSize".equals(type) || "double".equals(type)) return 8;
        return -1;
    }

    private static float readFloatLE(byte[] b, int off) {
        return Float.intBitsToFloat(u32leI(b, off));
    }
    private static void writeFloatLE(byte[] b, int off, float v) {
        w32le(b, off, Float.floatToRawIntBits(v));
    }
    private static int readI32LEb(byte[] b, int off) { return u32leI(b, off); }
    private static void writeI32LEb(byte[] b, int off, int v) { w32le(b, off, v); }

    private static final class PatchCtx {
        boolean changed;
        boolean supported = true;
    }

    private static boolean rewriteDeblurObject(TTNode node, byte[] src, IntRef rp, int objStart, ByteArrayOutputStream dst, PatchCtx ctx) {
        boolean align = node.isAligned();
        int primSize = primitiveFixedSize(node.type);

        if (primSize > 0 && node.children.isEmpty()) {
            if (rp.v + primSize > src.length) { ctx.supported = false; return false; }
            if ("float".equals(node.type) && FLOAT0_KEYS.contains(node.name)) {
                float cur = readFloatLE(src, rp.v);
                if (cur != 0.0f) ctx.changed = true;
                byte[] tmp = new byte[4]; writeFloatLE(tmp, 0, 0.0f); dst.write(tmp, 0, 4);
            } else if ("float".equals(node.type) && FLOAT_N360_KEYS.contains(node.name)) {
                float cur = readFloatLE(src, rp.v);
                if (cur != -360.0f) ctx.changed = true;
                byte[] tmp = new byte[4]; writeFloatLE(tmp, 0, -360.0f); dst.write(tmp, 0, 4);
            } else if ("float".equals(node.type) && FLOAT_N361_KEYS.contains(node.name)) {
                float cur = readFloatLE(src, rp.v);
                if (cur != -361.0f) ctx.changed = true;
                byte[] tmp = new byte[4]; writeFloatLE(tmp, 0, -361.0f); dst.write(tmp, 0, 4);
            } else if (("int".equals(node.type) || "SInt32".equals(node.type)) && INT0_KEYS.contains(node.name)) {
                int cur = readI32LEb(src, rp.v);
                if (cur != 0) ctx.changed = true;
                byte[] tmp = new byte[4]; writeI32LEb(tmp, 0, 0); dst.write(tmp, 0, 4);
            } else {
                dst.write(src, rp.v, primSize);
            }
            rp.v += primSize;
        } else if ("string".equals(node.type)) {
            int strLen = i32le(src, rp.v);
            rp.v += 4;
            if (strLen < 0 || rp.v + strLen > src.length) { ctx.supported = false; return false; }
            byte[] lenB = new byte[4]; w32le(lenB, 0, strLen); dst.write(lenB, 0, 4);
            dst.write(src, rp.v, strLen);
            rp.v += strLen;
            int pad = (4 - (strLen & 3)) & 3;
            for (int i = 0; i < pad; i++) dst.write(0);
            rp.v += pad;
        } else if ("TypelessData".equals(node.type)) {
            int lenD = i32le(src, rp.v); rp.v += 4;
            if (lenD < 0 || rp.v + lenD > src.length) { ctx.supported = false; return false; }
            byte[] lenB = new byte[4]; w32le(lenB, 0, lenD); dst.write(lenB, 0, 4);
            dst.write(src, rp.v, lenD);
            rp.v += lenD;
        } else if ("ReferencedObject".equals(node.type) || "ManagedReferencesRegistry".equals(node.type)) {
            ctx.supported = false;
            return false;
        } else if (node.children.size() > 0 && "Array".equals(node.children.get(0).type)) {
            TTNode arrNode = node.children.get(0);
            if (arrNode.isAligned()) align = true;
            int arrLen = i32le(src, rp.v); rp.v += 4;
            if (arrLen < 0) { ctx.supported = false; return false; }
            TTNode subType = arrNode.children.get(1);

            if ("hidenFx".equals(node.name) && arrLen > 0) {
                // Skip all elements in src and write count = 0 to dst
                ByteArrayOutputStream sink = new ByteArrayOutputStream();
                PatchCtx dummy = new PatchCtx();
                for (int i = 0; i < arrLen; i++) {
                    if (!rewriteDeblurObject(subType, src, rp, objStart, sink, dummy)) { ctx.supported = dummy.supported; return false; }
                }
                byte[] zero = new byte[4]; w32le(zero, 0, 0); dst.write(zero, 0, 4);
                ctx.changed = true;
            } else {
                byte[] lenB = new byte[4]; w32le(lenB, 0, arrLen); dst.write(lenB, 0, 4);
                for (int i = 0; i < arrLen; i++) {
                    if (!rewriteDeblurObject(subType, src, rp, objStart, dst, ctx)) return false;
                }
            }
            if (subType.isAligned()) {
                int srcOff = (4 - ((rp.v - objStart) & 3)) & 3;
                rp.v += srcOff;
                int dstPad = (4 - (dst.size() & 3)) & 3;
                for (int i = 0; i < dstPad; i++) dst.write(0);
            }
        } else {
            for (int i = 0; i < node.children.size(); i++) {
                if (!rewriteDeblurObject(node.children.get(i), src, rp, objStart, dst, ctx)) return false;
            }
        }

        if (align) {
            int srcPad = (4 - ((rp.v - objStart) & 3)) & 3;
            rp.v += srcPad;
            int dstPad = (4 - (dst.size() & 3)) & 3;
            for (int i = 0; i < dstPad; i++) dst.write(0);
        }
        return true;
    }

    private static final class SfPatchResult {
        final byte[] bytes;
        final boolean modified;
        SfPatchResult(byte[] b, boolean m){bytes=b;modified=m;}
    }

    private static SfPatchResult tryPatchSerializedFile(byte[] sfBytes) {
        if (sfBytes.length < 48) return new SfPatchResult(sfBytes, false);
        long sfVer = u32be(sfBytes, 8);
        if (sfVer < 22) return new SfPatchResult(sfBytes, false); // Azur Promilia files are v22
        boolean bigEndian = sfBytes[16] != 0;
        if (bigEndian) return new SfPatchResult(sfBytes, false);

        long metaSize = u32be(sfBytes, 20);
        long fileSize = i64be(sfBytes, 24);
        long dataOffset = i64be(sfBytes, 32);

        int p = 48;
        int uverEnd = cstrEnd(sfBytes, p); p = uverEnd + 1;
        p += 4; // targetPlatform
        boolean enableTypeTree = (sfBytes[p++] & 0xFF) != 0;
        if (!enableTypeTree) return new SfPatchResult(sfBytes, false);

        int typeCount = i32le(sfBytes, p); p += 4;
        TTNode[] typeRoots = new TTNode[typeCount];
        boolean[] typeDeblur = new boolean[typeCount];
        boolean anyTypeHit = false;
        IntRef pRef = new IntRef(p);
        for (int ti = 0; ti < typeCount; ti++) {
            int classId = i32le(sfBytes, pRef.v); pRef.v += 4;
            pRef.v += 1 + 2; // is_stripped + script_type_index
            if (classId == 114) pRef.v += 16; // script_id Hash128
            pRef.v += 16; // old_type_hash
            TTNode root = parseTypeTreeBlob(sfBytes, pRef, (int) sfVer);
            int depCount = i32le(sfBytes, pRef.v); pRef.v += 4;
            pRef.v += depCount * 4;
            typeRoots[ti] = root;
            if (classId == 114 && typeTreeHasDeblurKeys(root)) {
                typeDeblur[ti] = true;
                anyTypeHit = true;
            }
        }
        p = pRef.v;
        if (!anyTypeHit) return new SfPatchResult(sfBytes, false);

        int objCount = i32le(sfBytes, p); p += 4;
        int[] objEntryPos = new int[objCount];
        long[] objByteStart = new long[objCount];
        long[] objByteSize = new long[objCount];
        int[] objTypeId = new int[objCount];
        boolean anyObjHit = false;

        for (int oi = 0; oi < objCount; oi++) {
            p = (p + 3) & ~3;
            objEntryPos[oi] = p;
            long bStart = i64le(sfBytes, p + 8);
            long bSize = u32leL(sfBytes, p + 16);
            int tId = i32le(sfBytes, p + 20);
            objByteStart[oi] = bStart;
            objByteSize[oi] = bSize;
            objTypeId[oi] = tId;
            if (tId >= 0 && tId < typeCount && typeDeblur[tId]) anyObjHit = true;
            p += 24;
        }
        if (!anyObjHit) return new SfPatchResult(sfBytes, false);

        byte[][] newPayloads = new byte[objCount][];
        boolean anySizeDelta = false;
        boolean anyGrew = false;
        boolean modified = false;
        for (int oi = 0; oi < objCount; oi++) {
            int absStart = (int) (dataOffset + objByteStart[oi]);
            int absLen = (int) objByteSize[oi];
            int tId = objTypeId[oi];
            if (tId >= 0 && tId < typeCount && typeDeblur[tId]) {
                IntRef rp = new IntRef(absStart);
                PatchCtx ctx = new PatchCtx();
                ByteArrayOutputStream ms = new ByteArrayOutputStream(absLen);
                if (rewriteDeblurObject(typeRoots[tId], sfBytes, rp, absStart, ms, ctx)
                        && ctx.supported && (rp.v - absStart) == absLen && ctx.changed) {
                    newPayloads[oi] = ms.toByteArray();
                    modified = true;
                    if (newPayloads[oi].length != absLen) anySizeDelta = true;
                    if (newPayloads[oi].length > absLen) anyGrew = true;
                    continue;
                }
            }
            newPayloads[oi] = null;
        }
        if (!modified) return new SfPatchResult(sfBytes, false);

        if (!anySizeDelta || !anyGrew) {
            // In-place: keep every object at original offset
            byte[] resInPlace = Arrays.copyOf(sfBytes, sfBytes.length);
            for (int oi = 0; oi < objCount; oi++) {
                if (newPayloads[oi] == null) continue;
                int pos2 = (int) (dataOffset + objByteStart[oi]);
                int origSz = (int) objByteSize[oi];
                int newSz = newPayloads[oi].length;
                System.arraycopy(newPayloads[oi], 0, resInPlace, pos2, newSz);
                for (int k = newSz; k < origSz; k++) resInPlace[pos2 + k] = 0;
                if (newSz != origSz) {
                    byte[] szBytes = new byte[4]; w32le(szBytes, 0, newSz);
                    System.arraycopy(szBytes, 0, resInPlace, objEntryPos[oi] + 16, 4);
                }
            }
            return new SfPatchResult(resInPlace, true);
        }

        // Rebuild data section sorted by original byteStart
        Integer[] order = new Integer[objCount];
        for (int oi = 0; oi < objCount; oi++) order[oi] = oi;
        Arrays.sort(order, (a, b) -> Long.compare(objByteStart[a], objByteStart[b]));

        byte[] outPrefix = Arrays.copyOf(sfBytes, (int) dataOffset);
        ByteArrayOutputStream dataStream = new ByteArrayOutputStream();
        for (int idx = 0; idx < objCount; idx++) {
            int oi = order[idx];
            while ((dataStream.size() & 7) != 0) dataStream.write(0);
            long relOff = dataStream.size();
            byte[] payload = newPayloads[oi];
            int sz;
            if (payload != null) {
                dataStream.write(payload, 0, payload.length);
                sz = payload.length;
            } else {
                sz = (int) objByteSize[oi];
                dataStream.write(sfBytes, (int) (dataOffset + objByteStart[oi]), sz);
            }
            int ep = objEntryPos[oi];
            byte[] offBytes = new byte[8]; w64le(offBytes, 0, relOff);
            byte[] szBytes = new byte[4]; w32le(szBytes, 0, sz);
            System.arraycopy(offBytes, 0, outPrefix, ep + 8, 8);
            System.arraycopy(szBytes, 0, outPrefix, ep + 16, 4);
        }
        long newFileSize = dataOffset + dataStream.size();
        // patch header fileSize at 24 (big-endian uint64)
        w64be(outPrefix, 24, newFileSize);
        byte[] dBytes = dataStream.toByteArray();
        byte[] res = new byte[(int) newFileSize];
        System.arraycopy(outPrefix, 0, res, 0, (int) dataOffset);
        System.arraycopy(dBytes, 0, res, (int) dataOffset, dBytes.length);
        return new SfPatchResult(res, true);
    }

    // ---------------- UnityFS segment walker & repacker ----------------
    private static final class SegPatchResult {
        final byte[] bytes; final boolean hit; final boolean overflow;
        SegPatchResult(byte[] b, boolean h, boolean o){bytes=b;hit=h;overflow=o;}
    }

    private static SegPatchResult tryPatchUnityFsSegment(byte[] seg, byte[] aesKey) throws Exception {
        int slot = seg.length;
        int p = 0;
        int sigEnd = cstrEnd(seg, p);
        String sig = new String(seg, p, sigEnd - p, StandardCharsets.US_ASCII);
        if (!"UnityFS".equals(sig)) return new SegPatchResult(null, false, false);
        p = sigEnd + 1 + 4; // version(4)
        p = cstrEnd(seg, p) + 1; // version_player
        p = cstrEnd(seg, p) + 1; // version_engine

        int hp = p;
        long size = i64be(seg, p); p += 8;
        int cs = (int) u32be(seg, p); p += 4;
        int us = (int) u32be(seg, p); p += 4;
        long fl = u32be(seg, p); p += 4;
        int he = p;

        ManjuuDecryptor dec = null;
        int ep = he;
        if ((fl & 0x400L) != 0) {
            ManjuuDecryptor.ParseResult pr = ManjuuDecryptor.parse(seg, he, aesKey);
            dec = pr.dec; ep = pr.encHeaderEnd;
        }

        int start = (ep + 15) & ~15;
        int ciOff = ((fl & 128L) != 0) ? (int) (size - cs) : start;
        int blocksStart = ((fl & 128L) != 0) ? start : start + cs;
        if ((fl & 512L) != 0) blocksStart = (blocksStart + 15) & ~15;

        byte[] info;
        long infoComp = fl & 0x3FL;
        if (infoComp == 0) {
            info = new byte[us];
            System.arraycopy(seg, ciOff, info, 0, us);
        } else if (infoComp == 2 || infoComp == 3) {
            info = lz4Decompress(seg, ciOff, cs, us);
        } else {
            return new SegPatchResult(null, false, false);
        }

        int ip = 16; // skip uncompressedDataHash
        int blockCount = (int) u32be(info, ip); ip += 4;
        int[] blkU = new int[blockCount];
        int[] blkC = new int[blockCount];
        int[] blkF = new int[blockCount];
        int totalPlain = 0;
        for (int i = 0; i < blockCount; i++) {
            blkU[i] = (int) u32be(info, ip);
            blkC[i] = (int) u32be(info, ip + 4);
            blkF[i] = u16be(info, ip + 8);
            totalPlain += blkU[i];
            ip += 10;
        }
        int dirCount = (int) u32be(info, ip); ip += 4;
        long[] dirOff = new long[dirCount];
        long[] dirSize = new long[dirCount];
        long[] dirFlags = new long[dirCount];
        String[] dirPath = new String[dirCount];
        for (int i = 0; i < dirCount; i++) {
            dirOff[i] = i64be(info, ip);
            dirSize[i] = i64be(info, ip + 8);
            dirFlags[i] = u32be(info, ip + 16);
            ip += 20;
            int pe = cstrEnd(info, ip);
            dirPath[i] = new String(info, ip, pe - ip, StandardCharsets.UTF_8);
            ip = pe + 1;
        }

        // Decompress (+decrypt) all blocks into plainStream
        byte[] plainStream = new byte[totalPlain];
        int[] origBlkOff = new int[blockCount];
        int[] origPlainOff = new int[blockCount];
        int bp = blocksStart;
        int pp = 0;
        for (int i = 0; i < blockCount; i++) {
            origBlkOff[i] = bp;
            origPlainOff[i] = pp;
            byte[] blkBytes = seg;
            int blkOff = bp;
            if ((blkF[i] & 0x100) != 0) {
                if (dec == null) return new SegPatchResult(null, false, false);
                blkBytes = dec.decryptBlock(seg, bp, blkC[i], i);
                blkOff = 0;
            }
            int cType = blkF[i] & 0x3F;
            if (cType == 0) {
                System.arraycopy(blkBytes, blkOff, plainStream, pp, blkU[i]);
            } else if (cType == 2 || cType == 3) {
                byte[] d = lz4Decompress(blkBytes, blkOff, blkC[i], blkU[i]);
                System.arraycopy(d, 0, plainStream, pp, d.length);
            } else {
                return new SegPatchResult(null, false, false);
            }
            bp += blkC[i];
            pp += blkU[i];
        }

        // Patch SerializedFile entries
        boolean anySfMod = false;
        byte[][] newFiles = new byte[dirCount][];
        for (int i = 0; i < dirCount; i++) {
            byte[] fSlice = new byte[(int) dirSize[i]];
            System.arraycopy(plainStream, (int) dirOff[i], fSlice, 0, fSlice.length);
            if ((dirFlags[i] & 4L) != 0) {
                SfPatchResult sr = tryPatchSerializedFile(fSlice);
                if (sr.modified) anySfMod = true;
                newFiles[i] = sr.bytes;
            } else {
                newFiles[i] = fSlice;
            }
        }
        if (!anySfMod) return new SegPatchResult(null, false, false);

        // Rebuild plainStream and directory bytes
        ByteArrayOutputStream pms = new ByteArrayOutputStream();
        ByteArrayOutputStream dms = new ByteArrayOutputStream();
        byte[] cntB = new byte[4]; w32be(cntB, 0, dirCount); dms.write(cntB, 0, 4);
        byte[] tmp8 = new byte[8];
        byte[] tmp4 = new byte[4];
        for (int i = 0; i < dirCount; i++) {
            long offVal = pms.size();
            byte[] fb = newFiles[i];
            long szVal = fb.length;
            pms.write(fb, 0, fb.length);

            w64be(tmp8, 0, offVal); dms.write(tmp8, 0, 8);
            w64be(tmp8, 0, szVal); dms.write(tmp8, 0, 8);
            w32be(tmp4, 0, dirFlags[i]); dms.write(tmp4, 0, 4);
            byte[] pathB = dirPath[i].getBytes(StandardCharsets.UTF_8);
            dms.write(pathB, 0, pathB.length);
            dms.write(0);
        }
        byte[] newPlain = pms.toByteArray();
        byte[] newDirBytes = dms.toByteArray();

        // Compress blocks (reuse untouched)
        final int BlockSize = 131072;
        ArrayList<byte[]> compBlocks = new ArrayList<byte[]>();
        ArrayList<Integer> blkMetaU = new ArrayList<Integer>();
        ArrayList<Integer> blkMetaC = new ArrayList<Integer>();
        ArrayList<Integer> blkMetaF = new ArrayList<Integer>();
        int biIdx = 0;
        for (int off = 0; off < newPlain.length; off += BlockSize) {
            int chunkLen = Math.min(BlockSize, newPlain.length - off);
            boolean canReuseOrig = newPlain.length == totalPlain
                    && biIdx < blockCount
                    && origPlainOff[biIdx] == off
                    && blkU[biIdx] == chunkLen;
            if (canReuseOrig) {
                for (int k = 0; k < chunkLen; k++) {
                    if (newPlain[off + k] != plainStream[off + k]) { canReuseOrig = false; break; }
                }
            }
            if (canReuseOrig) {
                byte[] origBlk = new byte[blkC[biIdx]];
                System.arraycopy(seg, origBlkOff[biIdx], origBlk, 0, blkC[biIdx]);
                compBlocks.add(origBlk);
                blkMetaU.add(blkU[biIdx]);
                blkMetaC.add(blkC[biIdx]);
                blkMetaF.add(blkF[biIdx]);
                biIdx++;
                continue;
            }

            byte[] chunk = Arrays.copyOfRange(newPlain, off, off + chunkLen);
            byte[] comp = lz4CompressOptimal(chunk);
            if (comp.length >= chunkLen) {
                compBlocks.add(chunk);
                blkMetaU.add(chunkLen);
                blkMetaC.add(chunkLen);
                blkMetaF.add(0);
            } else {
                byte[] encBlk = (dec != null) ? dec.encryptBlockClean(comp, biIdx, buildInv(dec.index)) : comp;
                compBlocks.add(encBlk);
                blkMetaU.add(chunkLen);
                blkMetaC.add(encBlk.length);
                blkMetaF.add(dec != null ? 0x103 : 0x03);
            }
            biIdx++;
        }

        // Build new blocksInfo
        ByteArrayOutputStream ims = new ByteArrayOutputStream();
        byte[] hashZero = new byte[16];
        System.arraycopy(info, 0, hashZero, 0, 16);
        ims.write(hashZero, 0, 16);
        byte[] b4 = new byte[4]; w32be(b4, 0, compBlocks.size()); ims.write(b4, 0, 4);
        byte[] b2 = new byte[2];
        for (int i = 0; i < compBlocks.size(); i++) {
            w32be(b4, 0, blkMetaU.get(i)); ims.write(b4, 0, 4);
            w32be(b4, 0, blkMetaC.get(i)); ims.write(b4, 0, 4);
            w16be(b2, 0, blkMetaF.get(i)); ims.write(b2, 0, 2);
        }
        ims.write(newDirBytes, 0, newDirBytes.length);
        byte[] ni = ims.toByteArray();

        byte[] ci = lz4CompressOptimal(ni);
        long outFlags = (dec != null) ? 0x643L : 0x243L;
        if (ci.length >= ni.length) {
            ci = ni;
            outFlags = (dec != null) ? 0x640L : 0x240L;
        }

        byte[] outSeg = new byte[slot];
        System.arraycopy(seg, 0, outSeg, 0, he);
        w64be(outSeg, hp, slot);
        w32be(outSeg, hp + 8, ci.length);
        w32be(outSeg, hp + 12, ni.length);
        w32be(outSeg, hp + 16, outFlags);

        int wp = he;
        if (dec != null) {
            System.arraycopy(dec.rawHeader, 0, outSeg, wp, dec.rawHeader.length);
            wp += dec.rawHeader.length;
        }
        int freePos = wp;
        int pad0 = ((wp + 15) & ~15) - wp;
        wp += pad0;

        int ciAlignedEnd = (wp + ci.length + 15) & ~15;
        long totalBlocksBytes = 0;
        for (byte[] cb : compBlocks) totalBlocksBytes += cb.length;
        long actualEnd = (long) ciAlignedEnd + totalBlocksBytes;
        if (actualEnd > slot) {
            return new SegPatchResult(null, true, true);
        }

        System.arraycopy(ci, 0, outSeg, wp, ci.length);
        wp = ciAlignedEnd;
        for (byte[] cb : compBlocks) {
            System.arraycopy(cb, 0, outSeg, wp, cb.length);
            wp += cb.length;
        }

        int crcPos = (pad0 >= 4) ? freePos : ((slot - wp >= 4) ? wp : -1);
        if (crcPos < 0 || !patchSegmentCrc32(outSeg, crcPos, computeCrc32(seg, 0, slot))) {
            return new SegPatchResult(null, true, true);
        }
        return new SegPatchResult(outSeg, true, false);
    }

    private static int[] buildInv(int[] index) {
        int[] inv = new int[16];
        for (int i = 0; i < 16; i++) inv[index[i]] = i;
        return inv;
    }

    // ---------------- pack patching ----------------
    static final class PackPatchResult {
        final byte[] bytes; final int patchedSegments; final int skippedOverflow;
        PackPatchResult(byte[] b,int p,int s){bytes=b;patchedSegments=p;skippedOverflow=s;}
    }

    static PackPatchResult patchPackBytes(byte[] srcPack, byte[] aesKey) throws Exception {
        int patchedSegments = 0;
        int skippedOverflow = 0;
        byte[] outPack = Arrays.copyOf(srcPack, srcPack.length);

        int p = 0;
        int n = srcPack.length;
        byte[] magic = "UnityFS".getBytes(StandardCharsets.US_ASCII);
        while (p + 32 <= n) {
            boolean isUnityFs = true;
            for (int k = 0; k < magic.length; k++) {
                if (srcPack[p + k] != magic[k]) { isUnityFs = false; break; }
            }
            if (!isUnityFs) break;

            int q = p + 12;
            for (int k = 0; k < 2; k++) {
                while (q < n && srcPack[q] != 0) q++;
                q++;
            }
            if (q + 8 > n) break;
            long segSize = i64be(srcPack, q);
            if (segSize <= 0 || p + segSize > n) break;

            byte[] segSlice = Arrays.copyOfRange(srcPack, p, p + (int) segSize);
            SegPatchResult spr = tryPatchUnityFsSegment(segSlice, aesKey);
            if (spr.hit) {
                if (spr.overflow || spr.bytes == null) {
                    skippedOverflow++;
                } else {
                    System.arraycopy(spr.bytes, 0, outPack, p, (int) segSize);
                    patchedSegments++;
                }
            }
            p += (int) segSize;
        }
        return new PackPatchResult(outPack, patchedSegments, skippedOverflow);
    }

    // ---------------- file helpers ----------------
    private static String sha256File(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] buf = new byte[1024 * 1024];
        try (FileInputStream in = new FileInputStream(f)) {
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
        }
        byte[] d = md.digest();
        StringBuilder sb = new StringBuilder(d.length * 2);
        for (byte b : d) sb.append(String.format(Locale.ROOT, "%02x", b & 0xFF));
        return sb.toString();
    }
    private static String sha256Bytes(byte[] data) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] d = md.digest(data);
        StringBuilder sb = new StringBuilder(d.length * 2);
        for (byte b : d) sb.append(String.format(Locale.ROOT, "%02x", b & 0xFF));
        return sb.toString();
    }
    private static byte[] readAllBytes(File f) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream((int) Math.max(32, f.length()));
        byte[] buf = new byte[1024 * 1024];
        try (FileInputStream in = new FileInputStream(f)) {
            int n; while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        }
        return bos.toByteArray();
    }
    private static void writeAllBytesAtomic(File target, byte[] bytes) throws IOException {
        File parent = target.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        File tmp = new File(parent, target.getName() + ".tmp-" + java.util.UUID.randomUUID().toString());
        try (FileOutputStream fos = new FileOutputStream(tmp)) {
            fos.write(bytes);
            fos.getFD().sync();
        }
        if (target.exists() && !target.delete()) {
            // best effort on windows-ish semantics not needed on android; try overwrite rename
        }
        if (!tmp.renameTo(target)) {
            // fallback copy
            try (FileOutputStream fos = new FileOutputStream(target)) { fos.write(bytes); }
            tmp.delete();
        }
    }

    // ---------------- public API ----------------
    public static String checkDynamicDeblurStatus(String dataRoot) {
        try {
            if (dataRoot == null || dataRoot.isEmpty()) return null;
            File dr = new File(dataRoot);
            if (!dr.isDirectory()) return null;
            File stFile = new File(dr, ".vi-dynamic-deblur-state.json");
            if (!stFile.isFile()) return null;
            JSONObject st = new JSONObject(new String(readAllBytes(stFile), StandardCharsets.UTF_8));
            JSONArray files = st.optJSONArray("files");
            if (files == null || files.length() == 0) return null;
            int on = 0;
            int tot = files.length();
            for (int i = 0; i < files.length(); i++) {
                JSONObject d = files.optJSONObject(i);
                if (d == null) continue;
                String rel = d.optString("relative_path", "");
                String tgtSha = d.optString("target_sha256", "");
                File p = new File(dr, rel.replace('/', File.separatorChar));
                if (p.isFile() && sha256File(p).equalsIgnoreCase(tgtSha)) on++;
            }
            if (on == tot) return "?ang B?T (??ng " + on + "/" + tot + ")";
            if (on == 0) return "?ang T?T (??ng 0/" + tot + ")";
            return "B?t m?t ph?n (??ng " + on + "/" + tot + ")";
        } catch (Throwable t) {
            return null;
        }
    }

    public static PatchResult applyDynamicDeblur(String gameDir, String dataRoot, String resourceVersionHint, Logger log) throws Exception {
        byte[] aesKey = ensureKeyLoaded();
        String[] detVerHolder = new String[]{""};
        // For desktop-style call: scan dataRoot for known pack names.
        List<String> rels = new ArrayList<String>();
        for (String p : BUILTIN_DEBLUR_REL_PATHS) {
            File f = new File(dataRoot, p.replace('/', File.separatorChar));
            if (f.isFile()) rels.add(p);
        }
        // also try to discover from manifest in dataRoot
        String detectedVer = resourceVersionHint != null ? resourceVersionHint : "";
        detVerHolder[0] = detectedVer;
        if (rels.isEmpty()) {
            // best-effort: look for any .r under default_package/BundleFiles that matches manifest hashes by probing manifests
            // (desktop flow may pass a data root that contains a manifest file name pattern)
            try {
                File[] roots = new File(dataRoot, ".res/ManifestFiles/default_package").listFiles();
                if (roots != null) {
                    for (File mf : roots) {
                        if (mf.isFile() && mf.getName().startsWith("0release_default_package_")) {
                            List<String> fromMf = findTargetAndroidPackRelativesFromManifest(mf);
                            for (String r : fromMf) {
                                File f = new File(dataRoot, r.replace('/', File.separatorChar));
                                if (f.isFile() && !rels.contains(r)) rels.add(r);
                            }
                            String nm = mf.getName();
                            String v = nm.replace("0release_default_package_", "").replace(".bytes", "");
                            if (!v.isEmpty()) detectedVer = v;
                        }
                    }
                }
            } catch (Throwable ignored) {}
        }
        if (rels.isEmpty()) throw new IOException("Khong tim thay file .r nao chua cai dat Uncensored trong " + dataRoot);

        if (log != null) log.log("[Dynamic Uncensored] Resource #" + detectedVer + " - t?m th?y " + rels.size() + " pack c?n x? l?...");

        File bkRoot = new File(dataRoot, ".vi-dynamic-deblur-backup-" + (detectedVer.isEmpty() ? "unknown" : detectedVer));
        if (!bkRoot.exists() && !bkRoot.mkdirs() && !bkRoot.isDirectory()) throw new IOException("Kh?ng t?o ???c th? m?c backup: " + bkRoot);

        JSONArray stateFiles = new JSONArray();
        int patchedPacks = 0;
        int patchedSegments = 0;
        int skippedOverflow = 0;

        for (String rel : rels) {
            File target = new File(dataRoot, rel.replace('/', File.separatorChar));
            File bk = new File(bkRoot, rel.replace('/', File.separatorChar));
            File bkDir = bk.getParentFile();
            if (bkDir != null && !bkDir.exists()) bkDir.mkdirs();

            byte[] srcBytes = bk.isFile() ? readAllBytes(bk) : readAllBytes(target);
            long origCrc = computeCrc32(srcBytes, 0, srcBytes.length);
            String origSha = sha256Bytes(srcBytes);

            PackPatchResult pr = patchPackBytes(srcBytes, aesKey);
            skippedOverflow += pr.skippedOverflow;
            if (pr.patchedSegments == 0) continue;

            if (pr.bytes.length != srcBytes.length || computeCrc32(pr.bytes, 0, pr.bytes.length) != origCrc) {
                throw new IOException("Ki?m tra size/CRC32 sau patch ??ng th?t b?i: " + rel);
            }

            if (!bk.isFile()) {
                writeAllBytesAtomic(bk, srcBytes);
            }

            String tgtSha = sha256Bytes(pr.bytes);
            String curSha = target.isFile() ? sha256File(target) : "";
            if (!curSha.equalsIgnoreCase(tgtSha)) {
                writeAllBytesAtomic(target, pr.bytes);
            }

            patchedPacks++;
            patchedSegments += pr.patchedSegments;
            JSONObject rec = new JSONObject();
            rec.put("relative_path", rel);
            rec.put("size", pr.bytes.length);
            rec.put("crc32", origCrc & 0xFFFFFFFFL);
            rec.put("source_sha256", origSha);
            rec.put("target_sha256", tgtSha);
            stateFiles.put(rec);
            if (log != null) log.log("[Dynamic Uncensored] ?? patch " + rel + " (" + pr.patchedSegments + " segment, CRC32 kh?p 100%).");
        }

        if (patchedPacks == 0) {
            throw new IOException("Kh?ng c? pack n?o ???c patch (?? b?t ho?c kh?ng t?m th?y MonoBehaviour m?c ti?u).");
        }

        JSONObject state = new JSONObject();
        state.put("format", 1);
        state.put("mode", "dynamic_deblur");
        state.put("resource_version", detectedVer);
        state.put("updated_utc", new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).format(new java.util.Date()));
        state.put("backup_root", bkRoot.getName());
        state.put("files", stateFiles);
        writeAllBytesAtomic(new File(dataRoot, ".vi-dynamic-deblur-state.json"), state.toString(2).getBytes(StandardCharsets.UTF_8));

        return new PatchResult(detectedVer, rels.size(), patchedPacks, patchedSegments, skippedOverflow);
    }

    public static int restoreDynamicDeblur(String dataRoot, Logger log) throws Exception {
        File stFile = new File(dataRoot, ".vi-dynamic-deblur-state.json");
        if (!stFile.isFile()) return 0;
        JSONObject st = new JSONObject(new String(readAllBytes(stFile), StandardCharsets.UTF_8));
        JSONArray files = st.optJSONArray("files");
        String bkRootName = st.optString("backup_root", "");
        File bkRoot = (!bkRootName.isEmpty()) ? new File(dataRoot, bkRootName) : new File(dataRoot, ".vi-dynamic-deblur-backup");
        if (!bkRoot.isDirectory()) {
            // try to find any matching backup dir
            File alt = new File(dataRoot, ".vi-dynamic-deblur-backup-" + st.optString("resource_version", ""));
            if (alt.isDirectory()) bkRoot = alt;
        }
        int restored = 0;
        if (files != null) {
            for (int i = 0; i < files.length(); i++) {
                JSONObject d = files.optJSONObject(i);
                if (d == null) continue;
                String rel = d.optString("relative_path", "");
                String srcSha = d.optString("source_sha256", "");
                File target = new File(dataRoot, rel.replace('/', File.separatorChar));
                File bk = new File(bkRoot, rel.replace('/', File.separatorChar));
                if (!bk.isFile()) throw new IOException("Thi?u file sao l?u deblur ??ng: " + bk);
                String bkSha = sha256File(bk);
                if (!bkSha.equalsIgnoreCase(srcSha)) throw new IOException("File sao l?u deblur ??ng b? h?ng: " + bk);

                String curSha = target.isFile() ? sha256File(target) : "";
                if (!curSha.equalsIgnoreCase(srcSha)) {
                    byte[] bkBytes = readAllBytes(bk);
                    writeAllBytesAtomic(target, bkBytes);
                    restored++;
                }
                if (log != null) log.log("[Dynamic Uncensored] ?? kh?i ph?c: " + rel);
            }
        }
        // remove state file
        stFile.delete();
        return restored;
    }

    interface Logger { void log(String msg); }
}
