# Sổ tay Vận hành & Bảo trì Dài hạn — Azur Promilia Việt Hóa

Tài liệu này mô tả quy trình phát hành 2 nhịp, kiểm soát chất lượng bản dịch 3 lớp, tự động hóa bảo mật/CI, cấu hình mirror dự phòng, và theo dõi cập nhật game.

---

## 1. Quy trình Phát hành 2 Nhịp (Dynamic-First)

### Nhịp A — Cập nhật Từ điển Nhanh (`dict-only`, ~4–5 MB)
Dùng mỗi khi sửa câu thoại, cập nhật glossary tên nhân vật/Kibo, hoặc game cập nhật nhỏ khiến chuỗi mới cần bổ sung mà không cần rebuild ZIP ~308 MB / `Setup.exe` / `APK`:

```powershell
# Kiểm tra thử (rebuild vi-dict-jp.bin.gz + vi-dict-tw.bin.gz & chạy QA Gate)
python tools/release_dict_only.py --version v1.0.36-dict1 --dry-run

# Cập nhật latest-vi.json, dist/SHA256SUMS.txt và tạo Release trên GitHub (chỉ 4 asset nhỏ)
python tools/release_dict_only.py --version v1.0.36-dict1 --notes "Cap nhat tu dien Viet hoa..." --publish
```

Cả PC Installer lẫn Android App (`KEY_INSTALLED_DICT_SHA`) đều tự phát hiện SHA256 mới của `vi-dict-jp.bin.gz` / `vi-dict-tw.bin.gz` và chỉ tải file ~4–5 MB.

### Nhịp B — Phát hành Đầy đủ (`Full + Setup.exe + APK`)
Dùng khi sửa code PC Installer (`installer/*.cs`), Android App (`android-installer/`), hoặc cập nhật payload font/static mới:

```powershell
python installer/build_installer.py
cd android-installer; .\gradlew assembleRelease; cd ..
python build_release.py --language vi --refresh-manifest --payload payload-vi --verify-repo
python build_release.py --payload payload-vi --version v1.0.36 --language vi
```

---

## 2. Quản lý Chất lượng Bản dịch 3 Lớp

1. **Lớp 1 — Thuật ngữ chuẩn (`tools/vi_glossary.json` & `tools/normalize_names_vi.py`)**
   - Giữ tên nhân vật, NPC, Kibo, địa danh gốc Latin/Romaji theo `hero.json` / `AzurPromiliaData`.
   - Danh sách `banned_terms` trong `tools/vi_glossary.json` tự động chặn tên Hán Việt sai lệch tái xuất hiện.
2. **Lớp 2 — Sửa tay Ưu tiên Tuyệt đối (`tools/vi_manual_overrides.json`)**
   - Gồm 2 nhánh `"jp"` và `"tw"`. Mọi câu sửa tay đặt tại đây luôn ghi đè sau cùng và **không bao giờ bị dịch máy đè lại**.
3. **Lớp 3 — Cổng kiểm định Tự động (`tools/qa_vi_dict.py`)**
   - Tự động kiểm tra: mất placeholder (`{0}`, `%s`, `%d`), chuỗi rỗng, sót ký tự CJK, và từ cấm Hán Việt.
   - Chạy kiểm tra schema trong CI (`--schema-only`) và kiểm tra toàn bộ 2 file `.bin.gz` ở máy local.

---

## 3. Bảo mật, Mã hóa & Tự động hóa (Pre-commit + GitHub Actions CI)

- **Hook Git cục bộ (`.githooks/pre-commit`)**:
  ```powershell
  git config core.hooksPath .githooks
  ```
  Chạy `python tools/check_repo_hygiene.py --staged` trước mọi commit để chặn tuyệt đối:
  1. Tệp bí mật (`.env`, `mmap.env`, `.jks`, `.keystore`).
  2. Giá trị key gán cứng (`MMAP_KEY`, `MMAP_IV`, `DEBLUR_KEY`).
  3. Lỗi encoding: `.java`/`.kt`/`.cs`/`.xml` dính UTF-8 BOM hoặc ký tự mojibake; `.ps1` thiếu BOM/CRLF; `.bat` sai CRLF.
  4. JSON lỗi cú pháp.
- **GitHub Actions CI (`.github/workflows/ci.yml`)**: tự chạy trên mỗi lần push/PR vào `main`.
- **Sao lưu Ngoại tuyến Bắt buộc**:
  - `.env` (chứa `MMAP_KEY`, `MMAP_IV`, `DEBLUR_KEY`) và `android-installer/release-key.jks` phải được sao lưu ngoại tuyến (Password Manager / USB mã hóa). Mất `release-key.jks` sẽ khiến user không thể cài đè bản APK mới.

---

## 4. Cấu hình Mirror Dự phòng (Không cần rebuild App)

`build_release.py` và `tools/release_dict_only.py` hỗ trợ biến môi trường `RELEASE_MIRROR_BASE` hoặc tham số `--mirror-base`:

```powershell
$env:RELEASE_MIRROR_BASE = "https://cdn.example.com/azur-promilia-vi"
python tools/release_dict_only.py --version v1.0.36-dict1 --publish
```

Client PC & Android tự động đọc `latest_mirrors` (bao gồm `cdn.jsdelivr.net`) và `mirror_urls` trong `latest-vi.json` rồi fallback khi kết nối GitHub gặp lỗi.

---

## 5. Theo dõi Game & Cộng đồng (`tools/check_upstream_updates.py`)

Chạy để so sánh `content_build` của game đang cài với payload hiện tại và kiểm tra commit mới từ `X-Zero-L/AzurPromiliaData` và `Lani27/azur-promilia-english-patch`:

```powershell
python tools/check_upstream_updates.py
```

Kết quả sẽ gợi ý chính xác: `NO_CHANGE`, `DEBLUR_CHECK_ONLY` (chỉ đổi `default_package`), `DICT_ONLY_OK`, hoặc `FULL_REBUILD_RECOMMENDED`.
