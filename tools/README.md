# 运行工具 / Localization tools

| 文件 | 用途 |
|---|---|
| `Manage-Localization.ps1` | 操作菜单与任务调度 (thêm `-Language vi\|en\|zhcn`, tùy chọn `安装路径.json`) |
| `Locate-Installations.ps1` | 查找、设置及保存安装目录 |
| `Localization-Common.ps1` | 公共校验、备份、还原及进程检查 |
| `Apply-CRCZH.ps1` | 台服游戏备份、替换、校验与还原 (hỗ trợ `-Language`) |
| `Apply-JPCRCZH.ps1` | 日服游戏备份、替换、校验与还原 (hỗ trợ `-Language`) |
| `Apply-JPDeblur.ps1` | 日服反虚化 (Uncensored JP `3299062` / 5 file — mặc định tắt) |
| `Apply-TWDeblur.ps1` | 台服反虚化 (Uncensored TW `3273850` / 7 file — hỗ trợ `-Language`) |
| `Apply-Launchers.ps1` | 两服启动器备份、汉化与还原 (hỗ trợ `-Language`) |
| `Apply-AndroidVI.ps1` | [fork] Cài đặt / khôi phục / verify gói Việt hóa Android (`3330234`) qua ADB |
| `tw-deployment.json` / `jp-deployment.json` / `launcher-deployment.json` | Bản gốc tiếng Trung (`zhcn`) |
| `tw-deployment-vi.json` / `jp-deployment-vi.json` / `launcher-deployment-vi.json` / `android-deployment-vi.json` | [fork] Bảng triển khai tiếng Việt (`vi`) cho JP PC (`3330236`), TW PC (`3273850`) & Android (`3330234`) |
| `jp-deblur-deployment.json` / `tw-deblur-deployment.json` | 清单 Uncensored (gỡ mờ) |
| `package-files.json` / `package-files-vi.json` | 安装包文件校验清单 (`zhcn` / `vi`) |
| `update_release_pipeline.py` | [fork] Pipeline 1 lệnh tự động kiểm tra, diff manifest, rebuild Uncensored/AST, đóng gói & phát hành release |
| `language.json` | [fork] Cấu hình ngôn ngữ cho chế độ tương tác |
| `安装路径.json` | 手动指定安装位置 |

## Ghi chú kỹ thuật & CDN (cho Dev / AI sau này)

- **CDN tài nguyên gốc (không cần auth/chữ ký khi tải file trực tiếp):**
  - **JP PC:** `https://pjs-static.azurpromilia.jp/project-3/jp/windows/<filename>` (ví dụ `0release_default_package_3283940.bytes`, `0release_raw_base_package_3283940.hash`, hoặc tên pack `.r`)
  - **JP Android:** `https://pjs-static.azurpromilia.jp/project-3/jp/android/<filename>` (ví dụ `0release_default_package_3283938.bytes`, `bl4qr5d222ly6qorx34moa.r`)
  - **TW PC:** `https://l1-prod-patch-all-p3-cht.jimi-global.com/project-3/cht/windows/<filename>` (file flat, ví dụ `0release_default_package_3293973.bytes`, `0release_default_package_3293973.hash`, `g0emhr4hsvqlpqiifbejg.r`). Không gọi API JIMI launcher (bị chặn chữ ký).
  - **Lưu ý:** Endpoint `https://version.azurpromilia.jp/version/client/v1_0/patch` và `getcdn` yêu cầu chữ ký riêng (`code 150002`), đồng thời bộ tải game trên PC bỏ qua Windows System Proxy. Dùng cờ `--fetch-cdn` trong `update_release_pipeline.py` (kèm `--pc-ver` / `--android-ver` nếu chưa mở game) để tải thẳng bản gốc sạch từ CDN.
- **Lệnh cập nhật release tự động:**
  - Kiểm tra thử: `python tools/update_release_pipeline.py --fetch-cdn --dry-run`
  - Chạy cập nhật & xuất bản: `python tools/update_release_pipeline.py --fetch-cdn --version auto --publish`
  - **TW update (không cần file của bạn TW):** `python tools/update_release_pipeline.py --fetch-cdn --tw-ver <resource_version mới>` (thêm `--dry-run` để chỉ kiểm tra/diff). Pipeline tự tải manifest/pack từ CDN TW, gunzip + verify `.hash` (MD5 sau giải nén) + CRC32, suy pack name từ `tw-deployment-vi.json` và so chuỗi cht. Version phải truyền rõ qua `--tw-ver`; pipeline không tự đoán, không gọi JIMI API. Gặp `PendingTranslationError` thì dừng/export để rebuild thủ công như Task 1; auto-rebuild TW là bước riêng. Chỉ cần bắt traffic lại khi JIMI đổi host/CDN.
- **Lưu ý khi user update game đè lên bản Việt hóa cũ:** YooAsset có thể copy lại các segment trùng `(size, crc32)` (như `ast_staticTextKeyConfig`) từ gói đã mod sang gói mới. Vì vậy `source_sha256` phải lấy từ file gốc sạch trên CDN (hoặc ghép lại từ backup cũ), và `AzurPromilia-VI-Setup.exe` đã có sẵn popup `TryAutoRecoverMissingBackupRestore` tự xóa các file thiếu backup để game tải lại.

使用时请下载 Releases 中的完整包，包含运行所需的全部 payload 替换资源。
