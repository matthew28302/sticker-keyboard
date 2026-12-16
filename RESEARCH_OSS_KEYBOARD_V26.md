# Nghiên cứu nền bàn phím mã nguồn mở cho v2.6 (16/12/2026)

Chỉ đạo user sau khi test v2.5 trên máy thật: "vẫn khựng, giao diện bàn
phím xấu kinh. chất lượng kém. bảo rồi. copy từ bàn phím khác mà làm.
gõ phím vẫn delay khi gõ tới phím dấu của telex". Vòng này tra cứu thật
5 nền (browser.search + shallow clone đo trực tiếp tại chỗ, số liệu
dưới đây là đo thật trên cây nguồn ngày 16/12/2026, không ước lượng
cảm tính) và quyết định fork hay viết lại render.

## Ràng buộc cứng của project (quyết định khả thi)

- CI cố định, KHÔNG được sửa `.github/workflows`: JDK 17, Gradle 8.7
  cài trực tiếp (không dùng `./gradlew` vì snapshot push không giữ
  `gradle-wrapper.jar` nhị phân), chỉ cài `platforms;android-34` +
  `build-tools;34.0.0`, không cài NDK. Lệnh build duy nhất:
  `gradle assembleDebug`, artifact cố định
  `app/build/outputs/apk/debug/app-debug.apk`.
- Snapshot push: tối đa 2000 file, 16MiB tổng, mỗi lô ~2MB, chỉ text
  UTF-8, không binary (ảnh/font/.so/.dict phải loại hoặc base64).
- Build local trên máy trợ lý kẹt Gradle daemon (STATUS.md): mọi vòng
  compile đầy đủ đều phải qua CI sau khi user duyệt push. Fork một nền
  lạ 5–8MB mà không compile thử được tại chỗ nghĩa là mỗi lỗi compile
  tốn một vòng push + chờ user duyệt — không thể hứa "compile được".
- Tính năng bắt buộc giữ: Telex thả dấu tự do + từ điển Anh/IT 5.816
  từ, gợi ý/học từ, clipboard ghim/hết hạn, panel sticker đóng gói +
  tự tạo + KLIPY (key user tự dán), Cài đặt đầy đủ, Enter theo action,
  Delete giữ/vuốt, nhấn giữ ký tự phụ, vuốt space dời con trỏ.

## Bảng đánh giá (đo thật 16/12/2026)

| Nền | Giấy phép | Cập nhật gần nhất | Ngôn ngữ / render | Telex Việt | Clipboard | Theme kiểu Gboard | Cây nguồn đo thật | Sau cắt thừa* | Build yêu cầu |
|---|---|---|---|---|---|---|---|---|---|
| HeliBoard (HeliBorg/HeliBoard) | GPL-3.0 (gốc AOSP Apache-2.0, icon CC BY-SA 4.0) | commit 2026-11-15, release 4.2 (2026-10-12) | Kotlin/Java, AOSP `KeyboardView` 1 custom view vẽ Canvas + PointerTracker | **Không** — issue #1617 "Add support for Vietnamese Telex and VNI" còn mở; chỉ có fork ngoài (tecix/HeliBoard-Telex) | Có lịch sử clipboard | Có, tùy biến màu/layout, dynamic color | 2.226 file, 49,7MB; text 2.123 file / 13,5MB; binary 103 file / 36,1MB (84 PNG, 18 .dict) | 1.124 file / 5,45MB text | Gradle 9.7.1, Kotlin 2.4.0, compileSdk/targetSdk **37**, NDK 28 + jni C++ (`externalNativeBuild`) |
| FlorisBoard (florisboard/florisboard) | Apache-2.0 | commit 2026-12-13, release v0.5.2 (2025-11-28), beta | Kotlin + Jetpack Compose (recomposition theo phím) | Có composer Telex dạng bảng luật (brute-force), không phải thả dấu tự do + chống ăn chữ Anh như engine của mình; gợi ý từ/spell-check chưa có (mục tiêu v0.6) | Có manager/history | Rất mạnh (theme engine riêng) | 926 file, 35,3MB; text 878 file / 11,3MB; binary 48 file / 24,0MB (45 PNG, 1 font .ttf) | 694 file / 7,78MB text | AGP **9.2.1**, Gradle 9.7.1, compileSdk/targetSdk **37**, Rust `libnative` + NDK |
| OpenBoard (openboard-team/openboard) | GPL-3.0 | commit cuối **2022-12-17**, release 1.4.5 — đã ngừng bảo trì 4 năm, HeliBoard là fork kế thừa | Java, AOSP KeyboardView Canvas | Không | Có từ 1.4.4 | Cơ bản | 3.128 file, 108,9MB; text 2.001 file / 23,5MB; binary 1.127 file / 85,3MB (844 PNG, 223 WebP, 36 .gz, 22 .dict) | 1.279 file / 6,00MB text | AGP 7.0.4, Gradle 7.0.2, Kotlin 1.5.31, compileSdk 31, NDK 21.3 + jni |
| AnySoftKeyboard | Apache-2.0 | commit 2026-12-15, release 1.14-r1 (2026-12-10) | Java 73,5% + Kotlin, custom view Canvas, language/theme pack dạng add-on APK riêng | Không thấy Telex/vietnamese trong cây nguồn (grep 0 kết quả); tiếng Việt qua language pack ngoài nếu có | Không có panel lịch sử kiểu Gboard trong tính năng chính | Theme pack mạnh nhưng kiến trúc add-on | **6.578 file** (riêng `addons/` 3.025 file language pack) | Vẫn hàng nghìn file sau khi bỏ addons; kiến trúc pack không khớp 1 APK duy nhất | Gradle 9.7.1, AGP/Kotlin/Compose plugin đời mới qua version catalog |
| Simple Keyboard (rkkr/simple-keyboard) | Apache-2.0 | commit 2026-12-13, versionName 6.10 | Java, AOSP KeyboardView Canvas + PointerTracker (883 dòng) + KeyPreviewChoreographer | Không (chủ trương không emoji/GIF/spell-check/suggestion) | Chỉ nút dán (long-press ",") — không lịch sử/ghim | Màu tùy biến cơ bản, không suggestion strip | 729 file, 3,82MB; text 716 file / 2,58MB; binary 13 PNG | `app/src/main` bỏ bản dịch thừa: 603 file / 2,26MB (86 thư mục values-*) | AGP **9.5.3**, Gradle 9.6.0, compileSdk/targetSdk **37** |

\* "Sau cắt thừa" = bỏ fastlane/art/tools/benchmark/test/androidTest/
docs/bản dịch values-* (giữ en/vi), chỉ tính file text UTF-8. Chưa gồm
sticker `.webp.b64` của mình (~0,7MB) và chưa tính binary runtime bị
loại (dictionary .dict, icon PNG, font) — loại chúng thì tính năng
gợi ý/icon của nền gốc cũng mất theo hoặc phải base64 hóa.

Nguồn web đã tra: github.com/HeliBorg/HeliBoard (+ issue #1617, #452),
github.com/florisboard/florisboard, github.com/openboard-team/openboard,
github.com/AnySoftKeyboard/AnySoftKeyboard, rkkr/simple-keyboard qua
trang giới thiệu + clone trực tiếp; số file/dung lượng/toolchain lấy
từ chính cây nguồn clone shallow ngày 16/12/2026.

## Vì sao không nền nào fork được trong vòng này

1. **Toolchain CI là tường cứng.** Mọi nền đang bảo trì đều đã lên
   Gradle 9.6–9.7.1 + AGP 9.x + compileSdk 37 (HeliBoard, FlorisBoard,
   AnySoftKeyboard, Simple Keyboard). CI của mình cố định Gradle 8.7 +
   JDK 17 + SDK 34 và workflow không được sửa; `gradle-wrapper.jar`
   không push được (binary) nên CI không tự nâng Gradle. Hạ cấp một
   nền từ AGP 9/SDK 37/Kotlin 2.4 xuống AGP 8.5/SDK 34/Kotlin 2.0 là
   sửa hàng loạt API/build script trên 5–8MB code lạ, không compile
   thử được tại chỗ — đúng kiểu "gửi bừa" user đã cấm.
2. **Native code.** HeliBoard/OpenBoard có jni C++ (NDK 28/21.3),
   FlorisBoard có Rust libnative + NDK. CI không cài NDK; .so build
   sẵn là binary không push được.
3. **Tích hợp không nhỏ.** Nền nào cũng thiếu ít nhất Telex thả dấu tự
   do + từ điển Anh (HeliBoard/OpenBoard/AnySoft/Simple: không Telex;
   FlorisBoard: Telex bảng luật, không gợi ý) và không nền nào có
   panel sticker/KLIPY/Cài đặt của mình. Gắn vào nghĩa là thay tầng
   input logic của nền bằng engine của mình — phần còn dùng được chỉ
   là tầng render, mà tầng render đó copy kiến trúc được (mục dưới).
4. **Giấy phép không phải nút chặn chính** (GPL-3.0 cho phép fork +
   phân phối APK nếu toàn bộ app GPL và công khai source — repo mình
   public; Apache-2.0 thoải mái hơn), nhưng GPL của HeliBoard/
   OpenBoard sẽ ép toàn bộ Meowlish Keyboard thành GPL-3.0. Không cần
   trả giá đó cho tầng render copy được.
5. OpenBoard chết từ 2022, AnySoftKeyboard 6.578 file kiến trúc
   add-on — loại thẳng.

## Quyết định v2.6: copy kiến trúc + giao diện, không fork cây nguồn

Copy đúng thứ làm bàn phím thật mượt và đẹp, theo AOSP LatinIME /
Simple Keyboard / HeliBoard (cùng họ) và hình thức Gboard:

- **Một custom view vẽ Canvas duy nhất** (`KeyboardCanvasView`, thay
  cây ~80 `Button` + suggestion strip 3 `Button` + preview `TextView`
  overlay): phím là rect tính sẵn khi đổi cỡ/settings, `onDraw` vẽ
  nền/phím/nhãn/gợi ý/preview; chạm phím chỉ `invalidate(rect phím +
  rect preview)`. Không còn visibility toggle gây `requestLayout`
  toàn bàn phím mỗi lần chạm/thả, không `stateListAnimator`/elevation
  shadow của Button, không measure/layout thanh gợi ý theo phím.
- **PointerTracker kiểu AOSP**: mỗi pointerId giữ 1 phím, commit ngay
  `ACTION_DOWN`/`POINTER_DOWN` (rollover), long-press timer riêng cho
  ký tự phụ, vuốt Delete/space/alternate nhận MOVE qua callback —
  logic IME (Telex/clipboard/sticker/settings) giữ nguyên, chỉ thay
  tầng view.
- **Hình thức Gboard**: nền xám-xanh nhạt (sáng) / xám đậm (tối),
  phím chữ trắng/xám, phím chức năng tông xám không hộp hồng, bo góc
  ~7dp, khe phím ~3dp ngang / ~5dp dọc, bóng phím 1px mờ, nhãn phụ
  (số trên hàng qwerty) góc trên phải, spacebar nhãn "Tiếng Việt",
  Enter accent, thanh gợi ý chữ thường ngăn bằng vạch dọc (không hộp
  nút), trạng thái rảnh hiện toolbar icon sticker/clipboard/cài đặt
  như Gboard, preview phím là bong bóng vẽ trong cùng canvas.
  4 theme giữ khóa lưu trữ cũ (cream/teal/pink/dark) nhưng định nghĩa
  lại theo hệ Gboard; panel sticker/clipboard/popup ký tự phụ/Cài đặt
  preview dùng chung palette + cùng view canvas cho preview.
- Không sao chép source của nền nào (không vướng GPL/Apache notice);
  kiến trúc + số đo tham chiếu AOSP/Simple Keyboard (key height,
  gap fraction, preview) và hành vi quan sát được của Gboard/Laban.
