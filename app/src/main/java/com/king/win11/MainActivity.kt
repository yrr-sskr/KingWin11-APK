package com.king.win11

import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

class MainActivity : AppCompatActivity() {

    companion object {
        init {
            System.loadLibrary("win11core")
        }
    }

    external fun inspectPeFile(filePath: String): String

    private var isKeyboardOpen = false
    private lateinit var tvSelectedFile: TextView
    private lateinit var tvStatus: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var btnSelectIso: Button

    // Android File Picker (ISO, ZIP, IMG select karne ke liye)
    private val pickIsoLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            handleSelectedFile(uri)
        } else {
            tvStatus.text = "Koi file select nahi hui."
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        btnSelectIso = findViewById(R.id.btnSelectIso)
        val btnKeyboard = findViewById<Button>(R.id.btnKeyboard)
        tvSelectedFile = findViewById(R.id.tvSelectedFile)
        progressBar = findViewById(R.id.progressBar)
        tvStatus = findViewById(R.id.tvStatus)
        val touchCanvas = findViewById<FrameLayout>(R.id.touchCanvas)

        // Touchpad / Mouse Bridge attach karo
        InputBridge.attachTouchToMouse(touchCanvas) { logMsg ->
            runOnUiThread { tvStatus.text = logMsg }
        }

        // Keyboard toggle
        btnKeyboard.setOnClickListener {
            isKeyboardOpen = !isKeyboardOpen
            InputBridge.setSoftKeyboardVisible(this, touchCanvas, isKeyboardOpen)
        }

        // File Picker open karo
        btnSelectIso.setOnClickListener {
            pickIsoLauncher.launch(arrayOf("*/*"))
        }
    }

    private fun handleSelectedFile(uri: Uri) {
        val fileName = getFileName(uri) ?: "selected_os.iso"
        tvSelectedFile.text = "Selected: $fileName"

        val tempFile = File(getExternalFilesDir(null), fileName)
        val extractDir = File(getExternalFilesDir(null), "os_images")

        btnSelectIso.isEnabled = false
        progressBar.isIndeterminate = true
        tvStatus.text = "File load ho rahi hai: $fileName"

        lifecycleScope.launch {
            try {
                // Selected file ko app storage mein copy karo
                withContext(Dispatchers.IO) {
                    contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(tempFile).use { output ->
                            input.copyTo(output, bufferSize = 64 * 1024)
                        }
                    }
                }

                // Extract / Prepare aur faltu archive auto-delete
                ArchiveManager.processAndAutoClean(tempFile, extractDir) { msg ->
                    runOnUiThread { tvStatus.text = msg }
                }
            } catch (e: Exception) {
                runOnUiThread { tvStatus.text = "Error: ${e.message}" }
            } finally {
                runOnUiThread {
                    progressBar.isIndeterminate = false
                    progressBar.progress = 100
                    btnSelectIso.isEnabled = true
                }
            }
        }
    }

    private fun getFileName(uri: Uri): String? {
        var name: String? = null
        contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (cursor.moveToFirst() && nameIndex >= 0) {
                name = cursor.getString(nameIndex)
            }
        }
        return name
    }
}
