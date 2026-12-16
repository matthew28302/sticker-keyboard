# v1.2 — ĐÃ PUSH + BUILD + GỬI USER (13/12/2026 ~21:22)

User gật đầu 21:07 ("Gộp hết làm v1.2 luôn"), yêu cầu thêm viền trắng 21:08.
Push 4 đợt nhỏ (413 khi push 1 lần 8,5MB): 3b96d7a, 17d1b97, 9247e2c, c3c3fcb.
Build run 49120715042 SUCCESS 21:22, artifact 16.301.250 bytes.
APK `~/workspace/your_files/meowlish-keyboard-v1.2.apk` (17.453.076 bytes),
versionCode 3 / versionName 1.2 đã xác minh bằng aapt2, 33 sticker trong assets.
Đã gửi user 21:22, dặn gỡ bản cũ trước khi cài.

User chưa bấm chọn "Gộp hết làm v1.2 luôn" trong chat (đề xuất gửi 20:49).
Khi user gật đầu, chỉ cần push + chờ build + tải APK, KHÔNG làm lại bước ảnh.

## Nội dung v1.2 (29 sticker mới, tổng 33 cùng 4 mèo cũ)
- 7 trứng thật (đã tách nền từ trước): egg_bigface, egg_angry, egg_bluehat-cry,
  egg_blush-tongue, egg_dazed-banana, egg_smug, egg_raincoat
  (egg-grid-crying-ocean KHÔNG lấy — con thừa, user không chọn)
- 19 mèo bông 毛团猫猫 cắt từ ảnh TikTok user gửi (maotuan_r1c2…r5c4)
- 3 AI: ai_pig (heo cười), ai_cat_dance (mèo trắng nhảy), ai_capybara
- 8 trứng AI vẽ tay trước đó BỎ (đã có hàng thật thay thế)

## Đã làm xong
- Tách nền: flood-fill chỉ vùng nối với viền (bg xám 241 / trắng 253-255),
  giữ bụng trắng mèo nhờ viền đen; r5c3/r5c4 giữ nguyên khung chữ nhật;
  chữ Tàu trên thùng câu cá (r1c4) giữ nguyên.
- Dọn speck: bỏ mảnh vụn xa khối chính (<100px hoặc cách >25px).
- Chuẩn hoá 512x512 RGBA, cạnh dài = 500px (mèo bông gốc nhỏ nên upscale ~3x
  + UnsharpMask nhẹ); đã xem contact sheet, nền sạch, kích cỡ đồng đều.
- File .b64 đã nằm trong app/src/main/assets/stickers-b64/ (33 file, 8,6MB);
  task decodeBundledStickers tự glob hết *.b64, StickerStore tự list
  assets/stickers/*.png — KHÔNG cần sửa code.
- versionCode 3 / versionName "1.2" trong app/build.gradle.kts.
- Script xử lý: /tmp/prep_v12.py (tạm, không push).
- PNG đã xử lý: meme-real/v12-staged/ (không push, chỉ để kiểm tra).

## Cập nhật 21:08 13/12 — viền trắng (user yêu cầu)
- User: "làm thêm 1 cái viền trắng cho nó nha, để không nhìn thấy vết cắt nền".
- Đã thêm viền trắng 8px cho CẢ 33 sticker (29 mới + 4 mèo cũ): thu nhân vật về
  cạnh dài 480px trên canvas 512, dilate mask 8px, lót trắng dưới, giữ nguyên ảnh gốc.
  Kiểm chứng bằng sheet nền xám: viền sạch, ôm sát, mèo trắng cũng nổi rõ.
- File cuối: meme-real/v12-final/ (33 PNG) + stickers-b64/ đã ghi đè lại toàn bộ 33 .b64.
- Manifest v3 giờ có 34 paths (thêm 4 mèo cũ vì nội dung .b64 đổi).
- 2 cảnh chữ nhật r5c3/r5c4 thành khung trắng (đúng bản chất sticker gốc).

## Lệnh push khi user đồng ý
- Manifest: ~/workspace/sticker-keyboard-manifest-v3.txt (30 paths, NUL-delimited,
  KHÔNG chứa .github/workflows/* — App GitHub thiếu quyền Workflows nên push
  dính file workflow sẽ 403).
- /opt/hatch/bin/github push-files --owner matthew28302 --repo sticker-keyboard
  --branch main --message "v1.2: +29 stickers (7 real eggs, 19 maotuan, 3 AI)"
  --source-dir /home/hatch/workspace/sticker-keyboard
  --paths-file /home/hatch/workspace/sticker-keyboard-manifest-v3.txt
- Sau push: poll API actions/runs?per_page=1 chờ head mới completed success,
  tải artifact app-debug qua browser, extract, copy ra
  ~/workspace/your_files/meowlish-keyboard-v1.2.apk, gửi user.
- Nhớ dặn user: GỠ bản cũ trước khi cài (mỗi build CI ký keystore khác nhau,
  cài đè lỗi chữ ký), cài xong bật lại + chọn lại bàn phím.
