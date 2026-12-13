# Meowlish Keyboard — Bàn phím Android gõ tiếng Việt + gửi sticker

Bàn phím Android (IME) tự làm: **gõ tiếng Việt Telex** + **gửi sticker** vào
Zalo / Telegram / Messenger ngay từ bàn phím, giống kiểu sticker của iMessage.

## Tính năng

- **Gõ tiếng Việt Telex đầy đủ**: `aw` → ă, `aa` → â, `ee` → ê, `oo` → ô,
  `ow` → ơ, `uw` → ư, `dd` → đ, dấu `s f r x j`, `z` xóa dấu.
- **Sticker có sẵn**: 4 sticker mèo vẽ sẵn, nền trong suốt.
- **Sticker tự tạo kiểu iMessage**: chọn ảnh → tách nền chủ thể bằng
  ML Kit (giống lift subject trên iPhone) → lưu thành sticker, nền trong suốt.
- **Tìm sticker/GIF trên Tenor**: gõ từ khóa, bấm để gửi luôn.
- **Gửi thẳng từ bàn phím** bằng chuẩn `commitContent` của Android.

## Nói thẳng giới hạn (đọc trước khi dùng)

- **Sticker native của Zalo thì app bên thứ 3 không gửi được.** Zalo không mở
  API sticker cho bên ngoài, không có bàn phím nào (kể cả Gboard) gửi được
  sticker native vào Zalo. Cái bàn phím này gửi **ảnh sticker nền trong suốt**
  qua chuẩn Android (`commitContent`):
  - **Telegram**: nhận như sticker (đặc biệt với WebP).
  - **Zalo / Messenger**: nhận như ảnh (nhìn như sticker vì nền trong suốt,
    nhưng về kỹ thuật là tin nhắn ảnh). Nếu app đang mở không hỗ trợ nhận
    sticker từ bàn phím, bàn phím sẽ báo và cho bạn nút **Chia sẻ** để gửi
    qua share sheet của app đó.
- **Tenor cần API key miễn phí.** Lấy key ở Google Cloud Console (bật Tenor
  API), rồi nhập vào app ở màn hình chính. Không có key thì vẫn dùng được
  sticker có sẵn + sticker tự tạo.
- **Tách nền** cần Google Play Services trên máy (ML Kit tải model lần đầu).
  Nếu tách nền lỗi thì app tự lưu ảnh cắt vuông thay thế.

## Cài đặt

### Cách 1: Lấy APK build sẵn từ GitHub Actions (không cần Android Studio)

1. Push thư mục này lên repo GitHub `sticker-keyboard`.
2. Vào tab **Actions** → chạy workflow **Build APK** (nó tự chạy mỗi lần push).
3. Chờ build xong → mở run đó → mục **Artifacts** → tải `app-debug.apk`.
4. Cài file APK lên điện thoại (cho phép cài từ trình duyệt khi máy hỏi).
5. Mở app **Meowlish Keyboard** → bấm **Bật bàn phím** → bật công tắc
   Meowlish Keyboard → quay lại → bấm **Chọn bàn phím** → chọn Meowlish Keyboard.

### Cách 2: Build bằng Android Studio

1. Mở Android Studio → Open → chọn thư mục `sticker-keyboard`.
2. Đợi Gradle sync xong (cần mạng để tải dependencies).
3. Cắm điện thoại Android (bật USB Debugging) → bấm Run.
4. Làm tiếp bước 5 ở Cách 1.

Lưu ý: 4 sticker mèo có sẵn được lưu trong repo dạng base64
(`app/src/main/assets/stickers-b64/*.b64`) vì push GitHub qua API không
nhận file nhị phân. Task Gradle `decodeBundledStickers` tự giải mã chúng
thành PNG lúc build, nên đừng để file PNG thật ở `src/main/assets/stickers/`
kẻo trùng asset.

## Nhập Tenor API key

1. Vào [Google Cloud Console](https://console.cloud.google.com/) → tạo project.
2. **APIs & Services → Library** → tìm **Tenor API** → Enable.
3. **APIs & Services → Credentials** → Create Credentials → API key.
4. Mở app Meowlish Keyboard → dán key vào ô Tenor API key → Lưu.

## Cấu trúc code

- `StickerKeyboardService.kt` — IME: bàn phím + panel sticker + gửi `commitContent`.
- `telex/TelexEngine.kt` — bộ gõ Telex (ghép dấu, bỏ dấu).
- `stickers/StickerStore.kt` — quản lý pack sticker (có sẵn / của tôi / Tenor cache).
- `stickers/TenorClient.kt` — gọi Tenor API v2, tải sticker về cache.
- `stickers/StickerMakerActivity.kt` — tạo sticker từ ảnh (tách nền ML Kit).
- `MainActivity.kt` — màn hình cài đặt: bật/chọn bàn phím, nhập Tenor key.
