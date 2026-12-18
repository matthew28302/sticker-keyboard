import com.meowlish.stickerkeyboard.clipboard.ClipboardHistory
import com.meowlish.stickerkeyboard.clipboard.ClipboardImageHistory
import com.meowlish.stickerkeyboard.stickers.AnimatedImage
import com.meowlish.stickerkeyboard.update.UpdateManager

/**
 * Harness v3.3: logic thuần clipboard (refreshExisting) + OTA
 * (so versionName, URL allowlist, validate dữ liệu tải).
 * Biên dịch cùng ClipboardHistory/ClipboardImageHistory/
 * UpdateManager bằng kotlinc embeddable + android.jar + stub
 * FileProvider; failures=0 mới đạt. Parse JSON thật chạy trên
 * Android (org.json của hệ thống), mirror ở
 * tests/clipboard_ota_v33_test.py.
 */
object V33Harness {
    private var failures = 0
    private var checks = 0

    private fun check(name: String, cond: Boolean) {
        checks++
        if (!cond) {
            failures++
            println("FAIL $name")
        }
    }

    @JvmStatic
    fun main(args: Array<String>) {
        val t0 = 1_000_000L
        // Clipboard chữ: passive không refresh, listener refresh.
        val history = ClipboardHistory()
        check("text add", history.add("xin chào", t0))
        check(
            "text passive existing no refresh",
            !history.add(
                "xin chào",
                t0 + 500_000,
                refreshExisting = false,
            ) &&
                history.entries(t0 + 500_000)[0].copiedAtMs == t0,
        )
        check(
            "text listener existing refresh",
            history.add("xin chào", t0 + 600_000) &&
                history.entries(t0 + 600_000)[0].copiedAtMs ==
                t0 + 600_000,
        )
        check(
            "text sensitive never saved",
            !history.add("otp", t0, sensitive = true),
        )

        // Clipboard ảnh: passive không refresh, listener refresh.
        val images = ClipboardImageHistory()
        fun entry(hash: String, at: Long) =
            ClipboardImageHistory.Entry(
                fileName = "clip_$hash.png",
                mimeType = "image/png",
                sizeBytes = 1234,
                width = 100,
                height = 100,
                hash = hash,
                pinned = false,
                copiedAtMs = at,
            )
        check("image add", images.add(entry("h1", t0), t0) != null)
        check(
            "image passive existing no refresh",
            images.add(
                entry("h1", t0 + 500_000),
                t0 + 500_000,
                refreshExisting = false,
            ) != null &&
                images.entries(t0 + 500_000)[0].copiedAtMs == t0,
        )
        check(
            "image listener existing refresh",
            images.add(entry("h1", t0 + 600_000), t0 + 600_000) !=
                null &&
                images.entries(t0 + 600_000)[0].copiedAtMs ==
                t0 + 600_000,
        )

        // OTA so versionName.
        check(
            "3.10 > 3.9",
            UpdateManager.compareVersionNames("3.10", "3.9") > 0,
        )
        check(
            "3.3 == 3.3.0",
            UpdateManager.compareVersionNames("3.3", "3.3.0") == 0,
        )
        check(
            "3.2 < 3.3",
            UpdateManager.compareVersionNames("3.2", "3.3") < 0,
        )

        // OTA URL allowlist.
        val good = "https://github.com/matthew28302/" +
            "sticker-keyboard/releases/download/v3.4/" +
            "meowlish-keyboard-v3.4.apk"
        check("url release ok", UpdateManager.isAllowedApkUrl(good))
        check(
            "url raw ok",
            UpdateManager.isAllowedApkUrl(
                "https://raw.githubusercontent.com/matthew28302/" +
                    "sticker-keyboard/main/releases/app.apk",
            ),
        )
        check(
            "url http rejected",
            !UpdateManager.isAllowedApkUrl(
                good.replace("https://", "http://"),
            ),
        )
        check(
            "url other repo rejected",
            !UpdateManager.isAllowedApkUrl(
                "https://github.com/other/repo/releases/" +
                    "download/v1/app.apk",
            ),
        )
        check(
            "url host uppercase ok",
            UpdateManager.isAllowedApkUrl(
                good.replace("github.com", "GitHub.com"),
            ),
        )
        check(
            "url traversal rejected",
            !UpdateManager.isAllowedApkUrl(
                "https://github.com/matthew28302/" +
                    "sticker-keyboard/releases/download/" +
                    "../../other.apk",
            ),
        )
        check(
            "url encoded traversal rejected",
            !UpdateManager.isAllowedApkUrl(
                "https://github.com/matthew28302/" +
                    "sticker-keyboard/releases/download/" +
                    "%2e%2e/%2e%2e/other.apk",
            ),
        )
        check(
            "url non-apk rejected",
            !UpdateManager.isAllowedApkUrl(
                good.replace(".apk", ".zip"),
            ),
        )

        // OTA validate dữ liệu tải.
        fun info(
            url: String = good,
            sha: String = "a".repeat(64),
            size: Long = 123456,
        ) = UpdateManager.UpdateInfo(
            versionCode = 20,
            versionName = "3.4",
            notes = "mới",
            apkUrl = url,
            sha256 = sha,
            sizeBytes = size,
            releaseUrl = UpdateManager.RELEASES_URL,
        )
        check(
            "validate ok",
            UpdateManager.validateDownloadInfo(info()) == null,
        )
        check(
            "validate missing sha",
            UpdateManager.validateDownloadInfo(info(sha = "")) != null,
        )
        check(
            "validate size 0",
            UpdateManager.validateDownloadInfo(info(size = 0)) != null,
        )
        check(
            "validate bad url",
            UpdateManager.validateDownloadInfo(
                info(url = "https://evil.example/app.apk"),
            ) != null,
        )


        // T5 vòng 5: magic cấu trúc đầy đủ, header-only/cụt
        // loại, brand video không thành ảnh, cụt là transient.
        fun box(type: String, payload: ByteArray): ByteArray {
            val out = ByteArray(8 + payload.size)
            val size = out.size
            out[0] = (size shr 24).toByte()
            out[1] = (size shr 16).toByte()
            out[2] = (size shr 8).toByte()
            out[3] = size.toByte()
            type.toByteArray().copyInto(out, 4)
            payload.copyInto(out, 8)
            return out
        }
        fun isoFile(major: String, vararg compat: String): ByteArray {
            val ftyp = box(
                "ftyp",
                major.toByteArray() + ByteArray(4) +
                    compat.fold(ByteArray(0)) { acc, c ->
                        acc + c.toByteArray()
                    },
            )
            fun be32(v: Int) = byteArrayOf(
                (v shr 24).toByte(), (v shr 16).toByte(),
                (v shr 8).toByte(), v.toByte(),
            )
            val ispe = box(
                "ispe", ByteArray(4) + be32(16) + be32(12),
            )
            val codec = if (major == "avif" ||
                compat.contains("avif")
            ) {
                box(
                    "av1C",
                    byteArrayOf(0x81.toByte(), 0x20, 0, 0),
                )
            } else {
                box("hvcC", byteArrayOf(1) + ByteArray(22))
            }
            val ipco = box("ipco", ispe + codec)
            // ipma v0: entry_count 1, item 1, 2 association
            // essential+index 1/2 (ispe + codec trong ipco).
            val ipma = box(
                "ipma",
                ByteArray(4) + be32(1) +
                    byteArrayOf(
                        0, 1, 2, 0x81.toByte(), 0x82.toByte(),
                    ),
            )
            val iprp = box("iprp", ipco + ipma)
            val hdlr = box(
                "hdlr", ByteArray(8) + "pict".toByteArray() +
                    ByteArray(13),
            )
            val mdatPayload = ByteArray(64) { it.toByte() }
            // iloc v0: 1 item, 1 extent trỏ vào mdat.
            val ilocSize = 8 + 4 + 2 + 2 + 2 + 2 + 2 + 4 + 4
            val metaSize = 8 + 4 + hdlr.size + ilocSize + iprp.size
            val mdatOffset = ftyp.size + metaSize + 8
            val iloc = box(
                "iloc",
                ByteArray(4) + byteArrayOf(0x44, 0) +
                    byteArrayOf(0, 1, 0, 1, 0, 0, 0, 1) +
                    be32(mdatOffset) + be32(mdatPayload.size),
            )
            val meta = box("meta", ByteArray(4) + hdlr + iloc + iprp)
            val mdat = box("mdat", mdatPayload)
            return ftyp + meta + mdat
        }
        fun pngFile(): ByteArray {
            fun chunk(type: String, data: ByteArray): ByteArray {
                val crc = java.util.zip.CRC32()
                crc.update(type.toByteArray())
                crc.update(data)
                val out = ByteArray(12 + data.size)
                out[0] = (data.size shr 24).toByte()
                out[1] = (data.size shr 16).toByte()
                out[2] = (data.size shr 8).toByte()
                out[3] = data.size.toByte()
                type.toByteArray().copyInto(out, 4)
                data.copyInto(out, 8)
                val v = crc.value
                out[8 + data.size] = (v shr 24).toByte()
                out[9 + data.size] = (v shr 16).toByte()
                out[10 + data.size] = (v shr 8).toByte()
                out[11 + data.size] = v.toByte()
                return out
            }
            val ihdr = ByteArray(13)
            ihdr[3] = 1
            ihdr[7] = 1
            ihdr[8] = 8
            ihdr[9] = 6
            val idatOut = java.io.ByteArrayOutputStream()
            java.util.zip.DeflaterOutputStream(idatOut).use {
                it.write(ByteArray(5))
            }
            return byteArrayOf(
                0x89.toByte(), 0x50, 0x4E, 0x47,
                0x0D, 0x0A, 0x1A, 0x0A,
            ) + chunk("IHDR", ihdr) +
                chunk("IDAT", idatOut.toByteArray()) +
                chunk("IEND", ByteArray(0))
        }
        fun bmpFile(w: Int, h: Int, pixels: Boolean): ByteArray {
            val stride = ((kotlin.math.abs(w) * 32 + 31) / 32) * 4
            val dataSize = if (pixels) {
                stride * kotlin.math.abs(h)
            } else {
                0
            }
            val out = ByteArray(54 + dataSize)
            out[0] = 'B'.code.toByte()
            out[1] = 'M'.code.toByte()
            fun le32(off: Int, v: Int) {
                for (i in 0..3) {
                    out[off + i] = (v shr (8 * i)).toByte()
                }
            }
            le32(2, out.size)
            le32(10, 54)
            le32(14, 40)
            le32(18, w)
            le32(22, h)
            out[26] = 1
            out[28] = 32
            return out
        }
        val gif = "GIF89a".toByteArray() +
            byteArrayOf(1, 0, 1, 0, 0, 0, 0) +
            byteArrayOf(0x2C, 0, 0, 0, 0, 1, 0, 1, 0, 0) +
            byteArrayOf(2, 2, 0x44, 1, 0, 0x3B)
        val jpegOut = java.io.ByteArrayOutputStream()
        javax.imageio.ImageIO.write(
            java.awt.image.BufferedImage(
                16, 12,
                java.awt.image.BufferedImage.TYPE_INT_RGB,
            ),
            "jpg", jpegOut,
        )
        val jpeg = jpegOut.toByteArray()
        val vp8lPayload = byteArrayOf(
            0x2F, 0, 0, 0, 0, 0x07, 0x10, 0xFD.toByte(),
            0x8F.toByte(), 0xFE.toByte(), 0x07, 0x22,
            0xA2.toByte(), 0xFF.toByte(), 0x01, 0x00,
        )
        val webpBody = "WEBP".toByteArray() +
            "VP8L".toByteArray() +
            byteArrayOf(
                (vp8lPayload.size - 1).toByte(), 0, 0, 0,
            ) + vp8lPayload.copyOf(vp8lPayload.size - 1) +
            byteArrayOf(0)
        val webp = "RIFF".toByteArray() +
            byteArrayOf(
                webpBody.size.toByte(), 0, 0, 0,
            ) + webpBody
        check(
            "T5 PNG complete",
            AnimatedImage.mimeOf(pngFile()) == "image/png",
        )
        check(
            "T5 GIF complete",
            AnimatedImage.mimeOf(gif) == "image/gif",
        )
        check(
            "T5 JPEG complete",
            AnimatedImage.mimeOf(jpeg) == "image/jpeg",
        )
        check(
            "T5 WebP complete",
            AnimatedImage.mimeOf(webp) == "image/webp",
        )
        check(
            "T5 BMP complete",
            AnimatedImage.mimeOf(bmpFile(2, -2, true)) ==
                "image/bmp",
        )
        check(
            "T5 HEIC complete",
            AnimatedImage.mimeOf(isoFile("heic", "mif1")) ==
                "image/heic",
        )
        check(
            "T5 AVIF complete",
            AnimatedImage.mimeOf(isoFile("avif", "mif1")) ==
                "image/avif",
        )
        check(
            "T5 HEIF generic compat heic",
            AnimatedImage.mimeOf(isoFile("mif1", "heic")) ==
                "image/heic",
        )
        check(
            "T5 video brand avif compat rejected",
            AnimatedImage.mimeOf(isoFile("mp42", "avif")) == null,
        )
        check(
            "T5 video brand heic compat rejected",
            AnimatedImage.mimeOf(isoFile("isom", "heic")) == null,
        )
        check(
            "T5 SVG complete",
            AnimatedImage.mimeOf(
                "<svg xmlns='x'><rect/></svg>".toByteArray(),
            ) == "image/svg+xml",
        )
        check(
            "T5 header-only PNG rejected",
            AnimatedImage.mimeOf(
                byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47) +
                    "garbage".toByteArray(),
            ) == null,
        )
        check(
            "T5 header-only GIF rejected",
            AnimatedImage.mimeOf(
                "GIF89a".toByteArray() + "garbage".toByteArray(),
            ) == null,
        )
        check(
            "T5 header-only JPEG rejected",
            AnimatedImage.mimeOf(
                byteArrayOf(
                    0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(),
                ) + "garbage".toByteArray(),
            ) == null,
        )
        check(
            "T5 header-only WebP rejected",
            AnimatedImage.mimeOf(
                "RIFFxxxxWEBPgarbage".toByteArray(),
            ) == null,
        )
        check(
            "T5 JXL 2 byte rejected",
            AnimatedImage.mimeOf(
                byteArrayOf(0xFF.toByte(), 0x0A),
            ) == null,
        )
        check(
            "T5 SVG truncated rejected",
            AnimatedImage.mimeOf("<svg".toByteArray()) == null,
        )
        check(
            "T5 BMP no pixels rejected",
            AnimatedImage.mimeOf(bmpFile(100, 100, false)) == null,
        )
        check(
            "T5 HEIC ftyp only rejected",
            AnimatedImage.mimeOf(
                box(
                    "ftyp",
                    "heic".toByteArray() + ByteArray(4) +
                        "mif1".toByteArray(),
                ),
            ) == null,
        )
        check(
            "T5 truncated PNG is transient",
            AnimatedImage.isTruncatedImage(
                pngFile().copyOf(pngFile().size - 5),
            ),
        )
        check(
            "T5 truncated BMP is transient",
            AnimatedImage.isTruncatedImage(
                bmpFile(100, 100, true).copyOf(54),
            ),
        )
        check(
            "T5 garbage is not transient",
            !AnimatedImage.isTruncatedImage(
                "hello world not image".toByteArray(),
            ),
        )
        check(
            "T5 head dims ICO",
            AnimatedImage.dimensions(
                byteArrayOf(0, 0, 1, 0, 1, 0, 0, 0),
            ) == (256 to 256),
        )
        check(
            "T5 head mime GIF 16 byte",
            AnimatedImage.mimeOfHead(gif.copyOf(16)) ==
                "image/gif",
        )

        // Vòng 6 U1/U2/U3: mẫu tối thiểu không dữ liệu ảnh bị
        // loại cố định, tiền tố magic dở dang là transient.
        fun pngChunk(type: String, data: ByteArray): ByteArray {
            val crc = java.util.zip.CRC32()
            crc.update(type.toByteArray())
            crc.update(data)
            val out = ByteArray(12 + data.size)
            out[3] = data.size.toByte()
            type.toByteArray().copyInto(out, 4)
            data.copyInto(out, 8)
            val v = crc.value
            out[8 + data.size] = (v shr 24).toByte()
            out[9 + data.size] = (v shr 16).toByte()
            out[10 + data.size] = (v shr 8).toByte()
            out[11 + data.size] = v.toByte()
            return out
        }
        fun pngWithIdat(idat: ByteArray, color: Int = 6): ByteArray {
            val ihdr = ByteArray(13)
            ihdr[3] = 1
            ihdr[7] = 1
            ihdr[8] = 8
            ihdr[9] = color.toByte()
            return byteArrayOf(
                0x89.toByte(), 0x50, 0x4E, 0x47,
                0x0D, 0x0A, 0x1A, 0x0A,
            ) + pngChunk("IHDR", ihdr) +
                pngChunk("IDAT", idat) +
                pngChunk("IEND", ByteArray(0))
        }
        check(
            "U2 PNG IDAT empty fixed",
            AnimatedImage.mimeOf(pngWithIdat(ByteArray(0))) == null &&
                !AnimatedImage.isTruncatedImage(
                    pngWithIdat(ByteArray(0)),
                ),
        )
        check(
            "U2 PNG IDAT garbage fixed",
            AnimatedImage.mimeOf(
                pngWithIdat(byteArrayOf(1, 2, 3, 4, 5)),
            ) == null,
        )
        check(
            "U2 GIF frame no data fixed",
            AnimatedImage.mimeOf(
                "GIF89a".toByteArray() +
                    byteArrayOf(1, 0, 1, 0, 0, 0, 0) +
                    byteArrayOf(
                        0x2C, 0, 0, 0, 0, 1, 0, 1, 0, 0,
                    ) + byteArrayOf(2, 0, 0x3B),
            ) == null,
        )
        check(
            "U2 JPEG SOS no entropy/DHT/DQT fixed",
            AnimatedImage.mimeOf(
                byteArrayOf(
                    0xFF.toByte(), 0xD8.toByte(),
                    0xFF.toByte(), 0xC0.toByte(), 0, 11, 8,
                    0, 1, 0, 1, 1, 1, 0x11, 0,
                    0xFF.toByte(), 0xDA.toByte(), 0, 8,
                    1, 1, 0, 0, 0x3F, 0,
                    0xFF.toByte(), 0xD9.toByte(),
                ),
            ) == null,
        )
        fun webpChunk(type: String, payload: ByteArray): ByteArray {
            val body = "WEBP".toByteArray() + type.toByteArray() +
                byteArrayOf(payload.size.toByte(), 0, 0, 0) +
                payload +
                if (payload.size % 2 == 1) {
                    byteArrayOf(0)
                } else {
                    ByteArray(0)
                }
            return "RIFF".toByteArray() +
                byteArrayOf(body.size.toByte(), 0, 0, 0) + body
        }
        check(
            "U2 WebP VP8L/VP8 minimal fixed",
            AnimatedImage.mimeOf(
                webpChunk(
                    "VP8L", byteArrayOf(0x2F, 0, 0, 0, 0),
                ),
            ) == null &&
                AnimatedImage.mimeOf(
                    webpChunk(
                        "VP8 ",
                        byteArrayOf(
                            0, 0, 0, 0x9D.toByte(), 1, 0x2A,
                            1, 0, 1, 0,
                        ),
                    ),
                ) == null,
        )
        val bmpZero = ByteArray(55)
        bmpZero[0] = 'B'.code.toByte()
        bmpZero[1] = 'M'.code.toByte()
        fun le32At(b: ByteArray, off: Int, v: Int) {
            for (i in 0..3) {
                b[off + i] = (v shr (8 * i)).toByte()
            }
        }
        le32At(bmpZero, 2, 55)
        le32At(bmpZero, 10, 54)
        le32At(bmpZero, 14, 40)
        le32At(bmpZero, 18, 100)
        le32At(bmpZero, 22, 100)
        check(
            "U2 BMP planes/bpp zero fixed",
            AnimatedImage.mimeOf(bmpZero) == null &&
                !AnimatedImage.isTruncatedImage(bmpZero),
        )
        check(
            "U2 HEIC empty iprp mdat1 fixed",
            AnimatedImage.mimeOf(
                box(
                    "ftyp",
                    "heic".toByteArray() + ByteArray(4) +
                        "mif1".toByteArray(),
                ) + box(
                    "meta",
                    ByteArray(4) + box(
                        "iprp", box("ipco", ByteArray(8)),
                    ),
                ) + box("mdat", byteArrayOf(1)),
            ) == null,
        )
        // TIFF 16x12 strip đủ bytecount nhận, thiếu/vượt loại.
        fun tiffFile(
            byteCount: Int?,
            stripBytes: Int,
        ): ByteArray {
            val entries = if (byteCount == null) 3 else 4
            val dataOffset = 8 + 2 + entries * 12 + 4
            val out = ByteArray(dataOffset + stripBytes)
            out[0] = 'I'.code.toByte()
            out[1] = 'I'.code.toByte()
            out[2] = 42
            le32At(out, 4, 8)
            out[8] = entries.toByte()
            fun entry(i: Int, tag: Int, value: Int) {
                val e = 10 + i * 12
                out[e] = tag.toByte()
                out[e + 1] = (tag shr 8).toByte()
                out[e + 2] = 4
                le32At(out, e + 4, 1)
                le32At(out, e + 8, value)
            }
            entry(0, 256, 16)
            entry(1, 257, 12)
            entry(2, 273, dataOffset)
            if (byteCount != null) entry(3, 279, byteCount)
            return out
        }
        check(
            "U1 TIFF complete strip bytecount",
            AnimatedImage.mimeOf(tiffFile(192, 192)) ==
                "image/tiff",
        )
        check(
            "U1 TIFF missing bytecount fixed",
            AnimatedImage.mimeOf(tiffFile(null, 192)) == null &&
                !AnimatedImage.isTruncatedImage(
                    tiffFile(null, 192),
                ),
        )
        check(
            "U1 TIFF strip truncated transient",
            AnimatedImage.mimeOf(tiffFile(192, 100)) == null &&
                AnimatedImage.isTruncatedImage(
                    tiffFile(192, 100),
                ),
        )
        fun icoFile(embedded: ByteArray): ByteArray {
            val out = ByteArray(22 + embedded.size)
            out[2] = 1
            out[4] = 1
            out[6] = 16
            out[7] = 16
            le32At(out, 14, embedded.size)
            le32At(out, 18, 22)
            embedded.copyInto(out, 22)
            return out
        }
        check(
            "U2 ICO png signature only fixed",
            AnimatedImage.mimeOf(
                icoFile(
                    byteArrayOf(
                        0x89.toByte(), 0x50, 0x4E, 0x47,
                        0x0D, 0x0A, 0x1A, 0x0A,
                    ),
                ),
            ) == null,
        )
        check(
            "U2 JXL codestream garbage fixed",
            AnimatedImage.mimeOf(
                byteArrayOf(0xFF.toByte(), 0x0A) +
                    ByteArray(14) { 0x55 },
            ) == null &&
                !AnimatedImage.isTruncatedImage(
                    byteArrayOf(0xFF.toByte(), 0x0A) +
                        ByteArray(14) { 0x55 },
                ),
        )
        check(
            "U3 header prefixes truncated",
            listOf(
                "GIF87".toByteArray(),
                "RIFF".toByteArray() + byteArrayOf(1, 0),
                "RIFFxxxxWE".toByteArray(),
                "B".toByteArray(),
                "BM".toByteArray() + ByteArray(10),
                byteArrayOf(0, 0, 1),
                byteArrayOf(0, 0, 1, 0, 1),
                byteArrayOf(0, 0, 0),
                byteArrayOf(
                    0, 0, 0, 0x18, 'f'.code.toByte(),
                ),
                byteArrayOf(
                    0, 0, 0, 0x18,
                ) + "ftyphei".toByteArray(),
                byteArrayOf(0, 0, 0, 0x0C, 'J'.code.toByte()),
                "<".toByteArray(),
                "<sv".toByteArray(),
                "<?xml version=\"1.0\"".toByteArray(),
                "<!-- comment".toByteArray(),
                "I".toByteArray(),
                "MM".toByteArray(),
            ).all {
                AnimatedImage.mimeOf(it) == null &&
                    AnimatedImage.isTruncatedImage(it)
            },
        )
        // Vòng 7 V1: mọi tiền tố SVG thật (CDATA/comment/PI
        // trong gốc, BOM UTF-8, UTF-16LE/BE cắt lẻ/opener)
        // là transient, không INVALID cố định.
        val svgSamples = listOf(
            "<svg xmlns=\"http://www.w3.org/2000/svg\">" +
                "<style><![CDATA[.a{fill:red}]]></style>" +
                "<rect class=\"a\" width=\"5\" height=\"5\"/>" +
                "</svg>",
            "<svg xmlns=\"http://www.w3.org/2000/svg\">" +
                "<!-- hi --><?pi data?>" +
                "<rect width=\"5\" height=\"5\"/></svg>",
            "<?foo bar?><!-- c -->" +
                "<svg xmlns=\"http://www.w3.org/2000/svg\">" +
                "<circle r=\"4\"/></svg>",
            // Vòng 8 W1: gốc + phần tử vẽ tiền tố namespace.
            "<svg:svg xmlns:svg=\"http://www.w3.org/2000/svg\">" +
                "<svg:rect width=\"5\" height=\"5\"/></svg:svg>",
            "<s:svg xmlns:s=\"urn:x\"><s:defs>" +
                "<s:rect id=\"r\" width=\"5\" height=\"5\"/>" +
                "</s:defs><s:use href=\"#r\"/></s:svg>",
            // Vòng 8 W2: DOCTYPE entity chứa ]/> trong
            // quote (đôi + đơn) + comment trong subset.
            "<!DOCTYPE svg [<!ENTITY x \"a]b>c\">]>" +
                "<svg xmlns=\"http://www.w3.org/2000/svg\">" +
                "<text>&x;</text></svg>",
            "<!DOCTYPE svg [<!-- \" ] > -->" +
                "<!ENTITY x 'a]b>c'>]>" +
                "<s:svg xmlns:s=\"urn:x\">" +
                "<s:text>&x;</s:text></s:svg>",
        )
        fun svgPrefixSweep(bytes: ByteArray): Boolean {
            if (AnimatedImage.mimeOf(bytes) !=
                "image/svg+xml"
            ) {
                return false
            }
            for (len in 1 until bytes.size) {
                val prefix = bytes.copyOf(len)
                if (AnimatedImage.mimeOf(prefix) == null &&
                    !AnimatedImage.isTruncatedImage(prefix)
                ) {
                    return false
                }
            }
            return true
        }
        check(
            "V1 SVG utf8 prefixes truncated",
            svgSamples.all {
                svgPrefixSweep(it.toByteArray(Charsets.UTF_8))
            },
        )
        check(
            "V1 SVG BOM utf8 prefixes truncated",
            svgPrefixSweep(
                byteArrayOf(
                    0xEF.toByte(), 0xBB.toByte(),
                    0xBF.toByte(),
                ) + svgSamples[1].toByteArray(Charsets.UTF_8),
            ),
        )
        check(
            "V1 SVG utf16le prefixes truncated",
            svgPrefixSweep(
                byteArrayOf(0xFF.toByte(), 0xFE.toByte()) +
                    svgSamples[1].toByteArray(
                        Charsets.UTF_16LE,
                    ),
            ),
        )
        check(
            "V1 SVG utf16be prefixes truncated",
            svgPrefixSweep(
                byteArrayOf(0xFE.toByte(), 0xFF.toByte()) +
                    svgSamples[0].toByteArray(
                        Charsets.UTF_16BE,
                    ),
            ),
        )
        check(
            "V1 SVG defs only fixed, defs+use complete",
            AnimatedImage.mimeOf(
                ("<svg xmlns=\"http://www.w3.org/2000/svg\">" +
                    "<defs><rect id=\"r\" width=\"5\" " +
                    "height=\"5\"/></defs></svg>")
                    .toByteArray(),
            ) == null &&
                AnimatedImage.mimeOf(
                    ("<svg xmlns=\"" +
                        "http://www.w3.org/2000/svg\">" +
                        "<defs><rect id=\"r\" width=\"5\" " +
                        "height=\"5\"/></defs>" +
                        "<use href=\"#r\"/></svg>")
                        .toByteArray(),
                ) == "image/svg+xml",
        )
        // Vòng 8 W1/W2: SVG namespace/DOCTYPE hợp lệ nhận
        // đúng (quét tiền tố ở svgSamples trên), mẫu hỏng
        // tương ứng vẫn INVALID cố định, không transient
        // vĩnh viễn.
        check(
            "W1/W2 ns defs-only/root-div/bad-qname fixed",
            listOf(
                "<svg:svg xmlns:svg=\"urn:x\"><svg:defs>" +
                    "<svg:rect width=\"5\" height=\"5\"/>" +
                    "</svg:defs></svg:svg>",
                "<x:div><x:rect width=\"5\" height=\"5\"/>" +
                    "</x:div>",
                "<svg><a:b:rect width=\"5\" height=\"5\"/>" +
                    "</svg>",
                "<!DOCTYPE svg [<!ENTITY x \"a]b>c\">]>" +
                    "<div><rect width=\"5\" height=\"5\"/>" +
                    "</div>",
            ).all {
                val b = it.toByteArray(Charsets.UTF_8)
                AnimatedImage.mimeOf(b) == null &&
                    !AnimatedImage.isTruncatedImage(b)
            },
        )
        check(
            "OTA download state idle",
            !UpdateManager.isDownloading() &&
                !UpdateManager.currentDownloadState().active,
        )
        println("V33Harness checks=$checks failures=$failures")
        if (failures > 0) kotlin.system.exitProcess(1)
    }
}
