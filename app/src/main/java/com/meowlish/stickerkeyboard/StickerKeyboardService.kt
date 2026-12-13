package com.meowlish.stickerkeyboard

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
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
import java.io.FileOutputStream

/**
 * Bàn phím IME: gõ Telex + panel sticker (gửi bằng commitContent).
 *
 * Mượt: view bàn phím chỉ dựng 1 lần rồi dùng lại; bấm Shift/chữ hoa chỉ đổi
 * nhãn phím chứ không dựng lại cả bàn phím; sticker load ở luồng nền.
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

    // --- View (dựng 1 lần, dùng lại) ---
    private var rootView: LinearLayout? = null
    private lateinit var keyboardContainer: LinearLayout
    private lateinit var lettersContainer: LinearLayout
    private lateinit var symbolsContainer: LinearLayout
    private lateinit var stickerPanel: View
    private lateinit var stickerGrid: RecyclerView
    private lateinit var searchRow: View
    private lateinit var queryView: TextView
    private lateinit var tabBundled: Button
    private lateinit var tabMine: Button
    private lateinit var tabTenor: Button

    // Phím cần đổi nhãn/trạng thái khi Shift (không dựng lại view).
    private val letterKeyButtons = mutableListOf<Button>()
    private val shiftButtons = mutableListOf<Button>()

    // --- Sticker ---
    private var currentPack = "bundled"
    private var tenorResults: List<TenorClient.TenorResult> = emptyList()
    private var tenorSearchMode = false
    private val tenorQuery = StringBuilder()
    private var stickerAdapter: StickerAdapter? = null
    private var packLoadSeq = 0

    private val prefs by lazy {
        getSharedPreferences("meowlish_keyboard", MODE_PRIVATE)
    }

    override fun onCreate() {
        super.onCreate()
        // Hâm nóng sticker mèo có sẵn ở luồng nền để mở panel không phải chờ copy file.
        Thread { StickerStore.getBundledStickers(this) }.start()
    }

    // ================= IME lifecycle =================

    override fun onCreateInputView(): View {
        rootView?.let { cached ->
            (cached.parent as? ViewGroup)?.removeView(cached)
            return cached
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            setBackgroundColor(ContextCompat.getColor(context, R.color.keyboard_bg))
        }
        keyboardContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
        lettersContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
        symbolsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            visibility = View.GONE
        }
        buildRows(lettersContainer, lettersRows)
        buildRows(symbolsContainer, symbolsRows)
        refreshKeyLabels()

        keyboardContainer.addView(lettersContainer)
        keyboardContainer.addView(symbolsContainer)

        stickerPanel = layoutInflater.inflate(R.layout.sticker_panel, root, false)
        setupStickerPanel()

        root.addView(keyboardContainer)
        root.addView(stickerPanel)
        stickerPanel.visibility = View.GONE
        rootView = root
        return root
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

    private fun buildRows(container: LinearLayout, rows: List<List<String>>) {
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
            container.addView(rowView)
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
            "SHIFT" -> "⇧"
            "DEL" -> "⌫"
            "SPACE" -> ""
            "STICKER" -> "\uD83D\uDE00"
            "ENTER" -> "⏎"
            else -> key
        }
        val isEnter = key == "ENTER"
        val isFunc = key in setOf("SHIFT", "DEL", "?123", "ABC", "STICKER")
        return Button(this).apply {
            text = label
            textSize = 20f
            // Dùng đúng màu drawable của mình, không để Material tự nhuộm.
            backgroundTintList = null
            setBackgroundResource(
                when {
                    isEnter -> R.drawable.key_enter_background
                    isFunc -> R.drawable.key_func_background
                    else -> R.drawable.key_background
                }
            )
            setTextColor(
                ContextCompat.getColor(
                    context,
                    if (isEnter) android.R.color.white else R.color.key_text,
                )
            )
            layoutParams = LinearLayout.LayoutParams(0, dp(56), weight).apply {
                setMargins(dp(3), dp(3), dp(3), dp(3))
            }
            setOnClickListener { onKey(key) }
            if (key.length == 1 && key[0].isLetter()) {
                tag = key
                letterKeyButtons.add(this)
            }
            if (key == "SHIFT") shiftButtons.add(this)
        }
    }

    /** Chỉ đổi nhãn phím chữ + trạng thái phím Shift, không dựng lại bàn phím. */
    private fun refreshKeyLabels() {
        for (btn in letterKeyButtons) {
            val base = btn.tag as? String ?: continue
            btn.text = if (shiftOn) base.uppercase() else base
        }
        for (btn in shiftButtons) {
            btn.setBackgroundResource(
                if (shiftOn) R.drawable.key_shift_on else R.drawable.key_func_background
            )
            btn.setTextColor(
                ContextCompat.getColor(
                    btn.context,
                    if (shiftOn) android.R.color.white else R.color.key_text,
                )
            )
        }
    }

    private fun setSymbolMode(on: Boolean) {
        symbolMode = on
        lettersContainer.visibility = if (on) View.GONE else View.VISIBLE
        symbolsContainer.visibility = if (on) View.VISIBLE else View.GONE
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    // ================= Xử lý phím =================

    private fun onKey(key: String) {
        when (key) {
            "SHIFT" -> {
                shiftOn = !shiftOn
                refreshKeyLabels()
            }
            "DEL" -> onBackspace()
            "SPACE" -> onSpace()
            "ENTER" -> onEnter()
            "?123" -> setSymbolMode(true)
            "ABC" -> setSymbolMode(false)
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
            refreshKeyLabels()
        }
        // Phím dấu: bấm trùng phím dấu thì gỡ dấu (giống UniKey),
        // bấm dấu khác thì thay dấu — dấu có thể ở cuối hoặc ở giữa
        // buffer (vd "tern" đã có dấu hỏi ở 'r').
        if (ch.length == 1 && ch[0].lowercaseChar() in "sfrxj" && composing.isNotEmpty()) {
            val toneIdx = TelexEngine.findToneKeyIndex(composing.toString())
            if (toneIdx >= 0) {
                if (composing[toneIdx].lowercaseChar() == ch[0].lowercaseChar()) {
                    composing.deleteCharAt(toneIdx)
                } else {
                    composing.setCharAt(toneIdx, ch[0])
                }
            } else {
                composing.append(ch)
            }
        } else if (ch == "z" || ch == "Z") {
            // z: xóa dấu của âm tiết đang gõ (nếu có), còn không thì gõ chữ z.
            val toneIdx = TelexEngine.findToneKeyIndex(composing.toString())
            if (toneIdx >= 0) {
                composing.deleteCharAt(toneIdx)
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
        tabBundled = stickerPanel.findViewById(R.id.tab_bundled)
        tabMine = stickerPanel.findViewById(R.id.tab_mine)
        tabTenor = stickerPanel.findViewById(R.id.tab_tenor)
        val backBtn = stickerPanel.findViewById<Button>(R.id.btn_back_keyboard)
        val searchBtn = stickerPanel.findViewById<Button>(R.id.btn_tenor_search)
        val clearBtn = stickerPanel.findViewById<Button>(R.id.btn_tenor_clear)
        searchRow = stickerPanel.findViewById(R.id.tenor_search_row)
        queryView = stickerPanel.findViewById(R.id.tenor_query)
        stickerGrid = stickerPanel.findViewById(R.id.sticker_grid)
        stickerGrid.layoutManager = GridLayoutManager(this, 4)
        stickerGrid.setHasFixedSize(true)

        stickerAdapter = StickerAdapter(
            items = emptyList(),
            onClick = { item ->
                if (item is StickerAdapter.Item.FileItem) onStickerFileClicked(item)
                else if (item is StickerAdapter.Item.TenorItem) onTenorClicked(item)
            },
            onLongClick = { item ->
                if (item is StickerAdapter.Item.FileItem) shareStickerFile(item)
            },
        )
        stickerGrid.adapter = stickerAdapter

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
            // Bấm vào ô tìm kiếm: hiện bàn phím chữ để gõ từ khóa
            // (trước đây panel che mất bàn phím nên không gõ được).
            tenorSearchMode = true
            enterTenorSearchMode()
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
        stickerGrid.visibility = View.VISIBLE
        setPanelExpanded(true)
    }

    /** Vào chế độ gõ tìm Tenor: hiện bàn phím chữ, thu panel lại chỉ còn ô tìm kiếm. */
    private fun enterTenorSearchMode() {
        keyboardContainer.visibility = View.VISIBLE
        stickerGrid.visibility = View.GONE
        setPanelExpanded(false)
    }

    /** Rời chế độ tìm: ẩn bàn phím chữ, hiện lại lưới sticker, panel về cỡ đầy đủ. */
    private fun exitTenorSearchMode() {
        tenorSearchMode = false
        keyboardContainer.visibility = View.GONE
        stickerGrid.visibility = View.VISIBLE
        setPanelExpanded(true)
    }

    /** Panel thu (chỉ tab + ô tìm) hay mở đầy đủ (232dp, có lưới sticker). */
    private fun setPanelExpanded(expanded: Boolean) {
        val params = stickerPanel.layoutParams
        params.height = if (expanded) dp(232) else ViewGroup.LayoutParams.WRAP_CONTENT
        stickerPanel.layoutParams = params
    }

    private fun updateTabs(packId: String) {
        val tabs = listOf(
            tabBundled to "bundled",
            tabMine to "mine",
            tabTenor to "tenor",
        )
        for ((btn, id) in tabs) {
            val selected = id == packId
            btn.backgroundTintList = null
            btn.setBackgroundResource(
                if (selected) R.drawable.tab_selected else R.drawable.tab_unselected
            )
            btn.setTextColor(
                ContextCompat.getColor(
                    btn.context,
                    if (selected) android.R.color.white else R.color.tab_text,
                )
            )
        }
    }

    private fun showPack(packId: String) {
        currentPack = packId
        updateTabs(packId)
        // Đổi tab thì rời chế độ gõ tìm (nếu đang gõ).
        if (tenorSearchMode) exitTenorSearchMode()
        searchRow.visibility = if (packId == "tenor") View.VISIBLE else View.GONE
        tenorSearchMode = false
        when (packId) {
            "tenor" -> {
                stickerAdapter?.submitItems(
                    tenorResults.map { StickerAdapter.Item.TenorItem(it) }
                )
                if (tenorResults.isEmpty() && prefs.getString("tenor_api_key", "").isNullOrBlank()) {
                    Toast.makeText(this, R.string.tenor_need_key, Toast.LENGTH_LONG).show()
                }
            }
            else -> {
                // Đọc/copy file ở luồng nền, xong mới gắn vào grid.
                val seq = ++packLoadSeq
                Thread {
                    val stickers = if (packId == "bundled") {
                        StickerStore.getBundledStickers(this)
                    } else {
                        StickerStore.getMyStickers(this)
                    }
                    val items = stickers.map {
                        StickerAdapter.Item.FileItem(it.file, it.mimeType)
                    }
                    mainHandler.post {
                        if (seq == packLoadSeq) stickerAdapter?.submitItems(items)
                    }
                }.start()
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
        exitTenorSearchMode()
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
        // Telegram chỉ nhận dạng sticker với WebP; PNG gửi đi sẽ hiện thành ảnh.
        // App nào hỗ trợ WebP thì đổi PNG sang WebP rồi gửi.
        var sendFile = file
        var sendMime = mimeType
        if (mimeType == "image/png" && isMimeSupported(supported, "image/webp")) {
            toWebPFile(file)?.let {
                sendFile = it
                sendMime = "image/webp"
            }
        }
        if (!isMimeSupported(supported, sendMime)) {
            // App không nhận sticker từ bàn phím: copy ảnh vào clipboard
            // để user dán vào khung chat (cách các bàn phím khác vẫn làm).
            if (copyStickerToClipboard(sendFile, sendMime)) {
                Toast.makeText(this, "App này không nhận sticker, đã copy ảnh — dán vào khung chat nhé", Toast.LENGTH_LONG).show()
            } else {
                Toast.makeText(this, R.string.sticker_unsupported, Toast.LENGTH_LONG).show()
            }
            return
        }
        val uri = FileProvider.getUriForFile(this, "${packageName}.fileprovider", sendFile)
        val contentInfo = InputContentInfoCompat(
            uri,
            ClipDescription("sticker", arrayOf(sendMime)),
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

    /** Đổi PNG sang WebP (Telegram nhận dạng sticker), cache lại để khỏi đổi nhiều lần. */
    private fun toWebPFile(pngFile: File): File? {
        return try {
            val dir = File(cacheDir, "webp").apply { mkdirs() }
            val out = File(dir, pngFile.nameWithoutExtension + ".webp")
            if (out.exists() && out.lastModified() >= pngFile.lastModified()) return out
            val bitmap = BitmapFactory.decodeFile(pngFile.absolutePath) ?: return null
            // WebP lossy cho nhẹ (dưới giới hạn sticker của app chat) thay vì
            // lossless (file to, app chat có thể hạ thành ảnh).
            FileOutputStream(out).use { stream ->
                bitmap.compress(Bitmap.CompressFormat.WEBP, 85, stream)
            }
            bitmap.recycle()
            out
        } catch (e: Exception) {
            null
        }
    }

    /** Copy sticker vào clipboard để dán vào app không nhận commitContent. */
    private fun copyStickerToClipboard(file: File, mimeType: String): Boolean {
        return try {
            val uri = FileProvider.getUriForFile(this, "${packageName}.fileprovider", file)
            val clip = ClipData.newUri(contentResolver, "sticker", uri)
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(clip)
            true
        } catch (e: Exception) {
            false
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
