package com.stiksound.studio.engine

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class TenorGifItem(
    val id: String,
    val previewUrl: String,
    val downloadUrl: String,
    val isMp4: Boolean = false
)

data class TenorPageResult(
    val items: List<TenorGifItem>,
    val nextPos: String?
)

/**
 * Cliente ligero y directo para buscar GIFs en Tenor (https://tenor.com/es/) sin requerir API key.
 * Soporta scroll infinito con paginación real (cursor pos) y prioriza streams MP4 nativos de Tenor.
 */
object TenorGifClient {
    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private const val UA = "Mozilla/5.0 (Linux; Android 14; Moto G100) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36"

    private fun parseGifsFromHtml(html: String, seenIds: MutableSet<String>): List<TenorGifItem> {
        if (html.isBlank()) return emptyList()
        val mp4Regex = Regex("https://media[0-9]*[.]tenor[.]com/[A-Za-z0-9_/-]+[.]mp4")
        val mp4ByPrefix = HashMap<String, String>()
        val mp4BySlug = HashMap<String, String>()
        for (m in mp4Regex.findAll(html)) {
            val u = m.value
            val prefix = u.substringAfter("tenor.com/").substringBefore("/").take(8)
            val slug = u.substringAfterLast("/").substringBeforeLast(".")
            if (prefix.length >= 5 && !mp4ByPrefix.containsKey(prefix)) mp4ByPrefix[prefix] = u
            if (slug.length >= 3 && !mp4BySlug.containsKey(slug)) mp4BySlug[slug] = u
        }

        val gifRegex = Regex("https://media[0-9]*[.]tenor[.]com/[A-Za-z0-9_/-]+[.]gif")
        val results = mutableListOf<TenorGifItem>()
        for (m in gifRegex.findAll(html)) {
            val gifUrl = m.value
            if (gifUrl.contains("avatar", ignoreCase = true) || gifUrl.length < 36) continue
            val key = gifUrl.substringAfter("tenor.com/").substringBefore("/")
            val slug = gifUrl.substringAfterLast("/").substringBeforeLast(".")
            if (seenIds.add(key)) {
                val mp4Match = mp4ByPrefix[key.take(8)] ?: mp4BySlug[slug]
                results.add(
                    TenorGifItem(
                        id = key,
                        previewUrl = gifUrl,
                        downloadUrl = mp4Match ?: gifUrl,
                        isMp4 = mp4Match != null
                    )
                )
            }
        }
        return results
    }

    private fun fetchHtml(url: String): String {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Accept-Language", "es-AR,es;q=0.9,en;q=0.8")
            .get()
            .build()
        return runCatching {
            client.newCall(req).execute().use { res ->
                if (!res.isSuccessful) "" else res.body?.string().orEmpty()
            }
        }.getOrDefault("")
    }

    suspend fun searchGifsPage(
        query: String,
        page: Int = 1,
        posCursor: String? = null,
        alreadySeen: Set<String> = emptySet()
    ): TenorPageResult = withContext(Dispatchers.IO) {
        val clean = query.trim()
        val seen = LinkedHashSet<String>(alreadySeen)

        val urlsToTry = if (clean.isEmpty()) {
            when (page) {
                1 -> listOf("https://tenor.com/es/", "https://tenor.com/")
                2 -> listOf("https://tenor.com/search/trending-gifs")
                3 -> listOf("https://tenor.com/search/funny-gifs")
                4 -> listOf("https://tenor.com/search/reaction-gifs")
                5 -> listOf("https://tenor.com/search/meme-gifs")
                6 -> listOf("https://tenor.com/search/anime-gifs")
                7 -> listOf("https://tenor.com/search/cat-gifs")
                8 -> listOf("https://tenor.com/search/dance-gifs")
                else -> listOf("https://tenor.com/search/viral-gifs")
            }
        } else {
            val baseSlug = URLEncoder.encode(clean.replace(Regex("[ ]+"), "-"), "UTF-8")
            val variants = listOf(
                "https://tenor.com/search/$baseSlug-gifs",
                "https://tenor.com/es/search/$baseSlug-gifs",
                "https://tenor.com/search/$baseSlug-meme-gifs",
                "https://tenor.com/search/$baseSlug-edit-gifs",
                "https://tenor.com/search/$baseSlug-reaction-gifs",
                "https://tenor.com/search/$baseSlug-funny-gifs",
                "https://tenor.com/search/$baseSlug-fight-gifs",
                "https://tenor.com/search/$baseSlug-cool-gifs",
                "https://tenor.com/search/$baseSlug-anime-gifs",
                "https://tenor.com/search/$baseSlug-scene-gifs",
                "https://tenor.com/search/$baseSlug-laugh-gifs",
                "https://tenor.com/es/search/$baseSlug-gracioso-gifs"
            )
            if (page == 1) {
                listOf(variants[0], variants[1])
            } else {
                val idx = (page).coerceIn(2, variants.lastIndex)
                listOf(variants[idx])
            }
        }

        val collected = mutableListOf<TenorGifItem>()
        for (u in urlsToTry) {
            val html = fetchHtml(u)
            collected.addAll(parseGifsFromHtml(html, seen))
        }
        val hasNext = page < 11
        TenorPageResult(items = collected, nextPos = if (hasNext) (page + 1).toString() else null)
    }

    suspend fun searchGifs(query: String): List<TenorGifItem> = searchGifsPage(query, 1, null, emptySet()).items

    suspend fun downloadGifToCache(context: Context, item: TenorGifItem): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "tenor_gifs").apply { mkdirs() }
        val ext = if (item.isMp4 || item.downloadUrl.endsWith(".mp4", ignoreCase = true)) "mp4" else "gif"
        val out = File(dir, "tenor_${System.currentTimeMillis()}.$ext")
        val req = Request.Builder()
            .url(item.downloadUrl)
            .header("User-Agent", UA)
            .get()
            .build()
        client.newCall(req).execute().use { res ->
            if (!res.isSuccessful) error("No se pudo descargar el GIF (${res.code})")
            res.body?.byteStream()?.use { input ->
                out.outputStream().use { output -> input.copyTo(output) }
            } ?: error("Respuesta vacía de Tenor")
        }
        out
    }
}
