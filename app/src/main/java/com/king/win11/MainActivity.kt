package com.king.win11

import android.net.Uri
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import java.io.File

class MainActivity : AppCompatActivity() {

    companion object {
        init {
            System.loadLibrary("win11core")
        }
    }

    external fun inspectPeFile(filePath: String): String

    private var isKeyboardOpen = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val etIsoUrl = findViewById<EditText>(R.id.etIsoUrl)
        val btnDownload = findViewById<Button>(R.id.btnDownload)
        val btnKeyboard = findViewById<Button>(R.id.btnKeyboard)
        val progressBar = findViewById<ProgressBar>(R.id.progressBar)
        val tvStatus = findViewById<TextView>(R.id.tvStatus)
        val touchCanvas = findViewById<FrameLayout>(R.id.touchCanvas)

        // Touchpad / Mouse Bridge attach karo
        InputBridge.attachTouchToMouse(touchCanvas) { logMsg ->
            runOnUiThread { tvStatus.text = logMsg }
        }

        // Manual / Auto Keyboard toggle
        btnKeyboard.setOnClickListener {
            isKeyboardOpen = !isKeyboardOpen
            InputBridge.setSoftKeyboardVisible(this, touchCanvas, isKeyboardOpen)
        }

        // Universal Download + Auto-Extract + Auto-Delete
        btnDownload.setOnClickListener {
            val rawUrl = etIsoUrl.text.toString().trim()
            if (rawUrl.isEmpty() || !rawUrl.startsWith("http")) {
                tvStatus.text = "Sahi http/https link daalo (Ubuntu, Kali, Win, ya ZIP)."
                return@setOnClickListener
            }

            val fileName = Uri.parse(rawUrl).lastPathSegment?.takeIf { it.contains(".") }
                ?: "downloaded_os.iso"
            val downloadFile = File(getExternalFilesDir(null), fileName)
            val extractDir = File(getExternalFilesDir(null), "os_images")

            btnDownload.isEnabled = false
            progressBar.progress = 0
            tvStatus.text = "Download shuru ho raha hai: $fileName"

            lifecycleScope.launch {
                try {
                    IsoDownloader.downloadWithResume(rawUrl, downloadFile) { done, total ->
                        val percent = if (total > 0) ((done * 100) / total).toInt() else 0
                        runOnUiThread {
                            progressBar.progress = percent
                            val mbDone = done / (1024 * 1024)
                            val mbTotal = if (total > 0) total / (1024 * 1024) else 0
                            tvStatus.text = "Downloading: $percent% ($mbDone MB / $mbTotal MB)"
                        }
                    }

                    // Extract aur purani file auto-delete
                    ArchiveManager.processAndAutoClean(downloadFile, extractDir) { msg ->
                        runOnUiThread { tvStatus.text = msg }
                    }
                } catch (e: Exception) {
                    runOnUiThread { tvStatus.text = "Error: ${e.message}" }
                } finally {
                    runOnUiThread { btnDownload.isEnabled = true }
                }
            }
        }
    }
}
