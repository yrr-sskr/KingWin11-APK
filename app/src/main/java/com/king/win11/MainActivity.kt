package com.king.win11

import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.SurfaceView
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.GravityCompat
import androidx.drawerlayout.widget.DrawerLayout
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
    private var isTouchpadMode = true
    private var qemuProcess: Process? = null

    private lateinit var drawerLayout: DrawerLayout
    private lateinit var osSurfaceView: SurfaceView
    private lateinit var topToolbar: LinearLayout
    private lateinit var tvSelectedFile: TextView
    private lateinit var tvStatus: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var btnSelectIso: Button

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

        // Full-screen immersive landscape mode
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_main)

        drawerLayout = findViewById(R.id.drawerLayout)
        osSurfaceView = findViewById(R.id.osSurfaceView)
        topToolbar = findViewById(R.id.topToolbar)
        tvSelectedFile = findViewById(R.id.tvSelectedFile)
        tvStatus = findViewById(R.id.tvStatus)
        progressBar = findViewById(R.id.progressBar)
        btnSelectIso = findViewById(R.id.btnSelectIso)

        val btnMenu = findViewById<Button>(R.id.btnMenu)
        val btnKeyboard = findViewById<Button>(R.id.btnKeyboard)
        val btnMouseMode = findViewById<Button>(R.id.btnMouseMode)
        val btnHideBar = findViewById<Button>(R.id.btnHideBar)
        val btnStopOs = findViewById<Button>(R.id.btnStopOs)

        // 3-line Menu se Left Drawer open/close
        btnMenu.setOnClickListener {
            if (drawerLayout.isDrawerOpen(GravityCompat.START)) {
                drawerLayout.closeDrawer(GravityCompat.START)
            } else {
                drawerLayout.openDrawer(GravityCompat.START)
            }
        }

        // Keyboard toggle
        btnKeyboard.setOnClickListener {
            isKeyboardOpen = !isKeyboardOpen
            InputBridge.setSoftKeyboardVisible(this, osSurfaceView, isKeyboardOpen)
        }

        // Mouse mode toggle (Touch vs Trackpad)
        btnMouseMode.setOnClickListener {
            isTouchpadMode = !isTouchpadMode
            btnMouseMode.text = if (isTouchpadMode) "🖱 Touch" else "🖱 Cursor"
            tvStatus.text = if (isTouchpadMode) "Mode: Direct Touch" else "Mode: Trackpad Cursor"
        }

        // Top toolbar hide/show
        btnHideBar.setOnClickListener {
            if (topToolbar.alpha > 0.5f) {
                topToolbar.alpha = 0.25f
                btnHideBar.text = "▼"
            } else {
                topToolbar.alpha = 1.0f
                btnHideBar.text = "▲"
            }
        }

        // Touch-to-Mouse SurfaceView par attach karo
        InputBridge.attachTouchToMouse(osSurfaceView) { logMsg ->
            runOnUiThread { tvStatus.text = logMsg }
        }

        // ISO Select button
        btnSelectIso.setOnClickListener {
            pickIsoLauncher.launch(arrayOf("*/*"))
        }

        // Stop QEMU button
        btnStopOs.setOnClickListener {
            stopQemu()
            drawerLayout.closeDrawer(GravityCompat.START)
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
        drawerLayout.closeDrawer(GravityCompat.START)

        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(tempFile).use { output ->
                            input.copyTo(output, bufferSize = 64 * 1024)
                        }
                    }
                }

                val ready = ArchiveManager.processAndAutoClean(tempFile, extractDir) { msg ->
                    runOnUiThread { tvStatus.text = msg }
                }

                if (ready) {
                    val readyIso = extractDir.listFiles()?.firstOrNull {
                        val n = it.name.lowercase()
                        n.endsWith(".iso") || n.endsWith(".img")
                    }
                    if (readyIso != null) {
                        bootIsoWithQemu(readyIso)
                    } else {
                        runOnUiThread { tvStatus.text = "Extract ke baad koi .iso/.img nahi mili." }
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
            stopQemu()

            val qemuBin = File(applicationInfo.nativeLibraryDir, "libqemu-system-aarch64.so")
            if (!qemuBin.exists()) {
                runOnUiThread {
                    tvStatus.text = "QEMU binary missing — build workflow mein libqemu-system-aarch64.so pack karna hoga."
                }
                return@withContext
            }

            val biosFile = File(filesDir, "QEMU_EFI.fd")
            if (!biosFile.exists()) {
                assets.open("QEMU_EFI.fd").use { input ->
                    biosFile.outputStream().use { output -> input.copyTo(output) }
                }
            }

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

            runOnUiThread { tvStatus.text = "QEMU ARM64 booting: ${isoFile.name}" }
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

    private fun stopQemu() {
        qemuProcess?.destroy()
        qemuProcess = null
        runOnUiThread { tvStatus.text = "OS stopped." }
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
        stopQemu()
    }
}
