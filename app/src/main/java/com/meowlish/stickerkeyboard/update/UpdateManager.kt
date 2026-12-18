package com.meowlish.stickerkeyboard.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicLong

/**
 * Cập nhật OTA từ GitHub (v3.3).
 *
 * Đường phát hành: file update.json ở gốc repo public
 * matthew28302/sticker-keyboard (raw.githubusercontent, HTTPS,
 * không token) trỏ tới APK asset của GitHub Releases. App chỉ
 * kiểm tra và báo; tải + mở trình cài chỉ khi user bấm Cập nhật.
 *
 * Kiểm chứng trước khi cài:
 * - versionCode bản mới phải lớn hơn bản đang chạy (Android cài
 *   đè theo versionCode, versionName chỉ để hiển thị).
 * - apkUrl phải thuộc repo chính thức (GitHub Releases hoặc raw
 *   của đúng repo), HTTPS.
 * - File tải phải khớp sizeBytes + SHA-256 trong update.json.
 * - APK tải về phải đúng package, đúng versionCode đã công bố và
 *   cùng chữ ký với bản đang cài. Khác chữ ký thì Android chặn
 *   cài đè; app báo rõ thay vì mở trình cài rồi lỗi khó hiểu.
 *
 * Chống cache update.json (v3.6): raw GitHub có
 * `Cache-Control: max-age=300`; mỗi lần kiểm tra dùng URL có
 * tham số duy nhất ([freshUpdateJsonUrl]) + header no-cache +
 * tắt cache HttpURLConnection, tránh đọc bản update.json cũ
 * (vd bản SHA rỗng) còn nằm trong cache CDN/trung gian.
 */
object UpdateManager {

    const val UPDATE_JSON_URL =
        "https://raw.githubusercontent.com/matthew28302/" +
            "sticker-keyboard/main/update.json"
    const val RELEASES_URL =
        "https://github.com/matthew28302/sticker-keyboard/releases"

    private const val MAX_UPDATE_JSON_BYTES = 64L * 1024
    private const val MAX_APK_BYTES = 200L * 1024 * 1024

    /**
     * Bộ đếm chống cache cho update.json (v3.6). Raw GitHub trả
     * `Cache-Control: max-age=300`, nên CDN/trung gian có thể
     * giữ bản update.json cũ tối đa vài phút sau mỗi lần push:
     * v3.5 từng bị giữ bản SHA rỗng push cùng code trước khi
     * Release sẵn sàng, khiến app v3.4 báo "bản mới chưa có
     * SHA-256" dù update.json trên main đã điền SHA. Mỗi lần
     * kiểm tra (tự động lẫn bấm tay, đều qua [checkForUpdate])
     * dùng URL có tham số duy nhất + header no-cache + tắt
     * cache HttpURLConnection để không đọc phải bản cũ.
     */
    private val updateCheckCounter = AtomicLong(0L)

    /**
     * URL update.json có tham số chống cache duy nhất cho mỗi
     * lần kiểm tra: mili-giây hiện tại + bộ đếm tăng dần (duy
     * nhất kể cả hai lần kiểm tra trong cùng mili-giây hoặc
     * đồng hồ máy bị lùi) + nanoTime. Tham số truy vấn không
     * đổi nội dung file raw GitHub trả về.
     */
    fun freshUpdateJsonUrl(): String =
        "$UPDATE_JSON_URL?t=${System.currentTimeMillis()}" +
            "-${updateCheckCounter.incrementAndGet()}" +
            "-${System.nanoTime()}"
    private val SHA256_REGEX = Regex("[0-9a-fA-F]{64}")
    private val VERSION_NAME_REGEX =
        Regex("[0-9]+(\\.[0-9]+){0,3}([-.+][0-9A-Za-z.-]+)?")

    data class UpdateInfo(
        val versionCode: Long,
        val versionName: String,
        val notes: String,
        val apkUrl: String,
        val sha256: String,
        val sizeBytes: Long,
        val releaseUrl: String,
    )

    sealed class CheckResult {
        data class UpToDate(val latest: UpdateInfo) : CheckResult()
        data class Available(val update: UpdateInfo) : CheckResult()
        data class Error(val message: String) : CheckResult()
    }

    sealed class DownloadResult {
        data class Ok(val file: File) : DownloadResult()
        data class Error(val message: String) : DownloadResult()
    }

    /**
     * Trạng thái tải dùng chung toàn process (vòng 6): rotate
     * tạo Activity mới vẫn thấy đang tải, không bấm tải lần
     * hai ghi trùng file .part. [error] là lỗi của lần tải
     * gần nhất đã kết thúc, null khi đang tải/tải xong.
     */
    data class DownloadState(
        val active: Boolean = false,
        val versionCode: Long = 0L,
        val percent: Int = 0,
        val error: String? = null,
    )

    private val downloadLock = Any()

    @Volatile
    private var downloadState = DownloadState()

    fun currentDownloadState(): DownloadState = downloadState

    fun isDownloading(): Boolean = downloadState.active

    enum class InstallReadiness {
        READY,
        SIGNATURE_MISMATCH,
        PACKAGE_MISMATCH,
        VERSION_MISMATCH,
        INVALID_APK,
    }

    fun currentVersionCode(context: Context): Long {
        val info = packageInfo(context, context.packageName, 0)
            ?: return 0L
        return versionCodeOf(info)
    }

    fun currentVersionName(context: Context): String {
        val info = packageInfo(context, context.packageName, 0)
        return info?.versionName ?: "?"
    }

    /**
     * Kiểm tra bản mới. Chạy ở luồng nền. Không tự tải APK.
     * Đây là đường duy nhất đọc update.json (tự kiểm tra khi
     * mở app và nút Kiểm tra cập nhật đều gọi hàm này), và
     * luôn chống cache: URL duy nhất mỗi lần + no-cache.
     */
    fun checkForUpdate(currentVersionCode: Long): CheckResult {
        val bytes = try {
            httpGetBytes(
                freshUpdateJsonUrl(),
                MAX_UPDATE_JSON_BYTES,
                noCache = true,
            )
        } catch (e: HttpStatusException) {
            return CheckResult.Error(
                if (e.code == 404) {
                    "Máy chủ cập nhật chưa có dữ liệu bản mới " +
                        "(update.json). Thử lại sau nhé."
                } else {
                    "GitHub trả lỗi ${e.code} khi kiểm tra cập " +
                        "nhật. Thử lại sau nhé."
                },
            )
        } catch (e: Exception) {
            return CheckResult.Error(
                "Không kiểm tra được cập nhật. Kiểm tra mạng rồi " +
                    "thử lại nhé.",
            )
        } ?: return CheckResult.Error(
            "Dữ liệu cập nhật trên GitHub quá lớn hoặc không " +
                "đọc được. Thử lại sau nhé.",
        )
        val info = try {
            parseUpdateJson(String(bytes, Charsets.UTF_8))
        } catch (e: Exception) {
            return CheckResult.Error(
                "Dữ liệu cập nhật trên GitHub không hợp lệ: " +
                    (e.message ?: "sai định dạng"),
            )
        }
        if (info.versionCode <= currentVersionCode) {
            return CheckResult.UpToDate(info)
        }
        val downloadError = validateDownloadInfo(info)
        if (downloadError != null) {
            return CheckResult.Error(downloadError)
        }
        return CheckResult.Available(info)
    }

    /**
     * Parse update.json. Chỉ kiểm trường version ở đây; trường tải
     * (apkUrl/sha256/sizeBytes) kiểm riêng bằng
     * [validateDownloadInfo] khi thật sự có bản mới, để update.json
     * mẫu của chính bản hiện tại (chưa điền SHA) vẫn đọc được và
     * báo "đã mới nhất" thay vì lỗi.
     */
    fun parseUpdateJson(json: String): UpdateInfo {
        val root = JSONObject(json)
        val versionCode = root.optLong("versionCode", -1L)
        require(versionCode > 0) { "thiếu versionCode hợp lệ" }
        val versionName = root.optString("versionName").trim()
        require(VERSION_NAME_REGEX.matches(versionName)) {
            "thiếu versionName hợp lệ"
        }
        return UpdateInfo(
            versionCode = versionCode,
            versionName = versionName,
            notes = root.optString("notes").trim().take(1000),
            apkUrl = root.optString("apkUrl").trim(),
            sha256 = root.optString("sha256").trim().lowercase(),
            sizeBytes = root.optLong("sizeBytes", 0L),
            releaseUrl = root.optString("releaseUrl").trim()
                .takeIf {
                    it.startsWith(
                        "https://github.com/matthew28302/" +
                            "sticker-keyboard/releases",
                    )
                } ?: RELEASES_URL,
        )
    }

    /** Null nếu đủ điều kiện tải; ngược lại lý do đọc được. */
    fun validateDownloadInfo(info: UpdateInfo): String? {
        // versionName đi vào tên file tải: chỉ nhận dạng phiên
        // bản sạch, chặn path traversal từ bản ghi khôi phục.
        if (!VERSION_NAME_REGEX.matches(info.versionName)) {
            return "Bản mới chưa có versionName hợp lệ trong " +
                "dữ liệu cập nhật."
        }
        if (!isAllowedApkUrl(info.apkUrl)) {
            return "Bản mới chưa có link tải APK chính thức trên " +
                "GitHub của Meowlish Keyboard."
        }
        if (!SHA256_REGEX.matches(info.sha256)) {
            return "Bản mới chưa có mã kiểm chứng SHA-256, app " +
                "không tải để tránh cài file hỏng/không rõ nguồn."
        }
        if (info.sizeBytes !in 1..MAX_APK_BYTES) {
            return "Bản mới chưa có kích thước APK hợp lệ trong " +
                "dữ liệu cập nhật."
        }
        return null
    }

    fun isAllowedApkUrl(url: String): Boolean {
        val uri = try {
            URI(url)
        } catch (e: Exception) {
            return false
        }
        if (!uri.scheme.equals("https", ignoreCase = true)) {
            return false
        }
        if (uri.userInfo != null || uri.port != -1) return false
        val rawPath = uri.rawPath ?: return false
        // Chặn traversal thường + mã hóa (%2e%2e) + backslash:
        // prefix check một mình cho qua download/../../other.apk.
        val lowerRaw = rawPath.lowercase()
        if ("\\" in rawPath || "%2e" in lowerRaw ||
            "%5c" in lowerRaw
        ) {
            return false
        }
        val normalized = uri.normalize()
        val path = normalized.path ?: return false
        if (path != uri.path) return false
        if (path.split('/').any { it == ".." || it == "." }) {
            return false
        }
        return when (uri.host?.lowercase()) {
            "github.com" -> path.startsWith(
                "/matthew28302/sticker-keyboard/releases/download/",
            ) && path.endsWith(".apk")
            "raw.githubusercontent.com" -> path.startsWith(
                "/matthew28302/sticker-keyboard/",
            ) && path.endsWith(".apk")
            else -> false
        }
    }

    /**
     * So versionName kiểu 3.10 > 3.9 (chỉ để hiển thị/phát hiện
     * dữ liệu lệch; quyết định cập nhật theo versionCode).
     */
    fun compareVersionNames(a: String, b: String): Int {
        fun parts(v: String): List<Int> =
            v.substringBefore('-').substringBefore('+')
                .split('.')
                .map { it.toIntOrNull() ?: 0 }
        val pa = parts(a)
        val pb = parts(b)
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val x = pa.getOrElse(i) { 0 }
            val y = pb.getOrElse(i) { 0 }
            if (x != y) return x.compareTo(y)
        }
        return 0
    }

    /**
     * Tải APK về cacheDir/updates, kiểm kích thước + SHA-256.
     * File đã tải trước đó mà khớp kiểm chứng thì dùng lại (user
     * vừa bật quyền cài đặt quay lại không phải tải lại). Chạy ở
     * luồng nền; onProgress(0..100).
     */
    fun downloadApk(
        context: Context,
        info: UpdateInfo,
        onProgress: (Int) -> Unit = {},
    ): DownloadResult {
        // Khóa toàn cục (vòng 6): rotate lúc đang tải rồi bấm
        // Cập nhật ở Activity mới không tạo luồng thứ hai ghi
        // cùng file .part. Luồng sau chờ luồng trước xong,
        // file đã tải khớp SHA được dùng lại ngay.
        return synchronized(downloadLock) {
            downloadState = DownloadState(
                active = true,
                versionCode = info.versionCode,
                percent = 0,
            )
            try {
                val result = downloadApkLocked(context, info) {
                    percent ->
                    downloadState = downloadState.copy(
                        percent = percent,
                    )
                    onProgress(percent)
                }
                downloadState = DownloadState(
                    active = false,
                    versionCode = info.versionCode,
                    percent = if (result is DownloadResult.Ok) {
                        100
                    } else {
                        downloadState.percent
                    },
                    error = (result as? DownloadResult.Error)
                        ?.message,
                )
                result
            } catch (e: Exception) {
                downloadState = DownloadState(
                    active = false,
                    versionCode = info.versionCode,
                    error = "Tải bản cập nhật thất bại. " +
                        "Kiểm tra mạng rồi thử lại nhé.",
                )
                throw e
            }
        }
    }

    private fun downloadApkLocked(
        context: Context,
        info: UpdateInfo,
        onProgress: (Int) -> Unit = {},
    ): DownloadResult {
        validateDownloadInfo(info)?.let {
            return DownloadResult.Error(it)
        }
        // Mọi I/O gồm kiểm SHA file đã tải cũ đều trong try:
        // IOException không được giết thread làm UI kẹt busy.
        var part: File? = null
        return try {
            val dir = File(context.cacheDir, "updates").apply {
                mkdirs()
            }
            val target = File(
                dir,
                "meowlish-keyboard-v${info.versionName}-" +
                    "${info.versionCode}.apk",
            )
            if (target.isFile &&
                target.length() == info.sizeBytes &&
                sha256Hex(target) == info.sha256
            ) {
                onProgress(100)
                return DownloadResult.Ok(target)
            }
            part = File(dir, target.name + ".part")
            part?.delete()
            val connection = openConnection(info.apkUrl)
            try {
                if (connection.responseCode !in 200..299) {
                    return DownloadResult.Error(
                        "Không tải được bản cập nhật (máy chủ trả " +
                            "${connection.responseCode}). Thử lại sau nhé.",
                    )
                }
                val declared = connection.contentLengthLong
                if (declared > 0 && declared != info.sizeBytes) {
                    return DownloadResult.Error(
                        "Kích thước file trên máy chủ không khớp dữ " +
                            "liệu cập nhật, đã hủy tải để tránh cài " +
                            "file hỏng.",
                    )
                }
                var total = 0L
                var lastPercent = -1
                connection.inputStream.use { input ->
                    FileOutputStream(part!!).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            total += n
                            if (total > info.sizeBytes ||
                                total > MAX_APK_BYTES
                            ) {
                                throw IllegalStateException(
                                    "File tải về lớn hơn kích thước " +
                                        "đã công bố, đã hủy tải.",
                                )
                            }
                            output.write(buffer, 0, n)
                            val percent =
                                (total * 100 / info.sizeBytes).toInt()
                            if (percent != lastPercent) {
                                lastPercent = percent
                                onProgress(percent.coerceIn(0, 100))
                            }
                        }
                    }
                }
                if (total != info.sizeBytes) {
                    part?.delete()
                    return DownloadResult.Error(
                        "Tải chưa đủ file cập nhật ($total/" +
                            "${info.sizeBytes} byte). Kiểm tra mạng " +
                            "rồi thử lại nhé.",
                    )
                }
            } finally {
                connection.disconnect()
            }
            if (sha256Hex(part!!) != info.sha256) {
                part?.delete()
                return DownloadResult.Error(
                    "File cập nhật không khớp mã kiểm chứng " +
                        "SHA-256, đã xóa file tải để tránh cài bản " +
                        "hỏng/không rõ nguồn.",
                )
            }
            target.delete()
            if (!part!!.renameTo(target)) {
                part!!.copyTo(target, overwrite = true)
                part?.delete()
            }
            onProgress(100)
            DownloadResult.Ok(target)
        } catch (e: Exception) {
            part?.delete()
            DownloadResult.Error(
                when {
                    e is IllegalStateException &&
                        !e.message.isNullOrBlank() -> e.message!!
                    e.message?.contains(
                        "No space",
                        ignoreCase = true,
                    ) == true ->
                        "Máy không đủ dung lượng trống để tải " +
                            "bản cập nhật. Giải phóng dung lượng " +
                            "rồi thử lại nhé."
                    else ->
                        "Tải bản cập nhật thất bại. Kiểm tra " +
                            "mạng rồi thử lại nhé."
                },
            )
        }
    }

    /**
     * Kiểm APK đã tải có cài đè được lên bản đang chạy không:
     * đúng package, đúng versionCode công bố, cùng chữ ký.
     */
    fun verifyApk(
        context: Context,
        file: File,
        info: UpdateInfo,
    ): InstallReadiness {
        val flags = signingFlags()
        val archive = try {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageArchiveInfo(
                file.absolutePath,
                flags,
            )
        } catch (e: Exception) {
            null
        } ?: return InstallReadiness.INVALID_APK
        if (archive.packageName != context.packageName) {
            return InstallReadiness.PACKAGE_MISMATCH
        }
        if (versionCodeOf(archive) != info.versionCode) {
            return InstallReadiness.VERSION_MISMATCH
        }
        val installed = packageInfo(context, context.packageName, flags)
            ?: return InstallReadiness.INVALID_APK
        val installedSigners = signerHashes(installed)
        val archiveSigners = signerHashes(archive)
        if (installedSigners.isEmpty() || archiveSigners.isEmpty()) {
            return InstallReadiness.INVALID_APK
        }
        return if (installedSigners == archiveSigners) {
            InstallReadiness.READY
        } else {
            InstallReadiness.SIGNATURE_MISMATCH
        }
    }

    fun canRequestInstall(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            context.packageManager.canRequestPackageInstalls()

    /** Mở đúng màn hình bật "cài ứng dụng không rõ nguồn" cho app. */
    fun unknownSourcesIntent(context: Context): Intent =
        Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"),
        )

    /** Intent mở trình cài Android cho APK đã kiểm chứng. */
    fun installIntent(context: Context, file: File): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file,
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(
                uri,
                "application/vnd.android.package-archive",
            )
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private fun signingFlags(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }

    private fun packageInfo(
        context: Context,
        packageName: String,
        flags: Int,
    ): PackageInfo? = try {
        @Suppress("DEPRECATION")
        context.packageManager.getPackageInfo(packageName, flags)
    } catch (e: Exception) {
        null
    }

    private fun versionCodeOf(info: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }

    private fun signerHashes(info: PackageInfo): Set<String> {
        val signatures = if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
        ) {
            info.signingInfo?.apkContentsSigners?.toList()
                ?: emptyList()
        } else {
            @Suppress("DEPRECATION")
            info.signatures?.toList() ?: emptyList()
        }
        return signatures.map { signature ->
            MessageDigest.getInstance("SHA-256")
                .digest(signature.toByteArray())
                .joinToString("") { "%02x".format(it) }
        }.toSet()
    }

    /**
     * Mở kết nối HTTP. [noCache] chỉ bật khi đọc update.json:
     * tắt cache của HttpURLConnection và gửi header
     * Cache-Control/Pragma/Expires no-cache để CDN raw GitHub
     * (max-age=300) cùng mọi cache trung gian không trả bản
     * update.json cũ. Tải APK không bật: asset Release bất
     * biến theo tag và đã kiểm SHA-256/size sau khi tải, giữ
     * cache CDN cho nhanh.
     */
    private fun openConnection(
        url: String,
        noCache: Boolean = false,
    ): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty(
                "User-Agent",
                "MeowlishKeyboard-OTA",
            )
            if (noCache) {
                useCaches = false
                setRequestProperty(
                    "Cache-Control",
                    "no-cache, no-store, max-age=0",
                )
                setRequestProperty("Pragma", "no-cache")
                setRequestProperty("Expires", "0")
            }
        }

    private class HttpStatusException(val code: Int) :
        Exception("HTTP $code")

    private fun httpGetBytes(
        url: String,
        maxBytes: Long,
        noCache: Boolean = false,
    ): ByteArray? {
        val connection = openConnection(url, noCache = noCache)
        return try {
            if (connection.responseCode !in 200..299) {
                throw HttpStatusException(connection.responseCode)
            }
            val declared = connection.contentLengthLong
            if (declared > maxBytes) return null
            connection.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                var total = 0L
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    total += n
                    if (total > maxBytes) return null
                    out.write(buffer, 0, n)
                }
                out.toByteArray()
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest()
            .joinToString("") { "%02x".format(it) }
    }
}
