# Sticker chó/mèo meme THẬT v7.4 (138 sticker: 68 mèo + 70 chó)

Ảnh chụp thật, tuyệt đối không AI gen, không vẽ minh họa, không cắt
ảnh chụp màn hình user. Không thêm chữ; chữ sẵn trong ảnh meme giữ
nguyên như nguồn (vd hộp giao hàng, lon nước). Chuẩn hoá 384×384
WebP RGBA (fit trong 360×360, căn giữa; ảnh đầu cắt thẳng đáy nguồn
thì fit 346 + viền trắng 6px cho thành sticker) như bundle cũ, đóng
gói `pack30_<cảm xúc>_meme-meo-that-*.webp.b64` /
`pack30_<cảm xúc>_meme-doge-that-*.webp.b64` trong
`app/src/main/assets/stickers-b64/` — tự gộp chip Mèo meme/Chó meme
qua `StickerStore.bundledPackOf`, không sửa logic gõ/panel, 0 file
Kotlin. Kèm zip import:
`~/workspace/your_files/meowlish-sticker-import-cho-meo-that-v74.zip`,
preview nền tối:
`~/workspace/your_files/meowlish-sticker-cho-meo-that-v74-preview.png`.

## Nguồn và điều khoản

1. Mèo meme thật (25): github.com/manangupta/CatMemeStickers — assets
   pack WhatsApp `cat_memes_01..30.webp` 512×512 (thiếu 03/07 ở
   nguồn), ảnh meme mèo thật viền trắng, nền tối đồng nhất
   (24,26,28) bị nướng vào file RGB; đã tách alpha bằng flood-fill
   từ biên (chỉ vùng nền nối biên, lông/mắt tối trong chủ thể giữ
   nguyên), kiểm mắt nền sáng + tối. Repo không có file license nên
   ghi license chưa rõ, không khẳng định license rộng hơn.
2. StickPNG (37 = 17 mèo + 20 chó): stickpng.com — Grumpy Cat thật
   7/9 (loại bản vector + tongue cắt cụt), Doge thật 3 (loại
   chibi/fluffy/illustration/face vẽ, bread trùng v7.3, facing-right
   trùng pose beanie v7.3, full-smiling trùng Kabosu nằm v7.3),
   pug thật 7/8 (loại pug-looking-at-cookie vì nền bàn chữ nhật),
   mèo thật chọn tay 10/83 và chó thật chọn tay 10/88 từ
   animals/cats + animals/dogs (phần còn lại đa số low-poly/cartoon
   "childrens-cartoon-animation-style" nên loại). Điều khoản đúng
   như nguồn ghi: free for personal use only, commercial use not
   allowed, StickPNG không cấp license cho nội dung. Không khẳng
   định license rộng hơn điều khoản này.
3. PNGimg (69 = 23 mèo + 46 chó): pngimg.com — chọn tay ảnh thật
   biểu cảm từ images/animals/cat (207 ảnh), dog (247), husky (48);
   loại silhouette/vẽ/AI-look (toàn bộ corgi pngimg nghi AI nên bỏ),
   ảnh stock đứng yên không biểu cảm. Trang /license trả 404 khi
   kiểm 31/12/2026 nên ghi license chưa rõ, nguồn pngimg.com —
   không khẳng định license rộng hơn.
4. Mysociale (7 = 3 mèo + 4 chó): mysociale.net pack "Memes
   navidenos" bởi @Marv, webp 256×256 trong suốt tại
   `/uploads/stickers/309/*.webp`, pack ghi free dùng trên
   Sociale/Telegram/WhatsApp; license chưa rõ ngoài điều đó.
   Chỉ lấy mèo/chó thật (Cheems Santa, chihuahua, mèo Santa,
   kitten nơ); loại hamster/khỉ/Shrek/Hello Kitty/người, mèo đèn
   mờ, mèo hồng "JAPI KRISMAS" mờ cắt slab, ảnh có watermark
   TikTok. Nguồn 256px phóng 1,43× có sharpen nhẹ, đã xem mắt đạt.

Nguồn đã rà nhưng loại: funniestickers.com (bản redrawn, không phải
ảnh thật), LINE Store (pack trả phí, nhiều pack ghi AI), meowkit/
GIPHY (GIF chữ nhật không alpha), repo meme sound stickers (người,
animated), chankruze WhatsApp-Stickers (không có pack chó/mèo).

## Khử trùng và chất lượng

Rà 149 ứng viên đạt vòng đầu, loại 11: trùng pose/ảnh với bundle
hoặc trong bộ mới (doge-full-smiling = Kabosu nằm v7.3,
doge-facing-right = pose beanie v7.3, midair-twist = jump-twist,
on-his-back = belly-roll, bulldog-face-sp = bulldog-face,
sad-dog = tilt-head-puppy), mờ/cắt cụt (husky-snow-stare cắt nửa
đầu, kitten-tabby bóng trắng slab, lights-cat + japi-krismas-cat
mờ, cheems-santa-head là hình người). Còn 138.

SHA-256 không trùng toàn bundle 1.231 sticker. Flip-dhash đối xứng
(composite nền trắng, 9×8, so cả bản lật gương hai chiều) rà toàn
bundle: trong bộ 138 gần nhất cách 6/64 (doge-deal-with-it đeo kính
vs doge-head-big, cùng đầu Kabosu nhưng meme kính khác hẳn, xem mắt
giữ cả hai), cặp gần tiếp theo cách 9/64; so bundle cũ 1.093 gần
nhất cách 6/64 (husky-tongue-sit vs hamster, khác loài, dương tính
giả), tiếp theo 9/64. Mảnh vụn alpha rời nhỏ đã gỡ tự động; ảnh đầu
cắt thẳng đáy nguồn được thêm viền trắng. Chi tiết từng file (nguồn,
license, kích thước gốc, chủ thể, SHA-256, bytes, alpha, nearest):
`manifest.json` cùng thư mục.

## Sửa theo tester độc lập (bản 58f1193 FAIL)

Bỏ 9, thêm 9 ảnh thật crawl thêm từ pngimg (không AI), chuyển 1,
giữ nguyên 138 = 68 mèo + 70 chó, preview/zip/manifest sinh lại:

- Trùng khác nguồn: bỏ cute-looking (giữ closeup-paw nét hơn),
  bỏ shocked-tux (giữ banye-surprised), bỏ husky-duo-laugh lật
  gương (giữ husky-duo-smile 1024px), bỏ doge-head-right lật
  gương (giữ doge-head-big).
- doge-santa-coke thực là mèo: chuyển thành
  meme-meo-that-santa-coke (chip Mèo meme).
- Chất lượng phụ: bỏ jack-paw-peek + husky-laugh-lie (chân rời
  bay), chonk-loaf (vệt trắng), boba-cat (mờ slab),
  chihuahua-hand (slab tay người mờ).
- Thêm mèo pngimg: trio-kittens (cat_PNG50496),
  bengal-paw-stand (cat_PNG50512), tabby-stretch-paw
  (cat_PNG50477). Thêm chó pngimg: husky-lie-tongue
  (husky_PNG9), terrier-jump (dog_PNG50303), schnauzer-tongue
  (dog_PNG50308), frenchie-trio (dog_PNG50412), puppy-lie-tilt
  (dog_PNG50301), pitbull-bark-jump (dog_PNG50293). Ứng viên
  belly-paws-up (cat_PNG50488) và chihuahua-head-tilt (StickPNG
  chihuahua-face-side) bị flip-dhash/SHA bắt trùng belly-flop và
  chihuahua-tilt-smile đã có trong bundle nên loại, thay bằng
  tabby-stretch-paw + schnauzer-tongue. 9 ảnh mới nearest
  flip-dhash với toàn bundle cách 9–16/64, SHA-256 không trùng.
