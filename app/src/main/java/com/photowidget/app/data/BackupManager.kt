package com.photowidget.app.data

import android.content.Context
import com.photowidget.app.widget.PhotoWidget
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class BackupWidget(val originalId: Int, val config: WidgetConfig)

class ImportedBackup(val widgets: List<BackupWidget>, internal val stagingDir: File)

object BackupManager {
    private const val BACKUP_VERSION = 1
    private const val BACKUP_JSON = "backup.json"
    private const val PHOTOS_PREFIX = "photos/"
    internal const val MAX_ENTRIES = 500
    internal const val MAX_FILE_BYTES = 20L * 1024 * 1024
    internal const val MAX_TOTAL_BYTES = 200L * 1024 * 1024
    private val SAFE_NAME = Regex("^[A-Za-z0-9._-]+$")

    /** ตรวจชื่อไฟล์รูปใน zip กัน zip slip: คืนชื่อไฟล์ล้วน หรือ null ถ้าไม่ปลอดภัย */
    internal fun safePhotoName(entryName: String): String? {
        if (!entryName.startsWith(PHOTOS_PREFIX)) return null
        val name = entryName.removePrefix(PHOTOS_PREFIX)
        if (name.isEmpty() || name.contains("..") || !SAFE_NAME.matches(name)) return null
        return name
    }

    /** ตรวจว่า path ของปลายทางยังอยู่ใต้ [baseDir] จริง */
    private fun resolveInside(baseDir: File, fileName: String): File {
        val base = baseDir.canonicalFile
        val target = File(base, fileName).canonicalFile
        require(target.path.startsWith(base.path + File.separator)) { "Unsafe zip entry path" }
        return target
    }

    /** ส่งออกวิดเจ็ตที่ระบุและรูปที่อ้างอิงทั้งหมดลงไฟล์ .zip คืนจำนวนวิดเจ็ตที่ส่งออก */
    fun exportBackup(context: Context, output: OutputStream, widgetIds: List<Int>): Int {
        val store = WidgetStore(context)
        val images = ImageStore(context)
        val widgetsJson = JSONArray()
        val files = linkedSetOf<String>()

        for (id in widgetIds) {
            val config = store.load(id)
            widgetsJson.put(
                JSONObject()
                    .put("id", id)
                    .put("config", JSONObject(config.toJson())),
            )
            config.photos.forEach { photo ->
                if (images.file(photo.file).isFile) files += photo.file
            }
        }

        val manifest = JSONObject()
            .put("version", BACKUP_VERSION)
            .put("widgets", widgetsJson)
            .toString()
            .toByteArray(Charsets.UTF_8)

        ZipOutputStream(output.buffered()).use { zip ->
            zip.putNextEntry(ZipEntry(BACKUP_JSON))
            zip.write(manifest)
            zip.closeEntry()

            for (name in files) {
                val safe = safePhotoName(PHOTOS_PREFIX + name) ?: continue
                val file = images.file(name)
                if (!file.isFile) continue
                zip.putNextEntry(ZipEntry(PHOTOS_PREFIX + safe))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        return widgetIds.size
    }

    /** แตกไฟล์สำรองลงโฟลเดอร์ชั่วคราว พร้อมตรวจ zip slip และจำกัดขนาด */
    fun readBackup(
        context: Context,
        input: InputStream,
        maxFileBytes: Long = MAX_FILE_BYTES,
        maxTotalBytes: Long = MAX_TOTAL_BYTES,
        maxEntries: Int = MAX_ENTRIES,
    ): ImportedBackup {
        val staging = File(context.cacheDir, "backup_import_${UUID.randomUUID()}").apply { mkdirs() }
        try {
            var entryCount = 0
            var totalBytes = 0L
            var manifestText: String? = null
            val buffer = ByteArray(8192)

            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    entryCount++
                    require(entryCount <= maxEntries) { "Backup has too many files" }

                    if (entry.isDirectory) {
                        zip.closeEntry()
                        continue
                    }

                    val name = entry.name
                    when {
                        name == BACKUP_JSON -> {
                            val bytes = readLimited(zip, buffer, maxFileBytes, totalBytes, maxTotalBytes)
                            totalBytes += bytes.size
                            manifestText = bytes.toString(Charsets.UTF_8)
                        }
                        name.startsWith(PHOTOS_PREFIX) -> {
                            val safe = safePhotoName(name)
                                ?: throw SecurityException("Unsafe zip entry: $name")
                            val target = resolveInside(staging, safe)
                            var fileBytes = 0L
                            target.outputStream().use { out ->
                                while (true) {
                                    val read = zip.read(buffer)
                                    if (read <= 0) break
                                    fileBytes += read
                                    totalBytes += read
                                    require(fileBytes <= maxFileBytes) { "File in backup exceeds size limit" }
                                    require(totalBytes <= maxTotalBytes) { "Backup exceeds total size limit" }
                                    out.write(buffer, 0, read)
                                }
                            }
                        }
                        else -> throw SecurityException("Unexpected zip entry: $name")
                    }
                    zip.closeEntry()
                }
            }

            val jsonText = manifestText ?: error("Missing $BACKUP_JSON")
            val json = JSONObject(jsonText)
            val arr = json.getJSONArray("widgets")
            val widgets = List(arr.length()) { i ->
                val item = arr.getJSONObject(i)
                val id = item.getInt("id")
                val cfg = WidgetConfig.fromJson(item.getJSONObject("config").toString())
                BackupWidget(id, cfg)
            }
            return ImportedBackup(widgets, staging)
        } catch (t: Throwable) {
            staging.deleteRecursively()
            throw t
        }
    }

    private fun readLimited(
        input: InputStream,
        buffer: ByteArray,
        maxFileBytes: Long,
        alreadyRead: Long,
        maxTotalBytes: Long,
    ): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        var fileBytes = 0L
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            fileBytes += read
            require(fileBytes <= maxFileBytes) { "Manifest exceeds size limit" }
            require(alreadyRead + fileBytes <= maxTotalBytes) { "Backup exceeds total size limit" }
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    /**
     * นำค่าจากไฟล์สำรองไปใส่ให้วิดเจ็ตปลายทางตาม [mapping] (targetWidgetId -> index ใน backup.widgets)
     * รูปถูกคัดลอกด้วยชื่อ UUID ใหม่ กันทับไฟล์ของวิดเจ็ตอื่น
     */
    fun applyMapping(context: Context, backup: ImportedBackup, mapping: Map<Int, Int>): Int {
        val store = WidgetStore(context)
        val images = ImageStore(context)
        val photosDir = images.file("x").parentFile?.apply { mkdirs() } ?: return 0
        var applied = 0
        try {
            for ((targetId, backupIndex) in mapping) {
                val chosen = backup.widgets.getOrNull(backupIndex) ?: continue
                val newPhotos = chosen.config.photos.mapNotNull { photo ->
                    val safe = safePhotoName(PHOTOS_PREFIX + photo.file) ?: return@mapNotNull null
                    val src = resolveInside(backup.stagingDir, safe)
                    if (!src.isFile) return@mapNotNull null
                    val ext = if (safe.endsWith(".png", ignoreCase = true)) "png" else "jpg"
                    val newName = "${UUID.randomUUID()}.$ext"
                    src.copyTo(File(photosDir, newName), overwrite = true)
                    photo.copy(file = newName)
                }
                val newConfig = chosen.config.copy(photos = newPhotos)
                store.save(targetId, newConfig)
                PhotoWidget.updateLater(context, targetId)
                applied++
            }
        } finally {
            backup.stagingDir.deleteRecursively()
        }
        return applied
    }

    fun discard(backup: ImportedBackup) {
        backup.stagingDir.deleteRecursively()
    }
}
