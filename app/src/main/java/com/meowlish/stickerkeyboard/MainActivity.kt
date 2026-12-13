package com.meowlish.stickerkeyboard

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.meowlish.stickerkeyboard.stickers.StickerMakerActivity

/** Màn hình cài đặt: bật/chọn bàn phím, nhập KLIPY key, mở tạo sticker. */
class MainActivity : AppCompatActivity() {

    private val prefs by lazy {
        getSharedPreferences("meowlish_keyboard", MODE_PRIVATE)
    }

    private lateinit var statusEnabled: TextView
    private lateinit var statusSelected: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        statusEnabled = findViewById(R.id.status_enabled)
        statusSelected = findViewById(R.id.status_selected)

        findViewById<Button>(R.id.btn_enable).setOnClickListener {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        }
        findViewById<Button>(R.id.btn_select).setOnClickListener {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showInputMethodPicker()
        }
        findViewById<Button>(R.id.btn_maker).setOnClickListener {
            startActivity(Intent(this, StickerMakerActivity::class.java))
        }

        val keyInput = findViewById<EditText>(R.id.klipy_key_input)
        keyInput.setText(prefs.getString("klipy_api_key", "") ?: "")
        findViewById<Button>(R.id.btn_save_key).setOnClickListener {
            prefs.edit()
                .putString("klipy_api_key", keyInput.text.toString().trim())
                .apply()
            Toast.makeText(this, R.string.klipy_saved, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    private fun refreshStatus() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        val myId = "$packageName/.StickerKeyboardService"
        val enabled = imm.enabledInputMethodList.any { it.id == myId }
        val current = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.DEFAULT_INPUT_METHOD,
        )
        statusEnabled.text = if (enabled) {
            getString(R.string.setup_enabled)
        } else {
            getString(R.string.setup_not_enabled)
        }
        statusEnabled.setBackgroundResource(
            if (enabled) R.drawable.status_pill_on else R.drawable.status_pill_off
        )
        statusEnabled.setTextColor(
            ContextCompat.getColor(
                this,
                if (enabled) android.R.color.white else R.color.tab_text,
            )
        )
        statusSelected.text = if (current == myId) {
            getString(R.string.setup_selected)
        } else {
            getString(R.string.setup_not_selected)
        }
        statusSelected.setBackgroundResource(
            if (current == myId) R.drawable.status_pill_on else R.drawable.status_pill_off
        )
        statusSelected.setTextColor(
            ContextCompat.getColor(
                this,
                if (current == myId) android.R.color.white else R.color.tab_text,
            )
        )
    }
}
