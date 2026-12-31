package com.king.win11

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

object QemuEngine {

    private var qemuProcess: Process? = null

    /**
     * OS install karne ke liye ek khali virtual disk banata hai (default ~20GB sparse)
     */
    fun getOrCreateVirtualDisk(context: Context, sizeBytes: Long = 20L * 1024 * 1024 * 1024): File {
        val osDir = File(context.getExternalFilesDir(null), "os_images")
        if (!osDir.exists()) osDir.mkdirs()
        val diskFile = File(osDir, "virtual_disk.img")
        if (!diskFile.exists()) {
            diskFile.createNewFile()
            java.io.RandomAccessFile(diskFile, "rw").use { it.setLength(sizeBytes) }
        }
        return diskFile
    }

    /**
     * Assets se QEMU_EFI.fd (ARM64 UEFI BIOS) app directory mein copy karta hai
     */
    private fun extractBiosIfNeeded(context: Context): File {
        val biosFile = File(context.filesDir, "QEMU_EFI.fd")
        if (!biosFile.exists()) {
            context.assets.open("QEMU_EFI.fd").use { input ->
                biosFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
        }
        return biosFile
    }

    /**
     * Selected ISO ko QEMU ARM64 mein boot karta hai
     */
    suspend fun bootIso(
        context: Context,
        isoFile: File,
        ramMb: Int = 4096,
        cpuCores: Int = 4,
        onLog: (String) -> Unit
    ) = withContext(Dispatchers.IO) {
        try {
            stop()
            val qemuBin = File(context.applicationInfo.nativeLibraryDir, "libqemu-system-aarch64.so")
            if (!qemuBin.exists()) {
                onLog("Error: QEMU engine binary nahi mili. Build workflow check karo.")
                return@withContext
            }

            val biosFile = extractBiosIfNeeded(context)
            val diskFile = getOrCreateVirtualDisk(context)

            val cmd = listOf(
                qemuBin.absolutePath,
                "-M", "virt",
                "-cpu", "cortex-a76",
                "-smp", cpuCores.toString(),
                "-m", "${ramMb}M",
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

            onLog("QEMU ARM64 boot ho raha hai (${isoFile.name})...")
            val pb = ProcessBuilder(cmd)
            pb.redirectErrorStream(true)
            qemuProcess = pb.start()

            qemuProcess?.inputStream?.bufferedReader()?.use { reader ->
                var line: String?
                while (reader.readLine().also { line = it } != null) {
                    onLog(line ?: "")
                }
            }
        } catch (e: Exception) {
            onLog("QEMU Error: ${e.message}")
        }
    }

    fun stop() {
        qemuProcess?.destroy()
        qemuProcess = null
    }
}
