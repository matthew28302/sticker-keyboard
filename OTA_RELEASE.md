# Meowlish Keyboard — OTA + chữ ký cố định (v3.3, chống cache v3.6)

## Trải nghiệm người dùng

Mở app Meowlish Keyboard → mục **Hướng dẫn, cập nhật và đặt
lại** → **Cập nhật ứng dụng** → **Kiểm tra cập nhật**. App hiện bản hiện tại và bản mới nhất trên GitHub kèm
ghi chú. Có bản mới thì hiện nút **Cập nhật**; user bấm mới tải
APK, kiểm chứng SHA-256/kích thước/chữ ký, rồi mở trình cài
Android để cài đè giữ nguyên cài đặt, sticker đã tải/nhập và dữ
liệu. App tự kiểm tra nhẹ khi mở (tối đa 6 giờ/lần) chỉ để báo,
không tự tải/tự cài. Cài đặt tại bàn phím có nút **Kiểm tra cập
nhật (mở app)** mở thẳng mục này.

Lần đầu Android có thể yêu cầu bật **Cho phép cài ứng dụng không
rõ nguồn** cho Meowlish Keyboard; app mở đúng màn hình hệ thống
đó, user bật xong quay lại bấm Cập nhật tiếp.

## Đường phát hành

- `update.json` ở gốc repo public
  `matthew28302/sticker-keyboard`, app đọc qua
  `https://raw.githubusercontent.com/matthew28302/sticker-keyboard/main/update.json`
  (HTTPS, không token).
- APK nằm ở **GitHub Releases** của cùng repo (asset nhị phân,
  không nhét APK/base64 vào source). `update.json.apkUrl` trỏ
  tới `https://github.com/matthew28302/sticker-keyboard/releases/download/vX.Y/meowlish-keyboard-vX.Y.apk`.
- App chỉ nhận `apkUrl` HTTPS thuộc đúng repo trên, bắt buộc có
  `sha256` (64 hex) + `sizeBytes` đúng file asset, `versionCode`
  lớn hơn bản đang chạy. Thiếu/sai bất kỳ trường nào: app báo rõ
  và không tải/cài.
- Raw GitHub trả `Cache-Control: max-age=300` cho
  `update.json`, nên CDN/cache trung gian có thể giữ bản cũ
  tối đa vài phút sau mỗi lần push. Từ v3.6 app chống cache
  mỗi lần kiểm tra cập nhật: URL có tham số duy nhất
  (`update.json?t=<mili-giây>-<bộ đếm>-<nanoTime>`), header
  `Cache-Control: no-cache, no-store, max-age=0` +
  `Pragma: no-cache` + `Expires: 0`, và tắt cache
  `HttpURLConnection` (`useCaches = false`). App bản cũ
  (v3.5 trở về trước) không chống cache nên sau khi push
  `update.json` mới có thể phải chờ cache raw hết hạn
  (~5 phút) mới thấy bản mới đúng SHA.
- Sau khi tải, app kiểm lại kích thước + SHA-256, package,
  `versionCode` trong APK và chữ ký so với bản đang cài. Khác
  chữ ký: app giải thích Android chặn cài đè, không mở trình cài
  để tránh lỗi khó hiểu, và khuyên không xóa app vội (mất dữ
  liệu).

## Chữ ký cố định — lựa chọn và đánh đổi

Đề xuất: **một keystore riêng của Meowlish, giữ bí mật, đưa vào
GitHub Actions secrets**. Mọi build CI (debug lẫn release) ký
bằng cùng khóa qua biến môi trường trong `app/build.gradle.kts`,
nên từ bản đầu tiên ký cố định trở đi cài đè giữ dữ liệu, không
phải xóa app cài lại.

Đánh đổi:

- Khóa bí mật bị lộ: người có khóa + mật khẩu ký được bản giả
  cài đè lên bản thật. Vì vậy tuyệt đối không commit keystore/
  mật khẩu vào repo public, không dán vào chat/log; sao lưu
  keystore + mật khẩu ở nơi riêng của chủ repo (mất khóa = không
  cài đè được nữa, phải xóa app cài lại một lần với khóa mới).
- Keystore debug cố định công khai (commit vào repo): tiện,
  không cần secret, nhưng ai cũng ký được bản giả cập nhật —
  không dùng.
- Thiếu secret: build vẫn chạy (fallback debug keystore mặc
  định của runner/máy local, Gradle in cảnh báo rõ), nhưng bản
  đó **không** được phát hành OTA vì chữ ký không cố định.

Chuyển đổi một lần: bản đang cài trên máy user (v3.2 trở về
trước) ký bằng debug keystore ngẫu nhiên của từng runner CI.
Bản đầu tiên ký cố định (dự kiến v3.3) **không cài đè được** lên
bản cũ khác chữ ký — lần đó vẫn phải gỡ bản cũ rồi cài v3.3
(mất dữ liệu app nếu không sao lưu ngoài). Từ v3.3 ký cố định
trở đi, các bản sau cài đè/OTA giữ nguyên dữ liệu.

## Việc trợ lý/user phải làm một lần (secret + workflow)

GitHub App hiện tại không có quyền sửa `.github/workflows`, nên
đoạn workflow dưới đây phải sửa qua web UI bằng session GitHub
của user (repo → `.github/workflows/build-apk.yml` → Edit), hoặc
cấp quyền Workflows rồi trợ lý sửa. Code app/`build.gradle.kts`
đã chuẩn bị sẵn; secret sẵn sàng + workflow sửa xong là chạy.

1. Tạo keystore ở máy riêng của user (không tạo/commit trong
   repo), ví dụ bằng JDK:
   `keytool -genkeypair -v -keystore meowlish-release.jks -alias meowlish -keyalg RSA -keysize 4096 -validity 10000`
   Tự đặt mật khẩu mạnh, sao lưu file + mật khẩu ngoài repo.
2. Repo GitHub → Settings → Secrets and variables → Actions →
   New repository secret, tạo tổng cộng 4 secret (base64 keystore + 3 giá trị ký; đường dẫn keystore do workflow sinh trong thư mục tạm, không phải secret):
   - `MEOWLISH_KEYSTORE_BASE64`: nội dung base64 của file `.jks`
     (vd `base64 -w0 meowlish-release.jks` trên Linux, hoặc
     PowerShell `[Convert]::ToBase64String([IO.File]::ReadAllBytes("meowlish-release.jks"))`).
   - `MEOWLISH_KEYSTORE_PASSWORD`: mật khẩu keystore.
   - `MEOWLISH_KEY_ALIAS`: alias (vd `meowlish`).
   - `MEOWLISH_KEY_PASSWORD`: mật khẩu khóa (thường trùng mật
     khẩu keystore nếu keytool hỏi một mật khẩu).
3. Sửa workflow qua web UI: thêm bước giải mã keystore từ secret
   vào thư mục tạm của runner + truyền 4 biến môi trường cho
   bước build, và (khuyến nghị) build `assembleRelease` cho bản
   phát hành. Đoạn mẫu:

   ```yaml
      - name: Decode fixed signing keystore
        env:
          MEOWLISH_KEYSTORE_BASE64: ${{ secrets.MEOWLISH_KEYSTORE_BASE64 }}
        run: |
          if [ -n "$MEOWLISH_KEYSTORE_BASE64" ]; then
            echo "$MEOWLISH_KEYSTORE_BASE64" | base64 -d > "$RUNNER_TEMP/meowlish-release.jks"
            echo "MEOWLISH_KEYSTORE_PATH=$RUNNER_TEMP/meowlish-release.jks" >> "$GITHUB_ENV"
          else
            echo "::warning::MEOWLISH_KEYSTORE_BASE64 secret missing; build will use ephemeral debug signing"
          fi

      - name: Build APK
        env:
          MEOWLISH_KEYSTORE_PASSWORD: ${{ secrets.MEOWLISH_KEYSTORE_PASSWORD }}
          MEOWLISH_KEY_ALIAS: ${{ secrets.MEOWLISH_KEY_ALIAS }}
          MEOWLISH_KEY_PASSWORD: ${{ secrets.MEOWLISH_KEY_PASSWORD }}
        run: gradle assembleRelease --stacktrace

      - name: Upload APK
        uses: actions/upload-artifact@v4
        with:
          name: app-release
          path: app/build/outputs/apk/release/app-release.apk
   ```

   Thụt lề đoạn mẫu khớp workflow thật (step 6 dấu cách, khóa
   8, giá trị/script 10); dán vào đúng vị trí trong `steps:`.
   Nếu secret chưa sẵn sàng mà đã đổi sang `assembleRelease`,
   Gradle tạo `app-release-unsigned.apk` và bước upload
   `app-release.apk` sẽ fail — đó là fail-safe không phát hành
   nhầm bản không ký, nhưng hãy đặt đủ secret trước hoặc giữ
   `assembleDebug` (APK ở
   `app/build/outputs/apk/debug/app-debug.apk`) tới khi secret
   sẵn sàng. `build.gradle.kts` ký cố định cho cả hai khi đủ
   biến môi trường; bản phát hành OTA nên dùng release đã ký.
4. Kiểm chứng build đầu tiên có secret: log Gradle không còn
   dòng `fixed signing secrets missing`, APK cài đè được lên bản
   ký cố định trước đó (từ bản thứ hai trở đi).

## Quy trình mỗi lần phát hành (trợ lý làm)

Nguyên tắc chống cache (rút kinh nghiệm v3.5): **không bao giờ
push `update.json` SHA rỗng cùng code nữa**. Bản SHA rỗng push
cùng source v3.5 bị CDN raw GitHub cache (`max-age=300`), nên
app v3.4 bấm Kiểm tra cập nhật vẫn đọc phải bản SHA rỗng và
báo "bản mới chưa có SHA-256" dù `update.json` trên `main` đã
điền SHA. `update.json` trên `main` phải luôn là bản đã phát
hành gần nhất, đã điền đầy đủ SHA/size, cho tới khi bản mới
thật sự sẵn sàng tải.

1. Tăng `versionCode`/`versionName` trong `app/build.gradle.kts`,
   cập nhật `STATUS.md`, test, push source (manifest như
   thường) **không kèm `update.json`**: manifest loại
   `update.json` nếu file không đổi, giữ nguyên `update.json`
   bản cũ đã điền SHA trên `main` (app bản cũ vẫn thấy bản đã
   phát hành gần nhất, không thấy bản mới thiếu SHA). Tuyệt
   đối không ghi/push `update.json` của bản mới với `sha256`
   rỗng/`sizeBytes` 0 ở bước này.
2. Chờ CI build xong **với secret ký cố định**; tải artifact APK.
   Kiểm log không có cảnh báo thiếu secret.
3. Tạo GitHub Release tag `vX.Y` (vd `v3.6`), đính kèm APK đổi
   tên `meowlish-keyboard-vX.Y.apk`, ghi chú phát hành ngắn.
4. Tính SHA-256 + kích thước byte của đúng file asset đã đính
   kèm.
5. Chỉ khi Release + asset đã sẵn sàng mới cập nhật
   `update.json` ở gốc repo thành bản mới đã điền đầy đủ:
   `versionCode`, `versionName`, `notes` ngắn, `apkUrl` asset
   của release, `sha256`, `sizeBytes`, `releaseUrl`; push
   riêng file này sau cùng (app thấy bản mới chỉ khi APK đã
   sẵn sàng tải và SHA đã điền). Không push bản trung gian
   SHA rỗng ở bất kỳ thời điểm nào.
6. Tự kiểm: kiểm raw `update.json` khớp SHA/size vừa push
   (thêm tham số chống cache khi kiểm tay, vd `?t=1`, vì raw
   có `max-age=300`); mở app bản cũ → Kiểm tra cập nhật →
   thấy bản mới → Cập nhật → tải xong mở trình cài → cài đè
   giữ dữ liệu. App v3.6 trở đi tự chống cache nên thấy bản
   mới ngay; app v3.5 trở về trước có thể chờ tối đa ~5 phút
   cho cache raw hết hạn. Nếu chữ ký lệch, app sẽ báo khác
   chữ ký thay vì cài.

`update.json` trên `main`/trên đĩa hiện tại là bản v3.8 đã
phát hành, đã điền `sha256`/`sizeBytes` của asset v3.8; vòng
v3.9 giữ nguyên file này, không ghi SHA rỗng cho v3.9. Chỉ
khi Release v3.9 sẵn sàng mới push `update.json` v3.9 đã điền
SHA/size theo bước 5.
