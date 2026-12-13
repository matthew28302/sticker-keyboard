package com.meowlish.stickerkeyboard

import android.content.ClipDescription
import android.content.Intent
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.core.view.inputmethod.EditorInfoCompat
import androidx.core.view.inputmethod.InputConnectionCompat
import androidx.core.view.inputmethod.InputContentInfoCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.meowlish.stickerkeyboard.stickers.StickerAdapter
import com.meowlish.stickerkeyboard.stickers.StickerStore
import com.meowlish.stickerkeyboard.stickers.TenorClient
import com.meowlish.stickerkeyboard.telex.TelexEngine
import java.io.File

/**
 * Bàn phím IME: gõ Telex + panel sticker (gửi bằng commitContent).
 *
 * Gửi sticker: kiểm tra app đang mở có hỗ trợ nhận ảnh từ bàn phím không
 * (EditorInfo.contentMimeTypes). Telegram nhận như sticker; Zalo/Messenger
 * nhận như ảnh. Không hỗ trợ thì báo + cho bấm giữ để chia sẻ.
 */
class StickerKeyboardService : InputMethodService() {

    private val mainHandler = Handler(Looper.getMainLooper())

    // --- Trạng thái gõ ---
    private val composing = StringBuilder()
    private var shiftOn = false
    private var symbolMode = false

    // --- View ---
    private lateinit var rootView: LinearLayout
    private lateinit var keyboardContainer: LinearLayout
    private lateinit var stickerPanel: View
    private lateinit var stickerGrid: RecyclerView
    private lateinit var searchRow: View
    private lateinit var queryView: TextView

    // --- Sticker ---
    private var currentPack = "bundled"
    private var tenorResults: List<TenorClient.TenorResult> = emptyList()
    private var tenorSearchMode = false
    private val tenorQuery = StringBuilder()

    private val prefs by lazy {
        getSharedPreferences("meowlish_keyboard", MODE_PRIVATE)
    }

    // ================= IME lifecycle =================

    override fun onCreateInputView(): View {
        rootView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
        keyboardContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
        buildKeyboard()

        stickerPanel = layoutInflater.inflate(R.layout.sticker_panel, rootView, false)
        setupStickerPanel()

        rootView.addView(keyboardContainer)
        rootView.addView(stickerPanel)
        stickerPanel.visibility = View.GONE
        return rootView
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        composing.clear()
        tenorSearchMode = false
        // Load lại pack "Của tôi" (có thể vừa tạo sticker mới).
        if (stickerPanel.visibility == View.VISIBLE) showPack(currentPack)
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        composing.clear()
    }

    // ================= Bàn phím =================

    private val lettersRows = listOf(
        listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p"),
        listOf("a", "s", "d", "f", "g", "h", "j", "k", "l"),
        listOf("SHIFT", "z", "x", "c", "v", "b", "n", "m", "DEL"),
        listOf("?123", "STICKER", "SPACE", ".", "ENTER"),
    )

    private val symbolsRows = listOf(
        listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0"),
        listOf("@", "#", "$", "%", "&", "*", "-", "+", "(", ")"),
        listOf("SHIFT", "!", "\"", "'", ":", ";", "/", "?", "DEL"),
        listOf("ABC", "STICKER", "SPACE", ".", "ENTER"),
    )

    private fun buildKeyboard() {
        keyboardContainer.removeAllViews()
        val rows = if (symbolMode) symbolsRows else lettersRows
        for (row in rows) {
            val rowView = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                )
            }
            for (key in row) {
                rowView.addView(makeKeyButton(key))
            }
            keyboardContainer.addView(rowView)
        }
    }

    private fun makeKeyButton(key: String): Button {
        val weight = when (key) {
            "SPACE" -> 4f
            "SHIFT", "DEL", "?123", "ABC" -> 1.5f
            "ENTER" -> 1.5f
            "STICKER" -> 1.5f
            else -> 1f
        }
        val label = when (key) {
            "SHIFT" -> if (shiftOn) "⇧" else "⇧"
            "DEL" -> "⌫"
            "SPACE" -> "Tiếng Việt"
            "STICKER" -> "\uD83D\uDE00"
            "ENTER" -> "⏎"
            else -> if (!symbolMode && shiftOn && key.length == 1 && key[0].isLetter()) {
                key.uppercase()
            } else {
                key
            }
        }
        val isFunc = key in setOf("SHIFT", "DEL", "?123", "ABC", "ENTER", "STICKER")
        return Button(this).apply {
            text = label
            textSize = if (key == "SPACE") 14f else 20f
            setBackgroundResource(
                if (isFunc) R.drawable.key_func_background else R.drawable.key_background
            )
            layoutParams = LinearLayout.LayoutParams(0, dp(56), weight).apply {
                setMargins(dp(2), dp(2), dp(2), dp(2))
            }
            setOnClickListener { onKey(key) }
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    // ================= Xử lý phím =================

    private fun onKey(key: String) {
        when (key) {
            "SHIFT" -> {
                shiftOn = !shiftOn
                buildKeyboard()
            }
            "DEL" -> onBackspace()
            "SPACE" -> onSpace()
            "ENTER" -> onEnter()
            "?123" -> {
                symbolMode = true
                buildKeyboard()
            }
            "ABC" -> {
                symbolMode = false
                buildKeyboard()
            }
            "STICKER" -> showStickers()
            else -> onTextKey(key)
        }
    }

    private fun onTextKey(key: String) {
        if (tenorSearchMode) {
            // Đang tìm Tenor: gõ vào ô tìm kiếm thay vì app.
            if (key.length == 1) tenorQuery.append(key)
            queryView.text = tenorQuery.toString().ifEmpty { getString(R.string.tenor_search_hint) }
            return
        }
        val ic = currentInputConnection ?: return
        if (symbolMode) {
            commitComposing()
            ic.commitText(key, 1)
            return
        }
        var ch = key
        if (shiftOn && ch.length == 1 && ch[0].isLetter()) {
            ch = ch.uppercase()
            shiftOn = false
            buildKeyboard()
        }
        // Phím dấu: thay dấu đã có thay vì nối thêm.
        if (ch.length == 1 && ch[0].lowercaseChar() in "sfrxj" && composing.isNotEmpty() &&
            composing.last().lowercaseChar() in "sfrxj"
        ) {
            composing.setCharAt(composing.length - 1, ch[0])
        } else if (ch == "z" || ch == "Z") {
            // z: xóa dấu của âm tiết đang gõ (nếu có), còn không thì gõ chữ z.
            if (composing.isNotEmpty() && composing.last().lowercaseChar() in "sfrxj") {
                composing.deleteCharAt(composing.length - 1)
            } else {
                composing.append(ch)
            }
        } else {
            composing.append(ch)
        }
        updateComposing()
    }

    private fun updateComposing() {
        val ic = currentInputConnection ?: return
        if (composing.isEmpty()) {
            ic.finishComposingText()
            return
        }
        val composed = TelexEngine.compose(composing.toString())
        ic.setComposingText(composed, 1)
    }

    private fun commitComposing() {
        val ic = currentInputConnection ?: return
        if (composing.isEmpty()) return
        ic.commitText(TelexEngine.compose(composing.toString()), 1)
        composing.clear()
    }

    private fun onBackspace() {
        if (tenorSearchMode) {
            if (tenorQuery.isNotEmpty()) tenorQuery.deleteCharAt(tenorQuery.length - 1)
            queryView.text = tenorQuery.toString().ifEmpty { getString(R.string.tenor_search_hint) }
            return
        }
        val ic = currentInputConnection ?: return
        if (composing.isNotEmpty()) {
            composing.deleteCharAt(composing.length - 1)
            updateComposing()
        } else {
            ic.deleteSurroundingText(1, 0)
        }
    }

    private fun onSpace() {
        if (tenorSearchMode) {
            tenorQuery.append(' ')
            queryView.text = tenorQuery.toString()
            return
        }
        val ic = currentInputConnection ?: return
        commitComposing()
        ic.commitText(" ", 1)
    }

    private fun onEnter() {
        if (tenorSearchMode) {
            runTenorSearch()
            return
        }
        val ic = currentInputConnection ?: return
        commitComposing()
        ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
        ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
    }

    // ================= Panel sticker =================

    private fun setupStickerPanel() {
        val tabBundled = stickerPanel.findViewById<Button>(R.id.tab_bundled)
        val tabMine = stickerPanel.findViewById<Button>(R.id.tab_mine)
        val tabTenor = stickerPanel.findViewById<Button>(R.id.tab_tenor)
        val backBtn = stickerPanel.findViewById<Button>(R.id.btn_back_keyboard)
        val searchBtn = stickerPanel.findViewById<Button>(R.id.btn_tenor_search)
        val clearBtn = stickerPanel.findViewById<Button>(R.id.btn_tenor_clear)
        searchRow = stickerPanel.findViewById(R.id.tenor_search_row)
        queryView = stickerPanel.findViewById(R.id.tenor_query)
        stickerGrid = stickerPanel.findViewById(R.id.sticker_grid)
        stickerGrid.layoutManager = GridLayoutManager(this, 4)

        tabBundled.setOnClickListener { showPack("bundled") }
        tabMine.setOnClickListener { showPack("mine") }
        tabTenor.setOnClickListener { showPack("tenor") }
        backBtn.setOnClickListener { showKeyboard() }
        searchBtn.setOnClickListener { runTenorSearch() }
        clearBtn.setOnClickListener {
            tenorQuery.clear()
            queryView.text = getString(R.string.tenor_search_hint)
        }
        queryView.setOnClickListener {
            // Bấm vào ô tìm kiếm: bàn phím sẽ gõ vào đây thay vì app.
            tenorSearchMode = true
            Toast.makeText(this, "Gõ từ khóa rồi bấm Tìm", Toast.LENGTH_SHORT).show()
        }
        showPack("bundled")
    }

    private fun showStickers() {
        commitComposing()
        keyboardContainer.visibility = View.GONE
        stickerPanel.visibility = View.VISIBLE
        showPack(currentPack)
    }

    private fun showKeyboard() {
        tenorSearchMode = false
        stickerPanel.visibility = View.GONE
        keyboardContainer.visibility = View.VISIBLE
    }

    private fun showPack(packId: String) {
        currentPack = packId
        searchRow.visibility = if (packId == "tenor") View.VISIBLE else View.GONE
        tenorSearchMode = false
        when (packId) {
            "bundled" -> {
                val stickers = StickerStore.getBundledStickers(this)
                stickerGrid.adapter = StickerAdapter(
                    items = stickers.map { StickerAdapter.Item.FileItem(it.file, it.mimeType) },
                    onClick = { item -> if (item is StickerAdapter.Item.FileItem) onStickerFileClicked(item) },
                    onLongClick = { item -> if (item is StickerAdapter.Item.FileItem) shareStickerFile(item) },
                )
            }
            "mine" -> {
                val stickers = StickerStore.getMyStickers(this)
                stickerGrid.adapter = StickerAdapter(
                    items = stickers.map { StickerAdapter.Item.FileItem(it.file, it.mimeType) },
                    onClick = { item -> if (item is StickerAdapter.Item.FileItem) onStickerFileClicked(item) },
                    onLongClick = { item -> if (item is StickerAdapter.Item.FileItem) shareStickerFile(item) },
                )
            }
            "tenor" -> {
                stickerGrid.adapter = StickerAdapter(
                    items = tenorResults.map { StickerAdapter.Item.TenorItem(it) },
                    onClick = { item -> if (item is StickerAdapter.Item.TenorItem) onTenorClicked(item) },
                    onLongClick = { _ -> },
                )
                if (tenorResults.isEmpty() && prefs.getString("tenor_api_key", "").isNullOrBlank()) {
                    Toast.makeText(this, R.string.tenor_need_key, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun runTenorSearch() {
        val key = prefs.getString("tenor_api_key", "") ?: ""
        if (key.isBlank()) {
            Toast.makeText(this, R.string.tenor_need_key, Toast.LENGTH_LONG).show()
            return
        }
        val query = tenorQuery.toString().trim()
        if (query.isEmpty()) return
        tenorSearchMode = false
        Toast.makeText(this, "Đang tìm…", Toast.LENGTH_SHORT).show()
        Thread {
            val results = TenorClient.search(key, query)
            mainHandler.post {
                tenorResults = results
                if (results.isEmpty()) {
                    Toast.makeText(this, R.string.tenor_empty, Toast.LENGTH_SHORT).show()
                }
                showPack("tenor")
            }
        }.start()
    }

    // ================= Gửi sticker =================

    private fun onStickerFileClicked(item: StickerAdapter.Item.FileItem) {
        sendStickerFile(item.file, item.mimeType)
    }

    private fun onTenorClicked(item: StickerAdapter.Item.TenorItem) {
        Toast.makeText(this, R.string.sticker_downloading, Toast.LENGTH_SHORT).show()
        Thread {
            val file = TenorClient.downloadToCache(this, item.result)
            mainHandler.post {
                if (file == null) {
                    Toast.makeText(this, R.string.tenor_error, Toast.LENGTH_SHORT).show()
                } else {
                    sendStickerFile(file, item.result.mimeType)
                }
            }
        }.start()
    }

    private fun isMimeSupported(supported: Array<String>?, mimeType: String): Boolean {
        if (supported == null) return false
        val type = mimeType.substringBefore("/")
        return supported.any {
            it == mimeType || it == "$type/*" || it == "image/*"
        }
    }

    private fun sendStickerFile(file: File, mimeType: String) {
        val ic = currentInputConnection ?: return
        val info = currentInputEditorInfo ?: return
        val supported = EditorInfoCompat.getContentMimeTypes(info)
        if (!isMimeSupported(supported, mimeType)) {
            // App đang mở không nhận sticker từ bàn phím (Zalo bản cũ…).
            Toast.makeText(this, R.string.sticker_unsupported, Toast.LENGTH_LONG).show()
            return
        }
        val uri = FileProvider.getUriForFile(this, "${packageName}.fileprovider", file)
        val contentInfo = InputContentInfoCompat(
            uri,
            ClipDescription("sticker", arrayOf(mimeType)),
            null,
        )
        val sent = InputConnectionCompat.commitContent(
            ic, info, contentInfo,
            InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION,
            null,
        )
        if (!sent) {
            Toast.makeText(this, R.string.tenor_error, Toast.LENGTH_SHORT).show()
        }
    }

    /** Bấm giữ sticker: chia sẻ qua share sheet (dự phòng khi app không nhận commitContent). */
    private fun shareStickerFile(item: StickerAdapter.Item.FileItem) {
        val uri = FileProvider.getUriForFile(this, "${packageName}.fileprovider", item.file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = item.mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        startActivity(
            Intent.createChooser(intent, getString(R.string.sticker_share))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
