# Meowlish Keyboard — Bàn phím Android gõ tiếng Việt + gửi sticker

Bàn phím Android (IME) tự làm: **gõ tiếng Việt Telex** + **gửi sticker** vào
Zalo / Telegram / Messenger ngay từ bàn phím, giống kiểu sticker của iMessage.

## Tính năng

- **Gõ tiếng Việt Telex đầy đủ**: `aw` → ă, `aa` → â, `ee` → ê, `oo` → ô,
  `ow` → ơ, `uw` → ư, `dd` → đ, dấu `s f r x j`, `z` xóa dấu.
- **Sticker có sẵn**: 852 sticker riêng thật (v3.0: meme mạng
  Pepe/Wojak/Doge/meme mèo chữ Việt vẽ code đúng dấu, Mochi Peach
  Cat, Dudu Bubu, EggYolk, capybara... + 64 sticker AI-gen mới),
  WebP 384×384 nền trong suốt, panel có chip lọc 14 biểu cảm
  (cười/dễ thương/yêu/buồn/giận/sốc/ngủ/suy nghĩ/ngầu/chào/ăn
  uống/đi làm/chúc mừng/kèm chữ). Nhập thêm sticker
  PNG/WebP/GIF/JPG hoặc file .zip trực tiếp trong app theo nhóm
  đặt tên được.
- **Bộ sticker tải thêm theo nhu cầu**: trong app có danh sách 15
  bộ (779 sticker: Cinnamoroll 60 sticker 512×512 đủ biểu cảm kèm
  chữ Việt, mèo meme, Mofusand, Capoo, Chiikawa, vịt & ếch,
  hamster, Shiba, ăn uống, cặp đôi, meme chữ Việt, Shin-chan &
  Kirby, mèo Luna...) kèm xem trước, số lượng, dung lượng; ấn
  Tải về bộ nào dùng bộ đó, xóa/cập nhật bộ trong app, bộ đã tải
  hiện ngay trong panel (chip riêng từng bộ + chip biểu cảm),
  lưu bền qua cập nhật app. Bộ tải từ thư mục `sticker-packs/`
  của chính repo này qua GitHub raw, kiểm SHA-256 trước khi cài.
- **Panel biểu cảm kiểu Gboard** (v2.8, giao diện gọn lại v2.9):
  tab 😀 với danh mục gần đây/mặt cười/người/động vật/ăn uống/
  hoạt động/du lịch/đồ vật/biểu tượng/cờ chia đều một hàng, lưới
  emoji 8 cột thấy 5 hàng trọn, ấn emoji chèn thật + dải gợi ý
  sticker/GIF thumbnail nhỏ cuộn ngang phủ đáy lưới (GIF qua
  KLIPY khi có key). Panel sticker 5 cột x 3 hàng ở màn 360dp,
  tab/chip pill gọn kiểu Gboard, chiều cao panel khớp bàn phím.
- **Render phím**: một custom view vẽ Canvas kiểu AOSP/Gboard
  (v2.6), phím ăn ngay khi chạm xuống, rollover hai ngón, preview
  bong bóng và thanh gợi ý/toolbar vẽ trong cùng canvas.
- **Sticker tự tạo kiểu iMessage**: chọn ảnh → tách nền chủ thể bằng
  ML Kit (giống lift subject trên iPhone) → lưu thành sticker, nền trong suốt.
- **Tìm sticker/GIF trên KLIPY**: gõ từ khóa, bấm để gửi luôn. (Tenor API
  công khai đã bị Google đóng 30/06/2026 nên từ v2.0 đổi sang KLIPY —
  team Tenor cũ làm, tương thích Tenor v2.)
- **Gửi thẳng từ bàn phím** bằng chuẩn `commitContent` của Android.
- **Settings đầy đủ theo nhóm** (v2.3, như Gboard/Laban): giao diện
  (4 chủ đề màu + xem trước, chiều cao, cỡ chữ), gõ tiếng Việt (Telex,
  viết hoa đầu câu, double-space, khoảng trắng sau dấu câu), gợi ý/học
  từ, bàn phím (hàng số, rung, âm thanh, popup, vuốt space/Delete,
  phím sticker), sticker/KLIPY (key, cache), hướng dẫn/giới thiệu.
  Mọi mục áp dụng thật khi mở lại bàn phím; VNI chưa có.

## Nói thẳng giới hạn (đọc trước khi dùng)

- **Sticker native của Zalo thì app bên thứ 3 không gửi được.** Zalo không mở
  API sticker cho bên ngoài, không có bàn phím nào (kể cả Gboard) gửi được
  sticker native vào Zalo. Cái bàn phím này gửi **ảnh sticker nền trong suốt**
  qua chuẩn Android (`commitContent`):
  - **Telegram**: nhận như sticker (đặc biệt với WebP; sticker động
    gửi WebP động, không gửi GIF thành animation/video).
  - **Messenger**: sticker tĩnh vuông 512; động gửi GIF (dạng động
    native của Messenger).
  - **Zalo**: nhận như ảnh (nhìn như sticker vì nền trong suốt,
    nhưng về kỹ thuật là tin nhắn ảnh). Nếu app đang mở không hỗ trợ nhận
    sticker từ bàn phím, bàn phím sẽ báo và cho bạn nút **Chia sẻ** để gửi
    qua share sheet của app đó.
- **KLIPY cần API key miễn phí.** Lấy key ở Partner Panel
  https://partner.klipy.com → API Keys → Add Platform → Create Key
  (Test key 100 calls/giờ, Production key không giới hạn, xin qua form
  trong Panel), rồi nhập vào app ở màn hình chính. Không có key thì vẫn
  dùng được sticker có sẵn + sticker tự tạo. Key sai thì app báo rõ
  "Key KLIPY sai hoặc hết hạn" chứ không hiện lưới trống.
- **Tách nền** cần Google Play Services trên máy (ML Kit tải model lần đầu).
  Nếu tách nền lỗi thì app báo rõ và không lưu ảnh gốc làm sticker.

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

Lưu ý: 24 sticker có sẵn được lưu trong repo dạng base64
(`app/src/main/assets/stickers-b64/*.webp.b64`) vì push GitHub qua API
không nhận file nhị phân. Task Gradle `decodeBundledStickers` tự giải mã
chúng thành WebP 512×512 lúc build, nên đừng để file thật ở
`src/main/assets/stickers/` kẻo trùng asset.

## Nhập KLIPY API key

1. Vào [Partner Panel KLIPY](https://partner.klipy.com) → API Keys →
   Add Platform → Create Key (Test key 100 calls/giờ).
2. Mở app Meowlish Keyboard → dán key vào ô KLIPY API key → Lưu.

## Cấu trúc code

- `StickerKeyboardService.kt` — IME: bàn phím + panel sticker + gửi `commitContent`.
- `telex/TelexEngine.kt` — bộ gõ Telex (ghép dấu, bỏ dấu).
- `stickers/StickerStore.kt` — quản lý pack sticker (có sẵn / của tôi).
- `stickers/KlipyClient.kt` — gọi KLIPY API v2 (Tenor-compatible), tải sticker về cache.
- `stickers/MediaMime.kt` — thứ tự MIME khi gửi sticker (theo wmkeyboard, MIT).
- `stickers/StickerMakerActivity.kt` — tạo sticker từ ảnh (tách nền ML Kit).
- `MainActivity.kt` — màn hình chính + Settings theo nhóm, xem trước bàn phím.
- `KeyboardSettings.kt` — nguồn sự thật cho Settings (khóa, mặc định,
  chủ đề màu, validate key); IME đọc lại mỗi lần hiện.
