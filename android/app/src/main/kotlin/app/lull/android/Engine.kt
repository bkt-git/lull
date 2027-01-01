package app.lull.android

import org.json.JSONArray
import org.json.JSONObject

enum class Site(val id: String, val title: String, val start: String) {
    Instagram("instagram", "Instagram", "https://www.instagram.com/"),
    Youtube("youtube", "YouTube", "https://m.youtube.com/");

    val other get() = if (this == Instagram) Youtube else Instagram
}

typealias Settings = Map<String, Any>

fun Settings.isOn(name: String) = this[name] == true

/** The Rust engine, shared with the iPhone app. */
object Engine {
    init { System.loadLibrary("lull") }

    private external fun call(request: String): String

    private fun ask(op: String, vararg values: Pair<String, Any?>): Any? {
        val request = JSONObject().put("op", op)
        for ((name, value) in values) request.put(name, value)
        return JSONObject(call(request.toString())).opt("ok")
    }

    class Bundle(val filtersVersion: Int, val block: JSONObject?, val scripts: List<String>)
    class Link(val site: Site, val url: String)

    val defaults: Settings by lazy { (ask("defaults") as JSONObject).toMap() }

    /** `pack` holds downloaded filters. The engine uses them if they are newer than its own. */
    fun bundle(site: Site, settings: Settings, pack: String?): Bundle {
        val reply = ask("bundle", "site" to site.id, "settings" to JSONObject(settings), "pack" to pack) as JSONObject
        return Bundle(reply.getInt("filtersVersion"), reply.optJSONObject("block"), listOf(reply.getString("pageScript"), reply.getString("guardScript")))
    }

    fun packVersion(pack: String): Int? = ask("pack", "pack" to pack) as? Int

    fun blocks(url: String, block: JSONObject) = ask("blocks", "url" to url, "block" to block) == true

    /** What to do with an address: an action, and where to go instead. */
    fun decide(url: String, previous: String?, settings: Settings): Pair<String, String?> {
        val reply = ask("decide", "url" to url, "previous" to previous, "settings" to JSONObject(settings)) as? JSONObject ?: return "block" to null
        return reply.getString("action") to if (reply.isNull("url")) null else reply.getString("url")
    }

    fun link(text: String): Link? {
        val reply = ask("link", "text" to text) as? JSONObject ?: return null
        val site = Site.entries.find { it.id == reply.getString("site") } ?: return null
        return Link(site, reply.getString("url"))
    }

    fun looksAiMade(texts: JSONArray, settings: Settings) = ask("score", "texts" to texts, "settings" to JSONObject(settings)) as? JSONArray

    fun sponsorQuery(video: String, settings: Settings) = ask("sponsorQuery", "video" to video, "settings" to JSONObject(settings)) as? String

    fun sponsorSegments(video: String, reply: String) = ask("sponsorSegments", "video" to video, "text" to reply) as? JSONArray
}

fun JSONObject.toMap(): Map<String, Any> = keys().asSequence().associateWith { get(it) }
