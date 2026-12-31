package com.king.win11

import android.content.Context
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
import java.io.RandomAccessFile

class MainActivity : AppCompatActivity() {

    companion object {
        init {
            System.loadLibrary("win11core")
        }
    }

    external fun inspectPeFile(filePath: String): String

    private var isKeyboardOpen = false
    private var qemuProcess: Process? = null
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

                // Extract / Prepare aur faltu temp archive auto-delete
                val ready = ArchiveManager.processAndAutoClean(tempFile, extractDir) { msg ->
                    runOnUiThread { tvStatus.text = msg }
                }

                // Agar file ready hai to seedha QEMU ARM64 mein boot karo
                if (ready) {
                    val readyIso = extractDir.listFiles()?.firstOrNull {
                        val n = it.name.lowercase()
                        n.endsWith(".iso") || n.endsWith(".img")
                    }
                    if (readyIso != null) {
                        bootIsoWithQemu(readyIso)
                    } else {
                        runOnUiThread { tvStatus.text = "Extract ke baad koi .iso/.img file nahi mili." }
                    }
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

    private suspend fun bootIsoWithQemu(isoFile: File) = withContext(Dispatchers.IO) {
        try {
            qemuProcess?.destroy()
            qemuProcess = null

            val qemuBin = File(applicationInfo.nativeLibraryDir, "libqemu-system-aarch64.so")
            if (!qemuBin.exists()) {
                runOnUiThread {
                    tvStatus.text = "Error: QEMU engine binary nahi mili. Build workflow check karo."
                }
                return@withContext
            }

            // UEFI BIOS extract karo
            val biosFile = File(filesDir, "QEMU_EFI.fd")
            if (!biosFile.exists()) {
                assets.open("QEMU_EFI.fd").use { input ->
                    biosFile.outputStream().use { output -> input.copyTo(output) }
                }
            }

            // Virtual Hard Disk (20GB sparse)
            val osDir = File(getExternalFilesDir(null), "os_images")
            if (!osDir.exists()) osDir.mkdirs()
            val diskFile = File(osDir, "virtual_disk.img")
            if (!diskFile.exists()) {
                diskFile.createNewFile()
                RandomAccessFile(diskFile, "rw").use { it.setLength(20L * 1024 * 1024 * 1024) }
            }

            val cmd = listOf(
                qemuBin.absolutePath,
                "-M", "virt",
                "-cpu", "cortex-a76",
                "-smp", "4",
                "-m", "4096M",
                "-bios", biosFile.absolutePath,
                "-device", "qemu-xhci",
                "-device", "usb-kbd",
                "-device", "usb-tablet",
                "-device", "ramfb",
                "-cdrom", isoFile.absolutePath,
                "-drive", "file=${diskFile.absolutePath},if=none,id=hd0,format=raw",
                "-device", "virtio-blk-pci,drive=hd0",
                "-vnc", "127.0.0.1:1"
            )

            runOnUiThread { tvStatus.text = "QEMU ARM64 boot ho raha hai (${isoFile.name})..." }
            val pb = ProcessBuilder(cmd)
            pb.redirectErrorStream(true)
            qemuProcess = pb.start()

            qemuProcess?.inputStream?.bufferedReader()?.use { reader ->
                var line: String?
                while (reader.readLine().also { line = it } != null) {
                    val logLine = line ?: ""
                    runOnUiThread { tvStatus.text = logLine }
                }
            }
        } catch (e: Exception) {
            runOnUiThread { tvStatus.text = "QEMU Error: ${e.message}" }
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

    override fun onDestroy() {
        super.onDestroy()
        qemuProcess?.destroy()
        qemuProcess = null
    }
}
