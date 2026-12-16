# Nghiên cứu Gboard + Laban Key — checklist đối chiếu (14/12/2026)

> Gboard và Laban Key đều đóng nguồn. Tài liệu này chỉ ghi **hành vi/UX quan sát
> được** từ trang chính thức/store/help và tài liệu Android, không sao chép
> source, không tuyên bố copy code của họ.

## Nguồn đã tra

- Gboard Help (Google, chính thức): gợi ý từ/suggestion strip, auto-capitalization,
  double-space period, voice typing — support.google.com/gboard/answer/7068415,
  support.google.com/gboard/answer/9058584.
- Android Developers: `EditorInfo` (imeOptions, IME_MASK_ACTION, các
  IME_ACTION_*, IME_FLAG_NO_ENTER_ACTION, actionId/actionLabel),
  `InputConnection.performEditorAction()` — developer.android.com/reference/
  kotlin/android/view/inputmethod/EditorInfo.
- Laban Key (trang App Store chính thức của Laban): Telex/VNI chuẩn UniKey, bỏ
  dấu bất cứ đâu, tự ngừng bỏ dấu khi không phải tiếng Việt, Telex nâng cao
  (cc=ch, gg=gi, kk=kh, nn=ng, qq=qu, pp=ph, tt=th, uu=ươ), gợi ý từ tiếp theo,
  gõ tắt, vuốt từ phím G di chuyển con trỏ, vuốt Space đổi ngôn ngữ, vuốt ngắn/
  dài từ Delete xóa 1 từ/1 dòng, double-space ra dấu chấm.
- Giấy phép emoji mở (để cân nhắc nguồn sticker): Noto Emoji SVG Apache 2.0,
  Twemoji CC BY 4.0, OpenMoji CC BY-SA 4.0, Fluent MIT. Bộ mèo bông
  毛团猫猫 không có bản nét trên web mở (gốc WeChat ~240px) và không rõ giấy
  phép phân phối lại → không đóng gói tiếp bản mờ; xem mục Sticker dưới.

## Bảng tính năng / hành vi chuẩn

| Tính năng | Hành vi chuẩn quan sát được | Mức | Khả thi ở đây | Quyết định v2.2 |
|---|---|---|---|---|
| Enter theo app | Đọc imeOptions: SEARCH/SEND/GO/DONE/NEXT/PREVIOUS → performEditorAction, phím Enter đổi nhãn/icon (🔍/➤/→/✓); IME_FLAG_NO_ENTER_ACTION hoặc multiline → xuống dòng; actionLabel tùy chỉnh của app được tôn trọng | Cốt lõi | Cao | **Làm** |
| Telex chuẩn UniKey/Laban | Bỏ dấu bất cứ đâu, đúp phím dấu hủy dấu, z xóa dấu, tự ngừng khi không phải tiếng Việt | Cốt lõi | Đã có | Giữ nguyên, không phá |
| Giữ Delete xóa lặp + xóa từ | Chạm xóa 1, giữ lặp tăng tốc, giữ lâu xóa cả từ | Cốt lõi | Đã có | Giữ nguyên |
| Vuốt từ Delete xóa từ | Vuốt trái ngắn xóa 1 từ (Gboard/Laban), vuốt dài xóa dòng (Laban) | Cốt lõi | Cao | **Làm** (vuốt trái ≥60dp xóa 1 từ; xóa dòng hoãn — dễ xóa lố) |
| Vuốt spacebar di chuyển con trỏ | Trượt ngang trên spacebar, con trỏ chạy theo từng ký tự (Gboard); Laban vuốt từ G | Cốt lõi | Cao | **Làm** trên spacebar (chuẩn Gboard) |
| Nhấn giữ phím ra ký tự phụ/số | Hàng trên giữ ra số 1–0, phím khác ra ký tự phụ, popup chọn | Cốt lõi | Cao | **Làm** popup chọn ký tự phụ |
| Phím dấu phẩy | Hàng dưới có "," cạnh spacebar, giữ "." ra , ! ? … | Cốt lõi | Cao | **Làm** thêm phím "," |
| Caps lock double-tap Shift | Bấm Shift 2 lần nhanh = khóa hoa, bấm nữa tắt; Shift 1 lần chỉ hoa 1 chữ | Cốt lõi | Cao | **Làm** |
| Tự viết hoa đầu câu | Đầu field / sau ". " tự bật Shift 1 chữ; tôn trọng inputType (password thì không) | Cốt lõi | Cao | **Làm** |
| Double-space ra dấu chấm | "từ␣␣" → "từ. " (Gboard + Laban) | Cốt lõi | Cao | **Làm** |
| Xóa khoảng trắng trước dấu câu | Gõ "từ ." → "từ." khi bấm dấu câu | Cốt lõi | Cao | **Làm** |
| Thanh gợi ý từ | Suggestion strip trên bàn phím, chạm để chèn + khoảng trắng; học từ đã gõ | Quan trọng | Trung bình (không có từ điển/ML như Gboard/Laban) | **Làm bản tối giản có ích**: hoàn thiện tiền tố từ danh sách từ tiếng Việt thông dụng + từ đã học (tần suất), tối đa 3 gợi ý, không autocorrect tự ý sửa |
| Rung phản hồi khi bấm phím | Haptic nhẹ mỗi phím | Quan trọng | Cao | **Làm** (KEYBOARD_TAP) |
| Popup xem trước phím | Bong bóng phóng to ký tự khi chạm | Quan trọng | Trung bình | Hoãn — popup nhấn-giữ đã có; preview dễ gây khựng, cần test máy thật trước |
| Gõ tắt / personal dictionary | Laban: gõ tắt; Gboard: personal dictionary + shortcut | Quan trọng | Trung bình | Hoãn — cần UI quản lý; học từ trong gợi ý là bước đầu |
| Telex nâng cao cc=ch… | Laban độc quyền thói quen, không phải chuẩn UniKey | Quan trọng | Cao nhưng rủi ro phá Telex hiện tại | Hoãn — phải có công tắc bật/tắt + test riêng, không trộn vào vòng này |
| VNI | Kiểu gõ số | Quan trọng | Trung bình | Hoãn — cần chế độ riêng + test |
| Glide typing (vuốt gõ từ) | Trượt qua các chữ, ML đoán từ | Nâng cao | Thấp (cần mô hình + từ điển lớn) | Hoãn, không làm nửa vời |
| Autocorrect ML / proofread | Tự sửa lỗi, Smart Compose | Nâng cao | Thấp | Hoãn |
| Voice typing | Micro, nhận dạng giọng nói | Nâng cao | Thấp (quyền mic + dịch vụ) | Hoãn |
| Dịch trong bàn phím | Google Translate tích hợp | Nâng cao | Thấp | Hoãn |
| Clipboard history/pin | Lịch sử copy, ghim | Nâng cao | Trung bình, nhạy cảm riêng tư | Hoãn |
| Theme / one-handed / floating / chiều cao | Đổi màu, thu 1 tay, nổi | Nâng cao | Trung bình | Hoãn |
| Emoji panel đầy đủ | Lưới emoji + tìm | Quan trọng | Trung bình | Hoãn — đã có sticker + KLIPY; emoji hệ thống để vòng sau |
| Đổi ngôn ngữ vuốt Space | Laban vuốt Space đổi ngôn ngữ | Quan trọng | — | Không làm: chỉ 1 ngôn ngữ Telex, vuốt Space dành cho con trỏ như Gboard |
| Hàng số riêng | Number row bật/tắt | Quan trọng | Cao | Hoãn — nhấn giữ hàng trên đã ra số |

## Phạm vi chốt v2.2 (làm thật tốt, không dàn trải)

Enter action + nhãn; vuốt spacebar con trỏ; vuốt Delete xóa từ; nhấn giữ ký
tự phụ/số + phím ","; caps lock double-tap; tự viết hoa đầu câu; double-space
dấu chấm; xóa trắng trước dấu câu; thanh gợi ý tối giản (tiền tố + từ đã học);
rung phím; nút lấy key KLIPY mở thẳng partner.klipy.com + hướng dẫn từng bước;
thay toàn bộ sticker đóng gói mờ bằng bộ gốc vẽ vector nét.

## Sticker đóng gói

- Bộ cũ (33 file: mèo bông cắt screenshot, trứng lưới Pinterest, AI cũ): mờ,
  nguồn/giấy phép phân phối lại không chắc chắn → **loại toàn bộ**.
- Nguồn mở đã cân nhắc: Noto Emoji (Apache 2.0), Twemoji (CC BY 4.0), OpenMoji
  (CC BY-SA 4.0), Fluent (MIT) — đều phân phối lại được kèm attribution/license,
  nhưng là emoji hệ thống, không phải sticker mèo đúng chất Meowlish, và tải
  asset bên thứ ba về đóng gói cần kèm file license/attribution trong repo.
- Quyết định: **tự vẽ bộ mới gốc 100%** (script vẽ hình học, supersample 4×,
  xuất WebP 512×512 nền trong suốt, viền trắng sticker) — nét ở mọi cỡ, không
  phụ thuộc giấy phép bên thứ ba, đúng thương hiệu mèo Meowlish. KLIPY vẫn là
  nguồn sticker/GIF trên mạng khi có key.

## Đối chiếu checklist tester (14/12/2026)

- Telex: sửa gốc đặt dấu cụm ưa/ua/ia (cuwar→cửa) và backspace xóa đúng 1 ký
  tự hiển thị (tieengs→tiến, cans→cá, hoaf→ho, xoaif→xoà, ngooif→ngồ).
  Chạy bộ tester 180 ca bằng port đồng bộ: 179/180. Ca còn lại
  `dduowngf` tester kỳ vọng đương (xóa dấu) mâu thuẫn với chính các ca
  tieengs→tiến/cans→cá (xóa ký tự hiển thị cuối, giữ dấu): đường xóa 1 ký tự
  cuối phải là đườn. Giữ ngữ nghĩa đúng, đề nghị tester sửa ca này.
- Enter: action/custom label/NO_ENTER_ACTION/multiline xuống dòng/1 dòng
  không action gửi KEYCODE_ENTER, nhãn cập nhật khi đổi field.
- inputType: mật khẩu commit thẳng không composing/gợi ý; email/url/số tắt
  double-space + gợi ý + auto-cap; ô số/điện thoại mở trang số;
  NO_SUGGESTIONS tắt strip; onUpdateSelection chốt composing khi nhảy con trỏ.
- Popup xem trước phím, nhấn giữ popup ký tự phụ trượt chọn thả chèn, đủ
  ASCII in được (trang ký tự + nhấn giữ []{}<>\\|=~^`_), phím phẩy, nút Dán
  nhanh trong strip, contentDescription, bỏ subtype EN giả, nút sticker đổi
  🐱 (không giả emoji), cài đặt rung/auto-cap/double-space + ô thử trong app,
  validate key KLIPY rỗng/ngắn không toast đã lưu.
- Hoãn trung thực: glide, autocorrect/next-word ML, voice, dịch, clipboard
  history (chỉ có Dán nhanh), theme/one-handed, VNI, Telex nâng cao cc=ch,
  emoji panel đầy đủ, gõ tắt.

## Settings (v2.3, 14/12/2026)

Cấu trúc tham chiếu quan sát được: Gboard chia Settings thành
Languages / Preferences (Layout: hàng số, chiều cao bàn phím; Key
press: âm thanh, rung; Text correction/suggestions) / Theme (màu,
viền phím) — Gboard Help "Change your keyboard theme, sound, or
vibration" (support.google.com/gboard/answer/6102154), lưu ý rung của
máy ghi đè rung của bàn phím. Laban Key chia theo Kiểu gõ (Telex/VNI),
Chủ đề, Điều chỉnh kích cỡ bàn phím (chiều cao, cỡ chữ, hàng số),
Hiệu ứng & âm thanh (âm thanh/rung/phím nổi), gợi ý/sửa từ.

Áp dụng cho Meowlish (mọi mục đều hoạt động thật, IME đọc lại mỗi lần
hiện; không toggle trang trí):

| Nhóm | Mục | Áp dụng thật |
|---|---|---|
| Giao diện | Xem trước + 4 chủ đề màu, chiều cao 4 mức, cỡ chữ 3 mức | Preview dựng từ cùng Palette/Snapshot với IME; theme đổi phím/panel/gợi ý/popup, chiều cao đổi dp phím, cỡ chữ đổi sp |
| Gõ tiếng Việt | Kiểu gõ Telex (hiển thị, không lựa chọn giả), viết hoa đầu câu, double-space dấu chấm, khoảng trắng sau dấu câu | VNI hoãn (cần chế độ + test riêng, không trộn vòng này); khoảng trắng sau dấu câu nhận diện token email/url/domain/scheme/số thập phân/giờ trong ô thường (PunctuationSpacing); dấu chấm/hai chấm sau từ thuần ASCII không tự thêm để không phá token, bấm space như thường; bấm space sau khoảng trắng tự động/double-space không bị đúp |
| Gợi ý/học từ | Hiện thanh gợi ý, học từ đã gõ, đếm + xóa từ đã học | Tắt gợi ý strip ẩn hẳn; tắt học không lưu từ mới (từ cũ tới khi xóa); riêng tư field nhạy cảm giữ nguyên |
| Bàn phím | Hàng số, rung, âm thanh, phóng to phím, nhấn giữ ký tự phụ, vuốt space dời con trỏ, vuốt Delete xóa từ, phím sticker 🐱 | Âm thanh dùng FX_KEYPRESS_* hệ thống + tôn trọng SOUND_EFFECTS_ENABLED của máy; tắt vuốt thì chạm/giữ Delete và khoảng trắng vẫn đúng |
| Sticker/KLIPY | Trạng thái key, nhập/lưu/xóa key (validate rỗng/ngắn/khoảng trắng), nút partner.klipy.com, hướng dẫn, xóa cache + dung lượng | Cache thật: klipy/webp/square/png + thumbnail Glide trong cacheDir; không đụng sticker có sẵn/tự tạo/key |
| Hướng dẫn/giới thiệu | Bước bật/chọn + trạng thái thật (enabledInputMethodList + DEFAULT_INPUT_METHOD), ô gõ thử, phiên bản từ PackageInfo, đặt lại mặc định | Đặt lại không xóa key/từ đã học; allowBackup=false giữ nguyên (key + từ đã học không vào Auto Backup) |

Hoãn trung thực: VNI, emoji panel đầy đủ (đã có sticker/KLIPY),
glide/autocorrect ML/voice/dịch/clipboard history/gõ tắt/one-handed/
floating, Telex nâng cao cc=ch, độ mạnh rung/âm lượng riêng (theo hệ
thống), chủ đề ảnh tự chọn.

## Thả dấu tự do + sticker động (v2.4, 15/12/2026)

Hành vi chuẩn đối chiếu (UniKey/Laban "bỏ dấu bất cứ đâu", Gboard Telex):
dấu thanh là trạng thái của âm tiết chứ không gắn với vị trí phím bấm —
bấm s/f/r/x/j ở bất kỳ vị trí nào trong âm tiết đều ăn, thêm nguyên âm/
phụ âm cuối sau khi đã có dấu thì dấu giữ nguyên và tự đặt lại đúng vị
trí chính tả (chú+i=chúi, cá+i=cái, tuố+i=tuối); bấm dấu khác thì thay
dấu, bấm đúp cùng phím dấu thì hủy dấu và hiện chữ gốc (ass=as), z gỡ
toàn bộ dấu. Phím biến đổi nguyên âm (w, gấp đôi aa/ee/oo, dd) cũng thả
tự do trong giới hạn cấu trúc âm tiết: vườn gõ vuownf/vuwownf/vuonwf/
vuwonwf/vuowfn đều đúng, w sau phụ âm cuối vẫn ghép (canw=căn), w thừa
trong cụm ươ/ưa bị bỏ qua. Chữ thừa sau khi âm tiết đã đủ hiện nguyên
văn ở đuôi, không làm vỡ âm tiết (chusii=chúii, vuowfnnn=vườnnn) —
khác parser v2.3 parse lại buffer thô và coi phím dấu trước nguyên âm
là chữ thường nên mất dấu/sinh rác thô. Giới hạn giữ lại: gấp đôi
nguyên âm sau phụ âm cuối không ghép mũ (cana giữ nguyên, tránh phá
banana; cân gõ caan), từ tiếng Anh ngoài blocklist mà khớp cấu trúc
Việt vẫn có thể bị bỏ dấu.

Sticker động: kết quả KLIPY giữ cả webp_transparent lẫn gif, động/tĩnh
chỉ kết luận từ nội dung file thật (đếm frame GIF theo cấu trúc block,
chunk ANIM/ANMF/VP8X của WebP). Telegram/WhatsApp ưu tiên WebP động
dạng sticker, Zalo/Messenger/app khác ưu tiên GIF động; sticker động
gửi file gốc, không transcode PNG-first/vuông hóa 512 (hai đường đó
giết animation). App không nhận MIME động qua commitContent thì
fallback clipboard bằng chính file động + toast báo rõ, không gửi bản
tĩnh trong im lặng. Sticker tĩnh giữ nguyên đường cũ.

## Mượt + clipboard + dáng sticker (v2.5, 15/12/2026)

User test v2.4 trên máy thật (Zalo) báo: gõ đơ/cứng nhất là lúc bỏ
dấu, không gõ nhanh được; chưa có clipboard; sticker KLIPY động gửi
thành ảnh GIF to hết chiều ngang, nền đen. User nhấn mạnh tối ưu
mượt như Gboard/các app Android thật, sửa kiến trúc nếu cần.

Kiến trúc cũ nặng ở đâu (đo/đếm từ code, không phải cảm tính):
phím chữ commit lúc thả ngón (click) nên chữ luôn trễ sau ngón;
mỗi phím refreshSuggestions parse lại từ đã học (split ~200 dòng)
+ SuggestionEngine fold từng ứng viên (~218 từ chung + tới 200 từ
đã học, mỗi fold là Normalizer + Regex mới); settings.palette parse
13 màu mỗi lần đọc; applySettings chạy 2 lần mỗi lần mở bàn phím,
dựng drawable/gán layout cho ~80 phím dù settings không đổi;
preview phím show/dismiss PopupWindow + drawable mới mỗi chạm;
âm thanh phím truy vấn Settings.System + getSystemService mỗi
phím; Telex compose lặp 2-3 lần/phím; lưới sticker
notifyDataSetChanged toàn bộ, thumbnail cố định 192px không cache
chiến lược/hủy request khi recycle.

Đã đổi theo kỹ thuật bàn phím Android thật: commit ngay
ACTION_DOWN + rollover POINTER_DOWN (nhấn giữ ký tự phụ hoàn tác
ký tự đã commit rồi chèn ký tự phụ), hot path không I/O/không đọc
prefs/không dựng view-drawable, cache snapshot+palette+từ đã học
(parse theo danh tính chuỗi, ghi prefs debounce 800ms)+gợi ý (fold
sẵn, dừng sớm, chỉ đổi nút khi nội dung đổi), preview overlay trong
cùng cửa sổ IME, AudioManager/cờ hệ thống cache, compose cache,
IPC đọc văn bản chỉ khi điều kiện rẻ thỏa, RecyclerView+DiffUtil+
thumbnail đúng cỡ ô+DiskCacheStrategy.ALL+hủy request khi recycle
cho cả lưới sticker và clipboard, hâm nóng cache ngoài main thread.
Giữ cây Button hiện tại thay vì viết lại custom Canvas: cây view
không phải nút thắt (chỉ phím chạm mới invalidate), chi phí thật
nằm ở việc phụ mỗi phím kể trên; Canvas viết lại sẽ rủi ro phá
nhấn giữ/vuốt Delete/vuốt space/accessibility đã đạt mà không
giải quyết gốc các chi phí đó. Mô phỏng đếm thao tác:
fold/phím <=418 -> 1, parse từ đã học 200 dòng -> 0, drawable khi
mở bàn phím (settings không đổi) ~320 -> 0, thao tác cửa sổ
preview/phím 2 -> 0 (tests/perf_hotpath_test.py; số đo máy thật
chờ tester/user).

Clipboard kiểu Gboard: phím 📋 mở panel, đoạn copy gần đây chạm để
dán, ghim/bỏ ghim, xóa từng đoạn, xóa tất cả; đoạn chưa ghim tự
hết hạn ~1 giờ, ghim giữ lâu; công tắc trong Cài đặt (tắt xóa lịch
sử luôn) + nút xóa lịch sử + đếm đoạn. Riêng tư: không lưu khi ô
hiện tại là mật khẩu/riêng tư (NO_PERSONALIZED_LEARNING), clip gắn
EXTRA_IS_SENSITIVE (Android 13+), chỉ lấy text trực tiếp không
coerce URI. Android 10+ chặn đọc clipboard khi app không focus:
IME đang hiện nghe OnPrimaryClipChangedListener; copy lúc bàn
phím ẩn được nạp khi user tự mở panel, không đọc lén nền.

Dáng sticker: StickerSendPlanner chọn theo contentMimeTypes app
đích + động/tĩnh + kích thước thật đọc từ header (GIF/PNG/WebP
VP8X/VP8L/VP8). Ưu tiên động WebP trong suốt cạnh dài <=512 (bản
tiny của KLIPY khi bản thường quá to) thay GIF to bệt nền đen ở
Zalo; Telegram WebP động native, WhatsApp wasticker, Messenger
WebP động thay GIF. Tĩnh >512 thu về <=512 trong suốt (Zalo PNG,
app khác WebP), GIF tĩnh sang PNG trong suốt, Messenger tĩnh
vuông 512 và sticker meo_*/tự tạo nhỏ giữ nguyên. App không nhận
MIME động thì gửi tĩnh kèm toast rõ hoặc fallback clipboard bằng
file động + toast, không hạ tĩnh im lặng. Giới hạn thật: Zalo
không mở sticker native cho bàn phím bên thứ ba (vẫn là ảnh trong
khung chat, chỉ nhỏ/trong suốt/động nếu Zalo nhận image/webp);
Android không có API resize WebP/GIF động nên bản động >512 không
có bản tiny thì gửi nguyên bản động thay vì giết animation;
Messenger/Zalo hiển thị cuối cùng do app đích quyết.
