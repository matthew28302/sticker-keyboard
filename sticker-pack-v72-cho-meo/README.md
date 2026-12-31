# Sticker chó/mèo v7.2 (48 sticker: 24 mèo + 24 chó)

Nguồn: asset AI-gen gốc tạo riêng cho Meowlish Keyboard ngày
31/12/2026 (4 sheet 4×4: mèo cam, mèo đa màu, shiba, chó đa
giống; chọn 48/64 ô đạt chuẩn, loại 1 ô shiba tiệc bị cắt đáy
trong sheet gốc, thay bằng pug sinh nhật). Không cắt từ ảnh
chụp màn hình/ảnh user gửi; shiba ăn lẩu chỉ là cảm hứng pose.
Không dùng bộ tải ngoài vì không có bộ chó/mèo nền trong suốt
+ chữ Việt với license rõ đạt chuẩn nét ở kích thước gửi.
Sticker không có chữ (trừ ký hiệu Zzz/$/?) nên không rủi ro
sai dấu tiếng Việt.

Xử lý: tách nền magenta chroma thành alpha thật (ngưỡng theo
pixel thật: nền m≈189–226, tim hồng m≈36–51; opaque m≤70,
trong suốt m≥150, despill chỉ m>70), cắt theo
connected-component toàn sheet (không cắt ô cứng, không dính
mảnh ô kề), chuẩn 384×384 WebP RGBA như bundle cũ, viền
trắng sticker giữ nguyên.

Đóng gói: `pack30_<cảm xúc>_meme-meo-v72-*.webp.b64` (mèo) và
`pack30_<cảm xúc>_meme-doge-v72-*.webp.b64` (chó) trong
`app/src/main/assets/stickers-b64/` — tự gộp vào chip Mèo
meme/Chó meme sẵn có qua `StickerStore.bundledPackOf` +
`StickerGroups`, không thêm chip, không sửa logic panel/gõ.
Kèm zip import Của tôi:
`~/workspace/your_files/meowlish-sticker-import-cho-meo-v72.zip`.

Khử trùng: SHA-256 không trùng 1.010 sticker bundle hiện có
và 1.215 ảnh trong 22 zip import chó/mèo đã có; dhash gần
nhất cách 4–14/64 (pose giống chung, đã xem mắt cặp gần nhất:
shiba cũ vs corgi mới, khác hẳn). Chi tiết từng file:
`manifest.json` cùng thư mục.
