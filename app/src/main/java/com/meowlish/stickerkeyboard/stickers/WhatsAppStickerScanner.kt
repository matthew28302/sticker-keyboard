package com.meowlish.stickerkeyboard.stickers

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract

/**
 * Quét sticker WhatsApp đã có trên máy (v7.5) qua SAF
 * OpenDocumentTree: lần đầu user chọn thư mục
 * Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Stickers
 * (hoặc WhatsApp/Media/WhatsApp Stickers ở máy cũ), app giữ
 * quyền đọc bền bằng takePersistableUriPermission nên các lần
 * sau chỉ bấm "Quét WhatsApp" là đọc sticker .webp mới.
 * Không xin quyền bộ nhớ nguy hiểm, không đọc ngoài thư mục
 * user đã chọn.
 *
 * Quét đệ quy tối đa 3 cấp (WhatsApp để file thẳng trong thư
 * mục, một số máy có thư mục con theo bộ), chỉ lấy .webp,
 * trần 2000 file. Nhập theo đợt 300 vào nhóm "WhatsApp" qua
 * [StickerImporter.importStreams] nên khử trùng SHA-256 với
 * sticker đã quét lần trước, quét lại chỉ thêm file mới.
 */
object WhatsAppStickerScanner {

    const val GROUP_NAME = "WhatsApp"
    private const val MAX_FILES = 2000
    private const val MAX_DEPTH = 3

    enum class Failure {
        /** Chưa chọn thư mục hoặc mất quyền đọc bền. */
        NO_PERMISSION,

        /** Thư mục đã chọn không có sticker .webp nào. */
        WRONG_FOLDER,

        /** Không đọc được thư mục (đã xóa/đổi tên...). */
        UNREADABLE,
    }

    data class Result(
        val found: Int,
        val imported: Int,
        val duplicates: Int,
        val skipped: Int,
        val failure: Failure? = null,
    )

    /** URI gợi ý mở picker đúng thư mục sticker WhatsApp. */
    fun suggestedTreeUri(): Uri? = try {
        DocumentsContract.buildTreeDocumentUri(
            "com.android.externalstorage.documents",
            "primary:Android/media/com.whatsapp/WhatsApp/" +
                "Media/WhatsApp Stickers",
        )
    } catch (e: Exception) {
        null
    }

    /** Còn quyền đọc bền với thư mục đã lưu không. */
    fun hasPersistedPermission(
        context: Context,
        treeUri: Uri,
    ): Boolean = try {
        context.contentResolver.persistedUriPermissions.any {
            it.uri == treeUri && it.isReadPermission
        }
    } catch (e: Exception) {
        false
    }

    /** Giữ quyền đọc bền sau khi user chọn thư mục. */
    fun takePersistablePermission(
        context: Context,
        treeUri: Uri,
    ): Boolean = try {
        context.contentResolver.takePersistableUriPermission(
            treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION,
        )
        true
    } catch (e: Exception) {
        false
    }

    /**
     * Quét + nhập. Chạy ở thread nền.
     * [onProgress] (đã xử lý, tổng file .webp tìm thấy).
     */
    fun scanAndImport(
        context: Context,
        treeUri: Uri,
        onProgress: (Int, Int) -> Unit = { _, _ -> },
    ): Result {
        if (!hasPersistedPermission(context, treeUri)) {
            return Result(
                0, 0, 0, 0, Failure.NO_PERMISSION,
            )
        }
        val files = try {
            collectWebpFiles(context, treeUri)
        } catch (e: SecurityException) {
            return Result(
                0, 0, 0, 0, Failure.NO_PERMISSION,
            )
        } catch (e: Exception) {
            return Result(0, 0, 0, 0, Failure.UNREADABLE)
        }
        if (files.isEmpty()) {
            return Result(0, 0, 0, 0, Failure.WRONG_FOLDER)
        }
        var imported = 0
        var duplicates = 0
        var skipped = 0
        var processed = 0
        onProgress(0, files.size)
        // Đợt 300 = trần một lần nhập của StickerImporter;
        // đợt sau khử trùng với sticker đợt trước đã lưu.
        for (chunk in files.chunked(StickerImporter.MAX_COUNT)) {
            val sources =
                ArrayList<Pair<String, java.io.InputStream>>()
            for ((name, uri) in chunk) {
                try {
                    context.contentResolver
                        .openInputStream(uri)?.let { stream ->
                            sources.add(name to stream)
                        } ?: skipped++
                } catch (e: Exception) {
                    skipped++
                }
            }
            if (sources.isNotEmpty()) {
                val result = StickerImporter.importStreams(
                    context, GROUP_NAME, sources,
                )
                imported += result.imported
                duplicates += result.duplicates
                skipped += result.skipped - result.duplicates
            }
            processed += chunk.size
            onProgress(processed, files.size)
        }
        return Result(
            found = files.size,
            imported = imported,
            duplicates = duplicates,
            skipped = skipped,
        )
    }

    /** Liệt kê file .webp trong cây thư mục đã chọn. */
    private fun collectWebpFiles(
        context: Context,
        treeUri: Uri,
    ): List<Pair<String, Uri>> {
        val out = ArrayList<Pair<String, Uri>>()
        val rootDocId =
            DocumentsContract.getTreeDocumentId(treeUri)
        fun walk(docId: String, depth: Int) {
            if (out.size >= MAX_FILES || depth > MAX_DEPTH) {
                return
            }
            val childrenUri =
                DocumentsContract.buildChildDocumentsUriUsingTree(
                    treeUri, docId,
                )
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
            )
            context.contentResolver.query(
                childrenUri, projection, null, null, null,
            )?.use { cursor ->
                val idIndex = cursor.getColumnIndexOrThrow(
                    DocumentsContract.Document
                        .COLUMN_DOCUMENT_ID,
                )
                val nameIndex = cursor.getColumnIndexOrThrow(
                    DocumentsContract.Document
                        .COLUMN_DISPLAY_NAME,
                )
                val mimeIndex = cursor.getColumnIndexOrThrow(
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                )
                while (cursor.moveToNext() &&
                    out.size < MAX_FILES
                ) {
                    val childId = cursor.getString(idIndex)
                        ?: continue
                    val name = cursor.getString(nameIndex)
                        ?: continue
                    val mime = cursor.getString(mimeIndex)
                    when {
                        mime == DocumentsContract.Document
                            .MIME_TYPE_DIR ->
                            walk(childId, depth + 1)
                        name.lowercase().endsWith(".webp") ||
                            mime == "image/webp" -> {
                            val uri = DocumentsContract
                                .buildDocumentUriUsingTree(
                                    treeUri, childId,
                                )
                            out.add(name to uri)
                        }
                    }
                }
            }
        }
        walk(rootDocId, 0)
        return out
    }
}
