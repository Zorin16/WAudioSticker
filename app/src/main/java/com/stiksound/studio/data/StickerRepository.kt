package com.stiksound.studio.data

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

enum class StickerType(val labelEs: String, val labelEn: String) {
    STATIC("Estático", "Static"),
    SOUND_STATIC("Con sonido", "With sound"),
    SOUND_VIDEO("Animado + sonido", "Animated + sound")
}

data class StickerItem(
    val id: String,
    val title: String,
    val imagePath: String,
    val audioPath: String? = null,
    val folderId: String? = null,
    val type: StickerType = StickerType.STATIC,
    val createdAt: Long = System.currentTimeMillis(),
    val durationSec: Float = 10f
)

data class StickerFolder(
    val id: String,
    val name: String,
    val createdAt: Long = System.currentTimeMillis()
)

class StickerRepository(private val context: Context) {
    private val dbFile = File(context.filesDir, "stickers_v2.json")
    private val foldersFile = File(context.filesDir, "folders_v4.json")

    fun loadAll(): List<StickerItem> {
        if (!dbFile.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(dbFile.readText())
            List(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                val imagePath = o.getString("imagePath")
                StickerItem(
                    id = o.getString("id"),
                    title = o.getString("title"),
                    imagePath = imagePath,
                    audioPath = o.optString("audioPath").ifBlank { null },
                    folderId = o.optString("folderId").ifBlank { null },
                    type = runCatching { StickerType.valueOf(o.getString("type")) }.getOrDefault(StickerType.STATIC),
                    createdAt = o.optLong("createdAt", System.currentTimeMillis()),
                    durationSec = if (o.has("durationSec") && !o.isNull("durationSec")) o.optDouble("durationSec", 10.0).toFloat().coerceIn(0.5f, 10f) else readAnimatedWebpDurationSec(File(imagePath)) ?: 10f
                )
            }
        }.getOrDefault(emptyList())
    }

    fun loadFolders(): List<StickerFolder> {
        if (!foldersFile.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(foldersFile.readText())
            List(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                StickerFolder(
                    id = o.getString("id"),
                    name = o.getString("name"),
                    createdAt = o.optLong("createdAt", System.currentTimeMillis())
                )
            }
        }.getOrDefault(emptyList())
    }

    fun createFolder(name: String): List<StickerFolder> {
        val updated = listOf(StickerFolder(id = "fld_${System.currentTimeMillis()}", name = name.trim())) + loadFolders()
        saveFolders(updated)
        return updated
    }

    fun deleteFolder(folderId: String): Pair<List<StickerFolder>, List<StickerItem>> {
        val updatedFolders = loadFolders().filterNot { it.id == folderId }
        saveFolders(updatedFolders)
        val updatedItems = loadAll().map { if (it.folderId == folderId) it.copy(folderId = null) else it }
        saveAll(updatedItems)
        return updatedFolders to updatedItems
    }

    fun moveStickerToFolder(stickerId: String, folderId: String?): List<StickerItem> {
        val list = loadAll().map { if (it.id == stickerId) it.copy(folderId = folderId) else it }
        saveAll(list)
        return list
    }

    fun moveMultipleToFolder(stickerIds: List<String>, folderId: String?): List<StickerItem> {
        val idSet = stickerIds.toSet()
        val list = loadAll().map { if (it.id in idSet) it.copy(folderId = folderId) else it }
        saveAll(list)
        return list
    }

    fun add(item: StickerItem): List<StickerItem> {
        val updated = listOf(item) + loadAll()
        saveAll(updated)
        return updated
    }

    fun delete(id: String): List<StickerItem> {
        val all = loadAll()
        val target = all.firstOrNull { it.id == id }
        if (target != null) {
            runCatching { File(target.imagePath).delete() }
            target.audioPath?.let { ap ->
                // Borrar copias internas de audio asociadas al sticker si no están referenciadas por otro
                val stillUsed = all.any { it.id != id && it.audioPath == ap }
                if (!stillUsed) runCatching { File(ap).delete() }
            }
        }
        val updated = all.filterNot { it.id == id }
        saveAll(updated)
        return updated
    }

    /**
     * Exporta una carpeta completa en formato propietario `.stks` (legible únicamente por StikSound Studio).
     */
    suspend fun exportPackStks(folder: StickerFolder, outputUri: Uri): Int = withContext(Dispatchers.IO) {
        val items = loadAll().filter { it.folderId == folder.id }
        val manifest = JSONObject().apply {
            put("format", "stiksound-pack-v1")
            put("packName", folder.name)
            val arr = JSONArray()
            items.forEachIndexed { idx, it ->
                arr.put(JSONObject().apply {
                    put("index", idx)
                    put("title", it.title)
                    put("type", it.type.name)
                    put("durationSec", it.durationSec.coerceIn(0.5f, 10f).toDouble())
                    put("webpEntry", "media/s_$idx.webp")
                    if (it.audioPath != null && File(it.audioPath).exists()) {
                        put("audioEntry", "media/a_$idx.ogg")
                    }
                })
            }
            put("items", arr)
        }

        context.contentResolver.openOutputStream(outputUri)?.use { os ->
            ZipOutputStream(os).use { zos ->
                zos.putNextEntry(ZipEntry("stiksound_pack.json"))
                zos.write(manifest.toString(2).toByteArray(Charsets.UTF_8))
                zos.closeEntry()

                items.forEachIndexed { idx, it ->
                    val wf = File(it.imagePath)
                    if (wf.exists()) {
                        zos.putNextEntry(ZipEntry("media/s_$idx.webp"))
                        zos.write(wf.readBytes())
                        zos.closeEntry()
                    }
                    val af = it.audioPath?.let { p -> File(p) }
                    if (af != null && af.exists()) {
                        zos.putNextEntry(ZipEntry("media/a_$idx.ogg"))
                        zos.write(af.readBytes())
                        zos.closeEntry()
                    }
                }
            }
        } ?: throw IllegalStateException("No se pudo escribir el archivo .stks")
        items.size
    }

    /**
     * Importa un pack exclusivo `.stks` validando su manifiesto `stiksound-pack-v1`.
     */
    suspend fun importPackStks(inputUri: Uri): Pair<StickerFolder, Int> = withContext(Dispatchers.IO) {
        val tmpDir = File(context.cacheDir, "import_stks_${System.currentTimeMillis()}").apply { mkdirs() }
        try {
            context.contentResolver.openInputStream(inputUri)?.use { ins ->
                ZipInputStream(ins).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        val out = File(tmpDir, entry.name)
                        if (entry.isDirectory) out.mkdirs() else {
                            out.parentFile?.mkdirs()
                            out.outputStream().use { zis.copyTo(it) }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            } ?: throw IllegalStateException("No se pudo leer el archivo .stks")

            val manifestFile = File(tmpDir, "stiksound_pack.json")
            if (!manifestFile.exists()) throw IllegalStateException("Archivo inválido: no es un pack .stks de StikSound Studio.")
            val manifest = JSONObject(manifestFile.readText())
            if (manifest.optString("format") != "stiksound-pack-v1") {
                throw IllegalStateException("Formato .stks incompatible.")
            }

            val packName = manifest.optString("packName", "Pack importado")
            val newFolder = StickerFolder(id = "fld_${System.currentTimeMillis()}", name = packName)
            saveFolders(listOf(newFolder) + loadFolders())

            val stickersDir = File(context.filesDir, "stickers").apply { mkdirs() }
            val audiosDir = File(context.filesDir, "pack_audios").apply { mkdirs() }
            val arr = manifest.optJSONArray("items") ?: JSONArray()
            val imported = mutableListOf<StickerItem>()

            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val srcW = File(tmpDir, o.optString("webpEntry"))
                if (!srcW.exists()) continue
                val dstW = File(stickersDir, "imp_${System.currentTimeMillis()}_$i.webp")
                srcW.copyTo(dstW, overwrite = true)

                val audioEntry = o.optString("audioEntry")
                var dstAPath: String? = null
                if (audioEntry.isNotBlank()) {
                    val srcA = File(tmpDir, audioEntry)
                    if (srcA.exists()) {
                        val dstA = File(audiosDir, "imp_a_${System.currentTimeMillis()}_$i.ogg")
                        srcA.copyTo(dstA, overwrite = true)
                        dstAPath = dstA.absolutePath
                    }
                }
                imported.add(
                    StickerItem(
                        id = "st_${System.currentTimeMillis()}_$i",
                        title = o.optString("title", "Sticker"),
                        imagePath = dstW.absolutePath,
                        audioPath = dstAPath,
                        folderId = newFolder.id,
                        type = runCatching { StickerType.valueOf(o.optString("type")) }.getOrDefault(StickerType.STATIC),
                        durationSec = if (o.has("durationSec") && !o.isNull("durationSec")) o.optDouble("durationSec", 10.0).toFloat().coerceIn(0.5f, 10f) else readAnimatedWebpDurationSec(srcW) ?: 10f
                    )
                )
            }
            saveAll(imported + loadAll())
            newFolder to imported.size
        } finally {
            tmpDir.deleteRecursively()
        }
    }


    private fun readAnimatedWebpDurationSec(file: File): Float? {
        if (!file.exists() || file.length() !in 20L..(2L * 1024L * 1024L)) return null
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return null
        if (String(bytes, 0, 4, Charsets.US_ASCII) != "RIFF" || String(bytes, 8, 4, Charsets.US_ASCII) != "WEBP") return null
        var position = 12
        var totalMs = 0L
        while (position + 8 <= bytes.size) {
            val tag = String(bytes, position, 4, Charsets.US_ASCII)
            val size = (bytes[position + 4].toInt() and 0xFF) or
                ((bytes[position + 5].toInt() and 0xFF) shl 8) or
                ((bytes[position + 6].toInt() and 0xFF) shl 16) or
                ((bytes[position + 7].toInt() and 0xFF) shl 24)
            if (size < 0 || position + 8L + size > bytes.size) break
            if (tag == "ANMF" && size >= 16) {
                val offset = position + 20
                totalMs += (bytes[offset].toLong() and 0xFF) or
                    ((bytes[offset + 1].toLong() and 0xFF) shl 8) or
                    ((bytes[offset + 2].toLong() and 0xFF) shl 16)
            }
            position += 8 + size + (size and 1)
        }
        return if (totalMs > 0L) (totalMs / 1000f).coerceIn(0.5f, 10f) else null
    }

    private fun saveFolders(list: List<StickerFolder>) {
        val arr = JSONArray()
        list.forEach { f ->
            arr.put(JSONObject().apply {
                put("id", f.id)
                put("name", f.name)
                put("createdAt", f.createdAt)
            })
        }
        foldersFile.writeText(arr.toString(2))
    }

    private fun saveAll(items: List<StickerItem>) {
        val arr = JSONArray()
        items.forEach { it ->
            arr.put(JSONObject().apply {
                put("id", it.id)
                put("title", it.title)
                put("imagePath", it.imagePath)
                put("audioPath", it.audioPath ?: "")
                put("folderId", it.folderId ?: "")
                put("type", it.type.name)
                put("createdAt", it.createdAt)
                put("durationSec", it.durationSec.coerceIn(0.5f, 10f).toDouble())
            })
        }
        dbFile.writeText(arr.toString(2))
    }
}
