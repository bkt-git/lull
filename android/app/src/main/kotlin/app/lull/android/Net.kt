package app.lull.android

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

private fun get(address: String): ByteArray {
    val connection = URL(address).openConnection() as HttpURLConnection
    connection.connectTimeout = 12_000
    connection.readTimeout = 20_000
    try {
        if (connection.responseCode != 200) throw IOException("${connection.responseCode}")
        return connection.inputStream.use { it.readBytes() }
    } finally {
        connection.disconnect()
    }
}

/**
 * Newer filters, and word of newer versions of the app. Both come from the project's own releases on
 * GitHub; nothing about the person or their accounts is sent.
 */
class Updates(private val folder: File) {
    private val file get() = File(folder, "filters.json")

    fun storedFilters(): String? = runCatching { file.readText() }.getOrNull()

    /** New filters, or null when the ones in use are the newest. */
    fun fetchFilters(newerThan: Int): String? {
        val text = get("$RELEASES/download/filters/filters.json").decodeToString()
        if ((Engine.packVersion(text) ?: 0) <= newerThan) return null
        val fresh = File(folder, "filters.new")
        fresh.writeText(text)
        fresh.renameTo(file)
        return text
    }

    /** The number of a newer app, or null. */
    fun newerApp(): String? {
        val source = JSONObject(get("$RELEASES/latest/download/altstore.json").decodeToString())
        val newest = source.getJSONArray("apps").getJSONObject(0).getJSONArray("versions").getJSONObject(0).getString("version")
        return newest.takeIf { isNewer(it, BuildConfig.VERSION_NAME) }
    }

    companion object {
        const val RELEASES = "https://github.com/bkt-git/lull/releases"
        const val APP = "$RELEASES/latest/download/Lull.apk"

        fun isNewer(version: String, than: String): Boolean {
            val (a, b) = listOf(version, than).map { v -> v.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 } }
            for (i in 0 until maxOf(a.size, b.size)) {
                val order = a.getOrElse(i) { 0 }.compareTo(b.getOrElse(i) { 0 })
                if (order != 0) return order > 0
            }
            return false
        }
    }
}

/** Which parts of a video to skip. Asks SponsorBlock with a fragment of the video's fingerprint. */
fun sponsorSegments(video: String, settings: Settings): JSONArray? = runCatching {
    Engine.sponsorQuery(video, settings)?.let { Engine.sponsorSegments(video, get(it).decodeToString()) }
}.getOrNull()

fun videoPicture(video: String): Bitmap? = runCatching {
    get("https://i.ytimg.com/vi/$video/hqdefault.jpg").let { BitmapFactory.decodeByteArray(it, 0, it.size) }
}.getOrNull()
