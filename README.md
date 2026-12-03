# Azur Promilia — Việt Hóa (JP PC `3330236`, TW PC `3273850` & Android `3330234`)

Fork Việt hóa & đa ngôn ngữ từ [xiayuan0817/Azur-Promilia-Chinese-Translation-Script](https://github.com/xiayuan0817/Azur-Promilia-Chinese-Translation-Script) (tương thích `v6.1`).

> **Lưu ý an toàn:** Không chỉnh sửa hay ký lại APK gốc hay tệp thực thi `.exe`/`.dll`. Tất cả file `.r` Việt hóa và gói **Uncensored (gỡ mờ)** đều bảo toàn dung lượng và mã kiểm tra CRC32 gốc (hoặc ghép `manifest_ranges` rời rạc chuẩn YooAsset cho bản TW). Dự án chưa kiểm thử chống gian lận — nếu gặp lỗi đăng nhập, hãy bấm **Khôi phục bản gốc**.

## ⚠️ Use at your own risk

⚠️ **Use at your own risk:** this localization modifies game files. The game's anti-cheat is currently lenient and no bans have been reported, but the publisher may tighten detection at any time. Tampering with game data (e.g. cheats) will result in a ban if detected. If your account is banned, it is not the repo owner's fault.

⚠️ **Tự dùng tự chịu trách nhiệm:** bản Việt hóa can thiệp vào file game. Hiện tại anti-cheat của game khá thoải mái nên chưa ghi nhận trường hợp bị ban, nhưng nhà phát hành có thể cập nhật quét chặt hơn bất cứ lúc nào. Các can thiệp vào dữ liệu game (như cheat) nếu bị quét sẽ bị ban. Nếu tài khoản của bạn bị ban, đó không phải lỗi của chủ repo.

## Trạng thái các bản dịch

| Ngôn ngữ | Trạng thái | Tải về & Chi tiết |
|---|---|---|
| `vi` — Tiếng Việt | ✅ Đã phát hành (JP PC `3330236` + Launcher `1.8.1`, **TW PC `3273850`**, **Android `3330234`**, **Uncensored JP/TW**, **Mod Đồ Họa Performance Mobile**) | Có trong [Releases](https://github.com/shimakazevn/Azur-Promilia-Vietnamese-Translation-Script/releases/latest) (`AzurPromilia-VI-Setup.exe`, `AzurPromilia-VI-Mobile.apk`, gói Offline JP / TW / Android) |
| `zhcn` — 简体中文 | 🌏 Nguyên bản từ repo gốc (TW/JP + Uncensored) | Tải gói gốc tại [Releases của xiayuan0817](https://github.com/xiayuan0817/Azur-Promilia-Chinese-Translation-Script/releases) |
| `en` — English | 🛠️ Khung chờ (`placeholder-no-payload`) | Chưa build payload |

## Tải về & Cài đặt nhanh (Tiếng Việt — Auto-Update)

Truy cập [Releases](https://github.com/shimakazevn/Azur-Promilia-Vietnamese-Translation-Script/releases/latest):

### A. Trên Windows PC (`AZUPRO_JP` `3330236` & `AzurPromilia_TC` `3273850`)
- **Cách 1 (Khuyên dùng — Web Installer + Auto-Update)**: Tải **`AzurPromilia-VI-Setup.exe`** (~5.2 MB) → Mở lên → Chọn Server **Nhật (JP)** hoặc **Đài (TW)** → Chọn **Cài đặt / Cập nhật Việt hóa**.
  - Giao diện Launcher kèm ảnh động & nhạc nền chính thức Azur Promilia (có nút bật/tắt ngay trên thanh tiêu đề), tự nhận diện `AZUPRO_JP` / `AzurPromilia_TC` & `AZUPRO_JP_Gamelauncher`, tải gói từ GitHub Releases, kiểm tra SHA-256 + CRC32, tạo shortcut Desktop tự cập nhật khi mở game.
  - **Tùy chọn Uncensored (gỡ mờ — Tắt làm mờ nhân vật khi zoom gần / ngước camera):** **Mặc định TẮT** để an toàn tối đa. Hỗ trợ bản TW (`7` file, ghép manifest độc lập không xung đột với Việt hóa). Bạn có thể bật/tắt bất kỳ lúc nào bằng nút **`Bật / Tắt Uncensored`** ngay trong giao diện GUI cài đặt.
- **Cách 2 (Bản Full Offline)**:
  - **Server Nhật (JP):** Tải **`AzurPromilia-Localization-Full-vi-v1.0.25.zip`**, giải nén rồi chạy `AzurPromilia-VI-Setup.exe` hoặc `双击运行.bat`.
  - **Server Đài Loan (TW):** Tải **`AzurPromilia-Localization-TW-vi-v1.0.25.zip`** (kèm gói Uncensored TW), giải nén rồi chạy `AzurPromilia-VI-Setup.exe` hoặc `双击运行.bat`.

### B. Trên Android Mobile (`com.Yostar.AzurpromiliaJP` — Resource `3330234`, Không cần Root)

Bản Mobile áp dụng kỹ thuật CRC32 đè trực tiếp vào 7 gói `.r` trong `/Android/data/com.Yostar.AzurpromiliaJP/files/.res/` — **không chỉnh sửa hay re-sign APK gốc**, giữ nguyên chữ ký Yostar.

#### Cách 1 — Cài thẳng trên điện thoại bằng App + Shizuku (Không cần PC)
1. **Cài game gốc & tải đủ tài nguyên:** Cài *Azur Promilia JP* từ store/APKPure, đăng nhập và tải xong toàn bộ dữ liệu trong game, sau đó **đóng hẳn game**.
2. **Cài [Shizuku](https://github.com/RikkaApps/Shizuku/releases)** (hoặc Google Play) và cài **`AzurPromilia-VI-Mobile.apk`** từ [Releases](https://github.com/shimakazevn/Azur-Promilia-Vietnamese-Translation-Script/releases/latest).
3. **Bật Shizuku bằng Wi-Fi ngay trên điện thoại:**
   - **Cài đặt → Giới thiệu điện thoại** → chạm 7 lần vào **Số bản dựng (Build number)** để bật *Tùy chọn nhà phát triển*.
   - **Hệ thống → Tùy chọn nhà phát triển** → bật **Gỡ lỗi không dây (Wireless debugging)**.
   - Mở **Shizuku** → mục *Bắt đầu qua Gỡ lỗi không dây* → bấm **Ghép đôi (Pairing)**, nhập mã 6 số → quay lại Shizuku bấm **Bắt đầu (Start)**.
4. **Cài đặt Việt hóa & Mod Đồ Họa Performance (Tùy chọn):**
   - Mở **`Azur Promilia Việt Hóa`** → bấm **Cấp quyền** Shizuku → bấm **Tải & Cài Đặt Việt Hóa (GitHub)**.
   - App tự báo khi GitHub có bản dịch hoặc APK mới, tự sao lưu bản gốc trước khi cài và hỗ trợ nút **Khôi phục gốc** 1 chạm.
   - **Mục (3) Mod Đồ Họa & Hiệu Năng (Đa thiết bị):** Tự nhận diện khả năng máy (máy yếu MediaTek/XOS/HyperOS, Snapdragon hay Gaming/Flagship) với **5 Preset** (Máy yếu `0.60×`, Cân bằng `0.75×`, Nguyên bản `1.00×`, Gaming Max + Mở khóa nhiệt/120Hz, **Tùy chỉnh Custom `0.45×–1.50×`**), chọn **Giới hạn FPS** (tới `120 FPS` + mở khóa giới hạn 60Hz Android 15+), **Hạ độ phân giải màn hình WM** cho máy yếu không có GameMode, **Thermal Unlock**, **Dọn RAM nền**, và nút **Bật / Tắt Mở Khóa Đồ Họa In-Game** (~24 MB, mở khóa *Tỷ lệ kết xuất 50%-170%*, *SSAA OFF*, *Chiếu sáng toàn cục / AO / Phản chiếu*, *DoF*, *LightShaft / LensFlare / UVDistort*, *ASM|CSM*).

#### Cách 2 — Cài nhanh qua cáp USB bằng máy tính (ADB 1-Click)
1. Bật **USB Debugging** trên điện thoại rồi cắm cáp vào PC.
2. Tải **`AzurPromilia-Localization-Android-vi-v1.0.25.zip`**, giải nén rồi chạy **`CaiDat-Android-ADB.bat`**.

## Thao tác bằng script (`双击运行.bat` — PC)

Khi dùng bản Full ZIP offline, chạy **`双击运行.bat`** (hỗ trợ kéo-thả thư mục game vào biểu tượng file `.bat`):

| Phím | Chức năng |
|---|---|
| `1` | Cài đặt Việt hóa toàn bộ (Game JP + Launcher, **không tự bật Uncensored**) |
| `2` | Khôi phục toàn bộ về nguyên bản |
| `3` / `4` | Cài đặt / Khôi phục từng mục |
| `5` / `6` | Xem trạng thái file & backup / Kiểm tra CRC32 đầy đủ |
| `7` | Thêm/sửa đường dẫn game thủ công (lưu vào `tools/安装路径.json`) |
| `8` / `9` | **BẬT / TẮT Uncensored JP (`5` file, mặc định tắt)** |
| `10` / `11` | **BẬT / TẮT Uncensored TW (`7` file, mặc định tắt)** |

## 资源基线与启动器版本 / Phiên bản gốc hỗ trợ

| Mục | Phiên bản |
|---|---|
| JP PC Game (`AZUPRO_JP`) | Resource `3330236`, Builtin `3075915` (Uncensored: 5 files) |
| TW PC Game (`AzurPromilia_TC`) | Resource `3273850`, Builtin `3060618` (VI + Uncensored: 7 files) |
| JP Android Game (`com.Yostar.AzurpromiliaJP`) | Resource `3330234`, Builtin `2929638` |
| JP Launcher (`AZUPRO_JP_Gamelauncher`) | `1.8.1` |

## Phát triển & Tự build
- Chi tiết thuật toán CRC32, bộ giải mã (`CRC工具/resource_decode/` gồm `nofog.py`, `decode_mmap.py`, `reencrypt_bundle.py`), đường dẫn CDN và kiểm thử tự động nằm trong [tools/README.md](tools/README.md) và `tests/run_tests.py`.
- Cập nhật tự động 1 lệnh khi game có patch mới: `python tools/update_release_pipeline.py --fetch-cdn --version auto --publish`
- Cập nhật TW: `python tools/update_release_pipeline.py --fetch-cdn --tw-ver <resource_version mới>` (thêm `--dry-run` để chỉ kiểm tra/diff). Không cần file của bạn TW nữa: pipeline tải thẳng từ CDN `.../project-3/cht/windows/`, verify `.hash`/CRC32, diff pack/file và chặn chuỗi mới bằng `PendingTranslationError`. Chỉ bắt traffic lại khi JIMI đổi host/CDN; auto-rebuild TW làm ở bước riêng.
- Đóng gói release Việt hóa thủ công: `python build_release.py --payload payload-vi --version v1.0.25 --language vi`
- Thấy có lỗi? Nhắn tin trực tiếp ngay tại [Messenger](https://m.me/104012065482041) (`m.me/104012065482041`) hoặc báo lỗi tại [Issues](https://github.com/shimakazevn/Azur-Promilia-Vietnamese-Translation-Script/issues). Mã nguồn theo giấy phép [LICENSE](LICENSE) (Apache 2.0).
