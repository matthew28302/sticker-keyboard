# Sticker chó/mèo meme THẬT v7.3 (35 sticker: 21 mèo + 14 chó)

Ảnh chụp thật, tuyệt đối không AI gen, không vẽ minh họa, không cắt
ảnh chụp màn hình user. Chữ tiếng Anh meme giữ nguyên như nguồn,
không thêm chữ Việt. Chuẩn hoá 384×384 WebP RGBA (fit trong
360×360, căn giữa) như bundle cũ, đóng gói
`pack30_<cảm xúc>_meme-meo-that-*.webp.b64` /
`pack30_<cảm xúc>_meme-doge-that-*.webp.b64` trong
`app/src/main/assets/stickers-b64/` — tự gộp chip Mèo meme/Chó meme
qua `StickerStore.bundledPackOf`, không sửa logic gõ/panel.
Kèm zip import: `~/workspace/your_files/meowlish-sticker-import-cho-meo-that-v73.zip`,
preview nền tối: `~/workspace/your_files/meowlish-sticker-cho-meo-that-v73-preview.png`.

## Nguồn và điều khoản

1. Mèo thật (21): https://midoandyuna.com/cat-stickers/ — 21 sticker
   ảnh thật 2 mèo Persian Mi-Do/Yu-Na, PNG 512×512 trong suốt, tải từ
   https://midoandyuna.com/cat-stickers/mido-yuna-stickers.zip.
   Trang + README trong zip ghi: "No AI drew them" / "Real cats.
   Real photos. No AI whiskers." Điều khoản đúng như nguồn ghi:
   free for personal use (group chats, DMs, reactions, laptop/fridge
   của mình); không bán, không merch/in lên sản phẩm, không ads/logo,
   không feed cho AI; tag `midoandyuna.com` trên sticker giữ nguyên
   (đã giữ, không xoá/cắt). Không khẳng định license rộng hơn điều
   khoản này. Lấy cả 21/21 (nét, trong suốt, chữ đúng).
2. Chó thật Doggos (1/11): https://www.mysociale.net/stickers/doggos
   — pack Doggos bởi @Deymians, file webp tại
   `/uploads/stickers/42/*.webp`. License chưa rõ, nguồn
   mysociale.net pack Doggos bởi @Deymians. Chỉ 1/11 đạt chuẩn nền
   trong suốt (fancy-chihuahua); 10 ảnh còn lại là ảnh chữ nhật
   không alpha (gồm sad-dog bản still của ảnh animated) nên loại,
   không tự tách nền/bù AI.
3. Doge meme thật (13/28): http://pngimg.com/images/heroes/doge_meme
   — PNG trong suốt tại
   `https://pngimg.com/uploads/doge_meme/doge_meme_PNG*.png`.
   Chỉ chọn ảnh chụp thật Kabosu/Cheems/buff doge và bản ghép meme
   kinh điển từ ảnh thật (beanie, police, monk, pajama, bread,
   sunglasses). Loại 15 ảnh: vẽ minh họa/vector/coin/cartoon
   (PNG4, 5, 10, 11, 12, 20, 112721, 112722, 112725), đầu Doge ghép
   thân người cắt cụt (PNG2), tay/chân người render (PNG15), cắt cụt
   đáy/phải (PNG19), đầu quá nhỏ 171×196 phóng lên sẽ mờ (PNG3),
   trùng pose Kabosu nằm với `pack30_cuoi_meme-doge-goc` đã có trong
   bundle (PNG7; PNG8 gần như trùng PNG7). License từng ảnh: trang
   pngimg.com không ghi CC BY-NC rõ cho từng ảnh khi kiểm
   31/12/2026 (trang /license trả 404) nên ghi license chưa rõ,
   nguồn pngimg.com — không khẳng định license rộng hơn.

## Khử trùng

SHA-256 không trùng 1.058 sticker bundle hiện có (gồm 48 AI v7.2).
dhash (composite nền trắng, 9×8) gần nhất cách 8–15/64; cặp gần
nhất đã xem mắt (mèo i-ate-it vs sticker cũ khác hẳn; doge-monk vs
meme-doge-goc khác trang phục). Riêng Kabosu nằm PNG7 dhash cách xa
do viền trắng của bản cũ nhưng trùng pose nên đã loại bằng mắt.
Chi tiết từng file (nguồn, license, kích thước gốc, SHA-256, bytes,
nearest): `manifest.json` cùng thư mục.
